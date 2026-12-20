package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.DocBlock
import com.example.core.DocumentCodec
import com.example.core.SpreadsheetData
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import com.example.data.local.AbuseReportEntity
import com.example.data.local.AppSettingsEntity
import com.example.data.local.BusinessProfileEntity
import com.example.data.local.DocVersionEntity
import com.example.data.local.LocalAccountEntity
import com.example.data.local.NumberMarketplaceEntity
import com.example.data.local.NumberOrderEntity
import com.example.data.local.PricingConfigEntity
import com.example.data.local.WatchChatMessageEntity
import com.example.data.local.WorkDocumentEntity
import com.example.data.local.WorkSpreadsheetEntity
import com.example.data.local.WorkspaceFileEntity
import com.example.p2p.TogetherP2pEngine
import com.example.p2p.fromCsv
import com.example.p2p.toCsv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * ViewModel for Part 1 & Part 2 expanded platform features:
 *   - Together Number Marketplace & dynamic USD pricing
 *   - Together Work (Business Profile, Word Docs, Excel Spreadsheets, Shared Files, Versions)
 *   - Together Stream (Watch Room live text chat)
 *   - Secure Admin Dashboard (server-claim gated in production Firestore rules)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlatformViewModel(
    private val engine: TogetherP2pEngine,
    val currentUserId: String
) : ViewModel() {

    private val _platformMessage = MutableStateFlow<String?>(null)
    val platformMessage: StateFlow<String?> = _platformMessage.asStateFlow()

    val listings: StateFlow<List<NumberMarketplaceEntity>> =
        engine.numberMarketplaceDao.observeAllListings()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myOrders: StateFlow<List<NumberOrderEntity>> =
        engine.numberMarketplaceDao.observeOrdersForUser(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val allOrders: StateFlow<List<NumberOrderEntity>> =
        engine.numberMarketplaceDao.observeAllOrders()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val pricingConfigs: StateFlow<List<PricingConfigEntity>> =
        engine.numberMarketplaceDao.observePricing()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val businessProfile: StateFlow<BusinessProfileEntity?> =
        engine.workDao.observeBusinessProfile(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val documents: StateFlow<List<WorkDocumentEntity>> =
        engine.workDao.observeDocuments(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val spreadsheets: StateFlow<List<WorkSpreadsheetEntity>> =
        engine.workDao.observeSpreadsheets(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val workspaceFiles: StateFlow<List<WorkspaceFileEntity>> =
        engine.workDao.observeFiles(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val abuseReports: StateFlow<List<AbuseReportEntity>> =
        engine.adminAndStreamDao.observeReports()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val allLocalAccounts: StateFlow<List<LocalAccountEntity>> =
        engine.accountDao.observeAllAccounts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _activeDocumentId = MutableStateFlow<String?>(null)
    val activeDocumentId: StateFlow<String?> = _activeDocumentId.asStateFlow()

    private val _activeSpreadsheetId = MutableStateFlow<String?>(null)
    val activeSpreadsheetId: StateFlow<String?> = _activeSpreadsheetId.asStateFlow()

    private val _activeWatchChatRoomId = MutableStateFlow<String?>(null)

    val activeWatchChatMessages: StateFlow<List<WatchChatMessageEntity>> =
        _activeWatchChatRoomId.flatMapLatest { roomId ->
            if (roomId.isNullOrBlank()) flowOf(emptyList())
            else engine.adminAndStreamDao.observeWatchChat(roomId)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeDocVersions: StateFlow<List<DocVersionEntity>> =
        _activeDocumentId.flatMapLatest { id ->
            if (id.isNullOrBlank()) flowOf(emptyList())
            else engine.workDao.observeVersions(id)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeSheetVersions: StateFlow<List<DocVersionEntity>> =
        _activeSpreadsheetId.flatMapLatest { id ->
            if (id.isNullOrBlank()) flowOf(emptyList())
            else engine.workDao.observeVersions(id)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    init {
        viewModelScope.launch {
            engine.ensureSeededMarketplaceAndPricing()
        }
    }

    fun clearMessage() {
        _platformMessage.value = null
    }

    // --- Together Number Marketplace (Req 5–8) ---

    suspend fun checkNumberAvailabilityDetailed(raw: String, countryIso: String = "PK"): com.example.data.NumberAvailabilityResult =
        engine.numberRepository.checkLiveAvailability(raw, countryIso)

    suspend fun checkNumberAvailability(raw: String, countryIso: String = "PK"): String =
        engine.numberRepository.checkLiveAvailability(raw, countryIso).message

    fun ensureCountryCatalog(countryIso: String) {
        viewModelScope.launch {
            engine.numberRepository.ensureCountryCatalog(countryIso)
            engine.numberRepository.refreshRemoteCatalogStatuses(countryIso)
        }
    }

    fun refreshNumberCatalog(countryIso: String? = null) {
        viewModelScope.launch {
            if (!countryIso.isNullOrBlank()) {
                engine.numberRepository.ensureCountryCatalog(countryIso)
            }
            engine.numberRepository.refreshRemoteCatalogStatuses(countryIso)
        }
    }

    fun claimFreeNormalNumber(number: String, countryIso: String = "PK") {
        viewModelScope.launch {
            engine.numberRepository.claimFreeNormalNumber(currentUserId, number, countryIso)
                .onSuccess { claimed ->
                    _platformMessage.value = "Free Together Number ${claimed.qualifiedDisplay.ifBlank { TogetherNumberEngine.formatDisplay(claimed.number) }} claimed."
                }
                .onFailure { err ->
                    _platformMessage.value = err.localizedMessage ?: "Could not claim this number."
                }
        }
    }

    /**
     * Submits a purchase order strictly in PENDING_VERIFICATION state using atomic reservation
     * so two users cannot claim or purchase the same country-qualified number.
     */
    fun createNumberPurchaseOrder(item: NumberMarketplaceEntity) {
        viewModelScope.launch {
            engine.numberRepository.submitPremiumPurchaseOrder(currentUserId, item.number, item.countryIso)
                .onSuccess { order ->
                    _platformMessage.value = "Order ${order.orderId} reserved (${TogetherNumberEngine.formatPkr(order.pricePkr)} / ${TogetherNumberEngine.formatUsd(order.priceUsd)} USD • Pending Backend Verification)."
                }
                .onFailure { err ->
                    _platformMessage.value = err.localizedMessage ?: "This number is no longer available."
                }
        }
    }

    // --- Together Work: Business Profile, Docs, Spreadsheets, Files (Req 19–22) ---

    fun saveBusinessProfile(
        companyName: String,
        industry: String,
        website: String,
        contactEmail: String,
        description: String
    ) {
        viewModelScope.launch {
            engine.workDao.upsertBusinessProfile(
                BusinessProfileEntity(
                    ownerUid = currentUserId,
                    companyName = companyName.trim().take(80),
                    industry = industry.trim().take(60),
                    website = website.trim().take(160),
                    contactEmail = contactEmail.trim().take(120),
                    description = description.trim().take(300),
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            _platformMessage.value = "Business profile saved."
        }
    }

    fun openDocument(docId: String?) {
        _activeDocumentId.value = docId
    }

    fun createWordDocument(title: String, memberUids: List<String> = emptyList(), workspaceId: String = "") {
        viewModelScope.launch {
            val id = "doc_${UUID.randomUUID().toString().take(10)}"
            val cleanTitle = title.trim().ifBlank { "Untitled Document" }.take(80)
            val blocks = listOf(
                DocBlock(type = com.example.core.DocBlockType.HEADING_1, text = cleanTitle, bold = true, order = 0),
                DocBlock(type = com.example.core.DocBlockType.PARAGRAPH, text = "", order = 1)
            )
            val doc = WorkDocumentEntity(
                id = id,
                ownerUid = currentUserId,
                workspaceId = workspaceId,
                title = cleanTitle,
                contentJson = DocumentCodec.encode(blocks),
                memberUidsCsv = (listOf(currentUserId) + memberUids).toCsv(),
                syncStatus = if (memberUids.isEmpty()) "SAVED_LOCAL" else "SYNCED_P2P",
                versionNumber = 1
            )
            engine.syncWorkDocument(doc)
            _activeDocumentId.value = id
        }
    }

    fun saveWordDocument(
        docId: String,
        title: String,
        blocks: List<DocBlock>,
        createSnapshot: Boolean = false,
        snapshotSummary: String = "Saved version"
    ) {
        viewModelScope.launch {
            val cur = engine.workDao.getDocument(currentUserId, docId) ?: return@launch
            val acc = engine.accountDao.getAccount(currentUserId)
            val nextVer = if (createSnapshot) cur.versionNumber + 1 else cur.versionNumber
            val encoded = DocumentCodec.encode(blocks)
            val updated = cur.copy(
                title = title.trim().ifBlank { cur.title }.take(80),
                contentJson = encoded,
                versionNumber = nextVer,
                syncStatus = if (cur.memberUidsCsv.fromCsv().size > 1) "SYNCED_P2P" else "SAVED_LOCAL",
                updatedAtMs = System.currentTimeMillis()
            )
            engine.syncWorkDocument(updated)
            if (createSnapshot) {
                engine.workDao.insertVersion(
                    DocVersionEntity(
                        id = "ver_${UUID.randomUUID().toString().take(10)}",
                        targetId = docId,
                        targetType = "DOC",
                        versionNumber = nextVer,
                        authorUid = currentUserId,
                        authorName = acc?.displayName ?: "Me",
                        snapshotJson = encoded,
                        summary = snapshotSummary
                    )
                )
            }
        }
    }

    fun updateDocumentMembers(docId: String, memberUids: List<String>) {
        viewModelScope.launch {
            val cur = engine.workDao.getDocument(currentUserId, docId) ?: return@launch
            val updated = cur.copy(
                memberUidsCsv = (listOf(currentUserId) + memberUids).toCsv(),
                updatedAtMs = System.currentTimeMillis()
            )
            engine.syncWorkDocument(updated)
            _platformMessage.value = "Document sharing permissions updated."
        }
    }

    fun deleteWordDocument(docId: String) {
        viewModelScope.launch {
            engine.workDao.deleteDocument(currentUserId, docId)
            if (_activeDocumentId.value == docId) _activeDocumentId.value = null
            _platformMessage.value = "Document deleted."
        }
    }

    fun openSpreadsheet(sheetId: String?) {
        _activeSpreadsheetId.value = sheetId
    }

    fun createSpreadsheet(title: String, memberUids: List<String> = emptyList(), workspaceId: String = "") {
        viewModelScope.launch {
            val id = "sht_${UUID.randomUUID().toString().take(10)}"
            val cleanTitle = title.trim().ifBlank { "Untitled Spreadsheet" }.take(80)
            val sheet = WorkSpreadsheetEntity(
                id = id,
                ownerUid = currentUserId,
                workspaceId = workspaceId,
                title = cleanTitle,
                sheetJson = SpreadsheetData(rows = 12, cols = 6).toJsonString(),
                memberUidsCsv = (listOf(currentUserId) + memberUids).toCsv(),
                syncStatus = if (memberUids.isEmpty()) "SAVED_LOCAL" else "SYNCED_P2P",
                versionNumber = 1
            )
            engine.syncWorkSpreadsheet(sheet)
            _activeSpreadsheetId.value = id
        }
    }

    fun saveSpreadsheet(
        sheetId: String,
        title: String,
        data: SpreadsheetData,
        createSnapshot: Boolean = false,
        snapshotSummary: String = "Saved snapshot"
    ) {
        viewModelScope.launch {
            val cur = engine.workDao.getSpreadsheet(currentUserId, sheetId) ?: return@launch
            val acc = engine.accountDao.getAccount(currentUserId)
            val nextVer = if (createSnapshot) cur.versionNumber + 1 else cur.versionNumber
            val encoded = data.copy(updatedAtMs = System.currentTimeMillis()).toJsonString()
            val updated = cur.copy(
                title = title.trim().ifBlank { cur.title }.take(80),
                sheetJson = encoded,
                versionNumber = nextVer,
                syncStatus = if (cur.memberUidsCsv.fromCsv().size > 1) "SYNCED_P2P" else "SAVED_LOCAL",
                updatedAtMs = System.currentTimeMillis()
            )
            engine.syncWorkSpreadsheet(updated)
            if (createSnapshot) {
                engine.workDao.insertVersion(
                    DocVersionEntity(
                        id = "ver_${UUID.randomUUID().toString().take(10)}",
                        targetId = sheetId,
                        targetType = "SHEET",
                        versionNumber = nextVer,
                        authorUid = currentUserId,
                        authorName = acc?.displayName ?: "Me",
                        snapshotJson = encoded,
                        summary = snapshotSummary
                    )
                )
            }
        }
    }

    fun updateSpreadsheetMembers(sheetId: String, memberUids: List<String>) {
        viewModelScope.launch {
            val cur = engine.workDao.getSpreadsheet(currentUserId, sheetId) ?: return@launch
            val updated = cur.copy(
                memberUidsCsv = (listOf(currentUserId) + memberUids).toCsv(),
                updatedAtMs = System.currentTimeMillis()
            )
            engine.syncWorkSpreadsheet(updated)
            _platformMessage.value = "Spreadsheet sharing permissions updated."
        }
    }

    fun deleteSpreadsheet(sheetId: String) {
        viewModelScope.launch {
            engine.workDao.deleteSpreadsheet(currentUserId, sheetId)
            if (_activeSpreadsheetId.value == sheetId) _activeSpreadsheetId.value = null
            _platformMessage.value = "Spreadsheet deleted."
        }
    }

    fun importWorkspaceFile(context: Context, uri: Uri, folderName: String = "General") {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val cr = context.contentResolver
                    var displayName = "file_${System.currentTimeMillis()}"
                    var size = 0L
                    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                            if (nIdx >= 0) displayName = c.getString(nIdx) ?: displayName
                            if (sIdx >= 0) size = c.getLong(sIdx)
                        }
                    }
                    val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
                    val workDir = File(context.filesDir, "work_files").apply { mkdirs() }
                    val fileId = "wf_${UUID.randomUUID().toString().take(10)}"
                    val dest = File(workDir, "${fileId}_$safeName")
                    // Canonical path confinement check against path traversal
                    if (!dest.canonicalPath.startsWith(workDir.canonicalPath)) {
                        return@withContext null
                    }
                    cr.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@withContext null
                    WorkspaceFileEntity(
                        id = fileId,
                        ownerUid = currentUserId,
                        fileName = displayName.take(80),
                        mimeType = cr.getType(uri) ?: "application/octet-stream",
                        sizeBytes = if (size > 0L) size else dest.length(),
                        localPath = dest.canonicalPath,
                        folderName = folderName.trim().ifBlank { "General" }.take(40),
                        uploaderUid = currentUserId,
                        memberUidsCsv = currentUserId
                    )
                } catch (_: Exception) {
                    null
                }
            }
            if (result != null) {
                engine.workDao.upsertFile(result)
                _platformMessage.value = "Uploaded ${result.fileName} to Together Work."
            } else {
                _platformMessage.value = "Unable to import selected file."
            }
        }
    }

    fun renameWorkspaceFile(file: WorkspaceFileEntity, newName: String) {
        val clean = newName.trim().take(80)
        if (clean.isBlank()) return
        viewModelScope.launch {
            engine.workDao.upsertFile(file.copy(fileName = clean, updatedAtMs = System.currentTimeMillis()))
        }
    }

    fun deleteWorkspaceFile(file: WorkspaceFileEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            if (file.localPath.isNotBlank()) {
                try {
                    val f = File(file.localPath)
                    if (f.exists()) f.delete()
                } catch (_: Exception) {
                }
            }
            engine.workDao.deleteFile(currentUserId, file.id)
        }
    }

    // --- Together Stream Chat (Req 24) ---

    fun setActiveWatchChatRoom(roomId: String?) {
        _activeWatchChatRoomId.value = roomId
    }

    fun sendWatchChat(roomId: String, memberUids: List<String>, text: String) {
        viewModelScope.launch {
            engine.sendWatchChatMessage(roomId, memberUids, text)
        }
    }

    // --- Admin Management (Req 26) ---
    // Note: Production mutations require Firebase Custom Claim request.auth.token.admin == true in firestore.rules.

    fun adminAddPremiumNumber(rawNumber: String, overridePriceUsd: Double?, countryIso: String = "PK") {
        viewModelScope.launch {
            val digits = TogetherNumberEngine.normalizeDigits(rawNumber)
            if (!TogetherNumberEngine.isValidTenDigitNumber(digits)) {
                _platformMessage.value = "Enter a valid 10-digit number (0000000000 is reserved for DIAMOND PRO MAX)."
                return@launch
            }
            val country = com.example.core.CountryCodes.findByIso(countryIso) ?: com.example.core.CountryCodes.defaultCountry
            val cls = TogetherNumberEngine.classify(digits, forcePremiumTier = true)
            val cfg = engine.numberMarketplaceDao.getPricing(cls.category.name)
            val priceUsd = overridePriceUsd?.takeIf { it > 0.0 } ?: cfg?.priceUsd ?: cls.defaultPriceUsd
            val pricePkr = cfg?.pricePkr?.takeIf { it > 0L } ?: cls.defaultPricePkr
            val qId = com.example.core.CountryCodes.buildRegistryKey(country.iso, digits)
            val formatted = com.example.core.CountryCodes.formatQualified(country.iso, country.dialCode, digits)
            engine.numberMarketplaceDao.upsert(
                NumberMarketplaceEntity(
                    qualifiedId = qId,
                    number = digits,
                    countryIso = country.iso,
                    countryDialCode = country.dialCode,
                    qualifiedDisplay = formatted,
                    category = cls.category.name,
                    differenceCount = cls.differenceCount,
                    patternLabel = cls.patternLabel,
                    priceUsd = priceUsd,
                    pricePkr = pricePkr,
                    status = "AVAILABLE",
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            _platformMessage.value = "Listed $formatted as ${cls.category.displayName} (${TogetherNumberEngine.formatPkr(pricePkr)})."
        }
    }

    fun adminRemovePremiumNumber(number: String) {
        viewModelScope.launch {
            engine.numberMarketplaceDao.deleteByQualifiedId(number)
            engine.numberMarketplaceDao.deleteByNumber(number)
            _platformMessage.value = "Removed $number from marketplace."
        }
    }

    fun adminUpdateCategoryPrice(category: TogetherNumberCategory, priceUsd: Double) {
        if (priceUsd <= 0.0 || priceUsd > 100_000.0) {
            _platformMessage.value = "Price must be between $0.01 and $100,000 USD."
            return
        }
        viewModelScope.launch {
            engine.numberMarketplaceDao.upsertPricing(
                PricingConfigEntity(
                    category = category.name,
                    priceUsd = priceUsd,
                    pricePkr = category.defaultPricePkr,
                    updatedBy = currentUserId,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            _platformMessage.value = "Updated ${category.displayName} pricing to ${TogetherNumberEngine.formatUsd(priceUsd)} USD."
        }
    }

    fun adminUpdateReportStatus(report: AbuseReportEntity, newStatus: String) {
        viewModelScope.launch {
            engine.adminAndStreamDao.upsertReport(report.copy(status = newStatus))
            _platformMessage.value = "Report marked $newStatus."
        }
    }

    fun adminTogglePlatformConfig(adsEnabled: Boolean, marketplaceEnabled: Boolean) {
        viewModelScope.launch {
            val cur = engine.settingsDao.getSettings() ?: AppSettingsEntity()
            engine.settingsDao.upsert(
                cur.copy(
                    adsEnabledByAdmin = adsEnabled,
                    marketplaceEnabled = marketplaceEnabled
                )
            )
            _platformMessage.value = "Platform config updated."
        }
    }
}
