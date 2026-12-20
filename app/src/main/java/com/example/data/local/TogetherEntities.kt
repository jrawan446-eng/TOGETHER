package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "local_accounts",
    indices = [
        Index(value = ["usernameLower"], unique = true),
        Index(value = ["emailLower"], unique = true),
        Index(value = ["togetherNumber"]),
        Index(value = ["togetherQualifiedNumber"], unique = true)
    ]
)
data class LocalAccountEntity(
    @PrimaryKey val uid: String,
    val username: String,
    val usernameLower: String,
    val displayName: String,
    val email: String = "",
    val emailLower: String = "",
    val googleSub: String = "",
    val countryCode: String = "",
    val phoneNumber: String = "",
    val e164Phone: String = "",
    val phoneHash: String = "",
    val bio: String = "Experiencing Together",
    val avatarColorHex: String = "#6366F1",
    val photoUri: String? = null,
    val passwordHash: String,
    val passwordSalt: String,
    val ecdhPublicKey: String,
    val ecdhPrivateKeyEnc: String,
    val onlineStatus: Boolean = true,
    val discoverableByPhone: Boolean = false,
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
    val statusPrivacyMode: String = "CONTACTS",
    val statusExcludedUidsCsv: String = "",
    val statusAllowedUidsCsv: String = "",
    val blockedUidsCsv: String = "",
    val authMode: String = "GOOGLE_AUTH",
    val activeSession: Boolean = true,
    val togetherNumber: String = "",
    val togetherNumberCategory: String = "FREE", // FREE, SILVER, GOLD, PLATINUM, DIAMOND, SUPER_DIAMOND, DIAMOND_PRO_MAX
    val togetherCountryIso: String = "PK",
    val togetherCountryDialCode: String = "+92",
    val togetherQualifiedNumber: String = "", // Canonical key e.g. PK_1112223333 or GB_1112223333
    val isAdmin: Boolean = false, // Mirror of server-side admin claim only
    val totpEnabled: Boolean = false,
    val totpSecretEnc: String = "", // Sealed with Android Keystore AES-256-GCM
    val lastUsedTotpCounter: Long = -1L, // Replay prevention
    val twoFactorEnabledAtMs: Long = 0L,
    val failedLoginAttempts: Int = 0,
    val lockedUntilMs: Long = 0L,
    val failedTwoFactorAttempts: Int = 0,
    val twoFactorLockedUntilMs: Long = 0L,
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
    val fcmToken: String = "",
    val adsEnabledByAdmin: Boolean = false,
    val marketplaceEnabled: Boolean = true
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
    val togetherNumber: String = "",
    val togetherCountryIso: String = "PK",
    val togetherCountryDialCode: String = "+92",
    val togetherQualifiedNumber: String = "",
    val friendshipStatus: String = "FRIEND", // FRIEND, REMOVED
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
    val conversationId: String = "",
    val mediaUrl: String = "",
    val sessionActive: Boolean = true,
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

@Entity(
    tableName = "number_marketplace",
    indices = [
        Index(value = ["number"]),
        Index(value = ["countryIso", "status"]),
        Index(value = ["category", "status"]),
        Index(value = ["status", "priceUsd"]),
        Index(value = ["category", "status", "priceUsd"]),
        Index(value = ["differenceCount", "number"])
    ]
)
data class NumberMarketplaceEntity(
    @PrimaryKey val qualifiedId: String, // e.g. PK_1112223333 or GB_1112223333
    val number: String,
    val countryIso: String = "PK",
    val countryDialCode: String = "+92",
    val qualifiedDisplay: String = "", // e.g. PK +92 | 1112223333
    val category: String, // FREE, SILVER, GOLD, PLATINUM, DIAMOND, SUPER_DIAMOND, DIAMOND_PRO_MAX
    val differenceCount: Int,
    val patternLabel: String,
    val priceUsd: Double,
    val pricePkr: Long = 0L,
    val status: String = "AVAILABLE", // AVAILABLE, RESERVED, SOLD
    val ownerUid: String = "",
    val assignmentType: String = "", // FREE_CLAIM, PURCHASE
    val paymentVerified: Boolean = false,
    val assignedAtMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "number_orders",
    indices = [Index(value = ["buyerUid", "createdAtMs"])]
)
data class NumberOrderEntity(
    @PrimaryKey val orderId: String,
    val qualifiedId: String = "",
    val number: String,
    val countryIso: String = "PK",
    val countryDialCode: String = "+92",
    val category: String,
    val priceUsd: Double,
    val pricePkr: Long = 0L,
    val buyerUid: String,
    val buyerUsername: String,
    val status: String = "PENDING_VERIFICATION", // PENDING_VERIFICATION, VERIFIED_PAID, REJECTED, CANCELLED
    val paymentMethod: String = "GOOGLE_PLAY_BILLING",
    val verificationNote: String = "Awaiting backend Play Billing verification",
    val playPurchaseToken: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "pricing_config")
data class PricingConfigEntity(
    @PrimaryKey val category: String, // SILVER, GOLD, PLATINUM, DIAMOND, SUPER_DIAMOND, DIAMOND_PRO_MAX
    val priceUsd: Double,
    val pricePkr: Long = 0L,
    val updatedBy: String = "system",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "number_ownership_history",
    indices = [Index(value = ["qualifiedId", "createdAtMs"])]
)
data class NumberOwnershipHistoryEntity(
    @PrimaryKey val eventId: String,
    val qualifiedId: String,
    val countryIso: String,
    val number: String,
    val category: String,
    val previousOwnerUid: String = "",
    val newOwnerUid: String = "",
    val action: String, // CLAIMED_FREE, RESERVED, ASSIGNED_PAID, RELEASED
    val assignmentType: String = "", // FREE_CLAIM, PURCHASE, SYSTEM
    val paymentVerified: Boolean = false,
    val note: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "business_profiles")
data class BusinessProfileEntity(
    @PrimaryKey val ownerUid: String,
    val companyName: String = "",
    val logoUri: String = "",
    val coverUri: String = "",
    val industry: String = "",
    val category: String = "Retail",
    val addressOrArea: String = "",
    val website: String = "",
    val contactEmail: String = "",
    val contactPhone: String = "",
    val businessHours: String = "",
    val togetherNumber: String = "",
    val togetherCountryIso: String = "PK",
    val description: String = "",
    val teamMemberUidsCsv: String = "",
    val publicVisible: Boolean = true,
    val verifiedBadge: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "business_products",
    indices = [
        Index(value = ["businessOwnerUid", "sortOrder"]),
        Index(value = ["published", "category"])
    ]
)
data class BusinessProductEntity(
    @PrimaryKey val productId: String,
    val businessOwnerUid: String,
    val businessName: String = "",
    val name: String,
    val description: String = "",
    val price: Double = 0.0,
    val currency: String = "USD",
    val category: String = "General",
    val sku: String = "",
    val stockStatus: String = "IN_STOCK", // IN_STOCK, LIMITED, OUT_OF_STOCK
    val stockQty: Int = 10,
    val variantsJson: String = "[]", // JSON array of strings e.g. ["Small","Medium"]
    val imagesJson: String = "[]", // JSON array of image URIs / base64 thumbnails
    val published: Boolean = true,
    val sortOrder: Int = 0,
    val inquiryCount: Int = 0,
    val viewCount: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "social_posts",
    indices = [
        Index(value = ["createdAtMs"]),
        Index(value = ["authorUid", "createdAtMs"]),
        Index(value = ["postType", "createdAtMs"])
    ]
)
data class SocialPostEntity(
    @PrimaryKey val postId: String,
    val authorUid: String,
    val authorName: String,
    val authorUsername: String = "",
    val authorAvatarColorHex: String = "#6366F1",
    val authorTogetherNumber: String = "",
    val postType: String = "TEXT", // TEXT, PHOTO, VIDEO, SHORT, MULTI_IMAGE
    val caption: String = "",
    val mediaJson: String = "[]", // JSON array of media descriptor objects
    val audience: String = "PUBLIC", // PUBLIC, FRIENDS, PRIVATE
    val likeCount: Int = 0,
    val commentCount: Int = 0,
    val shareCount: Int = 0,
    val likedByMe: Boolean = false,
    val uploadStatus: String = "PUBLISHED", // UPLOADING, PUBLISHED, FAILED
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "social_comments",
    indices = [Index(value = ["postId", "createdAtMs"])]
)
data class SocialCommentEntity(
    @PrimaryKey val commentId: String,
    val postId: String,
    val parentCommentId: String = "",
    val authorUid: String,
    val authorName: String,
    val authorUsername: String = "",
    val text: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "work_documents",
    indices = [Index(value = ["ownerUid", "updatedAtMs"])]
)
data class WorkDocumentEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val workspaceId: String = "",
    val title: String,
    val contentJson: String, // Encoded List<DocBlock>
    val memberUidsCsv: String = "",
    val roleMapJson: String = "{}", // {"uid":"OWNER|ADMIN|EDITOR|VIEWER"}
    val syncStatus: String = "SAVED_LOCAL", // SAVED_LOCAL, SYNCED_P2P, SYNCED_CLOUD, SYNCING
    val versionNumber: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "work_spreadsheets",
    indices = [Index(value = ["ownerUid", "updatedAtMs"])]
)
data class WorkSpreadsheetEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val workspaceId: String = "",
    val title: String,
    val sheetJson: String, // Encoded SpreadsheetData
    val memberUidsCsv: String = "",
    val roleMapJson: String = "{}",
    val syncStatus: String = "SAVED_LOCAL", // SAVED_LOCAL, SYNCED_P2P, SYNCED_CLOUD, SYNCED_GOOGLE_SHEETS, GOOGLE_AUTH_REQUIRED, SYNC_ERROR
    val googleSpreadsheetId: String = "",
    val googleSheetRange: String = "Sheet1!A1:Z100",
    val googleLastSyncedMs: Long = 0L,
    val googleSyncError: String = "",
    val versionNumber: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "workspace_files",
    indices = [Index(value = ["ownerUid", "updatedAtMs"])]
)
data class WorkspaceFileEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val workspaceId: String = "",
    val fileName: String,
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val localPath: String = "",
    val folderName: String = "General",
    val uploaderUid: String = "",
    val memberUidsCsv: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "doc_versions",
    indices = [Index(value = ["targetId", "createdAtMs"])]
)
data class DocVersionEntity(
    @PrimaryKey val id: String,
    val targetId: String,
    val targetType: String, // DOC or SHEET
    val versionNumber: Int,
    val authorUid: String,
    val authorName: String,
    val snapshotJson: String,
    val summary: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "abuse_reports",
    indices = [Index(value = ["createdAtMs"])]
)
data class AbuseReportEntity(
    @PrimaryKey val id: String,
    val reporterUid: String,
    val reportedUid: String,
    val reason: String,
    val details: String,
    val status: String = "OPEN", // OPEN, REVIEWED, RESOLVED
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "watch_chat_messages",
    indices = [Index(value = ["roomId", "createdAtMs"])]
)
data class WatchChatMessageEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val senderUid: String,
    val senderName: String,
    val text: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "recovery_codes",
    indices = [Index(value = ["accountUid", "used"])]
)
data class RecoveryCodeEntity(
    @PrimaryKey val id: String,
    val accountUid: String,
    val codeHash: String, // Salted SHA-256 hex (never plaintext)
    val salt: String,
    val used: Boolean = false,
    val usedAtMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "user_sessions",
    indices = [Index(value = ["accountUid", "revoked", "lastActiveMs"])]
)
data class UserSessionEntity(
    @PrimaryKey val sessionId: String,
    val accountUid: String,
    val deviceName: String,
    val platformLabel: String = "Android",
    val loginMethod: String = "GMAIL", // GMAIL, USERNAME, TOGETHER_NUMBER
    val tokenHash: String,
    val trusted: Boolean = false,
    val isCurrentDevice: Boolean = true,
    val revoked: Boolean = false,
    val lastActiveMs: Long = System.currentTimeMillis(),
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "login_activity",
    indices = [Index(value = ["accountUid", "createdAtMs"])]
)
data class LoginActivityEntity(
    @PrimaryKey val id: String,
    val accountUid: String,
    val method: String, // GMAIL, USERNAME, TOGETHER_NUMBER, 2FA_TOTP, 2FA_RECOVERY, SECURITY_CHANGE
    val deviceName: String,
    val success: Boolean,
    val detail: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "friend_requests",
    indices = [
        Index(value = ["ownerUid", "status", "updatedAtMs"]),
        Index(value = ["senderUid", "receiverUid"])
    ]
)
data class FriendRequestEntity(
    @PrimaryKey val requestId: String,
    val ownerUid: String,
    val senderUid: String,
    val senderName: String,
    val senderUsername: String = "",
    val senderTogetherNumber: String = "",
    val senderCountryIso: String = "PK",
    val senderCountryDialCode: String = "+92",
    val senderQualifiedDisplay: String = "",
    val senderAvatarColorHex: String = "#6366F1",
    val receiverUid: String,
    val receiverName: String = "",
    val receiverUsername: String = "",
    val receiverTogetherNumber: String = "",
    val receiverQualifiedDisplay: String = "",
    val status: String = "PENDING", // PENDING, ACCEPTED, REJECTED, IGNORED, BLOCKED, CANCELLED
    val direction: String = "INCOMING", // INCOMING, OUTGOING
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

