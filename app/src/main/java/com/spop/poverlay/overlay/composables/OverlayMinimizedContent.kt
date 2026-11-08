package com.spop.poverlay.overlay.composables

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spop.poverlay.R
import com.spop.poverlay.overlay.BackgroundColorDefault
import com.spop.poverlay.overlay.MetricColors
import com.spop.poverlay.overlay.OverlayLocation

@Composable
fun OverlayMinimizedContent(
    isMinimized: Boolean,
    showTimerWhenMinimized: Boolean,
    location: OverlayLocation,
    powerLabel: String,
    cadenceLabel: String,
    speedLabel: String,
    resistanceLabel: String,
    heartRateLabel: String,
    caloriesLabel: String,
    contentAlpha: Float,
    timerLabel: String,
    distanceDisplay: String = "",
    timerPaused: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onLayout: (IntSize) -> Unit
) {
    val backgroundShape = if (isMinimized) {
        RoundedCornerShape(8.dp)
    } else {
        when (location) {
            OverlayLocation.Top -> RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp)
            OverlayLocation.Bottom -> RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
        }
    }
    val expandedVerticalPadding = if (isMinimized) {
        1.dp
    } else {
        0.dp
    }
    val size = remember { mutableStateOf(IntSize.Zero) }

    val powerColor = MetricColors.getPowerColor(powerLabel)
    val cadenceColor = MetricColors.getCadenceColor(cadenceLabel)
    val hrColor = MetricColors.getHeartRateColor(heartRateLabel)

    Row(
        modifier = Modifier
            .alpha(contentAlpha)
            .wrapContentSize().onSizeChanged {
                if (it.width != size.value.width || it.height != size.value.height) {
                    size.value = it
                    onLayout(size.value)
                }
            }
            .padding(vertical = expandedVerticalPadding)
            .background(
                color = BackgroundColorDefault,
                shape = backgroundShape,
            )
            .padding(horizontal = 10.dp)
            .padding(top = 1.dp)
            .animateContentSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        onTap()
                    },
                    onLongPress = {
                        onLongPress()
                    }
                )
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val infiniteTransition = rememberInfiniteTransition()
        if (!isMinimized || showTimerWhenMinimized || timerPaused) {

            val timerAlpha = if (timerPaused) {
                infiniteTransition.animateFloat(
                    initialValue = 1f,
                    targetValue = 0.6f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(500, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    )
                ).value
            } else {
                1f
            }

            val combinedTimerDistance = if (timerLabel.isNotEmpty() && timerLabel != "‒ ‒:‒ ‒") {
                "$timerLabel | $distanceDisplay"
            } else {
                timerLabel
            }
            OverlayTimerField(
                modifier = Modifier
                    .width(115.dp)
                    .alpha(timerAlpha),
                timerLabel = combinedTimerDistance,
                iconDrawable = R.drawable.ic_timer
            )
        }

        if (isMinimized) {
            // Power
            Spacer(modifier = Modifier.width(4.dp))
            OverlayMetricField(
                modifier = Modifier.wrapContentWidth(),
                label = powerLabel,
                iconDrawable = R.drawable.ic_power,
                textColor = powerColor
            )

            // Cadence
            Spacer(modifier = Modifier.width(4.dp))
            OverlayMetricField(
                modifier = Modifier.wrapContentWidth(),
                label = cadenceLabel,
                iconDrawable = R.drawable.ic_cadence,
                textColor = cadenceColor
            )

            // Heart Rate with emoji
            Spacer(modifier = Modifier.width(4.dp))
            OverlayEmojiField(
                modifier = Modifier.wrapContentWidth(),
                emoji = "❤️",
                label = heartRateLabel,
                textColor = hrColor
            )

            // Speed
            Spacer(modifier = Modifier.width(4.dp))
            OverlayMetricField(
                modifier = Modifier.wrapContentWidth(),
                label = speedLabel,
                iconDrawable = R.drawable.ic_speed
            )

            // Resistance
            Spacer(modifier = Modifier.width(4.dp))
            OverlayMetricField(
                modifier = Modifier.wrapContentWidth(),
                label = resistanceLabel,
                iconDrawable = R.drawable.ic_resistance
            )

            // Calories with fire emoji
            Spacer(modifier = Modifier.width(4.dp))
            OverlayEmojiField(
                modifier = Modifier.wrapContentWidth(),
                emoji = "🔥",
                label = caloriesLabel,
                textColor = Color(0xFFFFB74D)
            )
        }
    }
}

@Composable
private fun OverlayTimerField(
    modifier: Modifier,
    timerLabel: String,
    iconDrawable: Int,
) {
    Row(
        modifier = modifier.wrapContentHeight(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            modifier = Modifier
                .requiredHeight(18.dp)
                .requiredWidth(15.dp)
                .padding(vertical = 2.dp),
            painter = painterResource(id = iconDrawable),
            contentDescription = null,
        )
        Text(
            timerLabel,
            color = Color.White,
            fontSize = 17.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun OverlayMetricField(
    modifier: Modifier,
    label: String,
    iconDrawable: Int,
    textColor: Color = Color.White
) {
    Row(
        modifier = modifier.wrapContentHeight().padding(horizontal = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            modifier = Modifier
                .requiredHeight(17.dp)
                .requiredWidth(14.dp)
                .padding(vertical = 2.dp),
            painter = painterResource(id = iconDrawable),
            contentDescription = null,
        )
        Text(
            label,
            color = textColor,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun OverlayEmojiField(
    modifier: Modifier,
    emoji: String,
    label: String,
    textColor: Color = Color.White
) {
    Row(
        modifier = modifier.wrapContentHeight().padding(horizontal = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            emoji,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
        Text(
            label,
            color = textColor,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    }
}
