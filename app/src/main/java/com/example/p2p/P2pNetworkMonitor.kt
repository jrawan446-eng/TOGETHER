package com.example.p2p

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.data.local.UsageMetricDao
import com.example.data.local.UsageMetricEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class QuotaStatusSummary(
    val isOnline: Boolean = true,
    val transportLabel: String = "Wi-Fi / Cellular",
    val todayRelayRequests: Long = 0L,
    val dailyRelaySoftLimit: Long = 2000L,
    val todayRelayBytes: Long = 0L,
    val todayP2pBytes: Long = 0L,
    val localMediaBytes: Long = 0L,
    val todayAiRequests: Long = 0L,
    val warningMessage: String? = null
)

/**
 * Tracks network connectivity and persists zero-cost quota & bandwidth metrics locally in Room.
 * Emits warnings well before free-tier limits are reached; never upgrades plans automatically.
 */
class P2pNetworkMonitor(
    context: Context,
    private val usageMetricDao: UsageMetricDao
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _quotaSummary = MutableStateFlow(QuotaStatusSummary())
    val quotaSummary: StateFlow<QuotaStatusSummary> = _quotaSummary.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshNetworkState(network)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            refreshNetworkState(network, caps)
        }

        override fun onLost(network: Network) {
            val active = connectivityManager.activeNetwork
            val nextNetwork = if (active != null && active != network) {
                active
            } else {
                @Suppress("DEPRECATION")
                connectivityManager.allNetworks.firstOrNull { candidate ->
                    candidate != network &&
                        connectivityManager.getNetworkCapabilities(candidate)
                            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                }
            }
            refreshNetworkState(nextNetwork)
        }
    }

    init {
        scope.launch {
            try {
                connectivityManager.registerDefaultNetworkCallback(callback)
                refreshNetworkState(connectivityManager.activeNetwork)
            } catch (_: Exception) {
            }
            refreshQuotaSummary()
        }
    }

    private fun refreshNetworkState(network: Network?, capsOverride: NetworkCapabilities? = null) {
        val caps = capsOverride ?: network?.let { connectivityManager.getNetworkCapabilities(it) }
        val connected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val label = when {
            !connected -> "Offline (Messages Queued)"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi (LAN P2P Ready)"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Cellular (Direct P2P / Relay)"
            else -> "Connected"
        }
        _isOnline.value = connected
        _quotaSummary.value = _quotaSummary.value.copy(isOnline = connected, transportLabel = label)
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun recordMessageSent(viaP2pDirect: Boolean, bytes: Long) {
        scope.launch {
            updateToday { cur ->
                cur.copy(
                    messagesSent = cur.messagesSent + 1,
                    p2pBytesTransferred = cur.p2pBytesTransferred + if (viaP2pDirect) bytes else 0L,
                    relayBytesTransferred = cur.relayBytesTransferred + if (!viaP2pDirect) bytes else 0L,
                    relayRequests = cur.relayRequests + if (!viaP2pDirect) 1L else 0L
                )
            }
        }
    }

    fun recordMessageReceived(viaP2pDirect: Boolean, bytes: Long) {
        scope.launch {
            updateToday { cur ->
                cur.copy(
                    messagesReceived = cur.messagesReceived + 1,
                    p2pBytesTransferred = cur.p2pBytesTransferred + if (viaP2pDirect) bytes else 0L,
                    relayBytesTransferred = cur.relayBytesTransferred + if (!viaP2pDirect) bytes else 0L
                )
            }
        }
    }

    fun recordRelayRequest(bytes: Long) {
        scope.launch {
            updateToday { cur ->
                cur.copy(
                    relayRequests = cur.relayRequests + 1,
                    relayBytesTransferred = cur.relayBytesTransferred + bytes
                )
            }
        }
    }

    fun recordP2pTransfer(bytes: Long) {
        scope.launch {
            updateToday { cur ->
                cur.copy(p2pBytesTransferred = cur.p2pBytesTransferred + bytes)
            }
        }
    }

    fun recordAiRequest() {
        scope.launch {
            updateToday { cur ->
                cur.copy(aiRequestsCount = cur.aiRequestsCount + 1)
            }
        }
    }

    fun recordCall() {
        scope.launch {
            updateToday { cur ->
                cur.copy(callsCount = cur.callsCount + 1)
            }
        }
    }

    suspend fun refreshQuotaSummary() {
        mutex.withLock {
            val today = usageMetricDao.getMetric(todayKey()) ?: UsageMetricEntity(todayKey())
            val mediaDir = File(appContext.filesDir, "media")
            val localMediaSize = if (mediaDir.exists()) {
                mediaDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            } else 0L
            val softLimit = 2000L
            val warning = when {
                today.relayRequests >= softLimit ->
                    "Daily free signaling relay soft budget reached (${today.relayRequests}/$softLimit). Prefer Wi-Fi LAN Direct or direct WebRTC."
                today.relayRequests >= (softLimit * 0.8).toLong() ->
                    "Approaching 80% of daily free relay quota (${today.relayRequests}/$softLimit)."
                localMediaSize > 500L * 1024L * 1024L ->
                    "Local on-device media exceeds 500 MB. Consider cleaning old media in Settings."
                else -> null
            }
            _quotaSummary.value = _quotaSummary.value.copy(
                todayRelayRequests = today.relayRequests,
                dailyRelaySoftLimit = softLimit,
                todayRelayBytes = today.relayBytesTransferred,
                todayP2pBytes = today.p2pBytesTransferred,
                localMediaBytes = localMediaSize,
                todayAiRequests = today.aiRequestsCount,
                warningMessage = warning
            )
        }
    }

    private suspend fun updateToday(transform: (UsageMetricEntity) -> UsageMetricEntity) {
        mutex.withLock {
            val key = todayKey()
            val cur = usageMetricDao.getMetric(key) ?: UsageMetricEntity(dateKey = key)
            usageMetricDao.upsert(transform(cur))
        }
        refreshQuotaSummary()
    }

    fun release() {
        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }
}
