package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.R
import com.example.data.local.SocialCommentEntity
import com.example.data.local.SocialPostDao
import com.example.data.local.SocialPostEntity
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

data class SocialMediaItem(
    val type: String, // IMAGE, VIDEO, SHORT
    val uri: String = "", // https:// URL or local file path
    val thumbnailBase64: String = "", // Compressed JPEG base64 bounded for Firestore preview
    val mimeType: String = "image/jpeg",
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L
)

object SocialMediaCodec {
    private const val MAX_INLINE_IMAGE_BYTES = 110_000
    private const val MAX_MEDIA_ITEMS = 6

    fun encode(items: List<SocialMediaItem>): String {
        val arr = JSONArray()
        items.take(MAX_MEDIA_ITEMS).forEach { item ->
            val obj = JSONObject().apply {
                put("type", item.type)
                put("uri", item.uri)
                put("thumb", item.thumbnailBase64)
                put("mime", item.mimeType)
                put("dur", item.durationMs)
                put("size", item.sizeBytes)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decode(json: String): List<SocialMediaItem> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        SocialMediaItem(
                            type = obj.optString("type", "IMAGE"),
                            uri = obj.optString("uri", ""),
                            thumbnailBase64 = obj.optString("thumb", ""),
                            mimeType = obj.optString("mime", "image/jpeg"),
                            durationMs = obj.optLong("dur", 0L),
                            sizeBytes = obj.optLong("size", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun compressImageUriToThumbnailBase64(context: Context, uri: Uri, maxDimPx: Int = 720): String {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return ""
            var sample = 1
            while ((bounds.outWidth / sample) > maxDimPx || (bounds.outHeight / sample) > maxDimPx) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return ""
            var quality = 78
            var encoded: ByteArray
            do {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                encoded = out.toByteArray()
                quality -= 12
            } while (encoded.size > MAX_INLINE_IMAGE_BYTES && quality >= 24)
            if (encoded.size > MAX_INLINE_IMAGE_BYTES) "" else Base64.encodeToString(encoded, Base64.NO_WRAP)
        }.getOrDefault("")
    }

    fun copyMediaToPrivateStorage(context: Context, uri: Uri, prefix: String, maxBytes: Long = 25L * 1024L * 1024L): Pair<File?, Long> {
        return runCatching {
            val dir = File(context.filesDir, "social_media").apply { mkdirs() }
            val mime = context.contentResolver.getType(uri).orEmpty()
            val ext = when {
                mime.contains("mp4") || mime.contains("video") -> "mp4"
                mime.contains("png") -> "png"
                mime.contains("webp") -> "webp"
                else -> "jpg"
            }
            val dest = File(dir, "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$ext")
            var copied = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        copied += read
                        if (copied > maxBytes) {
                            dest.delete()
                            return@runCatching Pair(null, copied)
                        }
                        output.write(buf, 0, read)
                    }
                }
            } ?: return@runCatching Pair(null, 0L)
            Pair(dest, copied)
        }.getOrDefault(Pair(null, 0L))
    }
}

sealed class SocialUploadState {
    data object Idle : SocialUploadState()
    data class Uploading(val progress: Float, val statusText: String) : SocialUploadState()
    data class Published(val postId: String) : SocialUploadState()
    data class Error(val message: String) : SocialUploadState()
}

class SocialRepository(
    private val context: Context,
    private val socialPostDao: SocialPostDao
) {
    private val tag = "SocialRepository"
    private val pageSize = 20L
    private var feedListener: ListenerRegistration? = null
    private var commentListener: ListenerRegistration? = null
    private var lastVisibleDoc: DocumentSnapshot? = null

    private val _uploadState = MutableStateFlow<SocialUploadState>(SocialUploadState.Idle)
    val uploadState: StateFlow<SocialUploadState> = _uploadState.asStateFlow()

    private val _hasMorePages = MutableStateFlow(true)
    val hasMorePages: StateFlow<Boolean> = _hasMorePages.asStateFlow()

    private val _loadingMore = MutableStateFlow(false)
    val loadingMore: StateFlow<Boolean> = _loadingMore.asStateFlow()

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun dbOrNull(): FirebaseFirestore? = runCatching {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }.getOrNull()

    private fun currentAuthUid(): String? = runCatching {
        FirebaseAuth.getInstance().currentUser?.uid
    }.getOrNull()

    fun resetUploadState() {
        _uploadState.value = SocialUploadState.Idle
    }

    fun startFeedSync(currentUid: String, friendUids: Set<String>, blockedUids: Set<String>) {
        val db = dbOrNull() ?: return
        stopFeedSync()
        feedListener = db.collection("social_posts")
            .orderBy("createdAtMs", Query.Direction.DESCENDING)
            .limit(pageSize)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    Log.w(tag, "Feed listener error", err)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                lastVisibleDoc = snap.documents.lastOrNull()
                _hasMorePages.value = snap.documents.size >= pageSize
                val parsed = snap.documents.mapNotNull { doc ->
                    mapDocToPost(doc, currentUid, friendUids, blockedUids)
                }
                ioScope.launch {
                    runCatching {
                        if (parsed.isNotEmpty()) {
                            socialPostDao.upsertPosts(parsed)
                        }
                    }
                }
            }
    }

    fun stopFeedSync() {
        feedListener?.remove()
        feedListener = null
    }

    suspend fun loadMorePosts(
        currentUid: String,
        friendUids: Set<String>,
        blockedUids: Set<String>
    ): Int = withContext(Dispatchers.IO) {
        val db = dbOrNull() ?: return@withContext 0
        val cursor = lastVisibleDoc ?: return@withContext 0
        if (_loadingMore.value || !_hasMorePages.value) return@withContext 0
        _loadingMore.value = true
        try {
            val snap = db.collection("social_posts")
                .orderBy("createdAtMs", Query.Direction.DESCENDING)
                .startAfter(cursor)
                .limit(pageSize)
                .get()
                .await()
            lastVisibleDoc = snap.documents.lastOrNull() ?: lastVisibleDoc
            _hasMorePages.value = snap.documents.size >= pageSize
            val parsed = snap.documents.mapNotNull { doc ->
                mapDocToPost(doc, currentUid, friendUids, blockedUids)
            }
            if (parsed.isNotEmpty()) {
                socialPostDao.upsertPosts(parsed)
            }
            parsed.size
        } catch (e: Exception) {
            Log.w(tag, "Pagination failed", e)
            0
        } finally {
            _loadingMore.value = false
        }
    }

    suspend fun createPost(
        authorUid: String,
        authorName: String,
        authorUsername: String,
        authorAvatarColorHex: String,
        authorTogetherNumber: String,
        postType: String,
        caption: String,
        selectedMediaUris: List<Uri>,
        externalVideoUrl: String = "",
        audience: String
    ): Result<SocialPostEntity> = withContext(Dispatchers.IO) {
        try {
            val cleanCaption = caption.trim()
            if (postType == "TEXT" && cleanCaption.isBlank()) {
                val msg = "Please write something for your post."
                _uploadState.value = SocialUploadState.Error(msg)
                return@withContext Result.failure(IllegalArgumentException(msg))
            }
            if (postType != "TEXT" && selectedMediaUris.isEmpty() && externalVideoUrl.isBlank()) {
                val msg = "Please pick media or enter a video URL."
                _uploadState.value = SocialUploadState.Error(msg)
                return@withContext Result.failure(IllegalArgumentException(msg))
            }
            if (cleanCaption.length > 1500) {
                val msg = "Caption must be 1,500 characters or fewer."
                _uploadState.value = SocialUploadState.Error(msg)
                return@withContext Result.failure(IllegalArgumentException(msg))
            }

            _uploadState.value = SocialUploadState.Uploading(0.15f, "Validating media...")
            val mediaItems = mutableListOf<SocialMediaItem>()

            if (externalVideoUrl.isNotBlank()) {
                val cleanUrl = externalVideoUrl.trim()
                if (!cleanUrl.startsWith("https://") && !cleanUrl.startsWith("http://")) {
                    val msg = "Video URL must start with https://"
                    _uploadState.value = SocialUploadState.Error(msg)
                    return@withContext Result.failure(IllegalArgumentException(msg))
                }
                mediaItems.add(
                    SocialMediaItem(
                        type = if (postType == "SHORT") "SHORT" else "VIDEO",
                        uri = cleanUrl,
                        mimeType = "video/mp4"
                    )
                )
            }

            selectedMediaUris.take(6).forEachIndexed { idx, uri ->
                val progress = 0.2f + (0.5f * ((idx + 1).toFloat() / selectedMediaUris.size.coerceAtLeast(1)))
                _uploadState.value = SocialUploadState.Uploading(progress, "Processing media ${idx + 1}/${selectedMediaUris.size}...")
                val mime = context.contentResolver.getType(uri).orEmpty()
                val isVideo = mime.startsWith("video/") || postType == "VIDEO" || postType == "SHORT"
                val (localFile, sizeBytes) = SocialMediaCodec.copyMediaToPrivateStorage(context, uri, if (isVideo) "vid" else "img")
                if (localFile == null) {
                    val msg = if (sizeBytes > 25L * 1024L * 1024L) {
                        "File exceeds the 25 MB limit."
                    } else {
                        "Could not read selected media file."
                    }
                    _uploadState.value = SocialUploadState.Error(msg)
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                val thumb = if (!isVideo) SocialMediaCodec.compressImageUriToThumbnailBase64(context, uri) else ""
                mediaItems.add(
                    SocialMediaItem(
                        type = if (isVideo) (if (postType == "SHORT") "SHORT" else "VIDEO") else "IMAGE",
                        uri = localFile.absolutePath,
                        thumbnailBase64 = thumb,
                        mimeType = mime.ifBlank { if (isVideo) "video/mp4" else "image/jpeg" },
                        sizeBytes = sizeBytes
                    )
                )
            }

            val postId = "post_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val now = System.currentTimeMillis()
            val encodedMedia = SocialMediaCodec.encode(mediaItems)
            val entity = SocialPostEntity(
                postId = postId,
                authorUid = authorUid,
                authorName = authorName.ifBlank { "TOGETHER User" },
                authorUsername = authorUsername,
                authorAvatarColorHex = authorAvatarColorHex.ifBlank { "#6366F1" },
                authorTogetherNumber = authorTogetherNumber,
                postType = postType,
                caption = cleanCaption,
                mediaJson = encodedMedia,
                audience = audience.ifBlank { "PUBLIC" },
                likeCount = 0,
                commentCount = 0,
                shareCount = 0,
                likedByMe = false,
                uploadStatus = "UPLOADING",
                createdAtMs = now,
                updatedAtMs = now
            )

            _uploadState.value = SocialUploadState.Uploading(0.85f, "Publishing to TOGETHER...")
            socialPostDao.upsertPost(entity)

            val db = dbOrNull()
            val authUid = currentAuthUid()
            if (db != null && authUid == authorUid) {
                val payload = hashMapOf<String, Any>(
                    "postId" to postId,
                    "authorUid" to authorUid,
                    "authorName" to entity.authorName,
                    "authorUsername" to entity.authorUsername,
                    "authorAvatarColorHex" to entity.authorAvatarColorHex,
                    "authorTogetherNumber" to entity.authorTogetherNumber,
                    "postType" to entity.postType,
                    "caption" to entity.caption,
                    "mediaJson" to entity.mediaJson.take(180_000),
                    "audience" to entity.audience,
                    "likeCount" to 0,
                    "commentCount" to 0,
                    "shareCount" to 0,
                    "createdAtMs" to now,
                    "updatedAtMs" to now,
                    "createdAt" to Timestamp.now(),
                    "updatedAt" to Timestamp.now()
                )
                runCatching {
                    db.collection("social_posts").document(postId).set(payload).await()
                }.onFailure { err ->
                    Log.w(tag, "Cloud post sync failed, kept locally for retry", err)
                    val failed = entity.copy(uploadStatus = "FAILED")
                    socialPostDao.upsertPost(failed)
                    _uploadState.value = SocialUploadState.Error("Saved on device, cloud upload failed: ${err.localizedMessage ?: "Retry when online"}")
                    return@withContext Result.failure(err)
                }
            }

            val published = entity.copy(uploadStatus = "PUBLISHED")
            socialPostDao.upsertPost(published)
            _uploadState.value = SocialUploadState.Published(postId)
            Result.success(published)
        } catch (e: Exception) {
            Log.w(tag, "createPost failed", e)
            _uploadState.value = SocialUploadState.Error(e.localizedMessage ?: "Failed to create post")
            Result.failure(e)
        }
    }

    suspend fun retryUpload(post: SocialPostEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val db = dbOrNull() ?: return@withContext Result.failure(IllegalStateException("Cloud database unavailable"))
        val authUid = currentAuthUid() ?: return@withContext Result.failure(IllegalStateException("Sign in required"))
        if (authUid != post.authorUid) return@withContext Result.failure(SecurityException("Only the author can publish"))
        runCatching {
            val payload = hashMapOf<String, Any>(
                "postId" to post.postId,
                "authorUid" to post.authorUid,
                "authorName" to post.authorName,
                "authorUsername" to post.authorUsername,
                "authorAvatarColorHex" to post.authorAvatarColorHex,
                "authorTogetherNumber" to post.authorTogetherNumber,
                "postType" to post.postType,
                "caption" to post.caption,
                "mediaJson" to post.mediaJson.take(180_000),
                "audience" to post.audience,
                "likeCount" to post.likeCount,
                "commentCount" to post.commentCount,
                "shareCount" to post.shareCount,
                "createdAtMs" to post.createdAtMs,
                "updatedAtMs" to System.currentTimeMillis(),
                "createdAt" to Timestamp.now(),
                "updatedAt" to Timestamp.now()
            )
            db.collection("social_posts").document(post.postId).set(payload).await()
            socialPostDao.upsertPost(post.copy(uploadStatus = "PUBLISHED", updatedAtMs = System.currentTimeMillis()))
        }
    }

    suspend fun toggleLike(post: SocialPostEntity, currentUid: String): Boolean = withContext(Dispatchers.IO) {
        val nextLiked = !post.likedByMe
        val nextCount = (post.likeCount + if (nextLiked) 1 else -1).coerceAtLeast(0)
        socialPostDao.upsertPost(post.copy(likedByMe = nextLiked, likeCount = nextCount))

        val db = dbOrNull() ?: return@withContext nextLiked
        if (currentAuthUid() != currentUid) return@withContext nextLiked

        val postRef = db.collection("social_posts").document(post.postId)
        val likeRef = postRef.collection("likes").document(currentUid)
        runCatching {
            db.runTransaction { tx ->
                val likeSnap = tx.get(likeRef)
                val postSnap = tx.get(postRef)
                if (!postSnap.exists()) return@runTransaction
                val currentCount = (postSnap.getLong("likeCount") ?: 0L).toInt()
                if (likeSnap.exists()) {
                    tx.delete(likeRef)
                    tx.update(postRef, "likeCount", (currentCount - 1).coerceAtLeast(0))
                } else {
                    tx.set(likeRef, mapOf("uid" to currentUid, "createdAt" to Timestamp.now()))
                    tx.update(postRef, "likeCount", currentCount + 1)
                }
            }.await()
        }.onFailure { err ->
            Log.w(tag, "toggleLike cloud tx failed", err)
        }
        nextLiked
    }

    fun startCommentsSync(postId: String) {
        stopCommentsSync()
        val db = dbOrNull() ?: return
        commentListener = db.collection("social_posts").document(postId)
            .collection("comments")
            .orderBy("createdAtMs", Query.Direction.ASCENDING)
            .limit(100)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                val comments = snap.documents.mapNotNull { d ->
                    val cid = d.getString("commentId") ?: d.id
                    val text = d.getString("text") ?: return@mapNotNull null
                    SocialCommentEntity(
                        commentId = cid,
                        postId = postId,
                        parentCommentId = d.getString("parentCommentId").orEmpty(),
                        authorUid = d.getString("authorUid").orEmpty(),
                        authorName = d.getString("authorName").orEmpty(),
                        authorUsername = d.getString("authorUsername").orEmpty(),
                        text = text,
                        createdAtMs = d.getLong("createdAtMs") ?: System.currentTimeMillis()
                    )
                }
                Thread {
                    runCatching {
                        kotlinx.coroutines.runBlocking {
                            if (comments.isNotEmpty()) socialPostDao.upsertComments(comments)
                        }
                    }
                }.start()
            }
    }

    fun stopCommentsSync() {
        commentListener?.remove()
        commentListener = null
    }

    suspend fun addComment(
        post: SocialPostEntity,
        authorUid: String,
        authorName: String,
        authorUsername: String,
        text: String,
        parentCommentId: String = ""
    ): Result<SocialCommentEntity> = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isBlank()) return@withContext Result.failure(IllegalArgumentException("Comment cannot be empty"))
        val commentId = "cmt_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        val now = System.currentTimeMillis()
        val entity = SocialCommentEntity(
            commentId = commentId,
            postId = post.postId,
            parentCommentId = parentCommentId,
            authorUid = authorUid,
            authorName = authorName.ifBlank { "TOGETHER User" },
            authorUsername = authorUsername,
            text = clean.take(600),
            createdAtMs = now
        )
        socialPostDao.upsertComment(entity)
        socialPostDao.upsertPost(post.copy(commentCount = post.commentCount + 1))

        val db = dbOrNull()
        if (db != null && currentAuthUid() == authorUid) {
            runCatching {
                val postRef = db.collection("social_posts").document(post.postId)
                postRef.collection("comments").document(commentId).set(
                    mapOf(
                        "commentId" to commentId,
                        "postId" to post.postId,
                        "parentCommentId" to parentCommentId,
                        "authorUid" to authorUid,
                        "authorName" to entity.authorName,
                        "authorUsername" to entity.authorUsername,
                        "text" to entity.text,
                        "createdAtMs" to now,
                        "createdAt" to Timestamp.now()
                    )
                ).await()
                postRef.update("commentCount", FieldValue.increment(1)).await()
            }.onFailure { err ->
                Log.w(tag, "addComment cloud sync failed", err)
            }
        }
        Result.success(entity)
    }

    suspend fun incrementShareCount(post: SocialPostEntity) = withContext(Dispatchers.IO) {
        socialPostDao.upsertPost(post.copy(shareCount = post.shareCount + 1))
        val db = dbOrNull() ?: return@withContext
        runCatching {
            db.collection("social_posts").document(post.postId)
                .update("shareCount", FieldValue.increment(1)).await()
        }
    }

    suspend fun deleteOwnPost(post: SocialPostEntity, currentUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (post.authorUid != currentUid) {
            return@withContext Result.failure(SecurityException("You can only delete your own posts."))
        }
        // Delete local cached media files belonging to this post
        SocialMediaCodec.decode(post.mediaJson).forEach { media ->
            if (media.uri.startsWith(context.filesDir.absolutePath)) {
                runCatching { File(media.uri).delete() }
            }
        }
        socialPostDao.deletePost(post.postId)
        val db = dbOrNull()
        if (db != null && currentAuthUid() == currentUid) {
            runCatching {
                db.collection("social_posts").document(post.postId).delete().await()
            }
        }
        Result.success(Unit)
    }

    suspend fun reportPostOrUser(
        reporterUid: String,
        targetUid: String,
        postId: String?,
        reason: String,
        details: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val db = dbOrNull() ?: return@withContext Result.success(Unit)
        runCatching {
            val reportId = "rpt_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val fullDetails = buildString {
                if (!postId.isNullOrBlank()) append("[POST:$postId] ")
                append(details.trim().take(440))
            }
            db.collection("reports").document(reportId).set(
                mapOf(
                    "reporterUid" to reporterUid,
                    "reportedUid" to targetUid,
                    "reason" to reason.take(80),
                    "details" to fullDetails,
                    "createdAt" to Timestamp.now()
                )
            ).await()
            Unit
        }
    }

    private fun mapDocToPost(
        doc: DocumentSnapshot,
        currentUid: String,
        friendUids: Set<String>,
        blockedUids: Set<String>
    ): SocialPostEntity? {
        val authorUid = doc.getString("authorUid") ?: return null
        if (authorUid in blockedUids) return null
        val audience = doc.getString("audience") ?: "PUBLIC"
        val allowed = when (audience) {
            "PRIVATE" -> authorUid == currentUid
            "FRIENDS" -> authorUid == currentUid || authorUid in friendUids
            else -> true
        }
        if (!allowed) return null
        return SocialPostEntity(
            postId = doc.getString("postId") ?: doc.id,
            authorUid = authorUid,
            authorName = doc.getString("authorName").orEmpty().ifBlank { "TOGETHER User" },
            authorUsername = doc.getString("authorUsername").orEmpty(),
            authorAvatarColorHex = doc.getString("authorAvatarColorHex").orEmpty().ifBlank { "#6366F1" },
            authorTogetherNumber = doc.getString("authorTogetherNumber").orEmpty(),
            postType = doc.getString("postType") ?: "TEXT",
            caption = doc.getString("caption").orEmpty(),
            mediaJson = doc.getString("mediaJson") ?: "[]",
            audience = audience,
            likeCount = (doc.getLong("likeCount") ?: 0L).toInt(),
            commentCount = (doc.getLong("commentCount") ?: 0L).toInt(),
            shareCount = (doc.getLong("shareCount") ?: 0L).toInt(),
            likedByMe = false,
            uploadStatus = "PUBLISHED",
            createdAtMs = doc.getLong("createdAtMs") ?: System.currentTimeMillis(),
            updatedAtMs = doc.getLong("updatedAtMs") ?: System.currentTimeMillis()
        )
    }

    companion object {
        fun filterFeedPosts(
            posts: List<SocialPostEntity>,
            currentUid: String,
            friendUids: Set<String>,
            blockedUids: Set<String>
        ): List<SocialPostEntity> = posts.filter { post ->
            if (post.authorUid in blockedUids) return@filter false
            when (post.audience) {
                "PRIVATE" -> post.authorUid == currentUid
                "FRIENDS" -> post.authorUid == currentUid || post.authorUid in friendUids
                else -> true
            }
        }
    }
}
