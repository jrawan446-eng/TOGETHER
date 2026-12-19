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

    @Query("SELECT * FROM local_accounts WHERE togetherNumber = :number LIMIT 1")
    suspend fun getByTogetherNumber(number: String): LocalAccountEntity?

    @Query("SELECT * FROM local_accounts WHERE emailLower = :emailLower LIMIT 1")
    suspend fun getByEmail(emailLower: String): LocalAccountEntity?

    @Query("SELECT * FROM local_accounts WHERE googleSub = :googleSub LIMIT 1")
    suspend fun getByGoogleSub(googleSub: String): LocalAccountEntity?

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

    @Query("SELECT * FROM contacts WHERE ownerUid = :ownerUid AND (username LIKE '%' || :q || '%' OR displayName LIKE '%' || :q || '%' OR phoneMasked LIKE '%' || :q || '%')")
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

@Dao
interface NumberMarketplaceDao {
    @Query("SELECT * FROM number_marketplace ORDER BY priceUsd DESC, number ASC")
    fun observeAllListings(): Flow<List<NumberMarketplaceEntity>>

    @Query("""
        SELECT * FROM number_marketplace
        WHERE (
            :tierFilter = 'ALL'
            OR (:tierFilter = 'FREE' AND (category = 'FREE' OR category = 'NORMAL'))
            OR (:tierFilter = 'PAID' AND category != 'FREE' AND category != 'NORMAL')
        )
        AND (:category = 'ALL' OR category = :category)
        AND (:onlyAvailable = 0 OR status = 'AVAILABLE')
        AND (:query = '' OR number LIKE '%' || :query || '%')
        AND priceUsd >= :minPriceUsd
        AND priceUsd <= :maxPriceUsd
        ORDER BY
            CASE WHEN :sortBy = 'PRICE_ASC' THEN priceUsd END ASC,
            CASE WHEN :sortBy = 'PRICE_DESC' THEN priceUsd END DESC,
            CASE WHEN :sortBy = 'PATTERN' THEN differenceCount END ASC,
            number ASC
    """)
    fun searchMarketplace(
        query: String,
        tierFilter: String,
        category: String,
        onlyAvailable: Boolean,
        minPriceUsd: Double,
        maxPriceUsd: Double,
        sortBy: String
    ): Flow<List<NumberMarketplaceEntity>>

    @Query("SELECT * FROM number_marketplace")
    suspend fun getAllListingsSnapshot(): List<NumberMarketplaceEntity>

    @Query("SELECT * FROM number_marketplace WHERE number = :number LIMIT 1")
    suspend fun getListing(number: String): NumberMarketplaceEntity?

    @Query("""
        UPDATE number_marketplace
        SET status = :newStatus, ownerUid = :ownerUid, updatedAtMs = :nowMs
        WHERE number = :number AND status = 'AVAILABLE'
    """)
    suspend fun claimIfAvailable(
        number: String,
        newStatus: String,
        ownerUid: String,
        nowMs: Long = System.currentTimeMillis()
    ): Int

    @Query("""
        UPDATE number_marketplace
        SET status = :status, ownerUid = :ownerUid, priceUsd = :priceUsd, updatedAtMs = :nowMs
        WHERE number = :number
    """)
    suspend fun syncRemoteStatus(
        number: String,
        status: String,
        ownerUid: String,
        priceUsd: Double,
        nowMs: Long = System.currentTimeMillis()
    ): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: NumberMarketplaceEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<NumberMarketplaceEntity>)

    @Query("DELETE FROM number_marketplace WHERE number = :number")
    suspend fun deleteByNumber(number: String)

    @Query("SELECT * FROM number_orders WHERE buyerUid = :buyerUid ORDER BY createdAtMs DESC")
    fun observeOrdersForUser(buyerUid: String): Flow<List<NumberOrderEntity>>

    @Query("SELECT * FROM number_orders ORDER BY createdAtMs DESC")
    fun observeAllOrders(): Flow<List<NumberOrderEntity>>

    @Query("SELECT * FROM number_orders WHERE orderId = :orderId LIMIT 1")
    suspend fun getOrder(orderId: String): NumberOrderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrder(order: NumberOrderEntity)

    @Query("SELECT * FROM pricing_config ORDER BY priceUsd ASC")
    fun observePricing(): Flow<List<PricingConfigEntity>>

    @Query("SELECT * FROM pricing_config WHERE category = :category LIMIT 1")
    suspend fun getPricing(category: String): PricingConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPricing(config: PricingConfigEntity)
}

@Dao
interface WorkDao {
    @Query("SELECT * FROM business_profiles WHERE ownerUid = :ownerUid LIMIT 1")
    fun observeBusinessProfile(ownerUid: String): Flow<BusinessProfileEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBusinessProfile(profile: BusinessProfileEntity)

    @Query("SELECT * FROM work_documents WHERE ownerUid = :ownerUid ORDER BY updatedAtMs DESC")
    fun observeDocuments(ownerUid: String): Flow<List<WorkDocumentEntity>>

    @Query("SELECT * FROM work_documents WHERE id = :id AND ownerUid = :ownerUid LIMIT 1")
    suspend fun getDocument(ownerUid: String, id: String): WorkDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(doc: WorkDocumentEntity)

    @Query("DELETE FROM work_documents WHERE id = :id AND ownerUid = :ownerUid")
    suspend fun deleteDocument(ownerUid: String, id: String)

    @Query("SELECT * FROM work_spreadsheets WHERE ownerUid = :ownerUid ORDER BY updatedAtMs DESC")
    fun observeSpreadsheets(ownerUid: String): Flow<List<WorkSpreadsheetEntity>>

    @Query("SELECT * FROM work_spreadsheets WHERE id = :id AND ownerUid = :ownerUid LIMIT 1")
    suspend fun getSpreadsheet(ownerUid: String, id: String): WorkSpreadsheetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSpreadsheet(sheet: WorkSpreadsheetEntity)

    @Query("DELETE FROM work_spreadsheets WHERE id = :id AND ownerUid = :ownerUid")
    suspend fun deleteSpreadsheet(ownerUid: String, id: String)

    @Query("SELECT * FROM workspace_files WHERE ownerUid = :ownerUid ORDER BY updatedAtMs DESC")
    fun observeFiles(ownerUid: String): Flow<List<WorkspaceFileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFile(file: WorkspaceFileEntity)

    @Query("DELETE FROM workspace_files WHERE id = :id AND ownerUid = :ownerUid")
    suspend fun deleteFile(ownerUid: String, id: String)

    @Query("SELECT * FROM doc_versions WHERE targetId = :targetId ORDER BY createdAtMs DESC LIMIT 30")
    fun observeVersions(targetId: String): Flow<List<DocVersionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVersion(version: DocVersionEntity)
}

@Dao
interface AdminAndStreamDao {
    @Query("SELECT * FROM abuse_reports ORDER BY createdAtMs DESC")
    fun observeReports(): Flow<List<AbuseReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReport(report: AbuseReportEntity)

    @Query("SELECT * FROM watch_chat_messages WHERE roomId = :roomId ORDER BY createdAtMs ASC LIMIT 200")
    fun observeWatchChat(roomId: String): Flow<List<WatchChatMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchChat(msg: WatchChatMessageEntity)
}

@Dao
interface SecurityDao {
    @Query("SELECT * FROM recovery_codes WHERE accountUid = :accountUid ORDER BY createdAtMs ASC")
    fun observeRecoveryCodes(accountUid: String): Flow<List<RecoveryCodeEntity>>

    @Query("SELECT * FROM recovery_codes WHERE accountUid = :accountUid AND used = 0")
    suspend fun getUnusedRecoveryCodes(accountUid: String): List<RecoveryCodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecoveryCodes(codes: List<RecoveryCodeEntity>)

    @Query("UPDATE recovery_codes SET used = 1, usedAtMs = :usedAtMs WHERE id = :id")
    suspend fun markRecoveryCodeUsed(id: String, usedAtMs: Long = System.currentTimeMillis())

    @Query("DELETE FROM recovery_codes WHERE accountUid = :accountUid")
    suspend fun deleteAllRecoveryCodes(accountUid: String)

    @Query("SELECT * FROM user_sessions WHERE accountUid = :accountUid AND revoked = 0 ORDER BY isCurrentDevice DESC, lastActiveMs DESC")
    fun observeActiveSessions(accountUid: String): Flow<List<UserSessionEntity>>

    @Query("SELECT * FROM user_sessions WHERE sessionId = :sessionId AND accountUid = :accountUid LIMIT 1")
    suspend fun getSession(accountUid: String, sessionId: String): UserSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: UserSessionEntity)

    @Query("UPDATE user_sessions SET isCurrentDevice = 0 WHERE accountUid = :accountUid")
    suspend fun clearCurrentDeviceFlag(accountUid: String)

    @Query("UPDATE user_sessions SET trusted = :trusted WHERE sessionId = :sessionId AND accountUid = :accountUid")
    suspend fun setSessionTrusted(accountUid: String, sessionId: String, trusted: Boolean)

    @Query("UPDATE user_sessions SET revoked = 1, isCurrentDevice = 0 WHERE sessionId = :sessionId AND accountUid = :accountUid")
    suspend fun revokeSession(accountUid: String, sessionId: String)

    @Query("UPDATE user_sessions SET revoked = 1, isCurrentDevice = 0 WHERE accountUid = :accountUid AND sessionId != :keepSessionId")
    suspend fun revokeOtherSessions(accountUid: String, keepSessionId: String)

    @Query("DELETE FROM user_sessions WHERE accountUid = :accountUid")
    suspend fun deleteAllSessions(accountUid: String)

    @Query("SELECT * FROM login_activity WHERE accountUid = :accountUid ORDER BY createdAtMs DESC LIMIT 50")
    fun observeLoginActivity(accountUid: String): Flow<List<LoginActivityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLoginActivity(entry: LoginActivityEntity)

    @Query("DELETE FROM login_activity WHERE accountUid = :accountUid")
    suspend fun deleteAllLoginActivity(accountUid: String)
}

