package com.spop.poverlay.remote

import com.spop.poverlay.sensor.interfaces.SensorInterface
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket

enum class RemoteConnectionState {
    Disconnected,
    Connecting,
    Connected,
    Error
}

/**
 * SensorInterface implementation for Grupetto Client (phone/tablet).
 * Connects over TCP to a Grupetto Master running on the Peloton bike and emits live metrics.
 */
class RemoteSensorInterface(
    private val host: String,
    private val port: Int = GrupettoBroadcastProtocol.TCP_PORT
) : SensorInterface {

    companion object {
        private val _connectionState = MutableStateFlow(RemoteConnectionState.Disconnected)
        val connectionState: StateFlow<RemoteConnectionState> = _connectionState.asStateFlow()

        private val _remoteHeartRate = MutableStateFlow<Int?>(null)
        val remoteHeartRate: StateFlow<Int?> = _remoteHeartRate.asStateFlow()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _power = MutableStateFlow(0f)
    private val _cadence = MutableStateFlow(0f)
    private val _resistance = MutableStateFlow(0f)
    private val _speed = MutableStateFlow(0f)

    override val power: Flow<Float> = _power
    override val cadence: Flow<Float> = _cadence
    override val resistance: Flow<Float> = _resistance
    override val speed: Flow<Float> = _speed

    private var activeSocket: Socket? = null

    init {
        startClientLoop()
    }

    private fun startClientLoop() {
        scope.launch {
            while (isActive) {
                if (host.isBlank()) {
                    _connectionState.value = RemoteConnectionState.Error
                    delay(2000)
                    continue
                }

                _connectionState.value = RemoteConnectionState.Connecting
                var socket: Socket? = null
                try {
                    socket = Socket()
                    activeSocket = socket
                    socket.connect(InetSocketAddress(host.trim(), port), 4000)
                    socket.soTimeout = 5000
                    _connectionState.value = RemoteConnectionState.Connected
                    Timber.i("RemoteSensorInterface connected to $host:$port")

                    val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        val packet = TelemetryPacket.fromJsonLine(line) ?: continue
                        _power.value = packet.power
                        _cadence.value = packet.cadence
                        _resistance.value = packet.resistance
                        _speed.value = packet.speed
                        _remoteHeartRate.value = packet.heartRate
                    }
                } catch (e: Exception) {
                    if (isActive) {
                        Timber.w("RemoteSensorInterface connection error ($host:$port): ${e.message}")
                        _connectionState.value = RemoteConnectionState.Error
                    }
                } finally {
                    try { socket?.close() } catch (_: Exception) {}
                    activeSocket = null
                }

                if (isActive) {
                    _connectionState.value = RemoteConnectionState.Disconnected
                    delay(1500)
                }
            }
        }
    }

    fun stop() {
        scope.cancel()
        try { activeSocket?.close() } catch (_: Exception) {}
        activeSocket = null
        _connectionState.value = RemoteConnectionState.Disconnected
        _remoteHeartRate.value = null
    }
}
