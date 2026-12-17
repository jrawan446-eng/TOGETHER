package com.example.data

import android.content.Context
import android.provider.ContactsContract
import com.example.core.CountryCodes
import com.example.core.CryptoManager
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.model.CallLog
import com.example.model.ContactEntry
import com.example.model.DevicePhoneContact
import com.example.model.PublicProfile
import com.example.model.UserPrivate
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID

class UserRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    fun observeMyProfile(userId: String): Flow<UserPrivate?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { it.toObject(UserPrivate::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeContacts(userId: String): Flow<List<ContactEntry>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/contacts"
        emitAll(
            db.collection("users").document(uid).collection("contacts")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ContactEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.displayName.lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeCallLogs(userId: String): Flow<List<CallLog>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/call_logs"
        emitAll(
            db.collection("users").document(uid).collection("call_logs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(CallLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePublicDirectory(limitCount: Long = 25L): Flow<List<PublicProfile>> = flow {
        requireUserId()
        val path = "public_directory"
        emitAll(
            db.collection("public_directory")
                .limit(limitCount.coerceAtMost(30L))
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(PublicProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveProfile(
        displayName: String,
        username: String,
        countryCode: String,
        phoneNumber: String,
        phoneVerified: Boolean,
        statusText: String,
        lastSeenVisibility: String,
        whoCanMessage: String,
        readReceiptsEnabled: Boolean,
        darkThemeEnabled: Boolean,
        discoverableByPhone: Boolean,
        avatarColorHex: String,
        photoUri: String?,
        existingCreatedAtExists: Boolean
    ): Result<Unit> {
        var docPath = "users/unknown"
        return try {
            val user = auth.currentUser
                ?: error("User must be signed in with Google before saving profile.")
            val uid = user.uid
            val cleanDisplay = displayName.trim().take(60).ifBlank { user.displayName ?: "Together Member" }
            val cleanUsername = username.trim().removePrefix("@").lowercase()
                .replace(Regex("[^a-z0-9_]"), "")
                .take(30)
                .let { if (it.length < 3) "user_${uid.take(6).lowercase()}" else it }
            val cleanCountry = countryCode.trim().take(8).ifBlank { "+1" }
            val cleanPhoneDigits = CountryCodes.normalizeDigits(phoneNumber).take(20)
            val e164 = CountryCodes.toE164(cleanCountry, cleanPhoneDigits).take(24)
            val cleanStatus = statusText.trim().take(140).ifBlank { "Experiencing Together" }
            val cleanLastSeen = lastSeenVisibility.takeIf { it in listOf("EVERYONE", "CONTACTS", "NOBODY") } ?: "EVERYONE"
            val cleanWhoMsg = whoCanMessage.takeIf { it in listOf("EVERYONE", "CONTACTS") } ?: "EVERYONE"
            val cleanColor = avatarColorHex.takeIf { it.length in 4..12 } ?: "#6366F1"

            val userRef = db.collection("users").document(uid)
            docPath = userRef.path
            val snapshot = userRef.get().await()

            if (!snapshot.exists() && !existingCreatedAtExists) {
                val createPayload = mapOf(
                    "userId" to uid,
                    "email" to (user.email ?: "member@together.app").take(160),
                    "displayName" to cleanDisplay,
                    "username" to cleanUsername,
                    "countryCode" to cleanCountry,
                    "phoneNumber" to cleanPhoneDigits,
                    "e164Phone" to e164,
                    "phoneVerified" to phoneVerified,
                    "statusText" to cleanStatus,
                    "lastSeenVisibility" to cleanLastSeen,
                    "whoCanMessage" to cleanWhoMsg,
                    "readReceiptsEnabled" to readReceiptsEnabled,
                    "darkThemeEnabled" to darkThemeEnabled,
                    "discoverableByPhone" to discoverableByPhone,
                    "avatarColorHex" to cleanColor,
                    "photoUri" to photoUri?.take(500),
                    "blockedUids" to emptyList<String>(),
                    "statusPrivacyMode" to "CONTACTS",
                    "statusExcludedUids" to emptyList<String>(),
                    "statusAllowedUids" to emptyList<String>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                userRef.set(createPayload).await()
            } else {
                val updatePayload = mutableMapOf<String, Any>(
                    "displayName" to cleanDisplay,
                    "username" to cleanUsername,
                    "countryCode" to cleanCountry,
                    "phoneNumber" to cleanPhoneDigits,
                    "e164Phone" to e164,
                    "phoneVerified" to phoneVerified,
                    "statusText" to cleanStatus,
                    "lastSeenVisibility" to cleanLastSeen,
                    "whoCanMessage" to cleanWhoMsg,
                    "readReceiptsEnabled" to readReceiptsEnabled,
                    "darkThemeEnabled" to darkThemeEnabled,
                    "discoverableByPhone" to discoverableByPhone,
                    "avatarColorHex" to cleanColor,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!photoUri.isNullOrBlank()) {
                    updatePayload["photoUri"] = photoUri.take(500)
                }
                userRef.update(updatePayload).await()
            }

            // Mirror safe public profile
            val pubRef = db.collection("public_directory").document(uid)
            val phoneHash = if (discoverableByPhone && e164.isNotBlank()) CryptoManager.sha256Hex(e164) else ""
            val phoneMasked = if (discoverableByPhone && e164.isNotBlank()) CountryCodes.maskE164(e164, cleanCountry) else ""
            val pubPayload = mapOf(
                "userId" to uid,
                "username" to cleanUsername,
                "usernameLower" to cleanUsername.lowercase(),
                "displayName" to cleanDisplay,
                "statusText" to cleanStatus,
                "online" to true,
                "lastSeenVisibility" to cleanLastSeen,
                "avatarColorHex" to cleanColor,
                "phoneHash" to phoneHash,
                "phoneMasked" to phoneMasked,
                "discoverableByPhone" to discoverableByPhone,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val pubSnap = pubRef.get().await()
            if (!pubSnap.exists()) {
                pubRef.set(pubPayload).await()
            } else {
                val pubUpdate = pubPayload.filterKeys { it != "userId" }
                pubRef.update(pubUpdate).await()
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun searchGlobalUsers(query: String): Result<List<PublicProfile>> {
        return try {
            requireUserId()
            val trimmed = query.trim().removePrefix("@")
            if (trimmed.isBlank()) return Result.success(emptyList())

            val results = mutableListOf<PublicProfile>()
            val digits = CountryCodes.normalizeDigits(trimmed)

            // Search by phoneHash if query looks like an international phone number
            if (digits.length >= 7) {
                val e164 = if (trimmed.startsWith("+")) "+$digits" else "+1$digits"
                val hash = CryptoManager.sha256Hex(e164)
                val phoneSnap = db.collection("public_directory")
                    .whereEqualTo("phoneHash", hash)
                    .limit(10)
                    .get()
                    .await()
                results += phoneSnap.toObjects(PublicProfile::class.java)

                if (!trimmed.startsWith("+")) {
                    val altHash = CryptoManager.sha256Hex("+$digits")
                    val altSnap = db.collection("public_directory")
                        .whereEqualTo("phoneHash", altHash)
                        .limit(10)
                        .get()
                        .await()
                    results += altSnap.toObjects(PublicProfile::class.java)
                }
            }

            // Search by username prefix or bounded directory scan
            val lower = trimmed.lowercase()
            val dirSnap = db.collection("public_directory")
                .limit(30)
                .get()
                .await()
            val all = dirSnap.toObjects(PublicProfile::class.java)
            results += all.filter {
                it.usernameLower.contains(lower) || it.displayName.lowercase().contains(lower)
            }

            Result.success(results.distinctBy { it.userId })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "public_directory")
            Result.failure(e)
        }
    }

    suspend fun addContact(profile: PublicProfile): Result<Unit> {
        var docPath = "users/unknown/contacts"
        return try {
            val uid = requireUserId()
            require(profile.userId.isNotBlank()) { "Contact user ID cannot be blank" }
            val ref = db.collection("users").document(uid)
                .collection("contacts").document(profile.userId)
            docPath = ref.path
            val existing = ref.get().await()
            if (!existing.exists()) {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "contactUid" to profile.userId,
                        "displayName" to profile.displayName.take(60).ifBlank { profile.username },
                        "username" to profile.username.take(30).ifBlank { "member" },
                        "phoneLabel" to profile.phoneMasked.take(30),
                        "avatarColorHex" to profile.avatarColorHex.ifBlank { "#14B8A6" },
                        "favorite" to false,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.update(
                    mapOf(
                        "displayName" to profile.displayName.take(60),
                        "username" to profile.username.take(30),
                        "phoneLabel" to profile.phoneMasked.take(30),
                        "avatarColorHex" to profile.avatarColorHex.ifBlank { "#14B8A6" },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleFavoriteContact(contactUid: String, currentFavorite: Boolean): Result<Unit> {
        var docPath = "users/unknown/contacts/$contactUid"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
                .collection("contacts").document(contactUid)
            docPath = ref.path
            ref.update(
                mapOf(
                    "favorite" to !currentFavorite,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleBlockUser(targetUid: String, currentBlocked: List<String>): Result<Unit> {
        var docPath = "users/unknown"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            docPath = ref.path
            val updated = if (targetUid in currentBlocked) {
                currentBlocked - targetUid
            } else {
                (currentBlocked + targetUid).take(100)
            }
            ref.update(
                mapOf(
                    "blockedUids" to updated,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateStatusPrivacy(
        mode: String,
        excludedUids: List<String>,
        allowedUids: List<String>
    ): Result<Unit> {
        var docPath = "users/unknown"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            docPath = ref.path
            val cleanMode = mode.takeIf {
                it in listOf("EVERYONE", "CONTACTS", "CONTACTS_EXCEPT", "ONLY_SHARE_WITH")
            } ?: "CONTACTS"
            ref.update(
                mapOf(
                    "statusPrivacyMode" to cleanMode,
                    "statusExcludedUids" to excludedUids.distinct().take(100),
                    "statusAllowedUids" to allowedUids.distinct().take(100),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun submitAbuseReport(reportedUid: String, reason: String, details: String): Result<Unit> {
        var docPath = "reports"
        return try {
            val uid = requireUserId()
            val reportId = "rep_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val ref = db.collection("reports").document(reportId)
            docPath = ref.path
            ref.set(
                mapOf(
                    "reporterUid" to uid,
                    "reportedUid" to reportedUid.take(128),
                    "reason" to reason.trim().take(80).ifBlank { "Abuse / Spam" },
                    "details" to details.trim().take(500),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun logCall(
        peerUid: String,
        peerName: String,
        callMode: String,
        direction: String,
        durationSeconds: Long
    ): Result<Unit> {
        var docPath = "users/unknown/call_logs"
        return try {
            val uid = requireUserId()
            val callId = "log_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val ref = db.collection("users").document(uid).collection("call_logs").document(callId)
            docPath = ref.path
            ref.set(
                mapOf(
                    "userId" to uid,
                    "peerUid" to peerUid.take(128),
                    "peerName" to peerName.trim().take(80).ifBlank { "Participant" },
                    "callMode" to (callMode.takeIf { it in listOf("VOICE", "VIDEO", "GROUP_VIDEO", "DUAL_SCREEN") } ?: "VIDEO"),
                    "direction" to (direction.takeIf { it in listOf("OUTGOING", "INCOMING", "MISSED") } ?: "OUTGOING"),
                    "durationSeconds" to durationSeconds.coerceIn(0L, 86400L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun readDevicePhoneContacts(context: Context): List<DevicePhoneContact> = withContext(Dispatchers.IO) {
        val list = mutableListOf<DevicePhoneContact>()
        try {
            val cursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )
            cursor?.use { c ->
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext() && list.size < 100) {
                    val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else ""
                    val raw = if (numIdx >= 0) c.getString(numIdx).orEmpty() else ""
                    val digits = CountryCodes.normalizeDigits(raw)
                    if (name.isNotBlank() && digits.length >= 7) {
                        val e164 = if (raw.trim().startsWith("+")) "+$digits" else "+1$digits"
                        list += DevicePhoneContact(
                            name = name,
                            rawPhone = raw,
                            normalizedE164 = e164,
                            phoneHash = CryptoManager.sha256Hex(e164)
                        )
                    }
                }
            }
        } catch (_: SecurityException) {
            // Permission not granted
        }
        list.distinctBy { it.normalizedE164 }
    }
}
