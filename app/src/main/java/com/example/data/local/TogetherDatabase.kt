package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
        UsageMetricEntity::class
    ],
    version = 1,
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

    companion object {
        @Volatile
        private var INSTANCE: TogetherDatabase? = null

        fun getInstance(context: Context): TogetherDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TogetherDatabase::class.java,
                    "together_local.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
