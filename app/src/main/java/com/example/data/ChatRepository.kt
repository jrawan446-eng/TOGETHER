package com.example.data

import com.example.core.CryptoManager
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.model.ChatMessage
import com.example.model.ChatThread
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class ChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing chats.")

    fun observeChats(userId: String): Flow<List<ChatThread>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "chats"
        emitAll(
            db.collection("chats")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatThread::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareByDescending<ChatThread> { uid in it.pinnedByUids }
                                .thenByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                        )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMessages(chatId: String, userId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "chats/$chatId/messages"
        emitAll(
            db.collection("chats").document(chatId).collection("messages")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createOrOpenChat(
        chatType: String,
        title: String,
        memberUids: List<String>,
        participantSummary: String,
        e2eeEnabled: Boolean = true
    ): Result<String> {
        var docPath = "chats"
        return try {
            val uid = requireUserId()
            val members = (listOf(uid) + memberUids).distinct().take(25)
            val chatId = if (chatType == "DIRECT" && members.size == 2) {
                "dm_${members.sorted().joinToString("_").take(90)}"
            } else {
                "grp_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            }
            val ref = db.collection("chats").document(chatId)
            docPath = ref.path
            val existing = ref.get().await()
            if (!existing.exists()) {
                val fingerprint = CryptoManager.generateSafetyFingerprint(chatId, members)
                ref.set(
                    mapOf(
                        "chatType" to (chatType.takeIf { it in listOf("DIRECT", "GROUP") } ?: "DIRECT"),
                        "title" to title.trim().take(80).ifBlank { "New Conversation" },
                        "createdBy" to uid,
                        "memberUids" to members,
                        "participantSummary" to participantSummary.trim().take(200),
                        "lastMessageText" to if (e2eeEnabled) "End-to-end encrypted room created" else "Room created",
                        "lastMessageSenderId" to uid,
                        "e2eeEnabled" to e2eeEnabled,
                        "e2eeFingerprint" to fingerprint,
                        "disappearingHours" to 0L,
                        "pinnedByUids" to emptyList<String>(),
                        "archivedByUids" to emptyList<String>(),
                        "typingUids" to emptyList<String>(),
                        "activeActivityType" to "NONE",
                        "activeSessionId" to "",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun sendMessage(
        chat: ChatThread,
        senderName: String,
        messageType: String,
        plainBody: String,
        mediaName: String = "",
        mediaMeta: String = "",
        replyToId: String = "",
        replyPreview: String = ""
    ): Result<Unit> {
        var docPath = "chats/${chat.id}/messages"
        return try {
            val uid = requireUserId()
            val members = (chat.memberUids + uid).distinct().take(25)
            val msgId = "m_${UUID.randomUUID().toString().replace("-", "").take(18)}"
            val msgRef = db.collection("chats").document(chat.id).collection("messages").document(msgId)
            docPath = msgRef.path

            val shouldEncrypt = chat.e2eeEnabled && messageType in listOf("TEXT", "LOCATION", "CONTACT")
            val payloadBody = if (shouldEncrypt && chat.e2eeFingerprint.isNotBlank()) {
                CryptoManager.encryptMessage(plainBody.trim().take(2000), chat.id, chat.e2eeFingerprint)
            } else {
                plainBody.trim().take(4000)
            }

            msgRef.set(
                mapOf(
                    "chatId" to chat.id,
                    "senderId" to uid,
                    "senderName" to senderName.trim().take(60).ifBlank { "Member" },
                    "memberUids" to members,
                    "messageType" to (messageType.takeIf {
                        it in listOf("TEXT", "VOICE", "IMAGE", "FILE", "LOCATION", "CONTACT", "AI_SHARED", "SYSTEM")
                    } ?: "TEXT"),
                    "body" to payloadBody.take(4000),
                    "encrypted" to shouldEncrypt,
                    "mediaName" to mediaName.trim().take(200),
                    "mediaMeta" to mediaMeta.trim().take(300),
                    "replyToId" to replyToId.take(128),
                    "replyPreview" to replyPreview.trim().take(160),
                    "reactionSummary" to "",
                    "edited" to false,
                    "deleted" to false,
                    "deliveryStatus" to "DELIVERED",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val preview = when (messageType) {
                "VOICE" -> "Voice message ($mediaMeta)"
                "IMAGE" -> "Photo: ${mediaName.ifBlank { "Image" }}"
                "FILE" -> "File: ${mediaName.ifBlank { "Document" }}"
                "LOCATION" -> "Shared location"
                "CONTACT" -> "Shared contact"
                "AI_SHARED" -> "Shared AI response"
                else -> if (shouldEncrypt) "Encrypted message" else plainBody.trim().take(120)
            }

            db.collection("chats").document(chat.id).update(
                mapOf(
                    "lastMessageText" to preview.take(300),
                    "lastMessageSenderId" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun editMessage(chat: ChatThread, messageId: String, newPlainBody: String): Result<Unit> {
        var docPath = "chats/${chat.id}/messages/$messageId"
        return try {
            requireUserId()
            val ref = db.collection("chats").document(chat.id).collection("messages").document(messageId)
            docPath = ref.path
            val body = if (chat.e2eeEnabled && chat.e2eeFingerprint.isNotBlank()) {
                CryptoManager.encryptMessage(newPlainBody.trim().take(2000), chat.id, chat.e2eeFingerprint)
            } else {
                newPlainBody.trim().take(4000)
            }
            ref.update(
                mapOf(
                    "body" to body.take(4000),
                    "edited" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(chatId: String, messageId: String): Result<Unit> {
        var docPath = "chats/$chatId/messages/$messageId"
        return try {
            requireUserId()
            val ref = db.collection("chats").document(chatId).collection("messages").document(messageId)
            docPath = ref.path
            ref.update(
                mapOf(
                    "body" to "This message was deleted",
                    "deleted" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleReaction(chatId: String, messageId: String, existingSummary: String, emoji: String): Result<Unit> {
        var docPath = "chats/$chatId/messages/$messageId"
        return try {
            requireUserId()
            val ref = db.collection("chats").document(chatId).collection("messages").document(messageId)
            docPath = ref.path
            val tokens = existingSummary.split(" ").filter { it.isNotBlank() }.toMutableList()
            if (emoji in tokens) tokens.remove(emoji) else tokens.add(emoji)
            ref.update(
                mapOf(
                    "reactionSummary" to tokens.joinToString(" ").take(160),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun togglePinChat(chat: ChatThread): Result<Unit> {
        var docPath = "chats/${chat.id}"
        return try {
            val uid = requireUserId()
            val updated = if (uid in chat.pinnedByUids) chat.pinnedByUids - uid else (chat.pinnedByUids + uid).take(25)
            db.collection("chats").document(chat.id).update(
                mapOf("pinnedByUids" to updated, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleArchiveChat(chat: ChatThread): Result<Unit> {
        var docPath = "chats/${chat.id}"
        return try {
            val uid = requireUserId()
            val updated = if (uid in chat.archivedByUids) chat.archivedByUids - uid else (chat.archivedByUids + uid).take(25)
            db.collection("chats").document(chat.id).update(
                mapOf("archivedByUids" to updated, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateChatSettings(chat: ChatThread, disappearingHours: Long, e2eeEnabled: Boolean): Result<Unit> {
        var docPath = "chats/${chat.id}"
        return try {
            requireUserId()
            val validHours = disappearingHours.takeIf { it in listOf(0L, 24L, 168L) } ?: 0L
            db.collection("chats").document(chat.id).update(
                mapOf(
                    "disappearingHours" to validHours,
                    "e2eeEnabled" to e2eeEnabled,
                    "title" to chat.title.take(80),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setTyping(chat: ChatThread, typing: Boolean): Result<Unit> {
        var docPath = "chats/${chat.id}"
        return try {
            val uid = requireUserId()
            val updated = if (typing) (chat.typingUids + uid).distinct().take(25) else chat.typingUids - uid
            if (updated == chat.typingUids) return Result.success(Unit)
            db.collection("chats").document(chat.id).update(
                mapOf("typingUids" to updated, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }
}
