package com.spop.poverlay.overlay

import android.app.Application
import android.content.Intent
import android.text.format.DateUtils
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spop.poverlay.ConfigurationRepository
import com.spop.poverlay.GrupettoApplication
import com.spop.poverlay.profile.ProfileRepository
import com.spop.poverlay.remote.RemoteSensorInterface
import com.spop.poverlay.sensor.heartrate.HeartRateManager
import com.spop.poverlay.sensor.interfaces.SensorInterface
import com.spop.poverlay.session.WorkoutSession
import com.spop.poverlay.strava.StravaService
import com.spop.poverlay.util.tickerFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

private const val MilesToKm = 1.60934
private const val MetersToMiles = 0.000621371
private const val CaloriesPerJoule = 4184.0
private const val CyclingEfficiency = 0.24

class OverlayTimerViewModel(
    application: Application,
    private val configurationRepository: ConfigurationRepository,
    private val sensorInterface: SensorInterface
) : AndroidViewModel(application) {

    private val app = application as GrupettoApplication
    private val profileRepository: ProfileRepository = app.profileRepository
    private val stravaService: StravaService = app.stravaService

    val showTimerWhenMinimized
        get() = configurationRepository.showTimerWhenMinimized

    val useMph = profileRepository.activeProfile.map { it.useMph }

    private val _timerState = MutableStateFlow(TimerState.Stopped)
    val timerState = _timerState.asStateFlow()

    // For backwards compatibility with minimized view
    val timerPaused = _timerState.map { it == TimerState.Paused }

    private val mutableElapsedTimeSeconds = MutableStateFlow(0L)
    val elapsedTimeSeconds = mutableElapsedTimeSeconds.asStateFlow()

    private val mutableDistanceMeters = MutableStateFlow(0f)
    private var caloriesJoulesAcc = 0.0

    private var currentSession: WorkoutSession? = null

    val timerLabel = _timerState.flatMapLatest { state ->
        if (state != TimerState.Stopped) {
            mutableElapsedTimeSeconds.map { seconds ->
                DateUtils.formatElapsedTime(seconds)
            }
        } else {
            flowOf("00:00")
        }
    }

    val distanceValue = combine(
        mutableDistanceMeters, useMph
    ) { meters, isMph ->
        val miles = meters * MetersToMiles
        val value = if (isMph) miles else miles * MilesToKm
        "%.2f".format(value)
    }

    val distanceLabel = useMph.map { if (it) "mi" else "km" }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            var latestPower = 0f
            var latestCadence = 0f
            var latestSpeedMph = 0f
            var latestHeartRate: Int? = null

            launch { sensorInterface.power.collect { latestPower = it } }
            launch { sensorInterface.cadence.collect { latestCadence = it } }
            launch { sensorInterface.speed.collect { latestSpeedMph = it } }
            launch {
                combine(
                    HeartRateManager.heartRate,
                    RemoteSensorInterface.remoteHeartRate
                ) { localHr, remoteHr -> localHr ?: remoteHr }
                    .collect { latestHeartRate = it }
            }

            tickerFlow(period = 1.seconds).collect {
                if (_timerState.value == TimerState.Running) {
                    mutableElapsedTimeSeconds.value += 1L
                    val speedMps = latestSpeedMph * 0.44704f
                    val newDistance = mutableDistanceMeters.value + speedMps
                    mutableDistanceMeters.value = newDistance

                    if (latestPower > 0f) {
                        caloriesJoulesAcc += latestPower * 1.0
                    }
                    val currentCalories = (caloriesJoulesAcc / CaloriesPerJoule / CyclingEfficiency).toInt()

                    currentSession?.addPoint(
                        power = latestPower,
                        cadence = latestCadence,
                        speedMph = latestSpeedMph,
                        cumulativeDistanceMeters = newDistance,
                        hr = latestHeartRate,
                        calories = currentCalories
                    )
                }
            }
        }
    }

    fun onStartClicked() {
        if (_timerState.value == TimerState.Stopped) {
            currentSession = WorkoutSession()
            mutableElapsedTimeSeconds.value = 0L
            mutableDistanceMeters.value = 0f
            caloriesJoulesAcc = 0.0
        }
        _timerState.value = TimerState.Running
    }

    fun onPauseClicked() {
        _timerState.value = TimerState.Paused
    }

    fun onResumeClicked() {
        _timerState.value = TimerState.Running
    }

    fun onStopAndUploadClicked() {
        _timerState.value = TimerState.Stopped
        val sessionToExport = currentSession
        currentSession = null

        val seconds = mutableElapsedTimeSeconds.value
        if (sessionToExport != null && seconds >= 3) {
            sessionToExport.finish()
            uploadToStravaIfConfigured(sessionToExport)
        } else {
            showToast("Session discarded (too short).")
        }
    }

    fun onCloseOverlayClicked() {
        app.stopService(Intent(app, OverlayService::class.java))
    }

    fun onTimerTap() {
        when (_timerState.value) {
            TimerState.Stopped -> onStartClicked()
            TimerState.Running -> onPauseClicked()
            TimerState.Paused -> onResumeClicked()
        }
    }

    fun onTimerLongPress() {
        if (_timerState.value != TimerState.Stopped) {
            onStopAndUploadClicked()
        }
    }

    private fun uploadToStravaIfConfigured(session: WorkoutSession) {
        val profile = profileRepository.activeProfile.value

        if (!profile.isStravaConnected) {
            showToast("Session finished! (${DateUtils.formatElapsedTime(mutableElapsedTimeSeconds.value)}). Log in to Strava in Grupetto settings to sync.")
            return
        }

        showToast("Uploading session to Strava...")
        viewModelScope.launch(Dispatchers.IO) {
            val tcx = session.toTcx("Peloton Ride - ${profile.name}")
            val result = stravaService.uploadActivity(profile, tcx)
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = {
                        showToast("Successfully uploaded ride to Strava! 🚴")
                    },
                    onFailure = { err ->
                        Timber.e(err, "Strava upload failed")
                        showToast("Strava upload failed: ${err.message}. Please re-login to Strava.")
                    }
                )
            }
        }
    }

    private fun showToast(msg: String) {
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
        }
    }
}
