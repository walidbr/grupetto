package com.spop.poverlay.ble

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import com.spop.poverlay.sensor.heartrate.HeartRateManager
import com.spop.poverlay.sensor.interfaces.SensorInterface
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import timber.log.Timber
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.roundToInt

/**
 * Standard Bluetooth LE Smart Trainer & Power Meter broadcaster.
 *
 * Implements:
 * - FTMS (Fitness Machine Service, 0x1826) -> Indoor Bike Data (0x2AD2)
 * - CPS  (Cycling Power Service, 0x1818)   -> Cycling Power Measurement (0x2A63) with Crank Revolutions
 *
 * Compatible with Zwift, TrainerRoad, Rouvy, MyWhoosh, Wahoo, Garmin, etc.
 */
@SuppressLint("MissingPermission")
class BleTrainerBroadcaster(
    private val context: Context,
    private val sensorInterface: SensorInterface
) {
    companion object {
        // Standard Bluetooth SIG UUIDs
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        // Fitness Machine Service (FTMS)
        val FTMS_SERVICE_UUID: UUID = UUID.fromString("00001826-0000-1000-8000-00805f9b34fb")
        val FTMS_FEATURE_UUID: UUID = UUID.fromString("00002ACC-0000-1000-8000-00805f9b34fb")
        val FTMS_INDOOR_BIKE_DATA_UUID: UUID = UUID.fromString("00002AD2-0000-1000-8000-00805f9b34fb")
        val FTMS_RESISTANCE_RANGE_UUID: UUID = UUID.fromString("00002AD6-0000-1000-8000-00805f9b34fb")
        val FTMS_POWER_RANGE_UUID: UUID = UUID.fromString("00002AD8-0000-1000-8000-00805f9b34fb")
        val FTMS_CONTROL_POINT_UUID: UUID = UUID.fromString("00002AD9-0000-1000-8000-00805f9b34fb")

        // Cycling Power Service (CPS)
        val CPS_SERVICE_UUID: UUID = UUID.fromString("00001818-0000-1000-8000-00805f9b34fb")
        val CPS_MEASUREMENT_UUID: UUID = UUID.fromString("00002A63-0000-1000-8000-00805f9b34fb")
        val CPS_FEATURE_UUID: UUID = UUID.fromString("00002A65-0000-1000-8000-00805f9b34fb")
        val CPS_SENSOR_LOCATION_UUID: UUID = UUID.fromString("00002A5D-0000-1000-8000-00805f9b34fb")

        private const val NOTIFY_INTERVAL_MS = 250L
        private const val MPH_TO_KPH = 1.60934f
        private const val MPH_TO_MPS = 0.44704
        private const val WHEEL_CIRCUMFERENCE_METERS = 2.105 // Standard 700x25c road wheel

        private val _status = MutableStateFlow("Idle")
        val status: StateFlow<String> = _status.asStateFlow()

        private val _connectedDevicesCount = MutableStateFlow(0)
        val connectedDevicesCount: StateFlow<Int> = _connectedDevicesCount.asStateFlow()
    }

    private data class Snapshot(
        val power: Float = 0f,
        val cadence: Float = 0f,
        val resistance: Float = 0f,
        val speedMph: Float = 0f,
        val heartRate: Int? = null
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private var gattServer: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var pendingFtmsService: BluetoothGattService? = null
    private var advertisingStarted = false

    private var indoorBikeDataChar: BluetoothGattCharacteristic? = null
    private var cpsMeasurementChar: BluetoothGattCharacteristic? = null
    private var ftmsControlPointChar: BluetoothGattCharacteristic? = null

    private val connectedDevices = CopyOnWriteArraySet<BluetoothDevice>()
    private val indoorBikeSubscribers = CopyOnWriteArraySet<BluetoothDevice>()
    private val cpsSubscribers = CopyOnWriteArraySet<BluetoothDevice>()
    private val controlPointSubscribers = CopyOnWriteArraySet<BluetoothDevice>()

    @Volatile
    private var latestSnapshot = Snapshot()

    // Cumulative wheel & crank revolutions state for CPS (0x2A63)
    private var wheelRevAccumulator = 0.0
    private var cumulativeWheelRevs = 0L
    private var lastWheelEventTime2048 = 0
    private var crankRevAccumulator = 0.0
    private var cumulativeCrankRevs = 0
    private var lastCrankEventTime1024 = 0
    private var lastTickMs = System.currentTimeMillis()

    private val gattCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            Timber.i("BLE GATT service added: ${service.uuid} status=$status")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                _status.value = "GATT AddService Failed ($status)"
                return
            }
            if (service.uuid == CPS_SERVICE_UUID) {
                val ftms = pendingFtmsService
                pendingFtmsService = null
                if (ftms != null) {
                    try {
                        gattServer?.addService(ftms)
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to add FTMS service")
                        ensureAdvertisingStarted()
                    }
                } else {
                    ensureAdvertisingStarted()
                }
            } else if (service.uuid == FTMS_SERVICE_UUID) {
                ensureAdvertisingStarted()
            }
        }

        private fun ensureAdvertisingStarted() {
            if (!advertisingStarted) {
                advertisingStarted = true
                bluetoothAdapter?.let { startAdvertising(it) }
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedDevices.add(device)
                    _connectedDevicesCount.value = connectedDevices.size
                    Timber.i("BLE client connected: ${device.address}")
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connectedDevices.remove(device)
                    indoorBikeSubscribers.remove(device)
                    cpsSubscribers.remove(device)
                    controlPointSubscribers.remove(device)
                    _connectedDevicesCount.value = connectedDevices.size
                    Timber.i("BLE client disconnected: ${device.address}")
                }
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic
        ) {
            val value = when (characteristic.uuid) {
                FTMS_FEATURE_UUID -> buildFtmsFeatureBytes()
                FTMS_RESISTANCE_RANGE_UUID -> buildResistanceRangeBytes()
                FTMS_POWER_RANGE_UUID -> buildPowerRangeBytes()
                CPS_FEATURE_UUID -> buildCpsFeatureBytes()
                CPS_SENSOR_LOCATION_UUID -> byteArrayOf(13) // Rear Hub
                else -> byteArrayOf(0)
            }
            val sliced = if (offset < value.size) value.copyOfRange(offset, value.size) else ByteArray(0)
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, sliced)
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, value)
            }
            if (characteristic.uuid == FTMS_CONTROL_POINT_UUID && value != null && value.isNotEmpty()) {
                val opCode = value[0].toInt() and 0xFF
                // Acknowledge Request Control (0x00), Reset (0x01), Start/Resume (0x07), Stop/Pause (0x08)
                val resultCode = when (opCode) {
                    0x00, 0x01, 0x07, 0x08 -> 0x01 // Success
                    else -> 0x02 // Op Code Not Supported
                }
                val response = byteArrayOf(0x80.toByte(), value[0], resultCode.toByte())
                ftmsControlPointChar?.let { cpChar ->
                    if (controlPointSubscribers.contains(device)) {
                        cpChar.value = response
                        gattServer?.notifyCharacteristicChanged(device, cpChar, true)
                    }
                }
            }
        }

        override fun onDescriptorReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            descriptor: BluetoothGattDescriptor
        ) {
            val enabled = when (descriptor.characteristic.uuid) {
                FTMS_INDOOR_BIKE_DATA_UUID -> indoorBikeSubscribers.contains(device)
                CPS_MEASUREMENT_UUID -> cpsSubscribers.contains(device)
                FTMS_CONTROL_POINT_UUID -> controlPointSubscribers.contains(device)
                else -> false
            }
            val resp = if (enabled) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, resp)
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (descriptor.uuid == CCCD_UUID && value != null) {
                val enable = value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ||
                    value.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
                when (descriptor.characteristic.uuid) {
                    FTMS_INDOOR_BIKE_DATA_UUID -> {
                        if (enable) indoorBikeSubscribers.add(device) else indoorBikeSubscribers.remove(device)
                    }
                    CPS_MEASUREMENT_UUID -> {
                        if (enable) cpsSubscribers.add(device) else cpsSubscribers.remove(device)
                    }
                    FTMS_CONTROL_POINT_UUID -> {
                        if (enable) controlPointSubscribers.add(device) else controlPointSubscribers.remove(device)
                    }
                }
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, value)
            }
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            Timber.i("BLE FTMS + CPS advertising started")
            _status.value = "BLE Active (FTMS + Power)"
        }

        override fun onStartFailure(errorCode: Int) {
            Timber.e("BLE advertising failed with errorCode=$errorCode")
            _status.value = "BLE Advertise Failed ($errorCode)"
        }
    }

    fun start() {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _status.value = "Bluetooth Disabled"
            return
        }

        if (!adapter.isMultipleAdvertisementSupported) {
            _status.value = "BLE Peripheral Not Supported"
            Timber.w("Device does not support BLE multiple advertisement")
            return
        }

        try {
            setupGattServer()
            startTelemetryLoop()
        } catch (e: SecurityException) {
            Timber.e(e, "Missing Bluetooth permissions for BLE broadcaster")
            _status.value = "Missing BLE Permission"
        } catch (e: Exception) {
            Timber.e(e, "Failed to start BLE broadcaster")
            _status.value = "BLE Error: ${e.message}"
        }
    }

    private fun setupGattServer() {
        val server = bluetoothManager?.openGattServer(context, gattCallback) ?: run {
            _status.value = "GATT Server Failed"
            return
        }
        gattServer = server

        // 1. FTMS Service (0x1826)
        val ftmsService = BluetoothGattService(FTMS_SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        val featureChar = BluetoothGattCharacteristic(
            FTMS_FEATURE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        ftmsService.addCharacteristic(featureChar)

        val bikeDataChar = BluetoothGattCharacteristic(
            FTMS_INDOOR_BIKE_DATA_UUID,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            0
        ).apply {
            addDescriptor(
                BluetoothGattDescriptor(
                    CCCD_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                )
            )
        }
        indoorBikeDataChar = bikeDataChar
        ftmsService.addCharacteristic(bikeDataChar)

        val resistanceRangeChar = BluetoothGattCharacteristic(
            FTMS_RESISTANCE_RANGE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        ftmsService.addCharacteristic(resistanceRangeChar)

        val powerRangeChar = BluetoothGattCharacteristic(
            FTMS_POWER_RANGE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        ftmsService.addCharacteristic(powerRangeChar)

        val controlPointChar = BluetoothGattCharacteristic(
            FTMS_CONTROL_POINT_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE,
            BluetoothGattCharacteristic.PERMISSION_WRITE
        ).apply {
            addDescriptor(
                BluetoothGattDescriptor(
                    CCCD_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                )
            )
        }
        ftmsControlPointChar = controlPointChar
        ftmsService.addCharacteristic(controlPointChar)

        server.addService(ftmsService)

        // 2. Cycling Power Service (0x1818)
        val cpsService = BluetoothGattService(CPS_SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        val cpsMeasChar = BluetoothGattCharacteristic(
            CPS_MEASUREMENT_UUID,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            0
        ).apply {
            addDescriptor(
                BluetoothGattDescriptor(
                    CCCD_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                )
            )
        }
        cpsMeasurementChar = cpsMeasChar
        cpsService.addCharacteristic(cpsMeasChar)

        val cpsFeatureChar = BluetoothGattCharacteristic(
            CPS_FEATURE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        cpsService.addCharacteristic(cpsFeatureChar)

        val cpsLocationChar = BluetoothGattCharacteristic(
            CPS_SENSOR_LOCATION_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        cpsService.addCharacteristic(cpsLocationChar)

        // Add CPS first (most universally supported by Wahoo/Garmin/Zwift), then FTMS on onServiceAdded
        pendingFtmsService = ftmsService
        scope.launch {
            delay(300)
            try {
                val added = server.addService(cpsService)
                Timber.i("addService(CPS) returned $added")
                delay(1500)
                if (!advertisingStarted) {
                    Timber.w("FTMS/CPS onServiceAdded timeout, starting BLE advertising anyway")
                    advertisingStarted = true
                    bluetoothAdapter?.let { startAdvertising(it) }
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to add CPS service")
            }
        }
    }

    private fun startAdvertising(adapter: BluetoothAdapter) {
        val adv = adapter.bluetoothLeAdvertiser ?: run {
            _status.value = "BLE Advertiser Unavailable"
            return
        }
        advertiser = adv

        try {
            adapter.name = "Peloton Grupetto"
        } catch (_: Exception) {
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .build()

        // Main adv packet (max 31 bytes): Flags (3B) + 2x 16-bit UUIDs (6B) + Name (<=18B) = 27B
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .addServiceUuid(ParcelUuid(FTMS_SERVICE_UUID))
            .addServiceUuid(ParcelUuid(CPS_SERVICE_UUID))
            .build()

        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .build()

        adv.startAdvertising(settings, data, scanResponse, advertiseCallback)
    }

    private fun startTelemetryLoop() {
        scope.launch {
            combine(
                sensorInterface.power.onStart { emit(0f) },
                sensorInterface.cadence.onStart { emit(0f) },
                sensorInterface.resistance.onStart { emit(0f) },
                sensorInterface.speed.onStart { emit(0f) },
                HeartRateManager.heartRate
            ) { power, cadence, resistance, speedMph, hr ->
                Snapshot(power, cadence, resistance, speedMph, hr)
            }.collect { snap ->
                latestSnapshot = snap
            }
        }

        scope.launch {
            lastTickMs = System.currentTimeMillis()
            while (isActive) {
                val now = System.currentTimeMillis()
                val dtSec = ((now - lastTickMs).coerceAtLeast(1L)) / 1000.0
                lastTickMs = now

                val snap = latestSnapshot

                // Update cumulative wheel revolutions (for Speed & Distance in CPS 0x2A63)
                if (snap.speedMph > 0f) {
                    val speedMps = snap.speedMph * MPH_TO_MPS
                    wheelRevAccumulator += (speedMps / WHEEL_CIRCUMFERENCE_METERS) * dtSec
                    val wholeWheelRevs = wheelRevAccumulator.toLong()
                    if (wholeWheelRevs > 0L) {
                        cumulativeWheelRevs = (cumulativeWheelRevs + wholeWheelRevs) and 0xFFFFFFFFL
                        wheelRevAccumulator -= wholeWheelRevs
                        // 1/2048 second units per Bluetooth SIG CPS spec
                        lastWheelEventTime2048 = ((now * 2048L / 1000L) and 0xFFFFL).toInt()
                    }
                }

                // Update cumulative crank revolutions (for Cadence in CPS 0x2A63)
                if (snap.cadence > 0f) {
                    crankRevAccumulator += (snap.cadence / 60.0) * dtSec
                    val wholeRevs = crankRevAccumulator.toInt()
                    if (wholeRevs > 0) {
                        cumulativeCrankRevs = (cumulativeCrankRevs + wholeRevs) and 0xFFFF
                        crankRevAccumulator -= wholeRevs
                        // 1/1024 second units per Bluetooth SIG CPS spec
                        lastCrankEventTime1024 = ((now * 1024L / 1000L) and 0xFFFFL).toInt()
                    }
                }

                // Notify FTMS subscribers
                if (indoorBikeSubscribers.isNotEmpty()) {
                    val payload = buildIndoorBikeDataBytes(snap)
                    indoorBikeDataChar?.let { char ->
                        char.value = payload
                        for (device in indoorBikeSubscribers) {
                            try {
                                gattServer?.notifyCharacteristicChanged(device, char, false)
                                delay(15)
                            } catch (_: Exception) {
                            }
                        }
                    }
                }

                // Notify CPS subscribers
                if (cpsSubscribers.isNotEmpty()) {
                    val payload = buildCpsMeasurementBytes(snap.power)
                    cpsMeasurementChar?.let { char ->
                        char.value = payload
                        for (device in cpsSubscribers) {
                            try {
                                gattServer?.notifyCharacteristicChanged(device, char, false)
                                delay(15)
                            } catch (_: Exception) {
                            }
                        }
                    }
                }

                delay(NOTIFY_INTERVAL_MS)
            }
        }
    }

    private fun buildFtmsFeatureBytes(): ByteArray {
        // Fitness Machine Features:
        // Bit 1: Cadence Supported (0x0002)
        // Bit 7: Resistance Level Supported (0x0080)
        // Bit 10: Heart Rate Measurement Supported (0x0400)
        // Bit 14: Power Measurement Supported (0x4000)
        val machineFeatures = 0x00004482
        val targetFeatures = 0x00000000
        return ByteBuffer.allocate(8)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(machineFeatures)
            .putInt(targetFeatures)
            .array()
    }

    private fun buildResistanceRangeBytes(): ByteArray {
        return ByteBuffer.allocate(6)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0)   // Min: 0
            .putShort(100) // Max: 100
            .putShort(1)   // Step: 1
            .array()
    }

    private fun buildPowerRangeBytes(): ByteArray {
        return ByteBuffer.allocate(6)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0)    // Min: 0 W
            .putShort(2000) // Max: 2000 W
            .putShort(1)    // Step: 1 W
            .array()
    }

    private fun buildCpsFeatureBytes(): ByteArray {
        // Bit 2: Wheel Revolution Data Supported (0x04)
        // Bit 3: Crank Revolution Data Supported (0x08)
        return ByteBuffer.allocate(4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x0000000C)
            .array()
    }

    private fun buildIndoorBikeDataBytes(snap: Snapshot): ByteArray {
        // Flags:
        // Bit 0 (0x0001) = 0 -> Instantaneous Speed present
        // Bit 2 (0x0004) = 1 -> Instantaneous Cadence present
        // Bit 5 (0x0020) = 1 -> Resistance Level present
        // Bit 6 (0x0040) = 1 -> Instantaneous Power present
        // Bit 9 (0x0200) = 1 -> Heart Rate present (when > 0)
        val hasHr = snap.heartRate != null && snap.heartRate > 0
        var flags = 0x0004 or 0x0020 or 0x0040
        if (hasHr) flags = flags or 0x0200

        val size = if (hasHr) 11 else 10
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(flags.toShort())

        // Speed: 0.01 km/h uint16
        val speedKphX100 = (snap.speedMph * MPH_TO_KPH * 100f).roundToInt().coerceIn(0, 65535)
        buf.putShort(speedKphX100.toShort())

        // Cadence: 0.5 rpm uint16
        val cadenceX2 = (snap.cadence * 2f).roundToInt().coerceIn(0, 65535)
        buf.putShort(cadenceX2.toShort())

        // Resistance: sint16
        val resistanceVal = snap.resistance.roundToInt().coerceIn(-32768, 32767)
        buf.putShort(resistanceVal.toShort())

        // Power: sint16 (Watts)
        val powerWatts = snap.power.roundToInt().coerceIn(-32768, 32767)
        buf.putShort(powerWatts.toShort())

        if (hasHr) {
            buf.put((snap.heartRate!! and 0xFF).toByte())
        }
        return buf.array()
    }

    private fun buildCpsMeasurementBytes(power: Float): ByteArray {
        // Flags:
        // Bit 4 (0x0010) = Wheel Revolution Data Present
        // Bit 5 (0x0020) = Crank Revolution Data Present
        val flags = 0x0030
        val powerWatts = power.roundToInt().coerceIn(-32768, 32767)
        return ByteBuffer.allocate(14)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putShort(flags.toShort())
            .putShort(powerWatts.toShort())
            .putInt(cumulativeWheelRevs.toInt())
            .putShort(lastWheelEventTime2048.toShort())
            .putShort(cumulativeCrankRevs.toShort())
            .putShort(lastCrankEventTime1024.toShort())
            .array()
    }

    fun stop() {
        scope.cancel()
        try {
            advertiser?.stopAdvertising(advertiseCallback)
        } catch (_: Exception) {
        }
        advertiser = null
        try {
            gattServer?.close()
        } catch (_: Exception) {
        }
        gattServer = null
        connectedDevices.clear()
        indoorBikeSubscribers.clear()
        cpsSubscribers.clear()
        controlPointSubscribers.clear()
        _connectedDevicesCount.value = 0
        _status.value = "Idle"
    }
}
