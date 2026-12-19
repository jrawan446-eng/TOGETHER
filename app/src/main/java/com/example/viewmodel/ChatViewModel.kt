package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.CryptoManager
import com.example.core.UiState
import com.example.data.GeminiAiRepository
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MessageEntity
import com.example.model.ChatMessage
import com.example.model.ChatThread
import com.example.p2p.TogetherP2pEngine
import com.example.p2p.fromCsv
import com.google.firebase.Timestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

data class DecryptedChatMessage(
    val raw: ChatMessage,
    val displayBody: String,
    val localMediaPath: String = "",
    val mediaSizeBytes: Long = 0L,
    val mediaDownloadState: String = "READY",
    val isAiGenerated: Boolean = false,
    val aiVisibility: String = "SHARED"
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val engine: TogetherP2pEngine,
    private val geminiRepo: GeminiAiRepository,
    val currentUserId: String
) : ViewModel() {

    private val _selectedChat = MutableStateFlow<ChatThread?>(null)
    val selectedChat: StateFlow<ChatThread?> = _selectedChat.asStateFlow()

    private val _replyTarget = MutableStateFlow<DecryptedChatMessage?>(null)
    val replyTarget: StateFlow<DecryptedChatMessage?> = _replyTarget.asStateFlow()

    private val _editingTarget = MutableStateFlow<DecryptedChatMessage?>(null)
    val editingTarget: StateFlow<DecryptedChatMessage?> = _editingTarget.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _aiThinking = MutableStateFlow(false)
    val aiThinking: StateFlow<Boolean> = _aiThinking.asStateFlow()

    val messagesState: StateFlow<UiState<List<DecryptedChatMessage>>> =
        _selectedChat.flatMapLatest { chat ->
            if (chat == null) {
                flowOf(UiState.Success(emptyList()))
            } else {
                engine.chatDao.observeMessages(currentUserId, chat.id)
                    .map<List<MessageEntity>, UiState<List<DecryptedChatMessage>>> { entities ->
                        val threadEntity = engine.chatDao.getChat(currentUserId, chat.id)
                        val sharedHex = threadEntity?.sharedKeyHex.orEmpty()
                        val fingerprint = threadEntity?.e2eeFingerprint?.ifBlank { chat.e2eeFingerprint } ?: chat.e2eeFingerprint
                        val decrypted = entities.map { m ->
                            val plain = if (m.encrypted && !m.deleted) {
                                CryptoManager.decryptMessage(m.body, chat.id, fingerprint, sharedHex)
                            } else {
                                m.body
                            }
                            DecryptedChatMessage(
                                raw = m.toChatMessage(),
                                displayBody = plain,
                                localMediaPath = m.mediaLocalPath,
                                mediaSizeBytes = m.mediaSizeBytes,
                                mediaDownloadState = m.mediaDownloadState,
                                isAiGenerated = m.isAiGenerated,
                                aiVisibility = m.aiVisibility
                            )
                        }
                        UiState.Success(decrypted)
                    }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    fun selectChat(chat: ChatThread?) {
        _selectedChat.value = chat
        _replyTarget.value = null
        _editingTarget.value = null
        _searchQuery.value = ""
        if (chat != null) {
            viewModelScope.launch {
                engine.chatDao.getChat(currentUserId, chat.id)?.let { entity ->
                    engine.onChatScreenOpened(entity)
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setReplyTarget(msg: DecryptedChatMessage?) {
        _replyTarget.value = msg
        _editingTarget.value = null
    }

    fun setEditingTarget(msg: DecryptedChatMessage?) {
        _editingTarget.value = msg
        _replyTarget.value = null
    }

    fun clearError() {
        _chatError.value = null
    }

    fun sendTextOrMediaMessage(
        context: Context,
        chat: ChatThread,
        messageType: String,
        plainBody: String,
        mediaName: String = "",
        mediaMeta: String = ""
    ) {
        val editing = _editingTarget.value
        if (editing != null && messageType == "TEXT") {
            viewModelScope.launch {
                val thread = engine.chatDao.getChat(currentUserId, chat.id) ?: return@launch
                engine.editChatMessage(thread, editing.raw.id, plainBody)
                _editingTarget.value = null
            }
            return
        }

        val reply = _replyTarget.value
        viewModelScope.launch {
            val thread = engine.chatDao.getChat(currentUserId, chat.id) ?: return@launch
            val localFile: File? = when (messageType) {
                "VOICE" -> {
                    val path = mediaMeta.substringBefore("|")
                    path.takeIf { it.isNotBlank() }?.let { File(it) }
                }
                "IMAGE", "VIDEO", "FILE" -> {
                    copyUriToPrivateMedia(context, mediaMeta, mediaName)
                }
                else -> null
            }
            val sentEntity = engine.sendChatMessage(
                chat = thread,
                messageType = messageType,
                plainBody = plainBody,
                localFile = localFile,
                mediaName = mediaName.ifBlank { localFile?.name.orEmpty() },
                mediaMeta = if (localFile != null && messageType != "VOICE") localFile.absolutePath else mediaMeta,
                replyToId = reply?.raw?.id.orEmpty(),
                replyPreview = reply?.displayBody?.take(90).orEmpty()
            )
            if (sentEntity.deliveryStatus == "FAILED" || sentEntity.deliveryStatus == "PENDING") {
                val err = engine.lastDeliveryError.value
                if (!err.isNullOrBlank()) {
                    _chatError.value = err
                }
            }
            _replyTarget.value = null
        }
    }

    fun sendAiMessageInsideChat(
        chat: ChatThread,
        prompt: String,
        isPrivate: Boolean
    ) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) return
        viewModelScope.launch {
            val settings = engine.settingsDao.getSettings() ?: AppSettingsEntity()
            val thread = engine.chatDao.getChat(currentUserId, chat.id) ?: return@launch
            val visibility = if (isPrivate) "PRIVATE" else "SHARED"

            if (!settings.aiEnabled || settings.aiProvider == "NONE") {
                _chatError.value =
                    "AI is disabled by default (Zero-Cost Protection). Enable Firebase AI Logic or enter your Gemini API key in Settings."
                return@launch
            }

            _aiThinking.value = true
            try {
                // Save the prompt inside this conversation
                engine.sendChatMessage(
                    chat = thread,
                    messageType = if (isPrivate) "AI_PRIVATE" else "AI_SHARED",
                    plainBody = "[To AI] $cleanPrompt",
                    isAiGenerated = false,
                    aiVisibility = visibility
                )
                val recentExcerpt = (messagesState.value as? UiState.Success)?.data
                    ?.takeLast(6)
                    ?.joinToString("\n") { "${it.raw.senderName}: ${it.displayBody}" }
                val reply = geminiRepo.streamAssistantReply(
                    settings = settings,
                    prompt = cleanPrompt,
                    sharedContextExcerpt = recentExcerpt
                )
                engine.networkMonitor.recordAiRequest()
                engine.sendChatMessage(
                    chat = thread,
                    messageType = if (isPrivate) "AI_PRIVATE" else "AI_SHARED",
                    plainBody = reply,
                    isAiGenerated = true,
                    aiVisibility = visibility
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ChatViewModel", "In-chat AI request failed", e)
                _chatError.value = e.localizedMessage ?: "AI is unavailable. Check Settings."
            } finally {
                _aiThinking.value = false
            }
        }
    }

    fun retryMessage(messageId: String) {
        viewModelScope.launch {
            val msg = engine.chatDao.getMessage(currentUserId, messageId) ?: return@launch
            engine.retryFailedOrPendingMessage(msg, resetRetries = true)
            val updated = engine.chatDao.getMessage(currentUserId, messageId)
            if (updated?.deliveryStatus == "FAILED" || updated?.deliveryStatus == "PENDING") {
                engine.lastDeliveryError.value?.let { err -> _chatError.value = err }
            }
        }
    }

    fun cancelMediaTransfer(messageId: String) {
        engine.webRtcManager.cancelTransfer(messageId)
    }

    fun forwardMessage(targetChat: ChatThread, message: DecryptedChatMessage) {
        viewModelScope.launch {
            val thread = engine.chatDao.getChat(currentUserId, targetChat.id) ?: return@launch
            val file = message.localMediaPath.takeIf { it.isNotBlank() }?.let { File(it) }
            engine.sendChatMessage(
                chat = thread,
                messageType = message.raw.messageType,
                plainBody = "[Forwarded] ${message.displayBody}",
                localFile = file,
                mediaName = message.raw.mediaName,
                mediaMeta = message.raw.mediaMeta
            )
        }
    }

    fun deleteMessage(chatId: String, messageId: String) {
        viewModelScope.launch {
            val thread = engine.chatDao.getChat(currentUserId, chatId) ?: return@launch
            engine.deleteChatMessage(thread, messageId)
        }
    }

    fun toggleReaction(chatId: String, message: ChatMessage, emoji: String) {
        viewModelScope.launch {
            val thread = engine.chatDao.getChat(currentUserId, chatId) ?: return@launch
            val entity = engine.chatDao.getMessage(currentUserId, message.id) ?: return@launch
            engine.reactChatMessage(thread, entity, emoji)
        }
    }

    fun updateChatPrivacySettings(chat: ChatThread, disappearingHours: Long, e2eeEnabled: Boolean) {
        viewModelScope.launch {
            val thread = engine.chatDao.getChat(currentUserId, chat.id) ?: return@launch
            engine.chatDao.upsertChat(
                thread.copy(disappearingHours = disappearingHours, e2eeEnabled = e2eeEnabled)
            )
            _selectedChat.value = chat.copy(disappearingHours = disappearingHours, e2eeEnabled = e2eeEnabled)
        }
    }

    fun setTyping(chat: ChatThread, typing: Boolean) {
        viewModelScope.launch {
            val thread = engine.chatDao.getChat(currentUserId, chat.id) ?: return@launch
            engine.sendTypingIndicator(thread, typing)
        }
    }

    private suspend fun copyUriToPrivateMedia(context: Context, uriString: String, suggestedName: String): File? =
        withContext(Dispatchers.IO) {
            try {
                val uri = Uri.parse(uriString)
                val mediaDir = File(context.filesDir, "media").apply { mkdirs() }
                val cleanName = suggestedName.ifBlank { "file_${System.currentTimeMillis()}" }
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dest = File(mediaDir, "${System.currentTimeMillis()}_$cleanName")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                } ?: return@withContext null
                dest
            } catch (_: Exception) {
                null
            }
        }
}

fun MessageEntity.toChatMessage(): ChatMessage = ChatMessage(
    id = id,
    chatId = chatId,
    senderId = senderId,
    senderName = senderName,
    memberUids = memberUidsCsv.fromCsv(),
    messageType = messageType,
    body = body,
    encrypted = encrypted,
    mediaName = mediaName,
    mediaMeta = mediaMeta,
    replyToId = replyToId,
    replyPreview = replyPreview,
    reactionSummary = reactionSummary,
    edited = edited,
    deleted = deleted,
    deliveryStatus = deliveryStatus,
    createdAt = Timestamp(Date(createdAtMs)),
    updatedAt = Timestamp(Date(updatedAtMs))
)
