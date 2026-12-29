package com.spop.poverlay

import android.app.Application
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import com.spop.poverlay.overlay.OverlayService
import com.spop.poverlay.ble.BleTrainerBroadcaster
import com.spop.poverlay.profile.ProfileRepository
import com.spop.poverlay.profile.UserProfile
import com.spop.poverlay.releases.Release
import com.spop.poverlay.releases.ReleaseChecker
import com.spop.poverlay.remote.DiscoveredMaster
import com.spop.poverlay.remote.GrupettoRemoteDiscovery
import com.spop.poverlay.remote.GrupettoServer
import com.spop.poverlay.remote.NetworkUtils
import com.spop.poverlay.remote.RemoteConnectionState
import com.spop.poverlay.remote.RemoteSensorInterface
import com.spop.poverlay.sensor.heartrate.HeartRateDevice
import com.spop.poverlay.sensor.heartrate.HeartRateManager
import com.spop.poverlay.strava.StravaService
import kotlinx.coroutines.flow.StateFlow
import timber.log.Timber

class ConfigurationViewModel(
    application: Application,
    private val configurationRepository: ConfigurationRepository,
    private val releaseChecker: ReleaseChecker
) : AndroidViewModel(application) {

    private val app = application as GrupettoApplication
    val profileRepository: ProfileRepository = app.profileRepository
    val stravaService: StravaService = app.stravaService

    val profiles: StateFlow<List<UserProfile>> = profileRepository.profiles
    val activeProfile: StateFlow<UserProfile> = profileRepository.activeProfile

    // Heart Rate Monitor states
    val hrConnectedDevice: StateFlow<HeartRateDevice?> = HeartRateManager.connectedDevice
    val hrConnectingDevice: StateFlow<HeartRateDevice?> = HeartRateManager.connectingDevice
    val hrDiscoveredDevices: StateFlow<List<HeartRateDevice>> = HeartRateManager.discoveredDevices
    val hrSavedDevices: StateFlow<List<HeartRateDevice>> = HeartRateManager.savedDevices
    val hrStatus: StateFlow<String> = HeartRateManager.status
    val hrBpm: StateFlow<Int?> = HeartRateManager.heartRate

    val finishActivity = MutableLiveData<Unit>()
    val requestOverlayPermission = MutableLiveData<Unit>()
    val requestRestart = MutableLiveData<Unit>()
    val showPermissionInfo = mutableStateOf(false)
    val infoPopup = MutableLiveData<String>()
    val openStravaWebLogin = MutableLiveData<Unit>()

    var latestRelease = mutableStateOf<Release?>(null)

    val showTimerWhenMinimized
        get() = configurationRepository.showTimerWhenMinimized

    // Master / Remote Client states
    val isRemoteClientMode: StateFlow<Boolean> = configurationRepository.isRemoteClientMode
    val serverOnlyNoOverlay: StateFlow<Boolean> = configurationRepository.serverOnlyNoOverlay
    val remoteHostIp: StateFlow<String> = configurationRepository.remoteHostIp
    val broadcastDataEnabled: StateFlow<Boolean> = configurationRepository.broadcastDataEnabled

    val isServiceRunning: StateFlow<Boolean> = OverlayService.isServiceRunning
    val serverIpAddress: StateFlow<String?> = GrupettoServer.localIpAddress
    val serverConnectedClients: StateFlow<Int> = GrupettoServer.connectedClientsCount
    val bleBroadcastStatus: StateFlow<String> = BleTrainerBroadcaster.status
    val bleConnectedClients: StateFlow<Int> = BleTrainerBroadcaster.connectedDevicesCount
    val deviceLocalIp: String? = NetworkUtils.getLocalWifiIpAddress(application)

    val discoveredMasters: StateFlow<List<DiscoveredMaster>> = GrupettoRemoteDiscovery.discoveredMasters
    val isScanningMasters: StateFlow<Boolean> = GrupettoRemoteDiscovery.isScanning
    val remoteConnectionState: StateFlow<RemoteConnectionState> = RemoteSensorInterface.connectionState

    init {
        updatePermissionState()
        try {
            HeartRateManager.start(application)
        } catch (e: Exception) {
            Timber.e(e, "Failed to start HeartRateManager")
        }
        if (configurationRepository.isRemoteClientMode.value) {
            GrupettoRemoteDiscovery.startScanning()
        }
    }

    override fun onCleared() {
        super.onCleared()
        GrupettoRemoteDiscovery.stopScanning()
    }

    private fun updatePermissionState() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            showPermissionInfo.value = !Settings.canDrawOverlays(getApplication())
        } else {
            showPermissionInfo.value = false
        }
    }

    fun startHeartRateDiscovery() {
        HeartRateManager.startDiscovery()
    }

    fun stopHeartRateDiscovery() {
        HeartRateManager.stopDiscovery()
    }

    fun connectHeartRateDevice(device: HeartRateDevice) {
        HeartRateManager.connectTo(device)
    }

    fun disconnectHeartRateDevice() {
        HeartRateManager.disconnectCurrent()
    }

    fun forgetHeartRateDevice(address: String) {
        HeartRateManager.forgetDevice(address)
    }

    fun onSelectProfile(profileId: String) {
        profileRepository.setActiveProfile(profileId)
    }

    fun onAddProfile(name: String) {
        if (name.isNotBlank()) {
            profileRepository.addProfile(name.trim())
        }
    }

    fun onDeleteProfile(profileId: String) {
        profileRepository.deleteProfile(profileId)
    }

    fun onConnectStravaClicked() {
        openStravaWebLogin.value = Unit
    }

    fun onStravaCookiesCaptured(cookies: String) {
        val current = activeProfile.value
        val updated = current.copy(
            stravaAthleteName = "${current.name} (Strava Web)",
            stravaSessionCookies = cookies
        )
        profileRepository.updateProfile(updated)
        infoPopup.postValue("Connected to Strava for ${current.name}!")
    }

    fun onDisconnectStravaClicked() {
        val current = activeProfile.value
        val updated = current.copy(
            stravaAthleteName = null,
            stravaSessionCookies = null,
            stravaAccessToken = null,
            stravaRefreshToken = null,
            stravaExpiresAtEpochSec = 0L
        )
        profileRepository.updateProfile(updated)
        infoPopup.value = "Strava disconnected for ${current.name}"
    }

    fun onShowTimerWhenMinimizedClicked(isChecked: Boolean) {
        configurationRepository.setShowTimerWhenMinimized(isChecked)
    }

    fun onRemoteClientModeChanged(isRemote: Boolean) {
        configurationRepository.setIsRemoteClientMode(isRemote)
        if (isRemote) {
            GrupettoRemoteDiscovery.startScanning()
        } else {
            GrupettoRemoteDiscovery.stopScanning()
        }
    }

    fun onServerOnlyChanged(serverOnly: Boolean) {
        configurationRepository.setServerOnlyNoOverlay(serverOnly)
    }

    fun onRemoteHostIpChanged(ip: String) {
        configurationRepository.setRemoteHostIp(ip)
    }

    fun onBroadcastDataChanged(enabled: Boolean) {
        configurationRepository.setBroadcastDataEnabled(enabled)
    }

    fun onStartMasterScan() {
        GrupettoRemoteDiscovery.startScanning()
    }

    fun onStopMasterScan() {
        GrupettoRemoteDiscovery.stopScanning()
    }

    fun onStartServiceClicked() {
        if (isRemoteClientMode.value && remoteHostIp.value.isBlank()) {
            infoPopup.value = "Select a discovered Peloton bike or enter its IP address first."
            return
        }
        Timber.i("Starting service")
        ContextCompat.startForegroundService(
            getApplication(),
            Intent(getApplication(), OverlayService::class.java)
        )
        // Stay on screen in Server-Only mode so user can see IP & connected clients
        if (isRemoteClientMode.value || !serverOnlyNoOverlay.value) {
            finishActivity.value = Unit
        }
    }

    fun onStopServiceClicked() {
        getApplication<Application>().stopService(
            Intent(getApplication(), OverlayService::class.java)
        )
    }

    fun onGrantPermissionClicked() {
        requestOverlayPermission.value = Unit
    }

    fun onRestartClicked() {
        requestRestart.value = Unit
    }

    fun onClickedRelease(release: Release) {
        val browserIntent = Intent(Intent.ACTION_VIEW, release.url)
        getApplication<Application>().startActivity(browserIntent)
    }

    fun onResume() {
        updatePermissionState()
    }

    fun onOverlayPermissionRequestCompleted(isPermissionGranted: Boolean) {
        updatePermissionState()
    }
}
