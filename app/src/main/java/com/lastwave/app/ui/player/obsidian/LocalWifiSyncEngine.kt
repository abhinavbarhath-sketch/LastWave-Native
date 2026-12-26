package com.lastwave.app.ui.player.obsidian

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.lastwave.app.playback.MusicPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.math.abs

enum class LocalSyncRole { NONE, HOST, CLIENT }

data class LocalSyncPeer(
    val serviceName: String,
    val hostAddress: String,
    val port: Int,
)

data class LocalWifiSyncState(
    val role: LocalSyncRole = LocalSyncRole.NONE,
    val statusText: String = "Ready to sync nearby over Wi-Fi",
    val peers: List<LocalSyncPeer> = emptyList(),
    val connectedCount: Int = 0,
    val localIp: String = "--",
    val port: Int = 0,
    val clockDriftMs: Long = 0L,
    val rttMs: Long = 0L,
)

/**
 * Offline local Wi-Fi sync using Android NsdManager (`_lastwave-sync._tcp.`)
 * and direct LAN TCP sockets. Completely independent of online Jam so existing
 * Listen Together rooms keep working unchanged.
 */
object LocalWifiSyncEngine {
    private const val SERVICE_TYPE = "_lastwave-sync._tcp."
    private const val SERVICE_NAME = "LastWave-Sync"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(LocalWifiSyncState())
    val state: StateFlow<LocalWifiSyncState> = _state.asStateFlow()

    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var activeJob: Job? = null
    private val clientWriters = mutableListOf<PrintWriter>()

    fun startHosting(context: Context, player: MusicPlayer) {
        stop()
        val appCtx = context.applicationContext
        val nsd = appCtx.getSystemService(Context.NSD_SERVICE) as? NsdManager
        nsdManager = nsd

        activeJob = scope.launch {
            runCatching {
                val server = ServerSocket(0)
                serverSocket = server
                val boundPort = server.localPort
                val ip = InetAddress.getLocalHost().hostAddress ?: "0.0.0.0"

                _state.value = LocalWifiSyncState(
                    role = LocalSyncRole.HOST,
                    statusText = "Sharing playback on Wi-Fi",
                    localIp = ip,
                    port = boundPort,
                )

                val info = NsdServiceInfo().apply {
                    serviceName = SERVICE_NAME
                    serviceType = SERVICE_TYPE
                    port = boundPort
                }
                val regListener = object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
                    override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
                    override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                }
                registrationListener = regListener
                nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener)

                // Accept loop
                launch {
                    while (isActive && !server.isClosed) {
                        val sock = runCatching { server.accept() }.getOrNull() ?: break
                        val writer = PrintWriter(sock.getOutputStream(), true)
                        synchronized(clientWriters) { clientWriters.add(writer) }
                        _state.value = _state.value.copy(connectedCount = clientWriters.size)
                    }
                }

                // Heartbeat broadcast loop
                while (isActive && !server.isClosed) {
                    val ps = player.state.value
                    val payload = JSONObject().apply {
                        put("title", ps.current?.title.orEmpty())
                        put("artist", ps.current?.artist.orEmpty())
                        put("posMs", ps.positionMs)
                        put("playing", ps.isPlaying)
                        put("sentAtMs", System.currentTimeMillis())
                    }.toString()

                    synchronized(clientWriters) {
                        val iter = clientWriters.iterator()
                        while (iter.hasNext()) {
                            val w = iter.next()
                            w.println(payload)
                            if (w.checkError()) {
                                iter.remove()
                            }
                        }
                        _state.value = _state.value.copy(connectedCount = clientWriters.size)
                    }
                    delay(1_200L)
                }
            }.onFailure { err ->
                _state.value = LocalWifiSyncState(
                    role = LocalSyncRole.NONE,
                    statusText = "Could not start Wi-Fi host: ${err.message ?: "error"}",
                )
            }
        }
    }

    fun startDiscovery(context: Context) {
        stop()
        val appCtx = context.applicationContext
        val nsd = appCtx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = nsd
        _state.value = LocalWifiSyncState(
            role = LocalSyncRole.NONE,
            statusText = "Looking for nearby LastWave devices...",
        )

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType != SERVICE_TYPE) return
                @Suppress("DEPRECATION")
                nsd.resolveService(
                    service,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val hostIp = serviceInfo.host?.hostAddress ?: return
                            val peer = LocalSyncPeer(
                                serviceName = serviceInfo.serviceName,
                                hostAddress = hostIp,
                                port = serviceInfo.port,
                            )
                            val updated = (_state.value.peers + peer).distinctBy { "${it.hostAddress}:${it.port}" }
                            _state.value = _state.value.copy(
                                peers = updated,
                                statusText = "Found ${updated.size} nearby device(s)",
                            )
                        }
                    },
                )
            }

            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun connectToPeer(peer: LocalSyncPeer, player: MusicPlayer) {
        activeJob?.cancel()
        activeJob = scope.launch {
            runCatching {
                val sock = Socket(peer.hostAddress, peer.port)
                clientSocket = sock
                _state.value = _state.value.copy(
                    role = LocalSyncRole.CLIENT,
                    statusText = "Synced with ${peer.serviceName}",
                    localIp = peer.hostAddress,
                    port = peer.port,
                )
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                while (isActive && !sock.isClosed) {
                    val line = reader.readLine() ?: break
                    val json = JSONObject(line)
                    val hostPos = json.optLong("posMs", 0L)
                    val hostPlaying = json.optBoolean("playing", false)
                    val sentAt = json.optLong("sentAtMs", System.currentTimeMillis())
                    val oneWayLatency = (System.currentTimeMillis() - sentAt).coerceIn(0L, 500L)
                    val targetPos = hostPos + oneWayLatency
                    val localPos = player.state.value.positionMs
                    val drift = targetPos - localPos

                    _state.value = _state.value.copy(
                        clockDriftMs = drift,
                        rttMs = oneWayLatency * 2L,
                    )
                    if (abs(drift) > 350L) {
                        player.seekTo(targetPos)
                    }
                    if (hostPlaying != player.state.value.isPlaying) {
                        player.togglePlayPause()
                    }
                }
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    role = LocalSyncRole.NONE,
                    statusText = "Sync disconnected: ${err.message ?: "closed"}",
                )
            }
        }
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { clientSocket?.close() }
        clientSocket = null
        synchronized(clientWriters) { clientWriters.clear() }
        registrationListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        registrationListener = null
        discoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
        _state.value = LocalWifiSyncState()
    }
}
