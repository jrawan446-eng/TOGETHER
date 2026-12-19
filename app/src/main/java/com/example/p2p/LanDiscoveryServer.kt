package com.example.p2p

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

private const val TAG = "LanDiscoveryServer"
private const val SERVICE_TYPE = "_together._tcp."

/**
 * Zero-cost Wi-Fi / Hotspot LAN discovery (Android NsdManager) + direct TCP JSON socket server
 * so two phones on the same Wi-Fi/hotspot discover each other and exchange signaling & E2EE packets
 * with zero external servers.
 */
class LanDiscoveryServer(
    context: Context,
    private val onEnvelopeReceived: suspend (P2pEnvelope) -> Unit
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val resolveMutex = Mutex()
    private val running = AtomicBoolean(false)

    private var multicastLock: WifiManager.MulticastLock? = null
    private var serverSocket: ServerSocket? = null
    private var localPort: Int = 0
    private var myCard: PeerIdentityCard? = null

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private val _nearbyPeers = MutableStateFlow<Map<String, PeerIdentityCard>>(emptyMap())
    val nearbyPeers: StateFlow<Map<String, PeerIdentityCard>> = _nearbyPeers.asStateFlow()

    val currentPort: Int get() = localPort

    fun start(identityCard: PeerIdentityCard) {
        myCard = identityCard
        acquireMulticastLock()
        if (running.compareAndSet(false, true)) {
            startTcpServer()
        } else if (localPort > 0) {
            val updated = identityCard.copy(lanIp = getLocalIpv4Address(), lanPort = localPort)
            myCard = updated
            registerNsd(updated)
        }
        startNsdDiscovery()
    }

    fun updateIdentityCard(card: PeerIdentityCard) {
        val port = localPort
        val updated = if (port > 0) card.copy(lanIp = getLocalIpv4Address(), lanPort = port) else card
        val usernameChanged = myCard?.username != updated.username
        myCard = updated
        if (port > 0 && (registrationListener == null || usernameChanged)) {
            registerNsd(updated)
        }
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock = wifi?.createMulticastLock("together_nsd_lock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    fun getLocalIpv4Address(): String {
        return try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (addr in Collections.list(intf.inetAddresses)) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val host = addr.hostAddress ?: continue
                        if (!host.startsWith("127.")) return host
                    }
                }
            }
            ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun startTcpServer() {
        scope.launch {
            try {
                val socket = ServerSocket(0)
                serverSocket = socket
                localPort = socket.localPort
                val updated = myCard?.copy(lanIp = getLocalIpv4Address(), lanPort = localPort)
                myCard = updated
                if (updated != null) {
                    registerNsd(updated)
                }
                Log.i(TAG, "LAN P2P TCP server listening on port $localPort")
                while (running.get() && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    scope.launch { handleIncomingSocket(client) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "LAN TCP server stopped: ${e.message}")
            }
        }
    }

    private suspend fun handleIncomingSocket(socket: Socket) {
        try {
            socket.soTimeout = 6000
            socket.use { s ->
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val firstLine = reader.readLine()?.trim().orEmpty()
                val writer = OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8)
                when {
                    firstLine.startsWith("CARD_REQ") -> {
                        val card = myCard?.copy(lanIp = getLocalIpv4Address(), lanPort = localPort)
                        writer.write((card?.toJsonString() ?: "{}") + "\n")
                        writer.flush()
                    }
                    firstLine.startsWith("ENV:") -> {
                        val json = firstLine.removePrefix("ENV:")
                        val env = P2pEnvelope.fromJson(json)
                        if (env != null) {
                            onEnvelopeReceived(env)
                            writer.write("OK\n")
                        } else {
                            writer.write("ERR\n")
                        }
                        writer.flush()
                    }
                    else -> {
                        val env = P2pEnvelope.fromJson(firstLine)
                        if (env != null) {
                            onEnvelopeReceived(env)
                            writer.write("OK\n")
                        } else {
                            writer.write("ERR\n")
                        }
                        writer.flush()
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun sendDirectLanEnvelope(ip: String, port: Int, envelope: P2pEnvelope): Boolean {
        if (ip.isBlank() || port <= 0) return false
        return withContext(Dispatchers.IO) {
            try {
                Socket().use { socket ->
                    socket.connect(java.net.InetSocketAddress(ip, port), 2500)
                    socket.soTimeout = 3000
                    val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
                    writer.write("ENV:" + envelope.toJsonString() + "\n")
                    writer.flush()
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                    reader.readLine()?.trim() == "OK"
                }
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun fetchPeerCardOverLan(ip: String, port: Int) {
        scope.launch {
            try {
                Socket().use { socket ->
                    socket.connect(java.net.InetSocketAddress(ip, port), 2500)
                    socket.soTimeout = 2500
                    val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
                    writer.write("CARD_REQ\n")
                    writer.flush()
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                    val line = reader.readLine()?.trim().orEmpty()
                    val card = PeerIdentityCard.fromJson(line)?.copy(lanIp = ip, lanPort = port, online = true)
                    if (card != null && card.uid != myCard?.uid) {
                        _nearbyPeers.value = _nearbyPeers.value + (card.uid to card)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun registerNsd(card: PeerIdentityCard) {
        if (localPort <= 0) return
        unregisterNsd()
        try {
            val cleanUser = card.username.replace(Regex("[^A-Za-z0-9_]"), "").ifBlank { "user" }
            val info = NsdServiceInfo().apply {
                serviceName = "TOGETHER_${cleanUser.take(12)}_${card.uid.takeLast(4)}"
                serviceType = SERVICE_TYPE
                port = localPort
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            }
            registrationListener = listener
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "NSD registration skipped: ${e.message}")
        }
    }

    private fun startNsdDiscovery() {
        stopNsdDiscovery()
        try {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    if (!service.serviceType.contains("_together")) return
                    scope.launch {
                        resolveMutex.withLock {
                            val resolved = withTimeoutOrNull(3_000L) {
                                resolveServiceOnce(service)
                            }
                            if (resolved != null) {
                                @Suppress("DEPRECATION")
                                val host = resolved.host?.hostAddress ?: return@withLock
                                val port = resolved.port
                                if (port > 0 && !(host == getLocalIpv4Address() && port == localPort)) {
                                    fetchPeerCardOverLan(host, port)
                                }
                            }
                        }
                    }
                }
                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            discoveryListener = listener
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "NSD discovery skipped: ${e.message}")
        }
    }

    private suspend fun resolveServiceOnce(service: NsdServiceInfo): NsdServiceInfo? =
        suspendCancellableCoroutine { cont ->
            try {
                @Suppress("DEPRECATION")
                nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        if (cont.isActive) cont.resume(serviceInfo)
                    }
                })
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }

    private fun unregisterNsd() {
        registrationListener?.let {
            try { nsdManager.unregisterService(it) } catch (_: Exception) {}
        }
        registrationListener = null
    }

    private fun stopNsdDiscovery() {
        discoveryListener?.let {
            try { nsdManager.stopServiceDiscovery(it) } catch (_: Exception) {}
        }
        discoveryListener = null
    }

    fun stop() {
        running.set(false)
        unregisterNsd()
        stopNsdDiscovery()
        releaseMulticastLock()
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }
}
