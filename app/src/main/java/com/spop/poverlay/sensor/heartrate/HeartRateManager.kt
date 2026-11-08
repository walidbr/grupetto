package com.spop.poverlay.sensor.heartrate

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.SharedPreferences
import android.os.ParcelUuid
import com.spop.poverlay.sensor.shouldDiscoverSensor
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class HeartRateDevice(
    val address: String,
    val name: String?,
)

object HeartRateManager {
    private const val PrefsName = "heart_rate"
    private const val PrefSavedDevices = "hr_saved_devices"
    private const val PrefSelectedDevice = "hr_selected_device"
    private const val PrefNamePrefix = "hr_name_"
    private const val PrefZone12 = "hr_zone_12"
    private const val PrefZone23 = "hr_zone_23"
    private const val PrefZone34 = "hr_zone_34"
    private const val PrefZone45 = "hr_zone_45"
    private const val PrefMatchByName = "hr_match_by_name"

    private const val ReconnectDelayMs = 3_000L
    private const val AutoReconnectScanMs = 10_000L
    private const val StaleHeartRateTimeoutMs = 12_000L
    private const val PendingConnectTimeoutMs = 30_000L

    private const val DefaultZone12 = 108
    private const val DefaultZone23 = 126
    private const val DefaultZone34 = 144
    private const val DefaultZone45 = 162

    private val HR_SERVICE: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
    private val HR_MEASUREMENT: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
    private val CCC_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private val _heartRate = MutableStateFlow<Int?>(null)
    val heartRate: StateFlow<Int?> = _heartRate

    private val _connectedDevice = MutableStateFlow<HeartRateDevice?>(null)
    val connectedDevice: StateFlow<HeartRateDevice?> = _connectedDevice

    private val _connectingDevice = MutableStateFlow<HeartRateDevice?>(null)
    val connectingDevice: StateFlow<HeartRateDevice?> = _connectingDevice

    private val _status = MutableStateFlow("No heart-rate monitor selected")
    val status: StateFlow<String> = _status
    private fun deviceName(address: String) = _savedDevices.value.firstOrNull { it.address == address }?.name
        ?: prefs?.getString(PrefNamePrefix + address, null) ?: address

    private val _discoveredDevices = MutableStateFlow<List<HeartRateDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<HeartRateDevice>> = _discoveredDevices

    private val _savedDevices = MutableStateFlow<List<HeartRateDevice>>(emptyList())
    val savedDevices: StateFlow<List<HeartRateDevice>> = _savedDevices

    private val _zone12 = MutableStateFlow<Int?>(DefaultZone12)
    val zone12: StateFlow<Int?> = _zone12

    private val _zone23 = MutableStateFlow<Int?>(DefaultZone23)
    val zone23: StateFlow<Int?> = _zone23

    private val _zone34 = MutableStateFlow<Int?>(DefaultZone34)
    val zone34: StateFlow<Int?> = _zone34

    private val _zone45 = MutableStateFlow<Int?>(DefaultZone45)
    val zone45: StateFlow<Int?> = _zone45

    private val _heartRateZones = MutableStateFlow<List<Int>?>(null)
    val heartRateZones: StateFlow<List<Int>?> = _heartRateZones

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning

    private val _matchByName = MutableStateFlow(true)
    val matchByName: StateFlow<Boolean> = _matchByName

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var prefs: SharedPreferences? = null
    internal var bluetoothAccess: HeartRateBluetoothAccess? = null
    private var bluetoothGatt: BluetoothGatt? = null
    private var isManaging = false
    private var manualDisconnectRequested = false
    private var selectedAddress: String? = null
    private var pendingConnectTarget: HeartRateDevice? = null
    private var pendingConnectStartedAtMs: Long? = null
    private var nextConnectAttemptAtMs = 0L
    private var discoveryCallback: ScanCallback? = null
    private var scanStartedAtMs = 0L
    private var nextScanAtMs = 0L
    private var lastHeartRateReceivedAtMs: Long? = null
    private val stopped = AtomicBoolean(false)

    fun start(context: Context) {
        stopped.set(false)
        prefs = context.getSharedPreferences(PrefsName, Context.MODE_PRIVATE)
        bluetoothAccess = HeartRateBluetoothAccess(context)
        loadSavedDevices()
        loadHeartRateZones()
        _matchByName.value = prefs?.getBoolean(PrefMatchByName, true) ?: true
        selectedAddress = prefs?.getString(PrefSelectedDevice, null)

        scope.launch {
            while (!stopped.get()) {
                val now = monotonicTimeMs()
                synchronized(this@HeartRateManager) {
                    val target = pendingConnectTarget
                    val startedAt = pendingConnectStartedAtMs
                    if (target != null && startedAt != null && now - startedAt > PendingConnectTimeoutMs) {
                        Timber.w("HR pending connection to %s timed out after %s ms; clearing", target.address, PendingConnectTimeoutMs)
                        releaseCurrentGatt()
                        nextConnectAttemptAtMs = now + ReconnectDelayMs
                    }
                    val lastHr = lastHeartRateReceivedAtMs
                    if (_heartRate.value != null && lastHr != null && now - lastHr > StaleHeartRateTimeoutMs) {
                        Timber.w("HR data stale for %s ms; clearing reading", StaleHeartRateTimeoutMs)
                        _heartRate.value = null
                    }
                    if (discoveryCallback != null && now - scanStartedAtMs > AutoReconnectScanMs) {
                        stopDiscovery()
                        nextScanAtMs = now + ReconnectDelayMs
                    }
                    if (shouldScan() && discoveryCallback == null && now >= nextScanAtMs) {
                        startDiscovery(if (isManaging) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_LOW_POWER)
                    }
                    if (bluetoothGatt == null && selectedAddress != null && now >= nextConnectAttemptAtMs) {
                        connectToAddress(selectedAddress!!)
                    }
                }
                delay(1000)
            }
        }
    }

    fun stop() {
        stopped.set(true)
        synchronized(this) {
            stopDiscovery()
            releaseCurrentGatt()
        }
    }

    private fun monotonicTimeMs() = System.nanoTime() / 1_000_000L

    private fun loadSavedDevices() {
        val saved = prefs?.getStringSet(PrefSavedDevices, emptySet()) ?: emptySet()
        val devices = saved.mapNotNull { address ->
            val name = prefs?.getString(PrefNamePrefix + address, null)
            HeartRateDevice(address, name)
        }
        _savedDevices.value = devices
    }

    private fun saveDevice(device: HeartRateDevice) {
        val current = _savedDevices.value.filter { it.address != device.address }
        val updated = current + device
        _savedDevices.value = updated
        prefs?.edit {
            putStringSet(PrefSavedDevices, updated.map { it.address }.toSet())
            if (device.name != null) {
                putString(PrefNamePrefix + device.address, device.name)
            }
            putString(PrefSelectedDevice, device.address)
        }
    }

    fun forgetDevice(address: String) {
        synchronized(this) {
            if (selectedAddress == address) {
                disconnectCurrent()
            }
            val updated = _savedDevices.value.filter { it.address != address }
            _savedDevices.value = updated
            prefs?.edit {
                putStringSet(PrefSavedDevices, updated.map { it.address }.toSet())
                remove(PrefNamePrefix + address)
            }
        }
    }

    fun setManaging(active: Boolean) {
        synchronized(this) {
            isManaging = active
            if (active) {
                manualDisconnectRequested = false
                stopDiscovery()
                startDiscovery(ScanSettings.SCAN_MODE_LOW_LATENCY)
            } else {
                updateIdleStatus()
            }
        }
    }

    private fun shouldScan(): Boolean {
        if (stopped.get()) return false
        if (bluetoothGatt != null) return false
        if (isManaging) return true
        return _savedDevices.value.isNotEmpty() && !manualDisconnectRequested
    }

    @Synchronized
    fun startDiscovery(scanMode: Int = ScanSettings.SCAN_MODE_LOW_LATENCY) {
        val access = bluetoothAccess ?: return
        if (!access.canScan()) {
            stopDiscovery()
            if (bluetoothGatt == null) _status.value = "Bluetooth & Location permissions required"
            return
        }
        if (_isScanning.value) return

        // Scan WITHOUT filter so Garmin watches and other BLE HR broadcasters are not hidden
        val settings = ScanSettings.Builder().setScanMode(scanMode).build()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                synchronized(this@HeartRateManager) {
                    if (discoveryCallback !== this) return
                    val device = result.device ?: return
                    val scanRecord = result.scanRecord

                    val hasHrService = scanRecord?.serviceUuids?.any { it.uuid == HR_SERVICE } == true
                    val deviceName = device.name ?: scanRecord?.deviceName
                    val isLikelyHr = hasHrService ||
                            (deviceName != null && (
                                deviceName.contains("Garmin", ignoreCase = true) ||
                                deviceName.contains("HR", ignoreCase = true) ||
                                deviceName.contains("Heart", ignoreCase = true) ||
                                deviceName.contains("Polar", ignoreCase = true) ||
                                deviceName.contains("Wahoo", ignoreCase = true) ||
                                deviceName.contains("Whoop", ignoreCase = true) ||
                                deviceName.contains("Forerunner", ignoreCase = true) ||
                                deviceName.contains("Fenix", ignoreCase = true) ||
                                deviceName.contains("Venu", ignoreCase = true) ||
                                deviceName.contains("Vivoactive", ignoreCase = true)
                            ))

                    if (!isLikelyHr && !isManaging) return

                    val info = HeartRateDevice(device.address, deviceName)
                    Timber.i("Discovered BLE device: %s (%s)", info.name, info.address)
                    if (maybeAutoConnectSaved(info)) return
                    addDiscoveredDevice(info)
                }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { onScanResult(0, it) }
            }

            override fun onScanFailed(errorCode: Int) {
                synchronized(this@HeartRateManager) {
                    if (discoveryCallback !== this) return
                    discoveryCallback = null
                    nextScanAtMs = monotonicTimeMs() + ReconnectDelayMs
                    _isScanning.value = false
                    if (bluetoothGatt == null) _status.value = "HR scan failed ($errorCode)"
                    Timber.w("HR scan failed: %s", errorCode)
                }
            }
        }

        scanStartedAtMs = monotonicTimeMs()
        discoveryCallback = callback
        _isScanning.value = true
        if (bluetoothGatt == null) _status.value = selectedAddress?.let { "Searching for ${deviceName(it)}" }
            ?: "Scanning for Garmin / HR monitors..."

        // Empty filter list allows finding devices where HR UUID isn't in advertisement packets
        if (!access.startScan(emptyList(), settings, callback)) {
            discoveryCallback = null
            nextScanAtMs = monotonicTimeMs() + ReconnectDelayMs
            _isScanning.value = false
            if (bluetoothGatt == null) _status.value = "Bluetooth scan unavailable"
        }
    }

    @Synchronized
    fun stopDiscovery() {
        val callback = discoveryCallback
        discoveryCallback = null
        _isScanning.value = false
        if (callback != null) bluetoothAccess?.stopScan(callback)
    }

    private fun addDiscoveredDevice(device: HeartRateDevice) {
        val current = _discoveredDevices.value
        if (current.none { it.address == device.address }) {
            _discoveredDevices.value = current + device
        } else if (device.name != null) {
            _discoveredDevices.value = current.map {
                if (it.address == device.address && it.name == null) device else it
            }
        }
    }

    private fun maybeAutoConnectSaved(info: HeartRateDevice): Boolean {
        if (manualDisconnectRequested) return false
        val saved = _savedDevices.value
        val matchesAddress = saved.any { it.address == info.address }
        val matchesName = _matchByName.value && info.name != null && saved.any { it.name == info.name }

        if (matchesAddress || matchesName) {
            Timber.i("Auto-connecting to saved HR device: %s (%s)", info.name, info.address)
            connectTo(info)
            return true
        }
        return false
    }

    @Synchronized
    fun connectTo(device: HeartRateDevice) {
        manualDisconnectRequested = false
        saveDevice(device)
        selectedAddress = device.address
        stopDiscovery()
        connectToAddress(device.address)
    }

    private fun connectToAddress(address: String) {
        val access = bluetoothAccess ?: return
        if (bluetoothGatt != null) return

        val device = access.remoteDevice(address) ?: return
        val info = HeartRateDevice(address, deviceName(address))
        pendingConnectTarget = info
        pendingConnectStartedAtMs = monotonicTimeMs()
        _connectingDevice.value = info
        _status.value = "Connecting to ${info.name ?: info.address}..."

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                synchronized(this@HeartRateManager) {
                    when (newState) {
                        BluetoothProfile.STATE_CONNECTED -> {
                            Timber.i("Connected to GATT for %s, discovering services...", address)
                            _status.value = "Connected to ${info.name ?: info.address}"
                            _connectedDevice.value = info
                            _connectingDevice.value = null
                            pendingConnectTarget = null
                            pendingConnectStartedAtMs = null
                            access.discoverServices(gatt)
                        }
                        BluetoothProfile.STATE_DISCONNECTED -> {
                            Timber.i("Disconnected from GATT for %s", address)
                            releaseCurrentGatt()
                            _connectedDevice.value = null
                            _connectingDevice.value = null
                            _heartRate.value = null
                            updateIdleStatus()
                            nextConnectAttemptAtMs = monotonicTimeMs() + ReconnectDelayMs
                        }
                        else -> {
                            Unit
                        }
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    val hrService = gatt.getService(HR_SERVICE)
                    if (hrService != null) {
                        val hrChar = hrService.getCharacteristic(HR_MEASUREMENT)
                        if (hrChar != null) {
                            val desc = hrChar.getDescriptor(CCC_UUID)
                            if (desc != null) {
                                access.enableNotifications(gatt, hrChar, desc)
                                access.requestLowPowerConnection(gatt)
                                Timber.i("HR measurement notifications enabled for %s", address)
                            }
                        }
                    }
                }
            }

            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                if (characteristic.uuid == HR_MEASUREMENT) {
                    val value = characteristic.value ?: return
                    val bpm = parseHeartRate(value)
                    if (bpm > 0) {
                        lastHeartRateReceivedAtMs = monotonicTimeMs()
                        _heartRate.value = bpm
                    }
                }
            }
        }

        bluetoothGatt = access.connect(device, gattCallback)
    }

    private fun parseHeartRate(data: ByteArray): Int {
        if (data.isEmpty()) return 0
        val flag = data[0].toInt()
        val format16Bit = (flag and 0x01) != 0
        return if (format16Bit && data.size >= 3) {
            (data[1].toInt() and 0xFF) or ((data[2].toInt() and 0xFF) shl 8)
        } else if (data.size >= 2) {
            data[1].toInt() and 0xFF
        } else {
            0
        }
    }

    @Synchronized
    fun disconnectCurrent() {
        manualDisconnectRequested = true
        stopDiscovery()
        selectedAddress = null
        prefs?.edit { remove(PrefSelectedDevice) }
        releaseCurrentGatt()
        _status.value = "Heart-rate monitor disconnected"
        _connectedDevice.value = null
        _connectingDevice.value = null
        _heartRate.value = null
    }

    private fun releaseCurrentGatt() {
        bluetoothGatt?.let { gatt ->
            bluetoothAccess?.disconnect(gatt)
            bluetoothAccess?.close(gatt)
        }
        bluetoothGatt = null
        pendingConnectTarget = null
        pendingConnectStartedAtMs = null
    }

    private fun updateIdleStatus() {
        _status.value = if (_connectedDevice.value != null) {
            "Connected to ${_connectedDevice.value?.name ?: _connectedDevice.value?.address}"
        } else if (selectedAddress != null) {
            "Searching for ${deviceName(selectedAddress!!)}"
        } else {
            "No heart-rate monitor selected"
        }
    }

    fun setMatchByName(enabled: Boolean) {
        _matchByName.value = enabled
        prefs?.edit { putBoolean(PrefMatchByName, enabled) }
    }

    private fun loadHeartRateZones() {
        _zone12.value = prefs?.getInt(PrefZone12, DefaultZone12) ?: DefaultZone12
        _zone23.value = prefs?.getInt(PrefZone23, DefaultZone23) ?: DefaultZone23
        _zone34.value = prefs?.getInt(PrefZone34, DefaultZone34) ?: DefaultZone34
        _zone45.value = prefs?.getInt(PrefZone45, DefaultZone45) ?: DefaultZone45
        _heartRateZones.value = listOf(_zone12.value!!, _zone23.value!!, _zone34.value!!, _zone45.value!!)
    }
}
