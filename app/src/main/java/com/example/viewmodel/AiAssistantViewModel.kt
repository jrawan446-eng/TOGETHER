package com.example.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.data.GeminiAiRepository
import com.example.data.LiveSessionRepository
import com.example.model.EntertainmentSuggestion
import com.example.model.SharedAiSession
import com.example.model.SharedAiTurn
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AiStreamState {
    data object Idle : AiStreamState
    data object Loading : AiStreamState
    data class Streaming(val text: String) : AiStreamState
    data class Error(val message: String) : AiStreamState
}

@OptIn(ExperimentalCoroutinesApi::class)
class AiAssistantViewModel(
    private val geminiRepo: GeminiAiRepository,
    private val liveSessionRepo: LiveSessionRepository,
    val currentUserId: String
) : ViewModel() {

    private val _selectedSessionId = MutableStateFlow<String?>(null)
    val selectedSessionId: StateFlow<String?> = _selectedSessionId.asStateFlow()

    private val _streamState = MutableStateFlow<AiStreamState>(AiStreamState.Idle)
    val streamState: StateFlow<AiStreamState> = _streamState.asStateFlow()

    private val _entertainmentSuggestions = MutableStateFlow<List<EntertainmentSuggestion>>(emptyList())
    val entertainmentSuggestions: StateFlow<List<EntertainmentSuggestion>> = _entertainmentSuggestions.asStateFlow()

    private val _attachedImage = MutableStateFlow<Bitmap?>(null)
    val attachedImage: StateFlow<Bitmap?> = _attachedImage.asStateFlow()

    private val _ttsEnabled = MutableStateFlow(false)
    val ttsEnabled: StateFlow<Boolean> = _ttsEnabled.asStateFlow()

    val sessions: StateFlow<UiState<List<SharedAiSession>>> =
        liveSessionRepo.observeSharedAiSessions(currentUserId)
            .map<List<SharedAiSession>, UiState<List<SharedAiSession>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w("AiAssistantVM", "Error observing AI sessions", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load AI sessions"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val turns: StateFlow<List<SharedAiTurn>> =
        _selectedSessionId.flatMapLatest { sessionId ->
            if (sessionId.isNullOrBlank()) flowOf(emptyList())
            else liveSessionRepo.observeSharedAiTurns(sessionId, currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    fun selectSession(sessionId: String?) {
        _selectedSessionId.value = sessionId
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
        viewModelScope.launch {
            liveSessionRepo.createSharedAiSession(title, mode, memberUids, linkedChatId, contextConsentGranted)
                .onSuccess { session ->
                    _selectedSessionId.value = session.id
                    onReady(session)
                }
                .onFailure { err ->
                    _streamState.value = AiStreamState.Error(err.localizedMessage ?: "Failed to create AI session")
                }
        }
    }

    fun updateSessionModeAndConsent(session: SharedAiSession, mode: String, consentGranted: Boolean) {
        viewModelScope.launch {
            liveSessionRepo.updateSharedAiSettings(session, mode, consentGranted)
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
        val existingTurns = turns.value
        val contextIfConsented = if (session.contextConsentGranted) sharedChatExcerpt else null

        viewModelScope.launch {
            _streamState.value = AiStreamState.Loading
            liveSessionRepo.appendSharedAiTurn(session, authorName, "user", effectivePrompt)
            try {
                if (session.mode == "ENTERTAINMENT") {
                    val suggestions = geminiRepo.findEntertainment(effectivePrompt)
                    _entertainmentSuggestions.value = suggestions
                    val summaryText = buildString {
                        append("Here are ${suggestions.size} picks to watch together:\n\n")
                        suggestions.forEachIndexed { idx, item ->
                            append("${idx + 1}. **${item.title}** (${item.category})\n${item.whyTogether}\n\n")
                        }
                    }.trim()
                    liveSessionRepo.appendSharedAiTurn(session, "TOGETHER AI", "model", summaryText)
                    _streamState.value = AiStreamState.Idle
                    onModelFinished(summaryText)
                } else {
                    val modePrefix = when (session.mode) {
                        "TRANSLATE" -> "Translate clearly and naturally (preserving tone):\n"
                        "BRAINSTORM" -> "Brainstorm structured, actionable ideas and next steps:\n"
                        else -> ""
                    }
                    val fullReply = geminiRepo.streamAssistantReply(
                        prompt = "$modePrefix$effectivePrompt",
                        historyTurns = existingTurns,
                        attachedImage = bitmap,
                        sharedContextExcerpt = contextIfConsented,
                        onPartialText = { partial ->
                            _streamState.value = AiStreamState.Streaming(partial)
                        }
                    )
                    _attachedImage.value = null
                    if (fullReply.isNotBlank()) {
                        liveSessionRepo.appendSharedAiTurn(session, "TOGETHER AI", "model", fullReply)
                        _streamState.value = AiStreamState.Idle
                        onModelFinished(fullReply)
                    } else {
                        _streamState.value = AiStreamState.Error("Gemini returned an empty response.")
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e("AiAssistantVM", "AI request timed out", e)
                _streamState.value = AiStreamState.Error("AI response timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("AiAssistantVM", "AI request failed", e)
                _streamState.value = AiStreamState.Error(e.localizedMessage ?: "AI request failed.")
            }
        }
    }

    fun clearError() {
        _streamState.value = AiStreamState.Idle
    }
}
