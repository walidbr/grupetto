package com.spop.poverlay.remote

import android.content.Context
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

object GrupettoBroadcastProtocol {
    const val TCP_PORT = 8765
    const val UDP_DISCOVERY_PORT = 8766
    const val PROTOCOL_VERSION = 1
    const val BEACON_INTERVAL_MS = 2000L
    const val TELEMETRY_INTERVAL_MS = 200L
}

data class TelemetryPacket(
    val power: Float,
    val cadence: Float,
    val resistance: Float,
    val speed: Float,
    val heartRate: Int?,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun toJsonLine(): String {
        val obj = JSONObject()
        obj.put("p", power.toDouble())
        obj.put("c", cadence.toDouble())
        obj.put("r", resistance.toDouble())
        obj.put("s", speed.toDouble())
        if (heartRate != null && heartRate > 0) {
            obj.put("hr", heartRate)
        }
        obj.put("ts", timestampMs)
        return obj.toString()
    }

    companion object {
        fun fromJsonLine(line: String): TelemetryPacket? {
            return try {
                val obj = JSONObject(line)
                TelemetryPacket(
                    power = obj.optDouble("p", 0.0).toFloat(),
                    cadence = obj.optDouble("c", 0.0).toFloat(),
                    resistance = obj.optDouble("r", 0.0).toFloat(),
                    speed = obj.optDouble("s", 0.0).toFloat(),
                    heartRate = if (obj.has("hr")) obj.optInt("hr") else null,
                    timestampMs = obj.optLong("ts", System.currentTimeMillis())
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class DiscoveredMaster(
    val name: String,
    val host: String,
    val port: Int,
    val lastSeenMs: Long
)

object NetworkUtils {
    fun getLocalWifiIpAddress(context: Context): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress
                        if (ip != null && !ip.startsWith("127.")) {
                            return ip
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        return try {
            @Suppress("DEPRECATION")
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            val ipInt = wifiManager?.connectionInfo?.ipAddress ?: 0
            if (ipInt != 0) {
                String.format(
                    "%d.%d.%d.%d",
                    ipInt and 0xff,
                    ipInt shr 8 and 0xff,
                    ipInt shr 16 and 0xff,
                    ipInt shr 24 and 0xff
                )
            } else null
        } catch (_: Exception) {
            null
        }
    }
}
