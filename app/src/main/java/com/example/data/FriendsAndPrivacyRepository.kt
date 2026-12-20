package com.example.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.CountryCodes
import com.example.data.local.AccountDao
import com.example.data.local.ContactDao
import com.example.data.local.ContactEntity
import com.example.data.local.FriendRequestDao
import com.example.data.local.FriendRequestEntity
import com.example.data.local.LocalAccountEntity
import com.example.model.PublicProfile
import com.example.p2p.fromCsv
import com.example.p2p.toCsv
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private const val TAG = "FriendsPrivacyRepo"

/**
 * Authoritative backend-backed Friends, Friend Requests, Block Management, and Privacy Enforcement
 * repository using the provisioned named Firestore database (`R.string.firestore_database_id`)
 * mirrored locally in Room for instant offline-first UI.
 */
class FriendsAndPrivacyRepository(
    private val context: Context,
    private val accountDao: AccountDao,
    private val contactDao: ContactDao,
    private val friendRequestDao: FriendRequestDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var incomingListener: ListenerRegistration? = null
    private var outgoingListener: ListenerRegistration? = null
    private var friendshipsListener: ListenerRegistration? = null

    private fun namedDb(): FirebaseFirestore? {
        val dbId = runCatching { context.getString(R.string.firestore_database_id) }.getOrNull().orEmpty()
        if (dbId.isBlank()) return null
        return runCatching { FirebaseFirestore.getInstance(dbId) }.getOrNull()
    }

    private fun currentFirebaseUid(): String? = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()

    fun observeIncomingPending(ownerUid: String): Flow<List<FriendRequestEntity>> =
        friendRequestDao.observePendingIncoming(ownerUid)

    fun observeOutgoingPending(ownerUid: String): Flow<List<FriendRequestEntity>> =
        friendRequestDao.observePendingOutgoing(ownerUid)

    fun observeAllRequests(ownerUid: String): Flow<List<FriendRequestEntity>> =
        friendRequestDao.observeAll(ownerUid)

    /**
     * Canonical deterministic request ID preventing duplicate requests or reciprocal races.
     */
    fun deterministicRequestId(uidA: String, uidB: String): String {
        val pair = listOf(uidA.trim(), uidB.trim()).sorted()
        return "fr_${pair[0]}_${pair[1]}"
    }

    fun startRealtimeSync(localOwnerUid: String) {
        val fbUid = currentFirebaseUid() ?: return
        val db = namedDb() ?: return
        stopRealtimeSync()

        // 1. Incoming friend requests listener
        incomingListener = db.collection("friend_requests")
            .whereEqualTo("receiverUid", fbUid)
            .limit(50)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    Log.w(TAG, "Incoming requests listener error: ${err.message}")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                scope.launch {
                    for (change in snap.documentChanges) {
                        val doc = change.document
                        val status = doc.getString("status") ?: "PENDING"
                        val entity = docToFriendRequest(doc.id, localOwnerUid, "INCOMING", doc.data)
                        val existing = friendRequestDao.getById(doc.id)
                        friendRequestDao.upsert(entity)
                        if (existing == null && status == "PENDING") {
                            postLocalFriendNotification(
                                title = "New Friend Request",
                                body = "${entity.senderName} (${entity.senderQualifiedDisplay.ifBlank { "@${entity.senderUsername}" }}) wants to connect."
                            )
                        }
                        if (status == "ACCEPTED") {
                            contactDao.upsert(
                                ContactEntity(
                                    ownerUid = localOwnerUid,
                                    contactUid = entity.senderUid,
                                    username = entity.senderUsername,
                                    displayName = entity.senderName,
                                    phoneMasked = entity.senderQualifiedDisplay,
                                    avatarColorHex = entity.senderAvatarColorHex,
                                    togetherNumber = entity.senderTogetherNumber,
                                    togetherCountryIso = entity.senderCountryIso,
                                    togetherCountryDialCode = entity.senderCountryDialCode,
                                    togetherQualifiedNumber = CountryCodes.buildRegistryKey(entity.senderCountryIso, entity.senderTogetherNumber),
                                    friendshipStatus = "FRIEND"
                                )
                            )
                        }
                    }
                }
            }

        // 2. Outgoing friend requests listener
        outgoingListener = db.collection("friend_requests")
            .whereEqualTo("senderUid", fbUid)
            .limit(50)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    Log.w(TAG, "Outgoing requests listener error: ${err.message}")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                scope.launch {
                    for (doc in snap.documents) {
                        val entity = docToFriendRequest(doc.id, localOwnerUid, "OUTGOING", doc.data)
                        friendRequestDao.upsert(entity)
                        if (entity.status == "ACCEPTED") {
                            contactDao.upsert(
                                ContactEntity(
                                    ownerUid = localOwnerUid,
                                    contactUid = entity.receiverUid,
                                    username = entity.receiverUsername,
                                    displayName = entity.receiverName.ifBlank { entity.receiverUsername },
                                    phoneMasked = entity.receiverQualifiedDisplay,
                                    togetherNumber = entity.receiverTogetherNumber,
                                    togetherQualifiedNumber = entity.receiverQualifiedDisplay,
                                    friendshipStatus = "FRIEND"
                                )
                            )
                        }
                    }
                }
            }

        // 3. Accepted friendships mirror listener
        friendshipsListener = db.collection("users")
            .document(fbUid)
            .collection("contacts")
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    Log.w(TAG, "Friendships listener error: ${err.message}")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                scope.launch {
                    for (change in snap.documentChanges) {
                        val doc = change.document
                        val friendUid = doc.getString("contactUid") ?: doc.id
                        if (change.type == com.google.firebase.firestore.DocumentChange.Type.REMOVED) {
                            contactDao.delete(localOwnerUid, friendUid)
                        } else {
                            val existing = contactDao.getContact(localOwnerUid, friendUid)
                            contactDao.upsert(
                                ContactEntity(
                                    ownerUid = localOwnerUid,
                                    contactUid = friendUid,
                                    username = doc.getString("username") ?: existing?.username.orEmpty(),
                                    displayName = doc.getString("displayName") ?: existing?.displayName.orEmpty(),
                                    phoneMasked = doc.getString("phoneLabel") ?: existing?.phoneMasked.orEmpty(),
                                    avatarColorHex = doc.getString("avatarColorHex") ?: existing?.avatarColorHex ?: "#14B8A6",
                                    favorite = doc.getBoolean("favorite") ?: existing?.favorite ?: false,
                                    togetherNumber = existing?.togetherNumber.orEmpty(),
                                    togetherQualifiedNumber = existing?.togetherQualifiedNumber.orEmpty(),
                                    friendshipStatus = "FRIEND",
                                    ecdhPublicKey = existing?.ecdhPublicKey.orEmpty(),
                                    peerIp = existing?.peerIp.orEmpty(),
                                    peerPort = existing?.peerPort ?: 0,
                                    online = existing?.online ?: false
                                )
                            )
                        }
                    }
                }
            }
    }

    fun stopRealtimeSync() {
        incomingListener?.remove()
        incomingListener = null
        outgoingListener?.remove()
        outgoingListener = null
        friendshipsListener?.remove()
        friendshipsListener = null
    }

    /**
     * Validates and sends a real Together Number-based friend request.
     * Prevents self-requests, duplicate pending/accepted requests, blocked users,
     * and enforces the receiver's `whoCanFriendRequest` privacy setting.
     */
    suspend fun sendFriendRequest(
        localOwnerUid: String,
        targetProfile: PublicProfile
    ): Result<FriendRequestEntity> {
        val me = accountDao.getAccount(localOwnerUid)
            ?: return Result.failure(IllegalStateException("Account not found."))
        val myFbUid = currentFirebaseUid() ?: localOwnerUid
        val targetUid = targetProfile.userId.trim()

        if (targetUid.isBlank()) {
            return Result.failure(IllegalArgumentException("Invalid recipient profile."))
        }
        if (targetUid == localOwnerUid || targetUid == myFbUid) {
            return Result.failure(IllegalArgumentException("You cannot send a friend request to yourself."))
        }
        val myBlocked = me.blockedUidsCsv.fromCsv()
        if (targetUid in myBlocked) {
            return Result.failure(IllegalStateException("Unblock this user before sending a friend request."))
        }
        val existingFriend = contactDao.getContact(localOwnerUid, targetUid)
        if (existingFriend != null && existingFriend.friendshipStatus == "FRIEND" && !existingFriend.blocked) {
            return Result.failure(IllegalStateException("${targetProfile.displayName} is already in your friends list."))
        }
        val existingReq = friendRequestDao.findBetweenUsers(localOwnerUid, myFbUid, targetUid)
            ?: friendRequestDao.findBetweenUsers(localOwnerUid, localOwnerUid, targetUid)
        if (existingReq != null && existingReq.status == "PENDING") {
            return Result.failure(
                IllegalStateException(
                    if (existingReq.direction == "OUTGOING") "Friend request already sent."
                    else "This user already sent you a friend request — check Incoming Requests!"
                )
            )
        }
        if (targetProfile.whoCanFriendRequest.equals("NOBODY", ignoreCase = true)) {
            return Result.failure(IllegalStateException("This user's privacy settings do not allow friend requests."))
        }

        val myCountry = CountryCodes.findByIsoOrDial(me.togetherCountryIso, me.togetherCountryDialCode)
        val myQualifiedDisplay = if (me.togetherNumber.length == 10) {
            CountryCodes.formatQualified(myCountry.iso, myCountry.dialCode, me.togetherNumber)
        } else "@${me.username}"
        val targetIso = targetProfile.togetherCountryIso.ifBlank { "PK" }
        val targetDial = targetProfile.togetherCountryDialCode.ifBlank { CountryCodes.findByIso(targetIso)?.dialCode ?: "+92" }
        val targetQualifiedDisplay = if (targetProfile.togetherNumber.length == 10) {
            CountryCodes.formatQualified(targetIso, targetDial, targetProfile.togetherNumber)
        } else "@${targetProfile.username}"

        val reqId = deterministicRequestId(myFbUid, targetUid)
        val now = System.currentTimeMillis()
        val entity = FriendRequestEntity(
            requestId = reqId,
            ownerUid = localOwnerUid,
            senderUid = myFbUid,
            senderName = me.displayName,
            senderUsername = me.username,
            senderTogetherNumber = me.togetherNumber,
            senderCountryIso = myCountry.iso,
            senderCountryDialCode = myCountry.dialCode,
            senderQualifiedDisplay = myQualifiedDisplay,
            senderAvatarColorHex = me.avatarColorHex,
            receiverUid = targetUid,
            receiverName = targetProfile.displayName,
            receiverUsername = targetProfile.username,
            receiverTogetherNumber = targetProfile.togetherNumber,
            receiverQualifiedDisplay = targetQualifiedDisplay,
            status = "PENDING",
            direction = "OUTGOING",
            createdAtMs = now,
            updatedAtMs = now
        )

        val db = namedDb()
        if (db != null && currentFirebaseUid() != null) {
            val remoteResult = runCatching {
                val payload = hashMapOf<String, Any>(
                    "requestId" to reqId,
                    "senderUid" to myFbUid,
                    "senderName" to me.displayName.take(60),
                    "senderUsername" to me.username.take(30),
                    "senderTogetherNumber" to me.togetherNumber.take(10),
                    "senderCountryIso" to myCountry.iso,
                    "senderCountryDialCode" to myCountry.dialCode,
                    "senderQualifiedDisplay" to myQualifiedDisplay.take(32),
                    "senderAvatarColorHex" to me.avatarColorHex.ifBlank { "#6366F1" }.take(12),
                    "receiverUid" to targetUid,
                    "receiverName" to targetProfile.displayName.take(60),
                    "receiverUsername" to targetProfile.username.take(30),
                    "receiverTogetherNumber" to targetProfile.togetherNumber.take(10),
                    "receiverQualifiedDisplay" to targetQualifiedDisplay.take(32),
                    "status" to "PENDING",
                    "participants" to listOf(myFbUid, targetUid).sorted(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection("friend_requests")
                    .document(reqId)
                    .set(payload, SetOptions.merge())
                    .await()
            }
            if (remoteResult.isFailure) {
                val errMsg = remoteResult.exceptionOrNull()?.localizedMessage ?: "Friend request blocked by privacy rules or network error."
                return Result.failure(IllegalStateException(errMsg))
            }
        }

        friendRequestDao.upsert(entity)
        return Result.success(entity)
    }

    suspend fun acceptFriendRequest(localOwnerUid: String, request: FriendRequestEntity): Result<Unit> {
        val now = System.currentTimeMillis()
        val me = accountDao.getAccount(localOwnerUid) ?: return Result.failure(IllegalStateException("Account missing."))
        val myFbUid = currentFirebaseUid() ?: localOwnerUid
        val friendUid = if (request.senderUid == myFbUid || request.senderUid == localOwnerUid) {
            request.receiverUid
        } else {
            request.senderUid
        }

        val db = namedDb()
        if (db != null && currentFirebaseUid() != null) {
            val remoteErr = runCatching {
                val batch = db.batch()
                val reqRef = db.collection("friend_requests").document(request.requestId)
                batch.update(reqRef, mapOf("status" to "ACCEPTED", "updatedAt" to FieldValue.serverTimestamp()))

                val myContactRef = db.collection("users").document(myFbUid).collection("contacts").document(friendUid)
                batch.set(
                    myContactRef,
                    hashMapOf(
                        "userId" to myFbUid,
                        "contactUid" to friendUid,
                        "displayName" to request.senderName.ifBlank { request.senderUsername }.take(60),
                        "username" to request.senderUsername.ifBlank { "friend" }.take(30),
                        "phoneLabel" to request.senderQualifiedDisplay.take(30),
                        "avatarColorHex" to request.senderAvatarColorHex.ifBlank { "#14B8A6" }.take(12),
                        "favorite" to false,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                batch.commit().await()
            }
            if (remoteErr.isFailure) {
                return Result.failure(remoteErr.exceptionOrNull() ?: IllegalStateException("Could not accept request."))
            }
        }

        friendRequestDao.updateStatus(request.requestId, "ACCEPTED", now)
        contactDao.upsert(
            ContactEntity(
                ownerUid = localOwnerUid,
                contactUid = friendUid,
                username = request.senderUsername.ifBlank { "friend" },
                displayName = request.senderName.ifBlank { request.senderUsername },
                phoneMasked = request.senderQualifiedDisplay,
                avatarColorHex = request.senderAvatarColorHex.ifBlank { "#14B8A6" },
                togetherNumber = request.senderTogetherNumber,
                togetherCountryIso = request.senderCountryIso,
                togetherCountryDialCode = request.senderCountryDialCode,
                togetherQualifiedNumber = CountryCodes.buildRegistryKey(request.senderCountryIso, request.senderTogetherNumber),
                friendshipStatus = "FRIEND",
                updatedAtMs = now
            )
        )
        return Result.success(Unit)
    }

    suspend fun respondToFriendRequest(
        localOwnerUid: String,
        request: FriendRequestEntity,
        newStatus: String // REJECTED, IGNORED, BLOCKED, CANCELLED
    ): Result<Unit> {
        val db = namedDb()
        if (db != null && currentFirebaseUid() != null) {
            runCatching {
                db.collection("friend_requests")
                    .document(request.requestId)
                    .update(mapOf("status" to newStatus, "updatedAt" to FieldValue.serverTimestamp()))
                    .await()
            }
        }
        friendRequestDao.updateStatus(request.requestId, newStatus)
        if (newStatus == "BLOCKED") {
            val targetUid = if (request.direction == "INCOMING") request.senderUid else request.receiverUid
            setBlockedState(localOwnerUid, targetUid, blocked = true)
        }
        return Result.success(Unit)
    }

    suspend fun removeFriend(localOwnerUid: String, friendUid: String): Result<Unit> {
        val fbUid = currentFirebaseUid()
        val db = namedDb()
        if (db != null && fbUid != null) {
            runCatching {
                db.collection("users").document(fbUid).collection("contacts").document(friendUid).delete().await()
            }
            val reqId = deterministicRequestId(fbUid, friendUid)
            runCatching {
                db.collection("friend_requests").document(reqId).delete().await()
            }
        }
        contactDao.delete(localOwnerUid, friendUid)
        friendRequestDao.findBetweenUsers(localOwnerUid, localOwnerUid, friendUid)?.let {
            friendRequestDao.deleteById(it.requestId)
        }
        if (fbUid != null) {
            friendRequestDao.findBetweenUsers(localOwnerUid, fbUid, friendUid)?.let {
                friendRequestDao.deleteById(it.requestId)
            }
        }
        return Result.success(Unit)
    }

    suspend fun setBlockedState(localOwnerUid: String, targetUid: String, blocked: Boolean): Result<Unit> {
        val me = accountDao.getAccount(localOwnerUid) ?: return Result.failure(IllegalStateException("Account missing."))
        val updatedList = me.blockedUidsCsv.fromCsv().toMutableList()
        if (blocked) {
            if (targetUid !in updatedList) updatedList.add(targetUid)
        } else {
            updatedList.remove(targetUid)
        }
        accountDao.upsert(me.copy(blockedUidsCsv = updatedList.toCsv(), updatedAtMs = System.currentTimeMillis()))
        contactDao.getContact(localOwnerUid, targetUid)?.let { existing ->
            contactDao.upsert(existing.copy(blocked = blocked, updatedAtMs = System.currentTimeMillis()))
        }
        val fbUid = currentFirebaseUid()
        val db = namedDb()
        if (db != null && fbUid != null) {
            runCatching {
                db.collection("users").document(fbUid).update(
                    mapOf("blockedUids" to updatedList, "updatedAt" to FieldValue.serverTimestamp())
                ).await()
            }
        }
        return Result.success(Unit)
    }

    /**
     * Persists all 8 privacy controls to Room AND Firestore (`users/{uid}` + `public_directory/{uid}`)
     * so backend security rules strictly enforce them.
     */
    suspend fun syncPrivacySettingsToBackend(account: LocalAccountEntity) {
        val fbUid = currentFirebaseUid() ?: return
        val db = namedDb() ?: return
        runCatching {
            db.collection("users").document(fbUid).set(
                hashMapOf(
                    "lastSeenVisibility" to account.lastSeenVisibility,
                    "whoCanMessage" to account.whoCanMessage,
                    "whoCanFriendRequest" to account.whoCanFriendRequest,
                    "whoCanViewProfile" to account.whoCanViewProfile,
                    "onlineStatusVisibility" to account.onlineStatusVisibility,
                    "whoCanCall" to account.whoCanCall,
                    "whoCanViewPosts" to account.whoCanViewPosts,
                    "whoCanDiscoverAccount" to account.whoCanDiscoverAccount,
                    "readReceiptsEnabled" to account.readReceiptsEnabled,
                    "blockedUids" to account.blockedUidsCsv.fromCsv(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
        }.onFailure { Log.w(TAG, "Failed syncing private privacy settings: ${it.message}") }

        runCatching {
            db.collection("public_directory").document(fbUid).set(
                hashMapOf(
                    "lastSeenVisibility" to account.lastSeenVisibility,
                    "whoCanMessage" to account.whoCanMessage,
                    "whoCanFriendRequest" to account.whoCanFriendRequest,
                    "whoCanViewProfile" to account.whoCanViewProfile,
                    "onlineStatusVisibility" to account.onlineStatusVisibility,
                    "whoCanCall" to account.whoCanCall,
                    "whoCanViewPosts" to account.whoCanViewPosts,
                    "whoCanDiscoverAccount" to account.whoCanDiscoverAccount,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
        }.onFailure { Log.w(TAG, "Failed syncing public privacy metadata: ${it.message}") }
    }

    private fun docToFriendRequest(
        id: String,
        ownerUid: String,
        direction: String,
        data: Map<String, Any>?
    ): FriendRequestEntity {
        val map = data.orEmpty()
        val iso = (map["senderCountryIso"] as? String).orEmpty().ifBlank { "PK" }
        val dial = (map["senderCountryDialCode"] as? String).orEmpty().ifBlank { CountryCodes.findByIso(iso)?.dialCode ?: "+92" }
        val num = (map["senderTogetherNumber"] as? String).orEmpty()
        val display = (map["senderQualifiedDisplay"] as? String).orEmpty().ifBlank {
            if (num.length == 10) CountryCodes.formatQualified(iso, dial, num) else ""
        }
        return FriendRequestEntity(
            requestId = id,
            ownerUid = ownerUid,
            senderUid = (map["senderUid"] as? String).orEmpty(),
            senderName = (map["senderName"] as? String).orEmpty().ifBlank { "TOGETHER User" },
            senderUsername = (map["senderUsername"] as? String).orEmpty(),
            senderTogetherNumber = num,
            senderCountryIso = iso,
            senderCountryDialCode = dial,
            senderQualifiedDisplay = display,
            senderAvatarColorHex = (map["senderAvatarColorHex"] as? String).orEmpty().ifBlank { "#6366F1" },
            receiverUid = (map["receiverUid"] as? String).orEmpty(),
            receiverName = (map["receiverName"] as? String).orEmpty(),
            receiverUsername = (map["receiverUsername"] as? String).orEmpty(),
            receiverTogetherNumber = (map["receiverTogetherNumber"] as? String).orEmpty(),
            receiverQualifiedDisplay = (map["receiverQualifiedDisplay"] as? String).orEmpty(),
            status = (map["status"] as? String).orEmpty().ifBlank { "PENDING" },
            direction = direction,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    private fun postLocalFriendNotification(title: String, body: String) {
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channelId = "together_friends"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(channelId, "Friend Requests", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                502,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pending)
                .build()
            manager.notify((System.currentTimeMillis() % 90_000 + 10_000).toInt(), notification)
        }
    }
}
