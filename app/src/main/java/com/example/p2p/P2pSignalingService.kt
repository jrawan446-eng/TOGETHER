package com.example.p2p

import android.util.Log
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.TimeUnit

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
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val seenPacketIds = Collections.synchronizedSet(linkedSetOf<String>())
    private val activeSockets = mutableListOf<WebSocket>()
    private var reconnectJob: Job? = null
    private var currentUid: String = ""
    private var currentCard: PeerIdentityCard? = null
    private var myPrivateKeyBase64: String = ""
    private var signalingBaseUrl: String = DEFAULT_NTFY_BASE
    private var customWsUrl: String = ""

    private val _relayConnected = MutableStateFlow(false)
    val relayConnected: StateFlow<Boolean> = _relayConnected.asStateFlow()

    fun start(
        myCard: PeerIdentityCard,
        usernameLookupKey: String,
        phoneHashLookupKey: String?,
        customSignalingUrl: String = "",
        myPrivateKeyBase64: String = ""
    ) {
        currentUid = myCard.uid
        currentCard = myCard
        if (myPrivateKeyBase64.isNotBlank()) {
            this.myPrivateKeyBase64 = myPrivateKeyBase64
        }
        customWsUrl = customSignalingUrl.trim()
        signalingBaseUrl = if (customWsUrl.startsWith("http")) customWsUrl.trimEnd('/') else DEFAULT_NTFY_BASE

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
            subscribeTopic(topic, since = if (topic == relayTopic) "12h" else "10m")
        }

        scope.launch {
            pollRelayInboxOnce(relayTopic, myCard)
            publishIdentityBeacon(myCard, usernameLookupKey, phoneHashLookupKey)
        }
    }

    fun updateIdentityCard(card: PeerIdentityCard) {
        currentCard = card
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

    suspend fun queryRemotePeerByUsername(
        requesterCard: PeerIdentityCard,
        targetUsernameLower: String
    ): PeerIdentityCard? {
        val topic = KeystoreCryptoManager.deriveDiscoveryBucketTopic("u:$targetUsernameLower")
        val key = CryptoManager.deriveDirectTopicKey("dir_u_$targetUsernameLower")
        // Send live DISCOVERY_QUERY so an online phone with that username immediately responds
        val queryEnv = P2pEnvelope(
            packetId = "q_${requesterCard.uid}_${System.currentTimeMillis()}",
            type = P2pPacketTypes.DISCOVERY_QUERY,
            senderUid = requesterCard.uid,
            senderName = requesterCard.displayName,
            senderUsername = requesterCard.username,
            senderPublicKey = requesterCard.ecdhPublicKey,
            targetUid = targetUsernameLower,
            payloadJson = JSONObject().put("query", targetUsernameLower).put("replyTopic", requesterCard.uid).toString()
        )
        postToTopic(topic, CryptoManager.encryptWithKey(queryEnv.toJsonString(), key))
        return fetchLatestBeaconFromTopic(topic, key, expectedUsername = targetUsernameLower, expectedPhoneHash = null)
    }

    suspend fun queryRemotePeerByPhoneHash(
        requesterCard: PeerIdentityCard,
        phoneHash: String
    ): PeerIdentityCard? {
        val topic = KeystoreCryptoManager.deriveDiscoveryBucketTopic("p:$phoneHash")
        val key = CryptoManager.deriveDirectTopicKey("dir_p_$phoneHash")
        val queryEnv = P2pEnvelope(
            packetId = "qp_${requesterCard.uid}_${System.currentTimeMillis()}",
            type = P2pPacketTypes.DISCOVERY_QUERY,
            senderUid = requesterCard.uid,
            senderName = requesterCard.displayName,
            senderUsername = requesterCard.username,
            senderPublicKey = requesterCard.ecdhPublicKey,
            targetUid = phoneHash,
            payloadJson = JSONObject().put("phoneHash", phoneHash).put("replyTopic", requesterCard.uid).toString()
        )
        postToTopic(topic, CryptoManager.encryptWithKey(queryEnv.toJsonString(), key))
        return fetchLatestBeaconFromTopic(topic, key, expectedUsername = null, expectedPhoneHash = phoneHash)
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
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext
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
            client.newCall(req).execute().use { resp ->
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
        try {
            val bodyBytes = encryptedBody.toByteArray(Charsets.UTF_8)
            val request = Request.Builder()
                .url("$signalingBaseUrl/$topic")
                .post(bodyBytes.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                .header("Title", "tg")
                .build()
            networkMonitor.recordRelayRequest(bodyBytes.size.toLong())
            client.newCall(request).execute().use { response ->
                response.isSuccessful
            }
        } catch (e: Exception) {
            Log.w(TAG, "Relay publish failed: ${e.message}")
            false
        }
    }

    private fun subscribeTopic(topic: String, since: String) {
        val wsBase = if (customWsUrl.startsWith("ws")) {
            customWsUrl.trimEnd('/')
        } else {
            signalingBaseUrl.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        }
        val url = "$wsBase/$topic/ws?since=$since"
        val request = Request.Builder().url(url).build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _relayConnected.value = true
                Log.d(TAG, "Subscribed to E2EE relay topic $topic")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch {
                    handleRawWsFrame(topic, text)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _relayConnected.value = false
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _relayConnected.value = false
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
                    usernameLookupKey = card.username.lowercase(),
                    phoneHashLookupKey = card.phoneHash.takeIf { it.isNotBlank() },
                    customSignalingUrl = customWsUrl
                )
            }
        }
    }

    private suspend fun handleRawWsFrame(topic: String, frame: String) {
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
        reconnectJob?.cancel()
        reconnectJob = null
        stopSockets()
    }

    private fun stopSockets() {
        activeSockets.forEach { ws ->
            try { ws.close(1000, "Stopped") } catch (_: Exception) {}
        }
        activeSockets.clear()
        _relayConnected.value = false
    }
}
