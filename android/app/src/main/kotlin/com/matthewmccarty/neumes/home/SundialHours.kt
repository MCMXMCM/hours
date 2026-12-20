package com.matthewmccarty.neumes.home

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.SundialTimeMath
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.LocalHoursPalette
import kotlinx.coroutines.delay
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The Dial (`CanonicalHourSundialView`): the eight Hours in a column at the right, and the gnomon's shadow reaching
 * across the page toward the hour of the day. A tap chooses an Hour and a second tap opens it; a swipe moves to the
 * next or the one before. While Home follows the clock the shadow follows the time, and [onClockHourChange] tells of
 * each Hour as it begins, which Home then takes up, as the Wheel's turning has it do.
 */
@Composable
fun SundialHours(
    selection: OfficeHour,
    followsLocalTime: Boolean,
    showsShadow: Boolean,
    onSelect: (OfficeHour) -> Unit,
    onOpen: (OfficeHour) -> Unit,
    onClockHourChange: (OfficeHour) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHoursPalette.current
    val haptics = LocalHapticFeedback.current
    var now by remember { mutableStateOf(LocalTime.now()) }
    val clockHourChanged by rememberUpdatedState(onClockHourChange)
    LaunchedEffect(followsLocalTime) {
        while (followsLocalTime) {
            delay(60_000)
            val previous = OfficeHour.current(now)
            now = LocalTime.now()
            val hour = OfficeHour.current(now)
            if (hour != previous) clockHourChanged(hour)
        }
    }
    val liveHour = OfficeHour.current(now)
    val target = if (followsLocalTime) SundialTimeMath.shadow(liveHour) else SundialTimeMath.shadow(selection)
    val strengthTarget = if (!showsShadow) 0f else SundialTimeMath.ambientSky(if (followsLocalTime) liveHour else selection).shadowStrength.toFloat()

    // The shadow comes in from the top of the page as Home first opens, and travels from hour to hour.
    val launch = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(100)
        launch.animateTo(1f, tween(2000))
    }
    val verticalProgress by animateFloatAsState(target.verticalProgress.toFloat(), tween(720))
    val length by animateFloatAsState(target.length.toFloat(), tween(720))
    val strength by animateFloatAsState(strengthTarget, tween(720))
    val current by rememberUpdatedState(selection)

    fun selectAdjacent(offset: Int) {
        val hours = OfficeHour.entries
        onSelect(hours[(hours.indexOf(current) + offset + hours.size) % hours.size])
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    BoxWithConstraints(
        modifier
            .pointerInput(Unit) {
                var total = Offset.Zero
                detectDragGestures(
                    onDragStart = { total = Offset.Zero },
                    onDragEnd = {
                        val (x, y) = total
                        val threshold = 24.dp.toPx()
                        if (abs(y) >= threshold && abs(y) > abs(x)) {
                            selectAdjacent(if (y < 0) 1 else -1)
                        } else if (abs(x) >= 40.dp.toPx()) {
                            selectAdjacent(if (x < 0) 1 else -1)
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    total += amount
                }
            }
            .semantics {
                contentDescription = "Canonical hours"
                stateDescription = if (followsLocalTime) "Following the current time" else "${current.englishTitle} chosen"
                customActions = listOf(
                    CustomAccessibilityAction("Next hour") { selectAdjacent(1); true },
                    CustomAccessibilityAction("Previous hour") { selectAdjacent(-1); true },
                )
            },
    ) {
        val layout = SundialLayout(maxWidth.value, maxHeight.value)
        val density = LocalDensity.current
        val ink = palette.ink
        val projected = SundialLaunchProjection.shadow(
            SundialTimeMath.Shadow(0.0, length.toDouble(), 0.0, verticalProgress.toDouble()),
            if (followsLocalTime && liveHour != OfficeHour.Matins) launch.value.toDouble() else 1.0,
        )
        val shown = if (followsLocalTime && liveHour != OfficeHour.Matins) strength * launch.value else strength
        if (shown > 0.001f) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(layout.outerBlur.dp) else Modifier),
            ) {
                val path = layout.shadowPath(projected, density.density)
                drawPath(path, ink.copy(alpha = 0.13f * shown))
            }
            Canvas(
                Modifier
                    .fillMaxSize()
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(layout.innerBlur.dp) else Modifier),
            ) {
                val path = layout.shadowPath(projected, density.density)
                val start = layout.shadowOrigin
                val tip = layout.shadowTip(projected)
                drawPath(
                    path,
                    Brush.linearGradient(
                        0f to ink.copy(alpha = 0.34f * shown),
                        0.58f to ink.copy(alpha = 0.20f * shown),
                        1f to ink.copy(alpha = 0.07f * shown),
                        start = Offset(start.x * density.density, start.y * density.density),
                        end = Offset(tip.x * density.density, tip.y * density.density),
                    ),
                )
            }
        }
        for (hour in OfficeHour.entries) {
            val position = layout.labelPosition(hour)
            val isSelected = hour == selection
            HourRow(
                hour = hour,
                isSelected = isSelected,
                modifier = Modifier
                    .offset((position.x - SundialLayout.HOUR_ROW_WIDTH / 2).dp, (position.y - 22).dp)
                    .width(SundialLayout.HOUR_ROW_WIDTH.dp)
                    .height(44.dp),
                onClick = {
                    if (isSelected) onOpen(hour) else {
                        onSelect(hour)
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                },
            )
        }
    }
}

@Composable
private fun HourRow(hour: OfficeHour, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalHoursPalette.current
    val alpha by animateFloatAsState(if (isSelected) 1f else 0.42f, tween(720))
    Row(
        modifier
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                selected = isSelected
                contentDescription = "${hour.latinName}, ${hour.englishTitle}, ${hour.customaryTimeRange}"
                stateDescription = if (isSelected) "Chosen. Tap again to pray it." else ""
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            hour.latinName,
            style = HoursFonts.garamond(21.sp),
            color = palette.ink.copy(alpha = alpha),
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(SundialLayout.HOUR_LABEL_WIDTH.dp),
        )
        Spacer(Modifier.width(SundialLayout.DISCLOSURE_SPACING.dp))
        Box(Modifier.size(SundialLayout.DISCLOSURE_WIDTH.dp, 44.dp), contentAlignment = Alignment.Center) {
            androidx.compose.animation.AnimatedVisibility(isSelected, enter = fadeIn(tween(400)), exit = fadeOut(tween(200))) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = palette.ink, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Where the Dial sets its rows and casts its shadow, in points of its size (`SundialLayout`). */
internal class SundialLayout(private val width: Float, private val height: Float) {
    data class Point(val x: Float, val y: Float)

    companion object {
        const val MINIMUM_HOUR_ROW_SPACING = 50f
        const val HOUR_LABEL_WIDTH = 150f
        const val DISCLOSURE_SPACING = 12f
        const val DISCLOSURE_WIDTH = 16f
        const val HOUR_ROW_WIDTH = HOUR_LABEL_WIDTH + DISCLOSURE_SPACING + DISCLOSURE_WIDTH
        val minimumHeight: Dp = ((OfficeHour.entries.size - 1) * MINIMUM_HOUR_ROW_SPACING + 88).dp
        private val laudsProgress = 1.0 / (OfficeHour.entries.size - 1)
    }

    private val labelTrailingPadding = max(16f, min(24f, width * 0.05f))
    private val hourRowLeadingEdge = max(0f, width - HOUR_ROW_WIDTH - labelTrailingPadding)
    private val topRowY = 22f
    private val bottomHourRowY = max(topRowY, height - 66)
    private val rowSpacing = max(MINIMUM_HOUR_ROW_SPACING, (bottomHourRowY - topRowY) / max(OfficeHour.entries.size - 1, 1))

    val shadowOrigin = Point(-max(18f, width * 0.045f), topRowY + rowSpacing * 3.5f)
    val outerBlur = max(2.6f, min(5f, width * 0.011f))
    val innerBlur = max(1f, min(2f, width * 0.004f))

    fun labelPosition(hour: OfficeHour) = Point(hourRowLeadingEdge + HOUR_ROW_WIDTH / 2, topRowY + hour.ordinal * rowSpacing)

    /** The shadow's triangle, from the gnomon at the left edge to its tip, in pixels. */
    fun shadowPath(shadow: SundialTimeMath.Shadow, density: Float): Path {
        val path = Path()
        val entranceProgress = shadow.length.coerceIn(0.0, 1.0)
        val isEntrance = shadow.verticalProgress <= laudsProgress + 0.000_1
        if (!isEntrance && shadow.length <= 0.001) return path
        val fullSourceHalfHeight = max(8f, min(14f, height * 0.024f))
        val sourceHalfHeight = if (isEntrance) {
            0.75f + (fullSourceHalfHeight - 0.75f) * SundialTimeMath.smoothstep(entranceProgress).toFloat()
        } else {
            fullSourceHalfHeight * shadow.length.toFloat()
        }
        val tip = shadowTip(shadow)
        path.moveTo(shadowOrigin.x * density, (shadowOrigin.y - sourceHalfHeight) * density)
        path.lineTo(tip.x * density, tip.y * density)
        path.lineTo(shadowOrigin.x * density, (shadowOrigin.y + sourceHalfHeight) * density)
        path.close()
        return path
    }

    fun shadowTip(shadow: SundialTimeMath.Shadow): Point =
        if (shadow.verticalProgress > laudsProgress) shadowTarget(shadow.verticalProgress)
        else entranceTip(shadow.length.coerceIn(0.0, 1.0))

    private fun shadowTarget(verticalProgress: Double): Point {
        val progress = verticalProgress.coerceIn(0.0, 1.0).toFloat()
        return Point(hourRowLeadingEdge + HOUR_LABEL_WIDTH * 0.42f, topRowY + (bottomHourRowY - topRowY) * progress)
    }

    private fun entranceTip(progress: Double): Point {
        val start = Point(max(4f, width * 0.025f), -max(8f, height * 0.02f))
        val end = shadowTarget(laudsProgress)
        val control1 = Point(start.x + width * 0.025f, start.y + height * 0.04f)
        val control2 = Point(end.x * 0.52f, end.y * 0.42f)
        val t = progress.toFloat()
        val inverse = 1 - t
        val a = inverse * inverse * inverse
        val b = 3 * inverse * inverse * t
        val c = 3 * inverse * t * t
        val d = t * t * t
        return Point(
            start.x * a + control1.x * b + control2.x * c + end.x * d,
            start.y * a + control1.y * b + control2.y * c + end.y * d,
        )
    }
}

/** The shadow as it comes in at launch: from the top of the page to Lauds, then on to the hour (`SundialLaunchProjection`). */
internal object SundialLaunchProjection {
    private const val ENTRANCE_FRACTION = 0.45

    fun shadow(target: SundialTimeMath.Shadow, progress: Double): SundialTimeMath.Shadow {
        val p = progress.coerceIn(0.0, 1.0)
        val lauds = SundialTimeMath.shadow(OfficeHour.Lauds)
        if (p >= 1) return target
        if (p <= ENTRANCE_FRACTION) {
            val entrance = p / ENTRANCE_FRACTION
            return SundialTimeMath.Shadow(-90.0, entrance, lauds.centerlineDepth * entrance, lauds.verticalProgress * entrance)
        }
        val travel = (p - ENTRANCE_FRACTION) / (1 - ENTRANCE_FRACTION)
        return SundialTimeMath.Shadow(
            lauds.angleDegrees + (target.angleDegrees - lauds.angleDegrees) * travel,
            lauds.length + (target.length - lauds.length) * travel,
            lauds.centerlineDepth + (target.centerlineDepth - lauds.centerlineDepth) * travel,
            lauds.verticalProgress + (target.verticalProgress - lauds.verticalProgress) * travel,
        )
    }
}
