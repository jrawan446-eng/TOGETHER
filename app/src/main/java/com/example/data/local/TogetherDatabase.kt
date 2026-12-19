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
        BusinessProfileEntity::class,
        WorkDocumentEntity::class,
        WorkSpreadsheetEntity::class,
        WorkspaceFileEntity::class,
        DocVersionEntity::class,
        AbuseReportEntity::class,
        WatchChatMessageEntity::class,
        RecoveryCodeEntity::class,
        UserSessionEntity::class,
        LoginActivityEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class TogetherDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun settingsDao(): SettingsDao
    abstract fun contactDao(): ContactDao
    abstract fun chatDao(): ChatDao
    abstract fun callLogDao(): CallLogDao
    abstract fun statusDao(): StatusDao
    abstract fun experienceRoomDao(): ExperienceRoomDao
    abstract fun usageMetricDao(): UsageMetricDao
    abstract fun numberMarketplaceDao(): NumberMarketplaceDao
    abstract fun workDao(): WorkDao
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

        fun getInstance(context: Context): TogetherDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TogetherDatabase::class.java,
                    "together_local.db"
                )
                    .addMigrations(MIGRATION_3_4)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
