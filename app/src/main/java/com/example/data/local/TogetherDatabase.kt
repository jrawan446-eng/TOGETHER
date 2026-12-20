package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LocalAccountEntity::class,
        AppSettingsEntity::class,
        ContactEntity::class,
        ChatThreadEntity::class,
        MessageEntity::class,
        CallLogEntity::class,
        StatusEntity::class,
        ExperienceRoomEntity::class,
        UsageMetricEntity::class,
        NumberMarketplaceEntity::class,
        NumberOrderEntity::class,
        PricingConfigEntity::class,
        NumberOwnershipHistoryEntity::class,
        BusinessProfileEntity::class,
        BusinessProductEntity::class,
        SocialPostEntity::class,
        SocialCommentEntity::class,
        WorkDocumentEntity::class,
        WorkSpreadsheetEntity::class,
        WorkspaceFileEntity::class,
        DocVersionEntity::class,
        AbuseReportEntity::class,
        WatchChatMessageEntity::class,
        RecoveryCodeEntity::class,
        UserSessionEntity::class,
        LoginActivityEntity::class,
        FriendRequestEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class TogetherDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun settingsDao(): SettingsDao
    abstract fun contactDao(): ContactDao
    abstract fun friendRequestDao(): FriendRequestDao
    abstract fun chatDao(): ChatDao
    abstract fun callLogDao(): CallLogDao
    abstract fun statusDao(): StatusDao
    abstract fun experienceRoomDao(): ExperienceRoomDao
    abstract fun usageMetricDao(): UsageMetricDao
    abstract fun numberMarketplaceDao(): NumberMarketplaceDao
    abstract fun workDao(): WorkDao
    abstract fun businessCatalogDao(): BusinessCatalogDao
    abstract fun socialPostDao(): SocialPostDao
    abstract fun adminAndStreamDao(): AdminAndStreamDao
    abstract fun securityDao(): SecurityDao

    companion object {
        @Volatile
        private var INSTANCE: TogetherDatabase? = null

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_marketplace_status_priceUsd` ON `number_marketplace` (`status`, `priceUsd`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_marketplace_category_status_priceUsd` ON `number_marketplace` (`category`, `status`, `priceUsd`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_marketplace_differenceCount_number` ON `number_marketplace` (`differenceCount`, `number`)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Preserve existing local_accounts and add country-qualified Together Number columns
                db.execSQL("ALTER TABLE `local_accounts` ADD COLUMN `togetherCountryIso` TEXT NOT NULL DEFAULT 'PK'")
                db.execSQL("ALTER TABLE `local_accounts` ADD COLUMN `togetherCountryDialCode` TEXT NOT NULL DEFAULT '+92'")
                db.execSQL("ALTER TABLE `local_accounts` ADD COLUMN `togetherQualifiedNumber` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "UPDATE `local_accounts` SET `togetherQualifiedNumber` = " +
                        "CASE WHEN `togetherNumber` != '' THEN 'PK_' || `togetherNumber` ELSE `uid` END"
                )
                db.execSQL("DROP INDEX IF EXISTS `index_local_accounts_togetherNumber`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_accounts_togetherNumber` ON `local_accounts` (`togetherNumber`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_local_accounts_togetherQualifiedNumber` ON `local_accounts` (`togetherQualifiedNumber`)")

                // 2. Rebuild number_marketplace with country-qualified primary key (`qualifiedId`) preserving existing rows
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `number_marketplace_new` (
                        `qualifiedId` TEXT NOT NULL,
                        `number` TEXT NOT NULL,
                        `countryIso` TEXT NOT NULL,
                        `countryDialCode` TEXT NOT NULL,
                        `qualifiedDisplay` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `differenceCount` INTEGER NOT NULL,
                        `patternLabel` TEXT NOT NULL,
                        `priceUsd` REAL NOT NULL,
                        `pricePkr` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `ownerUid` TEXT NOT NULL,
                        `assignmentType` TEXT NOT NULL,
                        `paymentVerified` INTEGER NOT NULL,
                        `assignedAtMs` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`qualifiedId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `number_marketplace_new` (
                        `qualifiedId`, `number`, `countryIso`, `countryDialCode`, `qualifiedDisplay`,
                        `category`, `differenceCount`, `patternLabel`, `priceUsd`, `pricePkr`,
                        `status`, `ownerUid`, `assignmentType`, `paymentVerified`, `assignedAtMs`,
                        `createdAtMs`, `updatedAtMs`
                    )
                    SELECT
                        'PK_' || `number`, `number`, 'PK', '+92', 'PK +92 | ' || `number`,
                        `category`, `differenceCount`, `patternLabel`, `priceUsd`, 0,
                        `status`, `ownerUid`,
                        CASE WHEN `status` = 'SOLD' AND `category` IN ('FREE', 'NORMAL') THEN 'FREE_CLAIM'
                             WHEN `status` = 'SOLD' THEN 'PURCHASE' ELSE '' END,
                        0, CASE WHEN `status` = 'SOLD' THEN `updatedAtMs` ELSE 0 END,
                        `createdAtMs`, `updatedAtMs`
                    FROM `number_marketplace`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `number_marketplace`")
                db.execSQL("ALTER TABLE `number_marketplace_new` RENAME TO `number_marketplace`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_marketplace_number` ON `number_marketplace` (`number`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_marketplace_countryIso_status` ON `number_marketplace` (`countryIso`, `status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_marketplace_category_status` ON `number_marketplace` (`category`, `status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_marketplace_status_priceUsd` ON `number_marketplace` (`status`, `priceUsd`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_marketplace_category_status_priceUsd` ON `number_marketplace` (`category`, `status`, `priceUsd`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_marketplace_differenceCount_number` ON `number_marketplace` (`differenceCount`, `number`)")

                // 3. Extend number_orders with country & PKR columns
                db.execSQL("ALTER TABLE `number_orders` ADD COLUMN `qualifiedId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `number_orders` ADD COLUMN `countryIso` TEXT NOT NULL DEFAULT 'PK'")
                db.execSQL("ALTER TABLE `number_orders` ADD COLUMN `countryDialCode` TEXT NOT NULL DEFAULT '+92'")
                db.execSQL("ALTER TABLE `number_orders` ADD COLUMN `pricePkr` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `number_orders` SET `qualifiedId` = 'PK_' || `number` WHERE `qualifiedId` = ''")

                // 4. Extend pricing_config with PKR column
                db.execSQL("ALTER TABLE `pricing_config` ADD COLUMN `pricePkr` INTEGER NOT NULL DEFAULT 0")

                // 5. Create immutable ownership audit history table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `number_ownership_history` (
                        `eventId` TEXT NOT NULL,
                        `qualifiedId` TEXT NOT NULL,
                        `countryIso` TEXT NOT NULL,
                        `number` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `previousOwnerUid` TEXT NOT NULL,
                        `newOwnerUid` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `assignmentType` TEXT NOT NULL,
                        `paymentVerified` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`eventId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_number_ownership_history_qualifiedId_createdAtMs` ON `number_ownership_history` (`qualifiedId`, `createdAtMs`)")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Add complete privacy settings columns to local_accounts
                db.execSQL("ALTER TABLE `local_accounts` ADD COLUMN `whoCanFriendRequest` TEXT NOT NULL DEFAULT 'EVERYONE'")
                db.execSQL("ALTER TABLE `local_accounts` ADD COLUMN `whoCanViewProfile` TEXT NOT NULL DEFAULT 'EVERYONE'")
                db.execSQL("ALTER TABLE `local_accounts` ADD COLUMN `onlineStatusVisibility` TEXT NOT NULL DEFAULT 'EVERYONE'")
                db.execSQL("ALTER TABLE `local_accounts` ADD COLUMN `whoCanCall` TEXT NOT NULL DEFAULT 'FRIENDS_ONLY'")
                db.execSQL("ALTER TABLE `local_accounts` ADD COLUMN `whoCanViewPosts` TEXT NOT NULL DEFAULT 'FRIENDS_ONLY'")
                db.execSQL("ALTER TABLE `local_accounts` ADD COLUMN `whoCanDiscoverAccount` TEXT NOT NULL DEFAULT 'EVERYONE'")

                // 2. Extend contacts with country-qualified Together Number identity
                db.execSQL("ALTER TABLE `contacts` ADD COLUMN `togetherNumber` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `contacts` ADD COLUMN `togetherCountryIso` TEXT NOT NULL DEFAULT 'PK'")
                db.execSQL("ALTER TABLE `contacts` ADD COLUMN `togetherCountryDialCode` TEXT NOT NULL DEFAULT '+92'")
                db.execSQL("ALTER TABLE `contacts` ADD COLUMN `togetherQualifiedNumber` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `contacts` ADD COLUMN `friendshipStatus` TEXT NOT NULL DEFAULT 'FRIEND'")

                // 3. Extend experience_rooms with conversationId, mediaUrl, and sessionActive for in-chat streaming
                db.execSQL("ALTER TABLE `experience_rooms` ADD COLUMN `conversationId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `experience_rooms` ADD COLUMN `mediaUrl` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `experience_rooms` ADD COLUMN `sessionActive` INTEGER NOT NULL DEFAULT 1")

                // 4. Create friend_requests table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `friend_requests` (
                        `requestId` TEXT NOT NULL,
                        `ownerUid` TEXT NOT NULL,
                        `senderUid` TEXT NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `senderUsername` TEXT NOT NULL,
                        `senderTogetherNumber` TEXT NOT NULL,
                        `senderCountryIso` TEXT NOT NULL,
                        `senderCountryDialCode` TEXT NOT NULL,
                        `senderQualifiedDisplay` TEXT NOT NULL,
                        `senderAvatarColorHex` TEXT NOT NULL,
                        `receiverUid` TEXT NOT NULL,
                        `receiverName` TEXT NOT NULL,
                        `receiverUsername` TEXT NOT NULL,
                        `receiverTogetherNumber` TEXT NOT NULL,
                        `receiverQualifiedDisplay` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`requestId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_friend_requests_ownerUid_status_updatedAtMs` ON `friend_requests` (`ownerUid`, `status`, `updatedAtMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_friend_requests_senderUid_receiverUid` ON `friend_requests` (`senderUid`, `receiverUid`)")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Extend business_profiles with full Business Profile fields (Section 31)
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `logoUri` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `coverUri` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'Retail'")
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `addressOrArea` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `contactPhone` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `businessHours` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `togetherNumber` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `togetherCountryIso` TEXT NOT NULL DEFAULT 'PK'")
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `teamMemberUidsCsv` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `business_profiles` ADD COLUMN `publicVisible` INTEGER NOT NULL DEFAULT 1")

                // 2. Extend work_spreadsheets with Google Sheets sync metadata (Section 38)
                db.execSQL("ALTER TABLE `work_spreadsheets` ADD COLUMN `googleSpreadsheetId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `work_spreadsheets` ADD COLUMN `googleSheetRange` TEXT NOT NULL DEFAULT 'Sheet1!A1:Z100'")
                db.execSQL("ALTER TABLE `work_spreadsheets` ADD COLUMN `googleLastSyncedMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `work_spreadsheets` ADD COLUMN `googleSyncError` TEXT NOT NULL DEFAULT ''")

                // 3. Create business_products catalog table (Sections 33-35)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `business_products` (
                        `productId` TEXT NOT NULL,
                        `businessOwnerUid` TEXT NOT NULL,
                        `businessName` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `price` REAL NOT NULL,
                        `currency` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `sku` TEXT NOT NULL,
                        `stockStatus` TEXT NOT NULL,
                        `stockQty` INTEGER NOT NULL,
                        `variantsJson` TEXT NOT NULL,
                        `imagesJson` TEXT NOT NULL,
                        `published` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `inquiryCount` INTEGER NOT NULL,
                        `viewCount` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`productId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_business_products_businessOwnerUid_sortOrder` ON `business_products` (`businessOwnerUid`, `sortOrder`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_business_products_published_category` ON `business_products` (`published`, `category`)")

                // 4. Create social_posts table (Sections 27-30)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `social_posts` (
                        `postId` TEXT NOT NULL,
                        `authorUid` TEXT NOT NULL,
                        `authorName` TEXT NOT NULL,
                        `authorUsername` TEXT NOT NULL,
                        `authorAvatarColorHex` TEXT NOT NULL,
                        `authorTogetherNumber` TEXT NOT NULL,
                        `postType` TEXT NOT NULL,
                        `caption` TEXT NOT NULL,
                        `mediaJson` TEXT NOT NULL,
                        `audience` TEXT NOT NULL,
                        `likeCount` INTEGER NOT NULL,
                        `commentCount` INTEGER NOT NULL,
                        `shareCount` INTEGER NOT NULL,
                        `likedByMe` INTEGER NOT NULL,
                        `uploadStatus` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`postId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_social_posts_createdAtMs` ON `social_posts` (`createdAtMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_social_posts_authorUid_createdAtMs` ON `social_posts` (`authorUid`, `createdAtMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_social_posts_postType_createdAtMs` ON `social_posts` (`postType`, `createdAtMs`)")

                // 5. Create social_comments table (Section 29)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `social_comments` (
                        `commentId` TEXT NOT NULL,
                        `postId` TEXT NOT NULL,
                        `parentCommentId` TEXT NOT NULL,
                        `authorUid` TEXT NOT NULL,
                        `authorName` TEXT NOT NULL,
                        `authorUsername` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`commentId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_social_comments_postId_createdAtMs` ON `social_comments` (`postId`, `createdAtMs`)")
            }
        }

        fun getInstance(context: Context): TogetherDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TogetherDatabase::class.java,
                    "together_local.db"
                )
                    .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
