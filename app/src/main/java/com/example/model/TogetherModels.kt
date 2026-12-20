package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserPrivate(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val username: String = "",
    val countryCode: String = "+1",
    val phoneNumber: String = "",
    val e164Phone: String = "",
    val phoneVerified: Boolean = false,
    val statusText: String = "Experiencing Together",
    val lastSeenVisibility: String = "EVERYONE",
    val whoCanMessage: String = "EVERYONE",
    val whoCanFriendRequest: String = "EVERYONE",
    val whoCanViewProfile: String = "EVERYONE",
    val onlineStatusVisibility: String = "EVERYONE",
    val whoCanCall: String = "FRIENDS_ONLY",
    val whoCanViewPosts: String = "FRIENDS_ONLY",
    val whoCanDiscoverAccount: String = "EVERYONE",
    val readReceiptsEnabled: Boolean = true,
    val darkThemeEnabled: Boolean = true,
    val discoverableByPhone: Boolean = true,
    val avatarColorHex: String = "#6366F1",
    val photoUri: String? = null,
    val blockedUids: List<String> = emptyList(),
    val statusPrivacyMode: String = "CONTACTS",
    val statusExcludedUids: List<String> = emptyList(),
    val statusAllowedUids: List<String> = emptyList(),
    val togetherNumber: String = "",
    val togetherNumberCategory: String = "FREE",
    val togetherCountryIso: String = "PK",
    val togetherCountryDialCode: String = "+92",
    val togetherQualifiedNumber: String = "",
    val isAdmin: Boolean = false,
    val twoFactorEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PublicProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val username: String = "",
    val usernameLower: String = "",
    val displayName: String = "",
    val statusText: String = "",
    val online: Boolean = true,
    val lastSeenVisibility: String = "EVERYONE",
    val whoCanFriendRequest: String = "EVERYONE",
    val whoCanViewProfile: String = "EVERYONE",
    val onlineStatusVisibility: String = "EVERYONE",
    val whoCanCall: String = "FRIENDS_ONLY",
    val whoCanMessage: String = "EVERYONE",
    val whoCanViewPosts: String = "FRIENDS_ONLY",
    val whoCanDiscoverAccount: String = "EVERYONE",
    val avatarColorHex: String = "#6366F1",
    val phoneHash: String = "",
    val phoneMasked: String = "",
    val discoverableByPhone: Boolean = true,
    val togetherNumber: String = "",
    val togetherNumberCategory: String = "FREE",
    val togetherCountryIso: String = "PK",
    val togetherCountryDialCode: String = "+92",
    val togetherQualifiedNumber: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ContactEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val contactUid: String = "",
    val displayName: String = "",
    val username: String = "",
    val phoneLabel: String = "",
    val avatarColorHex: String = "#14B8A6",
    val favorite: Boolean = false,
    val togetherNumber: String = "",
    val togetherCountryIso: String = "PK",
    val togetherCountryDialCode: String = "+92",
    val togetherQualifiedNumber: String = "",
    val friendshipStatus: String = "FRIEND",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatThread(
    @DocumentId val id: String = "",
    val chatType: String = "DIRECT",
    val title: String = "",
    val createdBy: String = "",
    val memberUids: List<String> = emptyList(),
    val participantSummary: String = "",
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val e2eeEnabled: Boolean = true,
    val e2eeFingerprint: String = "",
    val disappearingHours: Long = 0L,
    val pinnedByUids: List<String> = emptyList(),
    val archivedByUids: List<String> = emptyList(),
    val typingUids: List<String> = emptyList(),
    val unreadCount: Int = 0,
    val activeActivityType: String = "NONE",
    val activeSessionId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val chatId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val memberUids: List<String> = emptyList(),
    val messageType: String = "TEXT",
    val body: String = "",
    val encrypted: Boolean = false,
    val mediaName: String = "",
    val mediaMeta: String = "",
    val replyToId: String = "",
    val replyPreview: String = "",
    val reactionSummary: String = "",
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val deliveryStatus: String = "SENT",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val peerUid: String = "",
    val peerName: String = "",
    val callMode: String = "VIDEO",
    val direction: String = "OUTGOING",
    val durationSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallSession(
    @DocumentId val id: String = "",
    val hostUid: String = "",
    val memberUids: List<String> = emptyList(),
    val title: String = "",
    val callType: String = "VIDEO",
    val status: String = "ACTIVE",
    val sdpOffer: String = "",
    val sdpAnswer: String = "",
    val screenShareUids: List<String> = emptyList(),
    val dualLayout: String = "SPLIT",
    val bandwidthMode: String = "AUTO",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteAnnotation(
    @DocumentId val id: String = "",
    val callId: String = "",
    val authorUid: String = "",
    val authorName: String = "",
    val memberUids: List<String> = emptyList(),
    val kind: String = "POINTER",
    val instruction: String = "",
    val pointsEncoded: String = "",
    val colorHex: String = "#14B8A6",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WatchRoom(
    @DocumentId val id: String = "",
    val hostUid: String = "",
    val memberUids: List<String> = emptyList(),
    val title: String = "",
    val privacy: String = "FRIENDS",
    val watchMode: String = "SYNC_VIDEO",
    val videoTitle: String = "",
    val youtubeVideoId: String = "",
    val playbackState: String = "PAUSED",
    val positionMs: Long = 0L,
    val hostLocked: Boolean = false,
    val inviteCode: String = "",
    val latestReaction: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WorkspaceRoom(
    @DocumentId val id: String = "",
    val ownerUid: String = "",
    val memberUids: List<String> = emptyList(),
    val title: String = "",
    val sharedNotes: String = "",
    val sharedLinks: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WorkspaceTask(
    @DocumentId val id: String = "",
    val workspaceId: String = "",
    val authorUid: String = "",
    val memberUids: List<String> = emptyList(),
    val title: String = "",
    val assigneeName: String = "",
    val completed: Boolean = false,
    val priority: String = "MEDIUM",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WorkspaceStroke(
    @DocumentId val id: String = "",
    val workspaceId: String = "",
    val authorUid: String = "",
    val memberUids: List<String> = emptyList(),
    val toolType: String = "PEN", // PEN, ERASER, LINE, ARROW, RECT, CIRCLE, TEXT
    val textContent: String = "",
    val pointsEncoded: String = "",
    val colorHex: String = "#6366F1",
    val strokeWidth: Double = 6.0,
    val timestampMs: Long = 0L,
    val erased: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SharedAiSession(
    @DocumentId val id: String = "",
    val ownerUid: String = "",
    val memberUids: List<String> = emptyList(),
    val title: String = "",
    val mode: String = "ASSISTANT",
    val contextConsentGranted: Boolean = false,
    val linkedChatId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SharedAiTurn(
    @DocumentId val id: String = "",
    val sessionId: String = "",
    val authorUid: String = "",
    val authorName: String = "",
    val memberUids: List<String> = emptyList(),
    val role: String = "user",
    val text: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class EntertainmentSuggestion(
    val title: String,
    val category: String,
    val whyTogether: String,
    val youtubeQuery: String,
    val suggestedVideoId: String
)

data class DevicePhoneContact(
    val name: String,
    val rawPhone: String,
    val normalizedE164: String,
    val phoneHash: String
)

@Keep
@IgnoreExtraProperties
data class StatusUpdate(
    @DocumentId val id: String = "",
    val authorUid: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val authorAvatarColorHex: String = "#6366F1",
    val mediaType: String = "TEXT",
    val caption: String = "",
    val imageBase64: String = "",
    val videoUri: String = "",
    val videoDurationMs: Long = 0L,
    val bgColorHex: String = "#6366F1",
    val visibility: String = "EVERYONE",
    val allowedUids: List<String> = emptyList(),
    val excludedUids: List<String> = emptyList(),
    val viewerUids: List<String> = emptyList(),
    val viewerEntries: List<String> = emptyList(),
    val reactionSummary: String = "",
    val expiresAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
