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
import com.spop.poverlay.profile.ProfileRepository
import com.spop.poverlay.profile.UserProfile
import com.spop.poverlay.releases.Release
import com.spop.poverlay.releases.ReleaseChecker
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

    init {
        updatePermissionState()
        try {
            HeartRateManager.start(application)
        } catch (e: Exception) {
            Timber.e(e, "Failed to start HeartRateManager")
        }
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
            stravaSessionCookies = null
        )
        profileRepository.updateProfile(updated)
        infoPopup.value = "Strava disconnected for ${current.name}"
    }

    fun onShowTimerWhenMinimizedClicked(isChecked: Boolean) {
        configurationRepository.setShowTimerWhenMinimized(isChecked)
    }

    fun onStartServiceClicked() {
        Timber.i("Starting service")
        ContextCompat.startForegroundService(
            getApplication(),
            Intent(getApplication(), OverlayService::class.java)
        )
        finishActivity.value = Unit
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
