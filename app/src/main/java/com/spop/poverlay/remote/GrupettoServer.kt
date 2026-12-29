package com.spop.poverlay.remote

import android.content.Context
import android.os.Build
import com.spop.poverlay.sensor.heartrate.HeartRateManager
import com.spop.poverlay.sensor.interfaces.SensorInterface
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import org.json.JSONObject
import timber.log.Timber
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Lightweight Master broadcaster that runs on the Peloton bike.
 * - Accepts TCP connections on port 8765 and streams live JSON-line telemetry.
 * - Broadcasts UDP discovery beacons on port 8766 so phone/tablet clients auto-discover it.
 */
class GrupettoServer(
    private val context: Context,
    private val sensorInterface: SensorInterface
) {
    companion object {
        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _connectedClientsCount = MutableStateFlow(0)
        val connectedClientsCount: StateFlow<Int> = _connectedClientsCount.asStateFlow()

        private val _localIpAddress = MutableStateFlow<String?>(null)
        val localIpAddress: StateFlow<String?> = _localIpAddress.asStateFlow()
    }

    private class ClientConnection(
        val socket: Socket,
        val writer: BufferedWriter
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clients = CopyOnWriteArrayList<ClientConnection>()
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var latestPacket = TelemetryPacket(0f, 0f, 0f, 0f, null)

    fun start() {
        if (_isRunning.value) return
        _isRunning.value = true
        _localIpAddress.value = NetworkUtils.getLocalWifiIpAddress(context)

        // 1. Collect latest sensor values + HR
        scope.launch {
            combine(
                sensorInterface.power.onStart { emit(0f) },
                sensorInterface.cadence.onStart { emit(0f) },
                sensorInterface.resistance.onStart { emit(0f) },
                sensorInterface.speed.onStart { emit(0f) },
                HeartRateManager.heartRate
            ) { power, cadence, resistance, speed, hr ->
                TelemetryPacket(
                    power = power,
                    cadence = cadence,
                    resistance = resistance,
                    speed = speed,
                    heartRate = hr
                )
            }.collect { packet ->
                latestPacket = packet
            }
        }

        // 2. TCP accept loop
        scope.launch {
            try {
                val ss = ServerSocket(GrupettoBroadcastProtocol.TCP_PORT).apply {
                    reuseAddress = true
                }
                serverSocket = ss
                Timber.i("GrupettoServer listening on TCP port ${GrupettoBroadcastProtocol.TCP_PORT}")

                while (isActive) {
                    val socket = ss.accept()
                    socket.tcpNoDelay = true
                    val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
                    val conn = ClientConnection(socket, writer)
                    clients.add(conn)
                    _connectedClientsCount.value = clients.size
                    Timber.i("GrupettoServer client connected: ${socket.inetAddress.hostAddress} (total=${clients.size})")
                }
            } catch (e: Exception) {
                if (isActive) {
                    Timber.e(e, "GrupettoServer TCP accept loop error")
                }
            }
        }

        // 3. Telemetry broadcast loop (every 200ms)
        scope.launch {
            while (isActive) {
                if (clients.isNotEmpty()) {
                    val line = latestPacket.copy(timestampMs = System.currentTimeMillis()).toJsonLine() + "\n"
                    val dead = mutableListOf<ClientConnection>()
                    for (client in clients) {
                        try {
                            client.writer.write(line)
                            client.writer.flush()
                        } catch (_: Exception) {
                            dead.add(client)
                        }
                    }
                    if (dead.isNotEmpty()) {
                        for (d in dead) {
                            clients.remove(d)
                            try { d.socket.close() } catch (_: Exception) {}
                        }
                        _connectedClientsCount.value = clients.size
                    }
                }
                delay(GrupettoBroadcastProtocol.TELEMETRY_INTERVAL_MS)
            }
        }

        // 4. UDP discovery beacon loop
        scope.launch {
            var udpSocket: DatagramSocket? = null
            try {
                udpSocket = DatagramSocket().apply {
                    broadcast = true
                }
                val deviceName = if (Build.BRAND.equals("Peloton", ignoreCase = true)) {
                    "Peloton Bike (${Build.MODEL})"
                } else {
                    "Grupetto (${Build.MODEL})"
                }
                val broadcastAddr = InetAddress.getByName("255.255.255.255")

                while (isActive) {
                    _localIpAddress.value = NetworkUtils.getLocalWifiIpAddress(context)
                    val payload = JSONObject().apply {
                        put("name", deviceName)
                        put("port", GrupettoBroadcastProtocol.TCP_PORT)
                        put("v", GrupettoBroadcastProtocol.PROTOCOL_VERSION)
                    }.toString().toByteArray(Charsets.UTF_8)

                    try {
                        val packet = DatagramPacket(
                            payload,
                            payload.size,
                            broadcastAddr,
                            GrupettoBroadcastProtocol.UDP_DISCOVERY_PORT
                        )
                        udpSocket.send(packet)
                    } catch (e: Exception) {
                        Timber.d(e, "UDP beacon send failed")
                    }
                    delay(GrupettoBroadcastProtocol.BEACON_INTERVAL_MS)
                }
            } catch (e: Exception) {
                if (isActive) Timber.e(e, "GrupettoServer UDP beacon error")
            } finally {
                try { udpSocket?.close() } catch (_: Exception) {}
            }
        }
    }

    fun stop() {
        _isRunning.value = false
        _connectedClientsCount.value = 0
        scope.cancel()
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        for (c in clients) {
            try { c.socket.close() } catch (_: Exception) {}
        }
        clients.clear()
    }
}
