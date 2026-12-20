package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.DocBlock
import com.example.core.DocumentCodec
import com.example.core.SpreadsheetData
import com.example.data.BusinessAndCatalogRepository
import com.example.data.CollaborativeWorkRepository
import com.example.data.GoogleSheetsService
import com.example.data.ProductChatPayload
import com.example.data.SocialRepository
import com.example.data.SocialUploadState
import com.example.data.local.BusinessCatalogDao
import com.example.data.local.BusinessProductEntity
import com.example.data.local.BusinessProfileEntity
import com.example.data.local.DocVersionEntity
import com.example.data.local.SocialCommentEntity
import com.example.data.local.SocialPostDao
import com.example.data.local.SocialPostEntity
import com.example.data.local.WorkDao
import com.example.data.local.WorkDocumentEntity
import com.example.data.local.WorkSpreadsheetEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class SocialAndBusinessViewModel(
    private val context: Context,
    private val socialPostDao: SocialPostDao,
    private val businessCatalogDao: BusinessCatalogDao,
    private val workDao: WorkDao,
    val currentUserId: String
) : ViewModel() {

    val socialRepository = SocialRepository(context, socialPostDao)
    val businessRepository = BusinessAndCatalogRepository(context, workDao, businessCatalogDao)
    val collaborativeWorkRepository = CollaborativeWorkRepository(context, workDao)
    val googleSheetsService = GoogleSheetsService()

    val allPosts: StateFlow<List<SocialPostEntity>> = socialPostDao.observeAllPosts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val videoPosts: StateFlow<List<SocialPostEntity>> = socialPostDao.observeVideoPosts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myPosts: StateFlow<List<SocialPostEntity>> = socialPostDao.observePostsByAuthor(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val publicBusinesses: StateFlow<List<BusinessProfileEntity>> = workDao.observePublicBusinessProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myBusinessProfile: StateFlow<BusinessProfileEntity?> = workDao.observeBusinessProfile(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val myCatalogProducts: StateFlow<List<BusinessProductEntity>> = businessCatalogDao.observeOwnerProducts(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val publishedStorefrontProducts: StateFlow<List<BusinessProductEntity>> = businessCatalogDao.observePublishedProducts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val uploadState: StateFlow<SocialUploadState> = socialRepository.uploadState
    val hasMorePosts: StateFlow<Boolean> = socialRepository.hasMorePages
    val loadingMorePosts: StateFlow<Boolean> = socialRepository.loadingMore

    private val _activeCommentsPostId = MutableStateFlow<String?>(null)
    private val _activeComments = MutableStateFlow<List<SocialCommentEntity>>(emptyList())
    val activeComments: StateFlow<List<SocialCommentEntity>> = _activeComments.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _googleAccessToken = MutableStateFlow("")
    val googleAccessToken: StateFlow<String> = _googleAccessToken.asStateFlow()

    private val _googleBusy = MutableStateFlow(false)
    val googleBusy: StateFlow<Boolean> = _googleBusy.asStateFlow()

    fun clearMessage() {
        _statusMessage.value = null
    }

    fun setGoogleAccessToken(token: String) {
        _googleAccessToken.value = token.trim()
        if (_googleAccessToken.value.isNotEmpty()) {
            _statusMessage.value = "Google Sheets OAuth token set for this session."
        }
    }

    fun startCloudSync(friendUids: Set<String>, blockedUids: Set<String>) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            socialRepository.startFeedSync(currentUserId, friendUids, blockedUids)
            businessRepository.startSync()
            collaborativeWorkRepository.startSync(currentUserId)
        }
    }

    override fun onCleared() {
        super.onCleared()
        socialRepository.stopFeedSync()
        socialRepository.stopCommentsSync()
        businessRepository.stopSync()
        collaborativeWorkRepository.stopSync()
    }

    // --- Social ---
    fun loadMorePosts(friendUids: Set<String>, blockedUids: Set<String>) {
        viewModelScope.launch {
            socialRepository.loadMorePosts(currentUserId, friendUids, blockedUids)
        }
    }

    fun createSocialPost(
        authorName: String,
        authorUsername: String,
        authorAvatarColorHex: String,
        authorTogetherNumber: String,
        postType: String,
        caption: String,
        selectedMediaUris: List<Uri>,
        externalVideoUrl: String,
        audience: String,
        onComplete: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val res = socialRepository.createPost(
                authorUid = currentUserId,
                authorName = authorName,
                authorUsername = authorUsername,
                authorAvatarColorHex = authorAvatarColorHex,
                authorTogetherNumber = authorTogetherNumber,
                postType = postType,
                caption = caption,
                selectedMediaUris = selectedMediaUris,
                externalVideoUrl = externalVideoUrl,
                audience = audience
            )
            res.onSuccess {
                _statusMessage.value = "Post published to TOGETHER!"
                onComplete(true)
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Failed to publish post."
                onComplete(false)
            }
        }
    }

    fun retryPostUpload(post: SocialPostEntity) {
        viewModelScope.launch {
            socialRepository.retryUpload(post)
                .onSuccess { _statusMessage.value = "Post uploaded successfully." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Retry failed." }
        }
    }

    fun toggleLike(post: SocialPostEntity) {
        viewModelScope.launch {
            socialRepository.toggleLike(post, currentUserId)
        }
    }

    fun openComments(postId: String?) {
        _activeCommentsPostId.value = postId
        if (postId == null) {
            socialRepository.stopCommentsSync()
            _activeComments.value = emptyList()
            return
        }
        socialRepository.startCommentsSync(postId)
        viewModelScope.launch {
            socialPostDao.observeComments(postId).collect { list ->
                if (_activeCommentsPostId.value == postId) {
                    _activeComments.value = list
                }
            }
        }
    }

    fun addComment(
        post: SocialPostEntity,
        authorName: String,
        authorUsername: String,
        text: String,
        parentCommentId: String = ""
    ) {
        viewModelScope.launch {
            socialRepository.addComment(post, currentUserId, authorName, authorUsername, text, parentCommentId)
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Could not add comment." }
        }
    }

    fun recordShare(post: SocialPostEntity) {
        viewModelScope.launch {
            socialRepository.incrementShareCount(post)
            _statusMessage.value = "Post shared."
        }
    }

    fun deletePost(post: SocialPostEntity) {
        viewModelScope.launch {
            socialRepository.deleteOwnPost(post, currentUserId)
                .onSuccess { _statusMessage.value = "Post deleted." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Could not delete post." }
        }
    }

    fun reportPostOrUser(targetUid: String, postId: String?, reason: String, details: String) {
        viewModelScope.launch {
            socialRepository.reportPostOrUser(currentUserId, targetUid, postId, reason, details)
                .onSuccess { _statusMessage.value = "Report submitted for moderation." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to submit report." }
        }
    }

    // --- Business & Catalog ---
    fun saveBusinessProfile(profile: BusinessProfileEntity) {
        viewModelScope.launch {
            businessRepository.saveBusinessProfile(profile.copy(ownerUid = currentUserId))
                .onSuccess { _statusMessage.value = "Business profile saved." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to save business profile." }
        }
    }

    fun saveProduct(product: BusinessProductEntity, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val bizName = myBusinessProfile.value?.companyName.orEmpty().ifBlank { product.businessName }
            businessRepository.upsertProduct(
                product.copy(
                    businessOwnerUid = currentUserId,
                    businessName = bizName
                )
            ).onSuccess {
                _statusMessage.value = if (product.productId.isBlank()) "Product added to catalog." else "Product updated."
                onDone(true)
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Could not save product."
                onDone(false)
            }
        }
    }

    fun deleteProduct(product: BusinessProductEntity) {
        viewModelScope.launch {
            businessRepository.deleteProduct(product, currentUserId)
                .onSuccess { _statusMessage.value = "Product removed." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Delete denied." }
        }
    }

    fun setProductPublished(product: BusinessProductEntity, published: Boolean) {
        viewModelScope.launch {
            businessRepository.togglePublished(product, published)
            _statusMessage.value = if (published) "Product published to storefront." else "Product hidden from storefront."
        }
    }

    fun moveProduct(product: BusinessProductEntity, delta: Int) {
        val current = myCatalogProducts.value.toMutableList()
        val idx = current.indexOfFirst { it.productId == product.productId }
        if (idx < 0) return
        val newIdx = (idx + delta).coerceIn(0, current.lastIndex)
        if (newIdx == idx) return
        val item = current.removeAt(idx)
        current.add(newIdx, item)
        viewModelScope.launch {
            businessRepository.reorderProducts(currentUserId, current)
        }
    }

    fun recordProductInquiry(productId: String) {
        viewModelScope.launch {
            businessRepository.recordInquiry(productId)
        }
    }

    fun buildProductMessageJson(product: BusinessProductEntity, note: String = ""): String {
        return ProductChatPayload.fromProduct(product, note).toJson()
    }

    // --- Cloud Collaborative Docs & Sheets ---
    fun syncDocumentToCloud(doc: WorkDocumentEntity, version: DocVersionEntity? = null) {
        viewModelScope.launch {
            val ok = collaborativeWorkRepository.pushDocument(doc)
            if (ok && version != null) {
                collaborativeWorkRepository.pushVersionSnapshot("work_documents", doc.id, version)
            }
        }
    }

    fun syncSpreadsheetToCloud(sheet: WorkSpreadsheetEntity, version: DocVersionEntity? = null) {
        viewModelScope.launch {
            val ok = collaborativeWorkRepository.pushSpreadsheet(sheet)
            if (ok && version != null) {
                collaborativeWorkRepository.pushVersionSnapshot("work_spreadsheets", sheet.id, version)
            }
        }
    }

    // --- Google Sheets REST API v4 ---
    fun linkAndPullGoogleSheet(
        sheet: WorkSpreadsheetEntity,
        spreadsheetIdOrUrl: String,
        range: String,
        tokenOverride: String = ""
    ) {
        val token = tokenOverride.trim().ifBlank { _googleAccessToken.value }
        if (tokenOverride.isNotBlank()) _googleAccessToken.value = token
        val cleanId = googleSheetsService.extractSpreadsheetId(spreadsheetIdOrUrl)
        val cleanRange = range.trim().ifBlank { "Sheet1!A1:Z100" }
        viewModelScope.launch {
            _googleBusy.value = true
            val res = googleSheetsService.readValues(cleanId, cleanRange, token)
            _googleBusy.value = false
            if (res.ok && res.data != null) {
                val existingData = SpreadsheetData.fromJson(sheet.sheetJson)
                val merged = CollaborativeWorkRepository.rowsToSpreadsheetData(res.data, existingData)
                val updated = sheet.copy(
                    sheetJson = merged.toJsonString(),
                    googleSpreadsheetId = cleanId,
                    googleSheetRange = cleanRange,
                    googleLastSyncedMs = System.currentTimeMillis(),
                    googleSyncError = "",
                    syncStatus = "SYNCED_GOOGLE_SHEETS",
                    updatedAtMs = System.currentTimeMillis(),
                    versionNumber = sheet.versionNumber + 1
                )
                workDao.upsertSpreadsheet(updated)
                collaborativeWorkRepository.pushSpreadsheet(updated)
                _statusMessage.value = "Pulled ${res.data.size} row(s) from Google Sheets."
            } else {
                val status = if (res.authRequired) "GOOGLE_AUTH_REQUIRED" else "SYNC_ERROR"
                workDao.upsertSpreadsheet(
                    sheet.copy(
                        googleSpreadsheetId = cleanId,
                        googleSheetRange = cleanRange,
                        syncStatus = status,
                        googleSyncError = res.errorMessage
                    )
                )
                _statusMessage.value = res.errorMessage
            }
        }
    }

    fun pushToGoogleSheet(
        sheet: WorkSpreadsheetEntity,
        currentData: SpreadsheetData,
        spreadsheetIdOrUrl: String,
        range: String,
        tokenOverride: String = ""
    ) {
        val token = tokenOverride.trim().ifBlank { _googleAccessToken.value }
        if (tokenOverride.isNotBlank()) _googleAccessToken.value = token
        val cleanId = googleSheetsService.extractSpreadsheetId(spreadsheetIdOrUrl.ifBlank { sheet.googleSpreadsheetId })
        val cleanRange = range.trim().ifBlank { sheet.googleSheetRange.ifBlank { "Sheet1!A1:Z100" } }
        viewModelScope.launch {
            _googleBusy.value = true
            val matrix = CollaborativeWorkRepository.spreadsheetDataToRows(currentData)
            val res = googleSheetsService.updateValues(cleanId, cleanRange, matrix, token)
            _googleBusy.value = false
            if (res.ok) {
                val updated = sheet.copy(
                    sheetJson = currentData.toJsonString(),
                    googleSpreadsheetId = cleanId,
                    googleSheetRange = cleanRange,
                    googleLastSyncedMs = System.currentTimeMillis(),
                    googleSyncError = "",
                    syncStatus = "SYNCED_GOOGLE_SHEETS",
                    updatedAtMs = System.currentTimeMillis()
                )
                workDao.upsertSpreadsheet(updated)
                collaborativeWorkRepository.pushSpreadsheet(updated)
                _statusMessage.value = "Synced ${res.data ?: 0} cells to Google Sheets."
            } else {
                val status = if (res.authRequired) "GOOGLE_AUTH_REQUIRED" else "SYNC_ERROR"
                workDao.upsertSpreadsheet(
                    sheet.copy(
                        googleSpreadsheetId = cleanId,
                        googleSheetRange = cleanRange,
                        syncStatus = status,
                        googleSyncError = res.errorMessage
                    )
                )
                _statusMessage.value = res.errorMessage
            }
        }
    }
}
