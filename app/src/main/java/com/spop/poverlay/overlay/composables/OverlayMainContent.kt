package com.spop.poverlay.overlay.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spop.poverlay.overlay.*
import com.spop.poverlay.util.LineChart

val TimeDistCardWidth = 92.dp
val CompactStatCardWidth = 82.dp

@Composable
fun OverlayMainContent(
    modifier: Modifier,
    rowAlignment: Alignment.Vertical,
    power: String,
    rpm: String,
    powerGraph: List<Float>,
    resistance: String,
    speed: String,
    speedLabel: String,
    heartRate: String,
    calories: String,
    timer: String,
    distance: String,
    distanceLabel: String,
    timerState: TimerState,
    pauseChart: Boolean,
    onSpeedClicked: () -> Unit,
    onChartClicked: () -> Unit,
    onStartClicked: () -> Unit,
    onPauseClicked: () -> Unit,
    onResumeClicked: () -> Unit,
    onStopClicked: () -> Unit,
    onCloseClicked: () -> Unit
) {
    var shrinkChart by remember { mutableStateOf(false) }

    val powerColor = MetricColors.getPowerColor(power)
    val cadenceColor = MetricColors.getCadenceColor(rpm)
    val hrColor = MetricColors.getHeartRateColor(heartRate)

    Row(
        modifier = modifier,
        verticalAlignment = rowAlignment,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val statCardModifier = Modifier.requiredWidth(CompactStatCardWidth)

        // 1. Power
        StatCard(
            name = "Power",
            value = power,
            unit = "W",
            modifier = statCardModifier,
            valueColor = powerColor
        )

        // 2. Cadence
        StatCard(
            name = "Cadence",
            value = rpm,
            unit = "rpm",
            modifier = statCardModifier,
            valueColor = cadenceColor
        )

        // 3. Heart Rate
        StatCard(
            name = "Heart",
            value = heartRate,
            unit = "bpm",
            modifier = statCardModifier,
            valueColor = hrColor
        )

        // Chart
        val chartWidth = if (shrinkChart) 85.dp else 125.dp
        LineChart(
            data = powerGraph,
            maxValue = 250f,
            pauseChart = pauseChart,
            modifier = Modifier
                .requiredWidth(chartWidth)
                .requiredHeight(88.dp)
                .padding(horizontal = 4.dp)
                .padding(bottom = 6.dp)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onChartClicked() },
                        onLongPress = { shrinkChart = !shrinkChart }
                    )
                },
            fillColor = Color(android.graphics.Color.parseColor("#FF3348")),
            lineColor = Color(android.graphics.Color.parseColor("#D9182B")),
        )

        // 4. Resistance
        StatCard(
            name = "Resistance",
            value = resistance,
            unit = "%",
            modifier = statCardModifier
        )

        // 5. Speed
        StatCard(
            name = "Speed",
            value = speed,
            unit = speedLabel,
            modifier = statCardModifier.clickable {
                onSpeedClicked()
            }
        )

        // 6. Calories
        StatCard(
            name = "Calories",
            value = calories,
            unit = "kcal",
            modifier = statCardModifier
        )

        // 7. Time & Distance Combined
        val timeDistCardModifier = Modifier
            .requiredWidth(TimeDistCardWidth)
            .clickable {
                when (timerState) {
                    TimerState.Stopped -> onStartClicked()
                    TimerState.Running -> onPauseClicked()
                    TimerState.Paused -> onResumeClicked()
                }
            }
        StatCard(
            name = timer.ifEmpty { "00:00" },
            value = distance,
            unit = distanceLabel,
            modifier = timeDistCardModifier
        )

        // Session Control Actions: Start / Pause / Resume / Stop & Upload, and Close
        Row(
            modifier = Modifier
                .padding(start = 2.dp, end = 2.dp)
                .align(Alignment.CenterVertically),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (timerState) {
                TimerState.Stopped -> {
                    Button(
                        onClick = onStartClicked,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.height(42.dp)
                    ) {
                        Text("▶ Start", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
                TimerState.Running -> {
                    Button(
                        onClick = onPauseClicked,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF57C00)),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier.height(42.dp)
                    ) {
                        Text("⏸ Pause", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Button(
                        onClick = onStopClicked,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier.height(42.dp)
                    ) {
                        Text("⏹ Stop", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
                TimerState.Paused -> {
                    Button(
                        onClick = onResumeClicked,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier.height(42.dp)
                    ) {
                        Text("▶ Resume", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Button(
                        onClick = onStopClicked,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier.height(42.dp)
                    ) {
                        Text("⏹ Stop", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }

            // Close Overlay button (✕)
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(Color(0xFF424242), shape = CircleShape)
                    .clickable { onCloseClicked() },
                contentAlignment = Alignment.Center
            ) {
                Text("✕", color = Color.LightGray, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
