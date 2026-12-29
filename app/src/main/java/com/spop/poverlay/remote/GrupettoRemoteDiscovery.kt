package com.spop.poverlay.remote

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import timber.log.Timber
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * Listens for UDP beacons from Grupetto Master instances on the local Wi-Fi network.
 */
object GrupettoRemoteDiscovery {
    private const val STALE_MS = 8000L

    private val _discoveredMasters = MutableStateFlow<List<DiscoveredMaster>>(emptyList())
    val discoveredMasters: StateFlow<List<DiscoveredMaster>> = _discoveredMasters.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var scanJob: Job? = null
    private var socket: DatagramSocket? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun startScanning() {
        if (_isScanning.value) return
        _isScanning.value = true

        scanJob = scope.launch {
            val mastersMap = LinkedHashMap<String, DiscoveredMaster>()
            try {
                val ds = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 2000
                    bind(InetSocketAddress(GrupettoBroadcastProtocol.UDP_DISCOVERY_PORT))
                }
                socket = ds
                val buffer = ByteArray(1024)

                while (isActive) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        ds.receive(packet)
                        val host = packet.address?.hostAddress ?: continue
                        val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val obj = JSONObject(raw)
                        val name = obj.optString("name", "Grupetto Master")
                        val port = obj.optInt("port", GrupettoBroadcastProtocol.TCP_PORT)
                        mastersMap[host] = DiscoveredMaster(
                            name = name,
                            host = host,
                            port = port,
                            lastSeenMs = System.currentTimeMillis()
                        )
                    } catch (_: SocketTimeoutException) {
                        // Normal timeout to allow pruning stale entries
                    } catch (e: Exception) {
                        if (isActive) Timber.d(e, "Discovery receive error")
                    }

                    val now = System.currentTimeMillis()
                    val iter = mastersMap.entries.iterator()
                    while (iter.hasNext()) {
                        if (now - iter.next().value.lastSeenMs > STALE_MS) {
                            iter.remove()
                        }
                    }
                    _discoveredMasters.value = mastersMap.values.toList()
                }
            } catch (e: Exception) {
                if (isActive) Timber.e(e, "GrupettoRemoteDiscovery failed to bind UDP port")
            } finally {
                try { socket?.close() } catch (_: Exception) {}
                socket = null
                _isScanning.value = false
            }
        }
    }

    fun stopScanning() {
        _isScanning.value = false
        scanJob?.cancel()
        scanJob = null
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }
}
