package com.spop.poverlay.overlay

import androidx.compose.ui.graphics.Color

/**
 * Metric Color Ranges
 * Scale progression: White -> Green -> Yellow -> Orange -> Red -> Purple -> Blue
 */
object MetricColors {
    val ZoneWhite = Color(0xFFF0F0F0)   // Rest / very low
    val ZoneGreen = Color(0xFF4CAF50)   // Zone 1 / Light / Recovery
    val ZoneYellow = Color(0xFFFFEB3B)  // Zone 2 / Moderate / Endurance
    val ZoneOrange = Color(0xFFFF9800)  // Zone 3 / Tempo / Aerobic
    val ZoneRed = Color(0xFFF44336)     // Zone 4 / Threshold
    val ZonePurple = Color(0xFF9C27B0)  // Zone 5 / VO2 Max / High
    val ZoneBlue = Color(0xFF2196F3)    // Zone 6 / Peak / Sprint / Anaerobic

    val Palette = listOf(
        ZoneWhite,
        ZoneGreen,
        ZoneYellow,
        ZoneOrange,
        ZoneRed,
        ZonePurple,
        ZoneBlue
    )

    /**
     * Map a numerical value to a color given 6 boundary thresholds.
     * < thresholds[0] -> White
     * < thresholds[1] -> Green
     * < thresholds[2] -> Yellow
     * < thresholds[3] -> Orange
     * < thresholds[4] -> Red
     * < thresholds[5] -> Purple
     * >= thresholds[5] -> Blue
     */
    fun getColorForValue(value: Float?, thresholds: List<Float>): Color {
        if (value == null || value.isNaN() || value <= 0f) {
            return ZoneWhite
        }
        for (i in thresholds.indices) {
            if (value < thresholds[i]) {
                return Palette[i]
            }
        }
        return Palette.last()
    }

    /**
     * Heart Rate Range (realistic ~30 bpm to ~220 bpm)
     * White: < 100 bpm (Rest / warm-up)
     * Green: 100 - 120 bpm (Zone 1 - Recovery)
     * Yellow: 120 - 140 bpm (Zone 2 - Aerobic Base)
     * Orange: 140 - 160 bpm (Zone 3 - Tempo)
     * Red: 160 - 175 bpm (Zone 4 - Lactate Threshold)
     * Purple: 175 - 190 bpm (Zone 5 - VO2 Max)
     * Blue: >= 190 bpm (Peak / Anaerobic Sprint)
     */
    private val HeartRateThresholds = listOf(100f, 120f, 140f, 160f, 175f, 190f)

    fun getHeartRateColor(hrString: String): Color {
        val hr = hrString.trim().toFloatOrNull()
        return getColorForValue(hr, HeartRateThresholds)
    }

    /**
     * Power (Watts) Range (realistic ~0 to ~600+ W)
     * White: < 100 W (Active recovery / coasting)
     * Green: 100 - 160 W (Zone 1 - Endurance)
     * Yellow: 160 - 220 W (Zone 2 - Moderate)
     * Orange: 220 - 280 W (Zone 3 - Tempo)
     * Red: 280 - 350 W (Zone 4 - Threshold / FTP)
     * Purple: 350 - 450 W (Zone 5 - VO2 Max)
     * Blue: >= 450 W (Zone 6 - Neuromuscular / Sprint)
     */
    private val PowerThresholds = listOf(100f, 160f, 220f, 280f, 350f, 450f)

    fun getPowerColor(powerString: String): Color {
        val p = powerString.trim().toFloatOrNull()
        return getColorForValue(p, PowerThresholds)
    }

    /**
     * Cadence (RPM) Range (realistic ~0 to ~140+ RPM)
     * White: < 50 rpm (Very slow / grinding)
     * Green: 50 - 65 rpm (Climbing / heavy resistance)
     * Yellow: 65 - 80 rpm (Low-cadence endurance)
     * Orange: 80 - 95 rpm (Sweet-spot cadence)
     * Red: 95 - 105 rpm (Fast tempo spin)
     * Purple: 105 - 115 rpm (High cadence interval)
     * Blue: >= 115 rpm (Sprint spin-out)
     */
    private val CadenceThresholds = listOf(50f, 65f, 80f, 95f, 105f, 115f)

    fun getCadenceColor(cadenceString: String): Color {
        val c = cadenceString.trim().toFloatOrNull()
        return getColorForValue(c, CadenceThresholds)
    }
}
