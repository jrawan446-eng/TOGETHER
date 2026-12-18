package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "local_accounts",
    indices = [
        Index(value = ["usernameLower"], unique = true),
        Index(value = ["e164Phone"], unique = true)
    ]
)
data class LocalAccountEntity(
    @PrimaryKey val uid: String,
    val username: String,
    val usernameLower: String,
    val displayName: String,
    val countryCode: String,
    val phoneNumber: String,
    val e164Phone: String,
    val phoneHash: String,
    val bio: String = "Experiencing Together",
    val avatarColorHex: String = "#6366F1",
    val photoUri: String? = null,
    val passwordHash: String,
    val passwordSalt: String,
    val ecdhPublicKey: String,
    val ecdhPrivateKeyEnc: String,
    val onlineStatus: Boolean = true,
    val discoverableByPhone: Boolean = true,
    val lastSeenVisibility: String = "EVERYONE",
    val whoCanMessage: String = "EVERYONE",
    val readReceiptsEnabled: Boolean = true,
    val darkThemeEnabled: Boolean = true,
    val statusPrivacyMode: String = "CONTACTS",
    val statusExcludedUidsCsv: String = "",
    val statusAllowedUidsCsv: String = "",
    val blockedUidsCsv: String = "",
    val authMode: String = "TESTING", // TESTING or PRODUCTION
    val activeSession: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val activeUserId: String? = null,
    val authMode: String = "TESTING", // TESTING or PRODUCTION
    val aiEnabled: Boolean = false, // Disabled by default until user enables approved API
    val aiProvider: String = "NONE", // NONE, FIREBASE_AI_LOGIC, GEMINI_API_KEY
    val customGeminiApiKeyEnc: String = "",
    val signalingMode: String = "FREE_NTFY_AND_LAN", // FREE_NTFY_AND_LAN or CUSTOM_WSS
    val customSignalingUrl: String = "",
    val turnEnabled: Boolean = false, // Zero-cost default: disabled unless user supplies TURN
    val turnUrl: String = "",
    val turnUsername: String = "",
    val turnCredentialEnc: String = "",
    val notificationsEnabled: Boolean = true,
    val autoDownloadMediaWifi: Boolean = true,
    val fontScaleMode: String = "STANDARD", // COMPACT, STANDARD, LARGE
    val accentColorHex: String = "#6366F1",
    val wallpaperPreset: String = "OBSIDIAN",
    val fcmToken: String = ""
)

@Entity(
    tableName = "contacts",
    primaryKeys = ["ownerUid", "contactUid"]
)
data class ContactEntity(
    val ownerUid: String,
    val contactUid: String,
    val username: String,
    val displayName: String,
    val e164Phone: String = "",
    val phoneMasked: String = "",
    val phoneHash: String = "",
    val avatarColorHex: String = "#14B8A6",
    val bio: String = "",
    val ecdhPublicKey: String = "",
    val peerIp: String = "",
    val peerPort: Int = 0,
    val online: Boolean = false,
    val lastSeenMs: Long = 0L,
    val favorite: Boolean = false,
    val blocked: Boolean = false,
    val verifiedFingerprint: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chat_threads",
    indices = [Index(value = ["ownerUid", "updatedAtMs"])]
)
data class ChatThreadEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val chatType: String = "DIRECT", // DIRECT, GROUP, ROOM
    val title: String,
    val createdBy: String = "",
    val memberUidsCsv: String,
    val participantSummary: String = "",
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val e2eeEnabled: Boolean = true,
    val e2eeFingerprint: String = "",
    val sharedKeyHex: String = "",
    val disappearingHours: Long = 0L,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val unreadCount: Int = 0,
    val typingUidsCsv: String = "",
    val activeActivityType: String = "NONE",
    val activeSessionId: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["ownerUid", "chatId", "createdAtMs"]),
        Index(value = ["ownerUid", "deliveryStatus"])
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val chatId: String,
    val senderId: String,
    val senderName: String,
    val memberUidsCsv: String,
    val messageType: String = "TEXT", // TEXT, IMAGE, VIDEO, VOICE, FILE, LOCATION, CONTACT, AI_PRIVATE, AI_SHARED
    val body: String, // Stored encrypted if E2EE active; decrypted via CryptoManager in UI
    val encrypted: Boolean = false,
    val mediaLocalPath: String = "",
    val mediaName: String = "",
    val mediaSizeBytes: Long = 0L,
    val mediaSha256: String = "",
    val mediaMeta: String = "",
    val mediaDownloadState: String = "READY", // READY, REMOTE_AVAILABLE, DOWNLOADING, FAILED
    val isAiGenerated: Boolean = false,
    val aiVisibility: String = "SHARED", // PRIVATE or SHARED
    val replyToId: String = "",
    val replyPreview: String = "",
    val reactionSummary: String = "",
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val deliveryStatus: String = "PENDING", // PENDING, SENDING, SENT, DELIVERED, READ, FAILED
    val retryCount: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "call_logs",
    indices = [Index(value = ["ownerUid", "createdAtMs"])]
)
data class CallLogEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val peerUid: String,
    val peerName: String,
    val callMode: String = "VIDEO",
    val direction: String = "OUTGOING",
    val connectionType: String = "Direct P2P", // LAN Direct, Direct P2P, TURN Relay
    val durationSeconds: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "statuses",
    indices = [Index(value = ["ownerUid", "createdAtMs"])]
)
data class StatusEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val authorUid: String,
    val authorName: String,
    val authorUsername: String = "",
    val authorAvatarColorHex: String = "#6366F1",
    val mediaType: String = "TEXT",
    val caption: String = "",
    val imageBase64: String = "",
    val videoUri: String = "",
    val videoDurationMs: Long = 0L,
    val bgColorHex: String = "#6366F1",
    val visibility: String = "CONTACTS",
    val allowedUidsCsv: String = "",
    val excludedUidsCsv: String = "",
    val viewerUidsCsv: String = "",
    val viewerEntriesCsv: String = "",
    val reactionSummary: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + 86_400_000L
)

@Entity(
    tableName = "experience_rooms",
    indices = [Index(value = ["ownerUid", "roomType", "updatedAtMs"])]
)
data class ExperienceRoomEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val roomType: String, // WATCH or WORKSPACE
    val title: String,
    val hostUid: String,
    val memberUidsCsv: String,
    val inviteCode: String = "",
    val privacy: String = "FRIENDS",
    val watchMode: String = "SYNC_VIDEO",
    val videoTitle: String = "",
    val youtubeVideoId: String = "",
    val playbackState: String = "PAUSED",
    val positionMs: Long = 0L,
    val hostLocked: Boolean = false,
    val latestReaction: String = "",
    val sharedNotes: String = "",
    val sharedLinks: String = "",
    val tasksJson: String = "[]",
    val strokesJson: String = "[]",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "usage_metrics")
data class UsageMetricEntity(
    @PrimaryKey val dateKey: String,
    val messagesSent: Long = 0L,
    val messagesReceived: Long = 0L,
    val relayRequests: Long = 0L,
    val p2pBytesTransferred: Long = 0L,
    val relayBytesTransferred: Long = 0L,
    val mediaBytesStoredLocally: Long = 0L,
    val aiRequestsCount: Long = 0L,
    val callsCount: Long = 0L
)
