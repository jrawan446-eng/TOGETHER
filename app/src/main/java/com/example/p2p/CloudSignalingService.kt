package com.example.p2p

import android.content.Context
import android.util.Log
import com.example.R
import com.example.core.CountryCodes
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Collections

private const val TAG = "CloudSignalingService"

/**
 * Global internet-first cloud signaling & directory transport backed by the provisioned named
 * Firebase Firestore database (`R.string.firestore_database_id`).
 *
 * Works worldwide across different networks (Wi-Fi, 4G/5G, cellular NATs, different countries)
 * without requiring shared Wi-Fi, hotspot, or LAN IP reachability.
 *
 * Security design:
 * - Requires an active authenticated Firebase Auth user (`request.auth != null`).
 * - Outgoing envelopes are encrypted end-to-end (ECDH / AES-256-GCM) when peer keys are available.
 * - Recipients can read/delete only their own `cloud_inbox/{uid}/packets` inbox; senders can
 *   create packets addressed strictly with `senderUid == request.auth.uid`.
 * - Direct WebRTC P2P remains the preferred low-latency media/data path; this service carries
 *   reliable cross-network signaling (SDP/ICE), discovery, and offline/cross-country fallback chat.
 */
class CloudSignalingService(
    context: Context,
    private val onEnvelopeReceived: suspend (P2pEnvelope) -> Unit
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var inboxListener: ListenerRegistration? = null
    private var activeFirebaseUid: String = ""
    private var activeLocalUid: String = ""
    private var myCard: PeerIdentityCard? = null
    private var myPrivateKeyBase64: String = ""
    private val seenPacketIds = Collections.synchronizedSet(linkedSetOf<String>())

    private val _cloudConnected = MutableStateFlow(false)
    val cloudConnected: StateFlow<Boolean> = _cloudConnected.asStateFlow()

    private val _lastCloudError = MutableStateFlow<String?>(null)
    val lastCloudError: StateFlow<String?> = _lastCloudError.asStateFlow()

    private fun namedDb(): FirebaseFirestore? {
        val dbId = runCatching { appContext.getString(R.string.firestore_database_id) }.getOrNull().orEmpty()
        if (dbId.isBlank()) return null
        return runCatching { FirebaseFirestore.getInstance(dbId) }.getOrNull()
    }

    private fun currentFirebaseUser() = runCatching { Firebase.auth.currentUser }.getOrNull()

    fun start(
        localUid: String,
        card: PeerIdentityCard,
        myPrivateKeyBase64: String
    ) {
        this.activeLocalUid = localUid
        this.myCard = card
        if (myPrivateKeyBase64.isNotBlank()) {
            this.myPrivateKeyBase64 = myPrivateKeyBase64
        }
        val fbUser = currentFirebaseUser()
        if (fbUser == null) {
            _cloudConnected.value = false
            _lastCloudError.value = "Sign in with Google to enable global cloud delivery."
            return
        }
        val db = namedDb() ?: run {
            _cloudConnected.value = false
            _lastCloudError.value = "Cloud database configuration missing."
            return
        }

        if (activeFirebaseUid == fbUser.uid && inboxListener != null) {
            scope.launch { publishPublicDirectoryEntry(db, fbUser.uid, card) }
            return
        }

        stop()
        activeFirebaseUid = fbUser.uid
        scope.launch { publishPublicDirectoryEntry(db, fbUser.uid, card) }

        val inboxRef = db.collection("cloud_inbox")
            .document(fbUser.uid)
            .collection("packets")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limit(50)

        inboxListener = inboxRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                _cloudConnected.value = false
                _lastCloudError.value = error.localizedMessage ?: "Cloud signaling listener error"
                Log.w(TAG, "Cloud inbox listener error", error)
                return@addSnapshotListener
            }
            _cloudConnected.value = true
            _lastCloudError.value = null
            if (snapshot == null) return@addSnapshotListener

            for (change in snapshot.documentChanges) {
                if (change.type == DocumentChange.Type.ADDED) {
                    val doc = change.document
                    scope.launch {
                        handleIncomingPacketDoc(
                            db = db,
                            ownerUid = fbUser.uid,
                            packetDocId = doc.id,
                            ciphertext = doc.getString("ciphertext").orEmpty(),
                            senderUid = doc.getString("senderUid").orEmpty(),
                            packetType = doc.getString("packetType").orEmpty()
                        )
                    }
                }
            }
        }
    }

    fun updateIdentityCard(card: PeerIdentityCard) {
        this.myCard = card
        val fbUid = currentFirebaseUser()?.uid ?: return
        val db = namedDb() ?: return
        scope.launch { publishPublicDirectoryEntry(db, fbUid, card) }
    }

    suspend fun publishPublicDirectoryEntry(
        db: FirebaseFirestore? = namedDb(),
        firebaseUid: String = currentFirebaseUser()?.uid.orEmpty(),
        card: PeerIdentityCard? = myCard
    ) {
        if (db == null || firebaseUid.isBlank() || card == null) return
        val cleanNum = card.togetherNumber.filter(Char::isDigit).take(10)
        val iso = card.togetherCountryIso.ifBlank { "PK" }.uppercase()
        val dial = card.togetherCountryDialCode.ifBlank { CountryCodes.findByIso(iso)?.dialCode ?: "+92" }
        val qualifiedKey = if (cleanNum.length == 10) CountryCodes.buildRegistryKey(iso, cleanNum) else ""
        val payload = hashMapOf<String, Any>(
            "userId" to firebaseUid,
            "username" to card.username.take(30),
            "usernameLower" to card.username.lowercase().take(30),
            "displayName" to card.displayName.ifBlank { card.username }.take(60),
            "statusText" to card.bio.take(140),
            "online" to card.online,
            "lastSeenVisibility" to "EVERYONE",
            "avatarColorHex" to card.avatarColorHex.ifBlank { "#6366F1" }.take(12),
            "phoneHash" to card.phoneHash.take(64),
            "phoneMasked" to if (cleanNum.length == 10) {
                CountryCodes.formatQualified(iso, dial, cleanNum).take(32)
            } else {
                card.phoneMasked.take(24)
            },
            "discoverableByPhone" to true,
            "togetherNumber" to cleanNum,
            "togetherCountryIso" to iso,
            "togetherCountryDialCode" to dial,
            "togetherQualifiedKey" to qualifiedKey,
            "togetherNumberCategory" to card.togetherNumberCategory.ifBlank { "FREE" },
            "ecdhPublicKey" to card.ecdhPublicKey,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        runCatching {
            db.collection("public_directory")
                .document(firebaseUid)
                .set(payload, SetOptions.merge())
                .await()
        }.onFailure { err ->
            Log.w(TAG, "Failed publishing public directory profile: ${err.message}")
        }
    }

    /**
     * Searches global users worldwide via Firestore `public_directory` by:
     *  - country-qualified Together Number (`PK_1112223333` / `PK +92 | 1112223333`)
     *  - 10-digit Together Number
     *  - username
     */
    suspend fun searchGlobalDirectory(rawQuery: String): List<PeerIdentityCard> {
        val db = namedDb() ?: return emptyList()
        val fbUid = currentFirebaseUser()?.uid ?: return emptyList()
        val q = rawQuery.trim()
        if (q.isBlank()) return emptyList()
        val found = linkedMapOf<String, PeerIdentityCard>()

        val parsed = CountryCodes.parseQualifiedInput(q)
        val digits = q.filter(Char::isDigit)
        val userLower = q.removePrefix("@").removePrefix("#").lowercase()

        runCatching {
            if (parsed != null && parsed.digits.length == 10) {
                val snap = db.collection("public_directory")
                    .whereEqualTo("togetherQualifiedKey", parsed.registryKey)
                    .limit(10)
                    .get()
                    .await()
                snap.documents.forEach { doc ->
                    docToPeerCard(doc, fbUid)?.let { found[it.uid] = it }
                }
            }
            if (digits.length == 10) {
                val snap = db.collection("public_directory")
                    .whereEqualTo("togetherNumber", digits)
                    .limit(10)
                    .get()
                    .await()
                snap.documents.forEach { doc ->
                    docToPeerCard(doc, fbUid)?.let { found[it.uid] = it }
                }
            }
            if (userLower.length >= 2 && userLower.any(Char::isLetter)) {
                val snap = db.collection("public_directory")
                    .whereEqualTo("usernameLower", userLower)
                    .limit(10)
                    .get()
                    .await()
                snap.documents.forEach { doc ->
                    docToPeerCard(doc, fbUid)?.let { found[it.uid] = it }
                }
            }
        }.onFailure { err ->
            _lastCloudError.value = err.localizedMessage
            Log.w(TAG, "Global directory query failed: ${err.message}")
        }
        return found.values.toList()
    }

    /**
     * Dispatches an encrypted envelope directly to the peer's Firestore `cloud_inbox/{targetUid}/packets`
     * queue so delivery works globally even if sender and receiver are on completely different
     * networks or carriers (e.g., Pakistan mobile data ↔ UK broadband).
     */
    suspend fun sendEnvelopeToPeer(
        targetUid: String,
        envelope: P2pEnvelope,
        peerPublicKey: String = ""
    ): Boolean {
        val fbUser = currentFirebaseUser() ?: return false
        val db = namedDb() ?: return false
        if (targetUid.isBlank() || targetUid.startsWith("local_")) return false
        val safeDocId = envelope.packetId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        if (safeDocId.isBlank()) return false

        val rawJson = envelope.toJsonString()
        val myPub = myCard?.ecdhPublicKey.orEmpty()
        val sharedHex = if (peerPublicKey.isNotBlank() && myPrivateKeyBase64.isNotBlank()) {
            KeystoreCryptoManager.deriveSharedSecretHex(myPrivateKeyBase64, peerPublicKey)
        } else null
        val sealed = if (!sharedHex.isNullOrBlank() && myPub.isNotBlank()) {
            CryptoManager.encryptEcdhEnvelope(rawJson, sharedHex, myPub)
                ?: CryptoManager.encryptWithKey(rawJson, CryptoManager.deriveDirectTopicKey(targetUid))
        } else {
            CryptoManager.encryptWithKey(rawJson, CryptoManager.deriveDirectTopicKey(targetUid))
        }

        return runCatching {
            val packetMap = hashMapOf<String, Any>(
                "packetId" to safeDocId,
                "senderUid" to fbUser.uid,
                "targetUid" to targetUid,
                "packetType" to envelope.type.take(40),
                "ciphertext" to sealed,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("cloud_inbox")
                .document(targetUid)
                .collection("packets")
                .document(safeDocId)
                .set(packetMap)
                .await()
            _cloudConnected.value = true
            _lastCloudError.value = null
            true
        }.onFailure { err ->
            _lastCloudError.value = err.localizedMessage ?: "Cloud send failed"
            Log.w(TAG, "Cloud inbox send failed for $targetUid: ${err.message}")
        }.getOrDefault(false)
    }

    private suspend fun handleIncomingPacketDoc(
        db: FirebaseFirestore,
        ownerUid: String,
        packetDocId: String,
        ciphertext: String,
        senderUid: String,
        packetType: String
    ) {
        if (ciphertext.isBlank() || senderUid == ownerUid) return
        val decrypted: String = if (ciphertext.startsWith("TG2:")) {
            val senderPub = CryptoManager.extractTg2SenderPublicKey(ciphertext) ?: return
            if (myPrivateKeyBase64.isBlank()) return
            val sharedHex = KeystoreCryptoManager.deriveSharedSecretHex(myPrivateKeyBase64, senderPub) ?: return
            CryptoManager.decryptTg2Envelope(ciphertext, sharedHex) ?: return
        } else {
            val candidateKeys = listOfNotNull(
                CryptoManager.deriveDirectTopicKey(ownerUid),
                activeLocalUid.takeIf { it.isNotBlank() && it != ownerUid }?.let { CryptoManager.deriveDirectTopicKey(it) }
            )
            candidateKeys.firstNotNullOfOrNull { k -> CryptoManager.decryptWithKey(ciphertext, k) }
                ?: return
        }

        val envelope = P2pEnvelope.fromJson(decrypted) ?: return
        if (envelope.senderUid == ownerUid || envelope.senderUid == activeLocalUid) return
        val allowDuplicate = packetType in setOf(P2pPacketTypes.RTC_OFFER, P2pPacketTypes.RTC_ANSWER, P2pPacketTypes.RTC_ICE)
        if (!markSeen(envelope.packetId) && !allowDuplicate) {
            runCatching {
                db.collection("cloud_inbox").document(ownerUid).collection("packets").document(packetDocId).delete().await()
            }
            return
        }

        onEnvelopeReceived(envelope)

        // Delete transient cloud signaling packet once safely persisted/processed on device
        runCatching {
            db.collection("cloud_inbox")
                .document(ownerUid)
                .collection("packets")
                .document(packetDocId)
                .delete()
                .await()
        }
    }

    private fun docToPeerCard(
        doc: com.google.firebase.firestore.DocumentSnapshot,
        myUid: String
    ): PeerIdentityCard? {
        val uid = doc.getString("userId")?.ifBlank { doc.id } ?: doc.id
        if (uid == myUid) return null
        val username = doc.getString("username").orEmpty()
        if (username.isBlank()) return null
        val iso = doc.getString("togetherCountryIso").orEmpty().ifBlank { "PK" }
        val dial = doc.getString("togetherCountryDialCode").orEmpty()
            .ifBlank { CountryCodes.findByIso(iso)?.dialCode ?: "+92" }
        return PeerIdentityCard(
            uid = uid,
            username = username,
            displayName = doc.getString("displayName").orEmpty().ifBlank { username },
            phoneHash = doc.getString("phoneHash").orEmpty(),
            phoneMasked = doc.getString("phoneMasked").orEmpty(),
            bio = doc.getString("statusText").orEmpty(),
            avatarColorHex = doc.getString("avatarColorHex").orEmpty().ifBlank { "#6366F1" },
            ecdhPublicKey = doc.getString("ecdhPublicKey").orEmpty(),
            online = doc.getBoolean("online") ?: false,
            togetherNumber = doc.getString("togetherNumber").orEmpty(),
            togetherNumberCategory = doc.getString("togetherNumberCategory").orEmpty().ifBlank { "FREE" },
            togetherCountryIso = iso,
            togetherCountryDialCode = dial
        )
    }

    private fun markSeen(packetId: String): Boolean {
        if (packetId.isBlank()) return false
        synchronized(seenPacketIds) {
            if (packetId in seenPacketIds) return false
            seenPacketIds.add(packetId)
            if (seenPacketIds.size > 1500) {
                val first = seenPacketIds.firstOrNull()
                if (first != null) seenPacketIds.remove(first)
            }
            return true
        }
    }

    fun stop() {
        inboxListener?.remove()
        inboxListener = null
        activeFirebaseUid = ""
        _cloudConnected.value = false
    }
}
