package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM local_accounts WHERE uid = :uid LIMIT 1")
    fun observeAccount(uid: String): Flow<LocalAccountEntity?>

    @Query("SELECT * FROM local_accounts WHERE uid = :uid LIMIT 1")
    suspend fun getAccount(uid: String): LocalAccountEntity?

    @Query("SELECT * FROM local_accounts WHERE usernameLower = :usernameLower LIMIT 1")
    suspend fun getByUsername(usernameLower: String): LocalAccountEntity?

    @Query("SELECT * FROM local_accounts WHERE e164Phone = :e164 LIMIT 1")
    suspend fun getByPhone(e164: String): LocalAccountEntity?

    @Query("SELECT * FROM local_accounts ORDER BY updatedAtMs DESC")
    fun observeAllAccounts(): Flow<List<LocalAccountEntity>>

    @Query("SELECT * FROM local_accounts ORDER BY updatedAtMs DESC")
    suspend fun getAllAccounts(): List<LocalAccountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: LocalAccountEntity)

    @Query("DELETE FROM local_accounts WHERE uid = :uid")
    suspend fun deleteByUid(uid: String)
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: AppSettingsEntity)
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts WHERE ownerUid = :ownerUid ORDER BY favorite DESC, displayName ASC")
    fun observeContacts(ownerUid: String): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE ownerUid = :ownerUid")
    suspend fun getContacts(ownerUid: String): List<ContactEntity>

    @Query("SELECT * FROM contacts WHERE ownerUid = :ownerUid AND contactUid = :contactUid LIMIT 1")
    suspend fun getContact(ownerUid: String, contactUid: String): ContactEntity?

    @Query("SELECT * FROM contacts WHERE ownerUid = :ownerUid AND (username LIKE '%' || :q || '%' OR displayName LIKE '%' || :q || '%' OR e164Phone LIKE '%' || :q || '%')")
    suspend fun searchContacts(ownerUid: String, q: String): List<ContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity)

    @Query("DELETE FROM contacts WHERE ownerUid = :ownerUid AND contactUid = :contactUid")
    suspend fun delete(ownerUid: String, contactUid: String)

    @Query("DELETE FROM contacts WHERE ownerUid = :ownerUid")
    suspend fun deleteAllForOwner(ownerUid: String)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_threads WHERE ownerUid = :ownerUid ORDER BY pinned DESC, updatedAtMs DESC")
    fun observeChats(ownerUid: String): Flow<List<ChatThreadEntity>>

    @Query("SELECT * FROM chat_threads WHERE id = :chatId AND ownerUid = :ownerUid LIMIT 1")
    suspend fun getChat(ownerUid: String, chatId: String): ChatThreadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChat(chat: ChatThreadEntity)

    @Query("UPDATE chat_threads SET unreadCount = 0 WHERE id = :chatId AND ownerUid = :ownerUid")
    suspend fun clearUnread(ownerUid: String, chatId: String)

    @Query("DELETE FROM chat_threads WHERE ownerUid = :ownerUid")
    suspend fun deleteAllChatsForOwner(ownerUid: String)

    @Query("SELECT * FROM messages WHERE ownerUid = :ownerUid AND chatId = :chatId ORDER BY createdAtMs ASC")
    fun observeMessages(ownerUid: String, chatId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE ownerUid = :ownerUid AND chatId = :chatId ORDER BY createdAtMs ASC")
    suspend fun getMessagesForChat(ownerUid: String, chatId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :messageId AND ownerUid = :ownerUid LIMIT 1")
    suspend fun getMessage(ownerUid: String, messageId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE ownerUid = :ownerUid AND deliveryStatus IN ('PENDING', 'FAILED') ORDER BY createdAtMs ASC")
    suspend fun getPendingOutgoingMessages(ownerUid: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessageIfNew(message: MessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: MessageEntity)

    @Query("UPDATE messages SET deliveryStatus = :status, updatedAtMs = :updatedAtMs WHERE id = :messageId AND ownerUid = :ownerUid")
    suspend fun updateDeliveryStatus(ownerUid: String, messageId: String, status: String, updatedAtMs: Long = System.currentTimeMillis())

    @Query("UPDATE messages SET deliveryStatus = 'READ', updatedAtMs = :now WHERE ownerUid = :ownerUid AND chatId = :chatId AND senderId != :ownerUid AND deliveryStatus != 'READ'")
    suspend fun markIncomingRead(ownerUid: String, chatId: String, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM messages WHERE ownerUid = :ownerUid")
    suspend fun deleteAllMessagesForOwner(ownerUid: String)
}

@Dao
interface CallLogDao {
    @Query("SELECT * FROM call_logs WHERE ownerUid = :ownerUid ORDER BY createdAtMs DESC LIMIT 100")
    fun observeCallLogs(ownerUid: String): Flow<List<CallLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: CallLogEntity)

    @Query("DELETE FROM call_logs WHERE ownerUid = :ownerUid")
    suspend fun deleteAllForOwner(ownerUid: String)
}

@Dao
interface StatusDao {
    @Query("SELECT * FROM statuses WHERE ownerUid = :ownerUid AND expiresAtMs > :now ORDER BY createdAtMs DESC")
    fun observeActiveStatuses(ownerUid: String, now: Long = System.currentTimeMillis()): Flow<List<StatusEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(status: StatusEntity)

    @Query("SELECT * FROM statuses WHERE id = :id AND ownerUid = :ownerUid LIMIT 1")
    suspend fun getStatus(ownerUid: String, id: String): StatusEntity?

    @Query("DELETE FROM statuses WHERE id = :id AND ownerUid = :ownerUid")
    suspend fun delete(ownerUid: String, id: String)

    @Query("DELETE FROM statuses WHERE expiresAtMs <= :now")
    suspend fun purgeExpired(now: Long = System.currentTimeMillis())

    @Query("DELETE FROM statuses WHERE ownerUid = :ownerUid")
    suspend fun deleteAllForOwner(ownerUid: String)
}

@Dao
interface ExperienceRoomDao {
    @Query("SELECT * FROM experience_rooms WHERE ownerUid = :ownerUid AND roomType = :roomType ORDER BY updatedAtMs DESC")
    fun observeRooms(ownerUid: String, roomType: String): Flow<List<ExperienceRoomEntity>>

    @Query("SELECT * FROM experience_rooms WHERE id = :id AND ownerUid = :ownerUid LIMIT 1")
    suspend fun getRoom(ownerUid: String, id: String): ExperienceRoomEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(room: ExperienceRoomEntity)

    @Query("DELETE FROM experience_rooms WHERE ownerUid = :ownerUid")
    suspend fun deleteAllForOwner(ownerUid: String)
}

@Dao
interface UsageMetricDao {
    @Query("SELECT * FROM usage_metrics ORDER BY dateKey DESC LIMIT 30")
    fun observeRecentMetrics(): Flow<List<UsageMetricEntity>>

    @Query("SELECT * FROM usage_metrics WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getMetric(dateKey: String): UsageMetricEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metric: UsageMetricEntity)
}
