package com.example.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.data.GeminiAiRepository
import com.example.data.local.AppSettingsEntity
import com.example.model.EntertainmentSuggestion
import com.example.model.SharedAiSession
import com.example.model.SharedAiTurn
import com.example.p2p.TogetherP2pEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface AiStreamState {
    data object Idle : AiStreamState
    data object Loading : AiStreamState
    data class Streaming(val text: String) : AiStreamState
    data class Error(val message: String) : AiStreamState
}

class AiAssistantViewModel(
    private val geminiRepo: GeminiAiRepository,
    private val engine: TogetherP2pEngine,
    val currentUserId: String
) : ViewModel() {

    private val _sessions = MutableStateFlow<List<SharedAiSession>>(emptyList())
    val sessions: StateFlow<UiState<List<SharedAiSession>>> =
        MutableStateFlow<UiState<List<SharedAiSession>>>(UiState.Success(emptyList())).also { state ->
            viewModelScope.launch {
                _sessions.collect { list -> state.value = UiState.Success(list) }
            }
        }

    private val _selectedSessionId = MutableStateFlow<String?>(null)
    val selectedSessionId: StateFlow<String?> = _selectedSessionId.asStateFlow()

    private val turnsMap = MutableStateFlow<Map<String, List<SharedAiTurn>>>(emptyMap())
    private val _turns = MutableStateFlow<List<SharedAiTurn>>(emptyList())
    val turns: StateFlow<List<SharedAiTurn>> = _turns.asStateFlow()

    private val _streamState = MutableStateFlow<AiStreamState>(AiStreamState.Idle)
    val streamState: StateFlow<AiStreamState> = _streamState.asStateFlow()

    private val _entertainmentSuggestions = MutableStateFlow<List<EntertainmentSuggestion>>(emptyList())
    val entertainmentSuggestions: StateFlow<List<EntertainmentSuggestion>> = _entertainmentSuggestions.asStateFlow()

    private val _attachedImage = MutableStateFlow<Bitmap?>(null)
    val attachedImage: StateFlow<Bitmap?> = _attachedImage.asStateFlow()

    private val _ttsEnabled = MutableStateFlow(false)
    val ttsEnabled: StateFlow<Boolean> = _ttsEnabled.asStateFlow()

    fun selectSession(sessionId: String?) {
        _selectedSessionId.value = sessionId
        _turns.value = turnsMap.value[sessionId].orEmpty()
        _streamState.value = AiStreamState.Idle
    }

    fun setAttachedImage(bitmap: Bitmap?) {
        _attachedImage.value = bitmap
    }

    fun toggleTts() {
        _ttsEnabled.value = !_ttsEnabled.value
    }

    fun createOrOpenSession(
        title: String,
        mode: String,
        memberUids: List<String>,
        linkedChatId: String = "",
        contextConsentGranted: Boolean = false,
        onReady: (SharedAiSession) -> Unit = {}
    ) {
        val existing = _sessions.value.firstOrNull {
            linkedChatId.isNotBlank() && it.linkedChatId == linkedChatId
        }
        if (existing != null) {
            selectSession(existing.id)
            onReady(existing)
            return
        }
        val session = SharedAiSession(
            id = "ai_${UUID.randomUUID().toString().take(10)}",
            ownerUid = currentUserId,
            memberUids = (listOf(currentUserId) + memberUids).distinct(),
            title = title,
            mode = mode,
            contextConsentGranted = contextConsentGranted,
            linkedChatId = linkedChatId
        )
        _sessions.value = listOf(session) + _sessions.value
        selectSession(session.id)
        onReady(session)
    }

    fun updateSessionModeAndConsent(session: SharedAiSession, mode: String, consentGranted: Boolean) {
        _sessions.value = _sessions.value.map {
            if (it.id == session.id) it.copy(mode = mode, contextConsentGranted = consentGranted) else it
        }
    }

    private fun appendTurn(sessionId: String, authorName: String, role: String, text: String) {
        val turn = SharedAiTurn(
            id = "turn_${UUID.randomUUID().toString().take(10)}",
            sessionId = sessionId,
            authorUid = if (role == "model") "together_ai" else currentUserId,
            authorName = authorName,
            role = role,
            text = text
        )
        val updated = turnsMap.value[sessionId].orEmpty() + turn
        turnsMap.value = turnsMap.value + (sessionId to updated)
        if (_selectedSessionId.value == sessionId) {
            _turns.value = updated
        }
    }

    fun sendPrompt(
        session: SharedAiSession,
        authorName: String,
        prompt: String,
        sharedChatExcerpt: String? = null,
        onModelFinished: (String) -> Unit = {}
    ) {
        if (prompt.isBlank() && _attachedImage.value == null) return
        val effectivePrompt = prompt.trim().ifBlank { "Describe and analyze this image." }
        val bitmap = _attachedImage.value
        val existingTurns = _turns.value
        val contextIfConsented = if (session.contextConsentGranted) sharedChatExcerpt else null

        viewModelScope.launch {
            val settings = engine.settingsDao.getSettings() ?: AppSettingsEntity()
            if (!settings.aiEnabled || settings.aiProvider == "NONE") {
                _streamState.value = AiStreamState.Error(
                    "AI is disabled by default (Zero-Cost Protection). Enable Firebase AI Logic or enter a Gemini API key in Settings."
                )
                return@launch
            }
            _streamState.value = AiStreamState.Loading
            appendTurn(session.id, authorName, "user", effectivePrompt)
            try {
                if (session.mode == "ENTERTAINMENT") {
                    val suggestions = geminiRepo.findEntertainment(settings, effectivePrompt)
                    engine.networkMonitor.recordAiRequest()
                    _entertainmentSuggestions.value = suggestions
                    val summaryText = buildString {
                        append("Here are ${suggestions.size} picks to watch together:\n\n")
                        suggestions.forEachIndexed { idx, item ->
                            append("${idx + 1}. **${item.title}** (${item.category})\n${item.whyTogether}\n\n")
                        }
                    }.trim()
                    appendTurn(session.id, "TOGETHER AI", "model", summaryText)
                    _streamState.value = AiStreamState.Idle
                    onModelFinished(summaryText)
                } else {
                    val modePrefix = when (session.mode) {
                        "TRANSLATE" -> "Translate clearly and naturally:\n"
                        "BRAINSTORM" -> "Brainstorm structured, actionable ideas:\n"
                        else -> ""
                    }
                    val fullReply = geminiRepo.streamAssistantReply(
                        settings = settings,
                        prompt = "$modePrefix$effectivePrompt",
                        historyTurns = existingTurns,
                        attachedImage = bitmap,
                        sharedContextExcerpt = contextIfConsented,
                        onPartialText = { partial -> _streamState.value = AiStreamState.Streaming(partial) }
                    )
                    engine.networkMonitor.recordAiRequest()
                    _attachedImage.value = null
                    if (fullReply.isNotBlank()) {
                        appendTurn(session.id, "TOGETHER AI", "model", fullReply)
                        _streamState.value = AiStreamState.Idle
                        onModelFinished(fullReply)
                    } else {
                        _streamState.value = AiStreamState.Error("AI returned an empty response.")
                    }
                }
            } catch (e: TimeoutCancellationException) {
                _streamState.value = AiStreamState.Error("AI response timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AiAssistantVM", "AI request failed", e)
                _streamState.value = AiStreamState.Error(e.localizedMessage ?: "AI request failed.")
            }
        }
    }

    fun clearError() {
        _streamState.value = AiStreamState.Idle
    }
}
