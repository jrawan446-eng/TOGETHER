package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.CryptoManager
import com.example.core.UiState
import com.example.data.ChatRepository
import com.example.model.ChatMessage
import com.example.model.ChatThread
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

data class DecryptedChatMessage(
    val raw: ChatMessage,
    val displayBody: String
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val chatRepository: ChatRepository,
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

    val messagesState: StateFlow<UiState<List<DecryptedChatMessage>>> =
        _selectedChat.flatMapLatest { chat ->
            if (chat == null) {
                flowOf(UiState.Success(emptyList()))
            } else {
                chatRepository.observeMessages(chat.id, currentUserId)
                    .map<List<ChatMessage>, UiState<List<DecryptedChatMessage>>> { list ->
                        val decrypted = list.map { msg ->
                            val text = if (msg.encrypted && !msg.deleted && chat.e2eeFingerprint.isNotBlank()) {
                                CryptoManager.decryptMessage(msg.body, chat.id, chat.e2eeFingerprint)
                            } else {
                                msg.body
                            }
                            DecryptedChatMessage(raw = msg, displayBody = text)
                        }
                        UiState.Success(decrypted)
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w("ChatViewModel", "Error observing messages", rootError)
                        emit(UiState.Error(rootError.message ?: "Failed to load messages"))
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
        chat: ChatThread,
        senderName: String,
        messageType: String,
        plainBody: String,
        mediaName: String = "",
        mediaMeta: String = ""
    ) {
        val editing = _editingTarget.value
        if (editing != null && messageType == "TEXT") {
            viewModelScope.launch {
                chatRepository.editMessage(chat, editing.raw.id, plainBody)
                    .onSuccess { _editingTarget.value = null }
                    .onFailure { _chatError.value = it.localizedMessage ?: "Failed to edit message" }
            }
            return
        }

        val reply = _replyTarget.value
        viewModelScope.launch {
            chatRepository.sendMessage(
                chat = chat,
                senderName = senderName,
                messageType = messageType,
                plainBody = plainBody,
                mediaName = mediaName,
                mediaMeta = mediaMeta,
                replyToId = reply?.raw?.id.orEmpty(),
                replyPreview = reply?.displayBody?.take(90).orEmpty()
            ).onSuccess {
                _replyTarget.value = null
            }.onFailure {
                _chatError.value = it.localizedMessage ?: "Failed to send message"
            }
        }
    }

    fun forwardMessage(targetChat: ChatThread, senderName: String, message: DecryptedChatMessage) {
        viewModelScope.launch {
            chatRepository.sendMessage(
                chat = targetChat,
                senderName = senderName,
                messageType = message.raw.messageType,
                plainBody = "[Forwarded] ${message.displayBody}",
                mediaName = message.raw.mediaName,
                mediaMeta = message.raw.mediaMeta
            ).onFailure {
                _chatError.value = it.localizedMessage ?: "Failed to forward message"
            }
        }
    }

    fun deleteMessage(chatId: String, messageId: String) {
        viewModelScope.launch {
            chatRepository.deleteMessage(chatId, messageId)
                .onFailure { _chatError.value = it.localizedMessage ?: "Failed to delete message" }
        }
    }

    fun toggleReaction(chatId: String, message: ChatMessage, emoji: String) {
        viewModelScope.launch {
            chatRepository.toggleReaction(chatId, message.id, message.reactionSummary, emoji)
        }
    }

    fun updateChatPrivacySettings(chat: ChatThread, disappearingHours: Long, e2eeEnabled: Boolean) {
        viewModelScope.launch {
            chatRepository.updateChatSettings(chat, disappearingHours, e2eeEnabled)
                .onSuccess {
                    _selectedChat.value = chat.copy(
                        disappearingHours = disappearingHours,
                        e2eeEnabled = e2eeEnabled
                    )
                }
        }
    }

    fun setTyping(chat: ChatThread, typing: Boolean) {
        viewModelScope.launch {
            chatRepository.setTyping(chat, typing)
        }
    }
}
