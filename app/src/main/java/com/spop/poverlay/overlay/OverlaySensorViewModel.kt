package com.spop.poverlay.overlay

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spop.poverlay.GrupettoApplication
import com.spop.poverlay.MainActivity
import com.spop.poverlay.profile.ProfileRepository
import com.spop.poverlay.remote.RemoteSensorInterface
import com.spop.poverlay.sensor.DeadSensorDetector
import com.spop.poverlay.sensor.heartrate.HeartRateManager
import com.spop.poverlay.sensor.interfaces.SensorInterface
import com.spop.poverlay.util.smoothSensorValue
import com.spop.poverlay.util.tickerFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

private const val MphToKph = 1.60934
// Gross Mechanical Efficiency (GME) method:
// Calories (kcal) = Work (Joules) / 4184 / 0.24
private const val CaloriesPerJoule = 4184.0
private const val CyclingEfficiency = 0.24

class OverlaySensorViewModel(
    application: Application,
    private val sensorInterface: SensorInterface,
    private val deadSensorDetector: DeadSensorDetector
) : AndroidViewModel(application) {

    companion object {
        val GraphUpdatePeriod = 200.milliseconds
        const val GraphMaxDataPoints = 300
    }

    private val profileRepository: ProfileRepository =
        (application as GrupettoApplication).profileRepository

    private val mutableIsMinimized = MutableStateFlow(false)
    val isMinimized = mutableIsMinimized.asStateFlow()

    private val mutableErrorMessage = MutableStateFlow<String?>(null)
    val errorMessage = mutableErrorMessage.asStateFlow()

    fun onDismissErrorPressed() {
        mutableErrorMessage.tryEmit(null)
    }

    fun onOverlayPressed() {
        mutableIsMinimized.apply { value = !value }
    }

    fun onOverlayDoubleTap() {
        getApplication<Application>().apply {
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(intent)
        }
    }

    private fun onDeadSensor() {
        mutableErrorMessage
            .tryEmit(
                "The sensors seem to have fallen asleep." +
                        " You may need to restart your Peloton by removing the" +
                        " power adapter momentarily to restore them."
            )
    }

    val useMph = profileRepository.activeProfile.map { it.useMph }

    val powerValue = sensorInterface.power
        .map { "%.0f".format(it) }
    val rpmValue = sensorInterface.cadence
        .map { "%.0f".format(it) }
    val resistanceValue = sensorInterface.resistance
        .map { "%.0f".format(it) }

    val speedValue = combine(
        sensorInterface.speed, useMph
    ) { speed, isMph ->
        val value = if (isMph) speed else speed * MphToKph
        "%.1f".format(value)
    }

    val speedLabel = useMph.map { if (it) "mph" else "kph" }

    // Heart Rate from local HeartRateManager, falling back to Master's broadcast HR in Client mode
    val heartRateValue = combine(
        HeartRateManager.heartRate,
        RemoteSensorInterface.remoteHeartRate
    ) { localHr, remoteHr ->
        val hr = localHr ?: remoteHr
        if (hr != null && hr > 0) hr.toString() else "-"
    }

    // Calories accumulator based on power (Watts * seconds = Joules)
    private var caloriesJoulesAcc = 0.0
    private val mutableCaloriesValue = MutableStateFlow("0")
    val caloriesValue = mutableCaloriesValue.asStateFlow()

    fun resetCalories() {
        caloriesJoulesAcc = 0.0
        mutableCaloriesValue.value = "0"
    }

    fun onClickedSpeed() {
        profileRepository.toggleActiveProfileUnits()
    }

    val powerGraph = mutableStateListOf<Float>()

    private fun setupPowerGraphData() {
        viewModelScope.launch(Dispatchers.IO) {
            combine(
                sensorInterface.power.smoothSensorValue(),
                tickerFlow(GraphUpdatePeriod)
            ) { sensorValue, _ -> sensorValue }.collect { value ->
                withContext(Dispatchers.Main) {
                    powerGraph.add(value)
                    if (powerGraph.size > GraphMaxDataPoints) {
                        powerGraph.removeFirst()
                    }
                }
            }
        }
    }

    init {
        setupPowerGraphData()

        // Start HeartRateManager scanning and monitoring
        try {
            HeartRateManager.start(application)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Calories integration loop (1 Hz)
        viewModelScope.launch(Dispatchers.IO) {
            var latestPower = 0f
            launch {
                sensorInterface.power.collect { latestPower = it }
            }
            tickerFlow(1000.milliseconds).collect {
                if (latestPower > 0f) {
                    caloriesJoulesAcc += latestPower * 1.0
                    val kcal = caloriesJoulesAcc / CaloriesPerJoule / CyclingEfficiency
                    mutableCaloriesValue.value = "%.0f".format(kcal)
                }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            deadSensorDetector.deadSensorDetected.collect {
                onDeadSensor()
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            errorMessage.collect {
                if (it != null && mutableIsMinimized.value) {
                    mutableIsMinimized.value = false
                }
            }
        }
    }
}
