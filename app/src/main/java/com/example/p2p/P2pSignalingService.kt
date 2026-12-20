package com.example.p2p

import android.util.Log
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "P2pSignalingService"
private const val DEFAULT_NTFY_BASE = "https://ntfy.sh"

/**
 * Zero-budget cross-network E2EE signaling & transient message delivery relay.
 *
 * Security & Zero-Cost Design:
 * - Every outgoing packet is encrypted with AES-256-GCM before leaving the device.
 * - Relay topics are SHA-256 hashed (`tg2_<hash>`) and ephemeral (no permanent server storage).
 * - Supports a custom self-hosted WebSocket/HTTP signaling server URL configured in Settings.
 * - Deduplicates packet IDs so retries and multi-transport delivery never create duplicate messages.
 */
class P2pSignalingService(
    private val networkMonitor: P2pNetworkMonitor,
    private val onEnvelopeReceived: suspend (P2pEnvelope) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val wsClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val seenPacketIds = Collections.synchronizedSet(linkedSetOf<String>())
    private val activeSockets = Collections.synchronizedList(mutableListOf<WebSocket>())
    private val sessionGeneration = AtomicLong(0L)
    private val pendingDiscoveryWaiters = ConcurrentHashMap<String, MutableList<CompletableDeferred<PeerIdentityCard>>>()

    private var reconnectJob: Job? = null
    private var currentUid: String = ""
    private var currentCard: PeerIdentityCard? = null
    private var currentUsernameLookupKey: String = ""
    private var currentPhoneHashLookupKey: String? = null
    private var myPrivateKeyBase64: String = ""
    private var signalingBaseUrl: String = DEFAULT_NTFY_BASE
    private var customWsUrl: String = ""

    private val _relayConnected = MutableStateFlow(false)
    val relayConnected: StateFlow<Boolean> = _relayConnected.asStateFlow()

    private val _lastRelayError = MutableStateFlow<String?>(null)
    val lastRelayError: StateFlow<String?> = _lastRelayError.asStateFlow()

    fun start(
        myCard: PeerIdentityCard,
        usernameLookupKey: String,
        phoneHashLookupKey: String?,
        customSignalingUrl: String = "",
        myPrivateKeyBase64: String = ""
    ) {
        currentUid = myCard.uid
        currentCard = myCard
        currentUsernameLookupKey = usernameLookupKey
        currentPhoneHashLookupKey = phoneHashLookupKey
        if (myPrivateKeyBase64.isNotBlank()) {
            this.myPrivateKeyBase64 = myPrivateKeyBase64
        }
        customWsUrl = customSignalingUrl.trim()
        signalingBaseUrl = if (customWsUrl.startsWith("http")) customWsUrl.trimEnd('/') else DEFAULT_NTFY_BASE

        reconnectJob?.cancel()
        reconnectJob = null
        val gen = sessionGeneration.incrementAndGet()
        stopSockets()

        val relayTopic = KeystoreCryptoManager.deriveRelayTopic(myCard.uid)
        val topics = buildList {
            add(relayTopic)
            if (usernameLookupKey.isNotBlank()) {
                add(KeystoreCryptoManager.deriveDiscoveryBucketTopic("u:$usernameLookupKey"))
            }
            if (!phoneHashLookupKey.isNullOrBlank()) {
                add(KeystoreCryptoManager.deriveDiscoveryBucketTopic("p:$phoneHashLookupKey"))
            }
        }

        topics.forEach { topic ->
            val isPrimary = topic == relayTopic
            subscribeTopic(topic, since = if (isPrimary) "12h" else "10m", isPrimary = isPrimary, generation = gen)
        }

        scope.launch {
            pollRelayInboxOnce(relayTopic, myCard)
            publishIdentityBeacon(myCard, usernameLookupKey, phoneHashLookupKey)
        }
    }

    fun updateIdentityCard(card: PeerIdentityCard) {
        currentCard = card
    }

    suspend fun catchUpNow() {
        val card = currentCard ?: return
        if (currentUid.isBlank()) return
        val relayTopic = KeystoreCryptoManager.deriveRelayTopic(card.uid)
        pollRelayInboxOnce(relayTopic, card)
    }

    suspend fun publishIdentityBeacon(
        card: PeerIdentityCard,
        usernameLookupKey: String,
        phoneHashLookupKey: String?
    ) {
        val payload = card.toJsonString()
        val ownEnvelope = P2pEnvelope(
            packetId = "beacon_${card.uid}_${System.currentTimeMillis()}",
            type = P2pPacketTypes.DISCOVERY_BEACON,
            senderUid = card.uid,
            senderName = card.displayName,
            senderUsername = card.username,
            senderPublicKey = card.ecdhPublicKey,
            senderLanIp = card.lanIp,
            senderLanPort = card.lanPort,
            targetUid = card.uid,
            payloadJson = payload
        )
        // Publish to username bucket encrypted under username key so peers searching @username can verify & decrypt
        if (usernameLookupKey.isNotBlank()) {
            val uTopic = KeystoreCryptoManager.deriveDiscoveryBucketTopic("u:$usernameLookupKey")
            val uKey = CryptoManager.deriveDirectTopicKey("dir_u_$usernameLookupKey")
            val sealed = CryptoManager.encryptWithKey(ownEnvelope.toJsonString(), uKey)
            postToTopic(uTopic, sealed)
        }
        // Publish to phone hash bucket if discoverable
        if (!phoneHashLookupKey.isNullOrBlank()) {
            val pTopic = KeystoreCryptoManager.deriveDiscoveryBucketTopic("p:$phoneHashLookupKey")
            val pKey = CryptoManager.deriveDirectTopicKey("dir_p_$phoneHashLookupKey")
            val sealed = CryptoManager.encryptWithKey(ownEnvelope.toJsonString(), pKey)
            postToTopic(pTopic, sealed)
        }
    }

    private fun registerWaiter(key: String): CompletableDeferred<PeerIdentityCard> {
        val deferred = CompletableDeferred<PeerIdentityCard>()
        val list = pendingDiscoveryWaiters.getOrPut(key) { Collections.synchronizedList(mutableListOf()) }
        list.add(deferred)
        return deferred
    }

    private fun removeWaiter(key: String, deferred: CompletableDeferred<PeerIdentityCard>) {
        pendingDiscoveryWaiters[key]?.remove(deferred)
    }

    private fun notifyDiscoveryWaiters(card: PeerIdentityCard) {
        val uKey = "u:${card.username.lowercase()}"
        pendingDiscoveryWaiters[uKey]?.let { list ->
            synchronized(list) {
                list.forEach { it.complete(card) }
                list.clear()
            }
        }
        if (card.phoneHash.isNotBlank()) {
            val pKey = "p:${card.phoneHash}"
            pendingDiscoveryWaiters[pKey]?.let { list ->
                synchronized(list) {
                    list.forEach { it.complete(card) }
                    list.clear()
                }
            }
        }
    }

    suspend fun queryRemotePeerByUsername(
        requesterCard: PeerIdentityCard,
        targetUsernameLower: String
    ): PeerIdentityCard? {
        val topic = KeystoreCryptoManager.deriveDiscoveryBucketTopic("u:$targetUsernameLower")
        val key = CryptoManager.deriveDirectTopicKey("dir_u_$targetUsernameLower")
        val waiterKey = "u:$targetUsernameLower"
        val waiter = registerWaiter(waiterKey)
        try {
            val queryEnv = P2pEnvelope(
                packetId = "q_${requesterCard.uid}_${System.currentTimeMillis()}",
                type = P2pPacketTypes.DISCOVERY_QUERY,
                senderUid = requesterCard.uid,
                senderName = requesterCard.displayName,
                senderUsername = requesterCard.username,
                senderPublicKey = requesterCard.ecdhPublicKey,
                senderLanIp = requesterCard.lanIp,
                senderLanPort = requesterCard.lanPort,
                targetUid = targetUsernameLower,
                payloadJson = JSONObject().put("query", targetUsernameLower).put("replyTopic", requesterCard.uid).toString()
            )
            postToTopic(topic, CryptoManager.encryptWithKey(queryEnv.toJsonString(), key))

            // 1. Check historical beacon on the bucket topic right away
            val fromBucket = fetchLatestBeaconFromTopic(topic, key, expectedUsername = targetUsernameLower, expectedPhoneHash = null)
            if (fromBucket != null) return fromBucket

            // 2. Wait briefly for live DISCOVERY_BEACON reply on our personal relayTopic
            return withTimeoutOrNull(2_500L) { waiter.await() }
        } finally {
            removeWaiter(waiterKey, waiter)
        }
    }

    suspend fun queryRemotePeerByPhoneHash(
        requesterCard: PeerIdentityCard,
        phoneHash: String
    ): PeerIdentityCard? {
        val topic = KeystoreCryptoManager.deriveDiscoveryBucketTopic("p:$phoneHash")
        val key = CryptoManager.deriveDirectTopicKey("dir_p_$phoneHash")
        val waiterKey = "p:$phoneHash"
        val waiter = registerWaiter(waiterKey)
        try {
            val queryEnv = P2pEnvelope(
                packetId = "qp_${requesterCard.uid}_${System.currentTimeMillis()}",
                type = P2pPacketTypes.DISCOVERY_QUERY,
                senderUid = requesterCard.uid,
                senderName = requesterCard.displayName,
                senderUsername = requesterCard.username,
                senderPublicKey = requesterCard.ecdhPublicKey,
                senderLanIp = requesterCard.lanIp,
                senderLanPort = requesterCard.lanPort,
                targetUid = phoneHash,
                payloadJson = JSONObject().put("phoneHash", phoneHash).put("replyTopic", requesterCard.uid).toString()
            )
            postToTopic(topic, CryptoManager.encryptWithKey(queryEnv.toJsonString(), key))

            val fromBucket = fetchLatestBeaconFromTopic(topic, key, expectedUsername = null, expectedPhoneHash = phoneHash)
            if (fromBucket != null) return fromBucket

            return withTimeoutOrNull(2_500L) { waiter.await() }
        } finally {
            removeWaiter(waiterKey, waiter)
        }
    }

    suspend fun sendEnvelopeToPeer(
        targetUid: String,
        envelope: P2pEnvelope,
        peerPublicKey: String = ""
    ): Boolean {
        val topic = KeystoreCryptoManager.deriveRelayTopic(targetUid)
        val rawJson = envelope.toJsonString()
        val myPub = currentCard?.ecdhPublicKey.orEmpty()
        val sharedHex = if (peerPublicKey.isNotBlank() && myPrivateKeyBase64.isNotBlank()) {
            KeystoreCryptoManager.deriveSharedSecretHex(myPrivateKeyBase64, peerPublicKey)
        } else null
        val sealed = if (!sharedHex.isNullOrBlank() && myPub.isNotBlank()) {
            CryptoManager.encryptEcdhEnvelope(rawJson, sharedHex, myPub)
                ?: CryptoManager.encryptWithKey(rawJson, CryptoManager.deriveDirectTopicKey(targetUid))
        } else {
            CryptoManager.encryptWithKey(rawJson, CryptoManager.deriveDirectTopicKey(targetUid))
        }
        return postToTopic(topic, sealed)
    }

    private suspend fun pollRelayInboxOnce(relayTopic: String, card: PeerIdentityCard) = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$signalingBaseUrl/$relayTopic/json?poll=1&since=12h")
                .get()
                .build()
            networkMonitor.recordRelayRequest(128L)
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    _lastRelayError.value = "Relay poll HTTP ${resp.code}"
                    return@withContext
                }
                resp.body?.string().orEmpty().lineSequence().forEach { line ->
                    if (line.isNotBlank()) {
                        processEncryptedRelayFrame(line, card)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Relay catch-up poll failed: ${e.message}")
        }
    }

    private suspend fun fetchLatestBeaconFromTopic(
        topic: String,
        key: javax.crypto.spec.SecretKeySpec,
        expectedUsername: String?,
        expectedPhoneHash: String?
    ): PeerIdentityCard? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$signalingBaseUrl/$topic/json?poll=1&since=24h")
                .get()
                .build()
            networkMonitor.recordRelayRequest(256L)
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string().orEmpty()
                var matched: PeerIdentityCard? = null
                body.lineSequence().forEach { line ->
                    if (line.isBlank()) return@forEach
                    val msgText = try {
                        JSONObject(line).optString("message")
                    } catch (_: Exception) {
                        ""
                    }
                    val decrypted = CryptoManager.decryptWithKey(msgText, key) ?: return@forEach
                    val env = P2pEnvelope.fromJson(decrypted) ?: return@forEach
                    if (env.type == P2pPacketTypes.DISCOVERY_BEACON) {
                        val card = PeerIdentityCard.fromJson(env.payloadJson) ?: return@forEach
                        val matchesUser = expectedUsername != null && card.username.equals(expectedUsername, ignoreCase = true)
                        val matchesPhone = expectedPhoneHash != null && card.phoneHash == expectedPhoneHash
                        if ((matchesUser || matchesPhone) && card.uid != currentUid) {
                            matched = card
                        }
                    }
                }
                matched
            }
        } catch (e: Exception) {
            Log.w(TAG, "Discovery poll failed: ${e.message}")
            null
        }
    }

    private suspend fun postToTopic(topic: String, encryptedBody: String): Boolean = withContext(Dispatchers.IO) {
        val bodyBytes = encryptedBody.toByteArray(Charsets.UTF_8)
        for (attempt in 0..1) {
            try {
                val request = Request.Builder()
                    .url("$signalingBaseUrl/$topic")
                    .post(bodyBytes.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .header("Title", "tg")
                    .build()
                networkMonitor.recordRelayRequest(bodyBytes.size.toLong())
                var retryNeeded = false
                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        _lastRelayError.value = null
                        return@withContext true
                    }
                    val code = response.code
                    val errMsg = "Relay returned HTTP $code"
                    _lastRelayError.value = errMsg
                    Log.w(TAG, "$errMsg on topic $topic (attempt=${attempt + 1})")
                    if ((code == 429 || code >= 500) && attempt == 0) {
                        retryNeeded = true
                    } else {
                        return@withContext false
                    }
                }
                if (retryNeeded) {
                    delay(800L)
                }
            } catch (e: Exception) {
                _lastRelayError.value = e.message ?: "Relay network error"
                Log.w(TAG, "Relay publish failed (attempt=${attempt + 1}): ${e.message}")
                if (attempt == 0) {
                    delay(500L)
                } else {
                    return@withContext false
                }
            }
        }
        false
    }

    private fun subscribeTopic(topic: String, since: String, isPrimary: Boolean, generation: Long) {
        val wsBase = if (customWsUrl.startsWith("ws")) {
            customWsUrl.trimEnd('/')
        } else {
            signalingBaseUrl.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        }
        val url = "$wsBase/$topic/ws?since=$since"
        val request = Request.Builder().url(url).build()
        val socket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (generation != sessionGeneration.get()) return
                if (isPrimary) {
                    _relayConnected.value = true
                    _lastRelayError.value = null
                    currentCard?.let { card ->
                        scope.launch { pollRelayInboxOnce(topic, card) }
                    }
                }
                Log.d(TAG, "Subscribed to E2EE relay topic $topic (primary=$isPrimary)")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (generation != sessionGeneration.get()) return
                scope.launch {
                    handleRawWsFrame(text)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (generation != sessionGeneration.get()) return
                if (isPrimary) {
                    _relayConnected.value = false
                    _lastRelayError.value = t.message ?: "Relay socket disconnected"
                    scheduleReconnect()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (generation != sessionGeneration.get()) return
                if (isPrimary) {
                    _relayConnected.value = false
                    if (code != 1000) {
                        scheduleReconnect()
                    }
                }
            }
        })
        activeSockets.add(socket)
    }

    private fun scheduleReconnect() {
        val card = currentCard ?: return
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            delay(5_000L)
            if (currentUid == card.uid) {
                start(
                    myCard = card,
                    usernameLookupKey = currentUsernameLookupKey.ifBlank { card.username.lowercase() },
                    phoneHashLookupKey = currentPhoneHashLookupKey ?: card.phoneHash.takeIf { it.isNotBlank() },
                    customSignalingUrl = customWsUrl
                )
            }
        }
    }

    private suspend fun handleRawWsFrame(frame: String) {
        val card = currentCard ?: return
        processEncryptedRelayFrame(frame, card)
    }

    private suspend fun processEncryptedRelayFrame(frame: String, card: PeerIdentityCard) {
        try {
            val json = JSONObject(frame)
            if (json.optString("event") != "message") return
            val payloadText = json.optString("message")
            if (payloadText.isBlank()) return

            val decrypted: String = if (payloadText.startsWith("TG2:")) {
                val senderPub = CryptoManager.extractTg2SenderPublicKey(payloadText) ?: return
                if (myPrivateKeyBase64.isBlank()) return
                val sharedHex = KeystoreCryptoManager.deriveSharedSecretHex(myPrivateKeyBase64, senderPub) ?: return
                CryptoManager.decryptTg2Envelope(payloadText, sharedHex) ?: return
            } else {
                val candidateKeys = listOfNotNull(
                    CryptoManager.deriveDirectTopicKey(card.uid),
                    if (card.username.isNotBlank()) CryptoManager.deriveDirectTopicKey("dir_u_${card.username.lowercase()}") else null,
                    if (card.phoneHash.isNotBlank()) CryptoManager.deriveDirectTopicKey("dir_p_${card.phoneHash}") else null
                )
                candidateKeys.firstNotNullOfOrNull { k -> CryptoManager.decryptWithKey(payloadText, k) }
                    ?: return
            }

            val envelope = P2pEnvelope.fromJson(decrypted) ?: return
            if (envelope.senderUid == currentUid) return
            if (!markSeen(envelope.packetId)) return

            if (envelope.type == P2pPacketTypes.DISCOVERY_QUERY) {
                // Immediately send our identity card back to the querying peer's relay topic
                val myEnvelope = P2pEnvelope(
                    packetId = "beacon_reply_${card.uid}_${System.currentTimeMillis()}",
                    type = P2pPacketTypes.DISCOVERY_BEACON,
                    senderUid = card.uid,
                    senderName = card.displayName,
                    senderUsername = card.username,
                    senderPublicKey = card.ecdhPublicKey,
                    senderLanIp = card.lanIp,
                    senderLanPort = card.lanPort,
                    targetUid = envelope.senderUid,
                    payloadJson = card.toJsonString()
                )
                sendEnvelopeToPeer(envelope.senderUid, myEnvelope, envelope.senderPublicKey)
                return
            }

            if (envelope.type == P2pPacketTypes.DISCOVERY_BEACON) {
                PeerIdentityCard.fromJson(envelope.payloadJson)?.let { beaconCard ->
                    notifyDiscoveryWaiters(beaconCard)
                }
            }

            networkMonitor.recordMessageReceived(viaP2pDirect = false, bytes = frame.length.toLong())
            onEnvelopeReceived(envelope)
        } catch (_: Exception) {
        }
    }

    fun markSeen(packetId: String): Boolean {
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
        sessionGeneration.incrementAndGet()
        reconnectJob?.cancel()
        reconnectJob = null
        stopSockets()
    }

    private fun stopSockets() {
        synchronized(activeSockets) {
            activeSockets.forEach { ws ->
                try { ws.close(1000, "Stopped") } catch (_: Exception) {}
            }
            activeSockets.clear()
        }
        _relayConnected.value = false
    }
}
