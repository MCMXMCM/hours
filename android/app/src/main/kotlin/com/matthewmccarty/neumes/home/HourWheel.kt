package com.matthewmccarty.neumes.home

import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.matthewmccarty.neumes.R
import com.matthewmccarty.neumes.core.HomeWheelLayout
import com.matthewmccarty.neumes.core.HourDialMath
import com.matthewmccarty.neumes.core.HourDialRefreshPolicy
import com.matthewmccarty.neumes.core.HourWheelGeometry
import com.matthewmccarty.neumes.core.HourWheelPalette
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.LocalHoursPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The Wheel (`CanonicalHourDialView`): the day's Hours on a painted wheel beneath a pointer, of which the upper half
 * shows. While Home follows the clock it turns with the time, once a day. A drag turns it by hand; flung, it coasts,
 * and it settles on the Hour under the pointer, with a tick as each Hour passes. A tap on an Hour turns it there.
 *
 * [onDisplayedHourChanged] reports the Hour under the pointer as the Wheel turns, which the sky follows;
 * [onSelectionSettled] the Hour it has come to rest on, or the Hour of the clock while it follows the time. A completed
 * drag or a tap stops it following the clock, through [onFollowsLocalTimeChange].
 */
@Composable
fun HourWheel(
    selection: OfficeHour,
    followsLocalTime: Boolean,
    onFollowsLocalTimeChange: (Boolean) -> Unit,
    onDisplayedHourChanged: (OfficeHour) -> Unit,
    onSelectionSettled: (OfficeHour) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isActive = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val reduceMotion = rememberRemovesAnimations(isActive)
    val state = remember { HourWheelState(scope, selection, followsLocalTime, reduceMotion) }
    SideEffect {
        state.selection = selection
        state.followsLocalTime = followsLocalTime
        state.reduceMotion = reduceMotion
        state.onFollowsLocalTimeChange = onFollowsLocalTimeChange
        state.onSelectionSettled = onSelectionSettled
    }

    // Following the clock, the Wheel stands at the time, or, with animations removed, at the Hour's own place.
    val liveRotation = state.liveRotation(reduceMotion)
    LaunchedEffect(state.mode, liveRotation) {
        if (state.mode == WheelMode.Live) state.rotation.snapTo(liveRotation)
    }
    LaunchedEffect(followsLocalTime, isActive) {
        if (!isActive) return@LaunchedEffect
        if (followsLocalTime) state.resumeLiveTime() else if (state.mode == WheelMode.Live) state.showManualSelection()
    }
    LaunchedEffect(selection) { state.follow(selection) }
    val policy = HourDialRefreshPolicy.resolve(
        isSpinning = state.mode == WheelMode.Spinning,
        isLive = state.mode == WheelMode.Live,
        isSceneActive = isActive,
    )
    LaunchedEffect(policy) {
        val periodic = policy as? HourDialRefreshPolicy.Periodic ?: return@LaunchedEffect
        while (true) {
            delay((periodic.intervalSeconds * 1_000).toLong())
            state.tick()
        }
    }

    val displayedHour = state.previewHour ?: selection
    val lastTicked = remember { mutableStateOf(displayedHour) }
    LaunchedEffect(displayedHour) {
        onDisplayedHourChanged(displayedHour)
        if (displayedHour != lastTicked.value && state.mode != WheelMode.Live) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
        lastTicked.value = displayedHour
    }

    val blend by animateFloatAsState(
        if (LocalHoursPalette.current.isDark) 1f else 0f,
        tween((HourWheelPalette.TRANSITION_SECONDS * 1_000).roundToInt()),
        label = "wheel appearance",
    )
    val colors = HourWheelPalette.interpolated(blend.toDouble())

    Box(
        modifier
            .clipToBounds()
            // A drag begun at the screen's edge turns the Wheel rather than going back (Android honors the lowest 200 dp).
            .systemGestureExclusion()
            .pointerInput(state) {
                detectTapGestures { position ->
                    val (center, unit) = faceGeometry(size.width.toFloat())
                    val hour = HourWheelGeometry.hourAt(
                        ((position.x - center.x) / unit).toDouble(),
                        ((position.y - center.y) / unit).toDouble(),
                        state.rotation.value.toDouble(),
                    ) ?: return@detectTapGestures
                    state.select(hour)
                }
            }
            .pointerInput(state) {
                val tracker = VelocityTracker()
                var translation = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        tracker.resetTracking()
                        translation = 0f
                        state.beginDrag()
                    },
                    onDragEnd = { state.endDrag(tracker.calculateVelocity().x, size.width.toFloat()) },
                    onDragCancel = { state.cancelDrag() },
                ) { change, amount ->
                    change.consume()
                    tracker.addPointerInputChange(change)
                    translation += amount
                    state.drag(translation, size.width.toFloat())
                }
            }
            .semantics {
                contentDescription = "Canonical hours"
                stateDescription = buildString {
                    append("${displayedHour.englishTitle}, ${displayedHour.customaryTimeRange}")
                    if (followsLocalTime) append(", following the current time")
                }
                customActions = listOf(
                    CustomAccessibilityAction("Next hour") { state.adjust(1); true },
                    CustomAccessibilityAction("Previous hour") { state.adjust(-1); true },
                )
            },
    ) {
        HourWheelFace(rotation = { state.rotation.value }, selectedHour = displayedHour, colors = colors, modifier = Modifier.fillMaxSize())
        HourWheelPointer(colors.foreground.color, Modifier.align(Alignment.TopCenter))
    }
}

private enum class WheelMode { Live, Manual, Spinning }

/** The Wheel's turning: following the clock, held by hand, or coasting, and the Hour it shows meanwhile. */
private class HourWheelState(
    private val scope: CoroutineScope,
    var selection: OfficeHour,
    var followsLocalTime: Boolean,
    var reduceMotion: Boolean,
) {
    var onFollowsLocalTimeChange: (Boolean) -> Unit = {}
    var onSelectionSettled: (OfficeHour) -> Unit = {}

    var mode by mutableStateOf(if (followsLocalTime) WheelMode.Live else WheelMode.Manual)
        private set
    var now by mutableStateOf(LocalTime.now())
        private set

    /** The Hour the Wheel is turning to, or passing under the pointer, before it settles. */
    var previewHour by mutableStateOf<OfficeHour?>(null)
        private set

    val rotation = Animatable(
        if (followsLocalTime) liveRotation(reduceMotion)
        else HourDialMath.targetRotation(selection, near = HourDialMath.liveRotation(now)).toFloat(),
    )

    private var dragOrigin = 0f
    private var dragged = 0f

    fun liveRotation(reduceMotion: Boolean): Float {
        val live = HourDialMath.liveRotation(now)
        return (if (reduceMotion) HourDialMath.targetRotation(OfficeHour.current(now), near = live) else live).toFloat()
    }

    /** The clock's next reading: following it, the Wheel turns on, and takes up the next Hour as it comes. */
    fun tick() {
        val previous = OfficeHour.current(now)
        now = LocalTime.now()
        val hour = OfficeHour.current(now)
        if (mode == WheelMode.Live && hour != previous) commit(hour)
    }

    fun resumeLiveTime() {
        previewHour = null
        now = LocalTime.now()
        mode = WheelMode.Live
        if (!followsLocalTime) onFollowsLocalTimeChange(true)
        commit(OfficeHour.current(now))
    }

    fun showManualSelection() {
        previewHour = null
        mode = WheelMode.Manual
        val target = HourDialMath.targetRotation(selection, near = HourDialMath.liveRotation(now)).toFloat()
        scope.launch { if (reduceMotion) rotation.snapTo(target) else rotation.animateTo(target, settleSpring(SELECT_DAMPING)) }
    }

    /** An Hour chosen elsewhere while the Wheel stands still by hand: it turns there. */
    fun follow(hour: OfficeHour) {
        if (mode != WheelMode.Manual || previewHour != null || rotation.isRunning) return
        if (HourDialMath.nearestHour(rotation.value.toDouble()) == hour) return
        val target = HourDialMath.targetRotation(hour, near = rotation.value.toDouble()).toFloat()
        scope.launch { if (reduceMotion) rotation.snapTo(target) else rotation.animateTo(target, settleSpring(SELECT_DAMPING)) }
    }

    fun beginDrag() {
        dragOrigin = rotation.value
        dragged = dragOrigin
        mode = WheelMode.Manual
        scope.launch { rotation.stop() }
    }

    fun drag(translation: Float, diameter: Float) {
        val turned = dragOrigin + HourDialMath.dragRotation(translation.toDouble(), diameter.toDouble()).toFloat()
        dragged = turned
        previewHour = HourDialMath.nearestHour(turned.toDouble())
        scope.launch { rotation.snapTo(turned) }
    }

    fun endDrag(velocity: Float, diameter: Float) {
        // A system gesture can cancel a drag, such as the swipe that leaves the app; only a completed one is an
        // intentional switch from the clock to an Hour chosen by hand.
        onFollowsLocalTimeChange(false)
        val released = dragged
        val angularVelocity = HourDialMath.angularVelocity(velocity.toDouble(), diameter.toDouble())
        if (reduceMotion || abs(angularVelocity) < HourDialMath.MINIMUM_COAST_VELOCITY) {
            snap(released)
            return
        }
        val duration = HourDialMath.coastDuration(angularVelocity)
        val end = HourDialMath.coastRotation(released.toDouble(), angularVelocity, duration, duration)
        mode = WheelMode.Spinning
        scope.launch {
            rotation.snapTo(released)
            rotation.animateTo(end.toFloat(), tween((duration * 1_000).roundToInt(), easing = CoastEasing)) {
                previewHour = HourDialMath.nearestHour(value.toDouble())
            }
            snap(rotation.value)
        }
    }

    fun cancelDrag() {
        if (followsLocalTime) resumeLiveTime() else snap(dragged)
    }

    /** A tap on an Hour turns the Wheel to it. */
    fun select(hour: OfficeHour) {
        onFollowsLocalTimeChange(false)
        mode = WheelMode.Manual
        previewHour = hour
        settle(hour, HourDialMath.targetRotation(hour, near = rotation.value.toDouble()).toFloat(), SELECT_DAMPING)
    }

    /** The next Hour or the one before, as TalkBack's actions ask. */
    fun adjust(offset: Int) {
        val hours = OfficeHour.entries
        select(hours[(hours.indexOf(previewHour ?: selection) + offset + hours.size) % hours.size])
    }

    private fun snap(from: Float) {
        val target = HourDialMath.nearestDetent(from.toDouble())
        val hour = HourDialMath.nearestHour(target)
        mode = WheelMode.Manual
        previewHour = hour
        settle(hour, target.toFloat(), SNAP_DAMPING)
    }

    /** Springs to the Hour's place, and chooses it when the Wheel comes to rest; a new turn cancels both. */
    private fun settle(hour: OfficeHour, target: Float, dampingRatio: Float) {
        scope.launch {
            if (reduceMotion) rotation.snapTo(target) else rotation.animateTo(target, settleSpring(dampingRatio))
            commit(hour)
        }
    }

    private fun commit(hour: OfficeHour) {
        previewHour = null
        onSelectionSettled(hour)
    }

    private companion object {
        const val SELECT_DAMPING = 0.76f
        const val SNAP_DAMPING = 0.72f

        /** SwiftUI's spring of 0.48 seconds' response: a stiffness of (2π / 0.48)². */
        const val SETTLE_STIFFNESS = 171.3f

        /** A coast slows evenly to rest, as `HourDialMath.coastRotation` has it. */
        val CoastEasing = Easing { progress -> progress * (2 - progress) }

        fun settleSpring(dampingRatio: Float) = spring<Float>(dampingRatio = dampingRatio, stiffness = SETTLE_STIFFNESS)
    }
}

/** Whether Settings › Accessibility › Remove animations is on, as iOS's Reduce Motion: read again as the app returns. */
@Composable
private fun rememberRemovesAnimations(isActive: Boolean): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver, isActive) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/** The face's centre, at the foot of the Wheel's frame beneath the pointer, and the pixels in a unit of the face. */
private fun Density.faceGeometry(width: Float): Pair<Offset, Float> {
    val center = Offset(width / 2, HomeWheelLayout.POINTER_CLEARANCE.dp.toPx() + width / 2)
    return center to (width / (2 * HourWheelGeometry.CANVAS_ARTWORK_EXTENT)).toFloat()
}

private val HourWheelPalette.Rgb.color get() = Color(red.toFloat(), green.toFloat(), blue.toFloat())

/**
 * The Wheel's face (`ProceduralHourWheelView`): the painted disc, the ring of the ancient hours with their numerals,
 * and the Hours' names along their arcs, the one under the pointer in red; all turned together.
 */
@Composable
private fun HourWheelFace(rotation: () -> Float, selectedHour: OfficeHour, colors: HourWheelPalette, modifier: Modifier) {
    val tapestry = ImageBitmap.imageResource(R.drawable.hour_wheel_tapestry)
    val brush = remember(tapestry) {
        // Mipmaps keep the painting fine where the Wheel is drawn smaller than it.
        tapestry.asAndroidBitmap().setHasMipMap(true)
        ShaderBrush(ImageShader(tapestry))
    }
    val resolver = LocalFontFamilyResolver.current
    val artwork = remember(resolver) {
        HourWheelArtwork(resolver.resolve(HoursFonts.garamond).value as? Typeface ?: Typeface.SERIF)
    }
    Spacer(
        modifier.drawBehind {
            if (!HourWheelGeometry.canRender(size.width.toDouble(), size.height.toDouble())) return@drawBehind
            val (center, unit) = faceGeometry(size.width)
            val paths = artwork.paths(unit)
            translate(center.x, center.y) {
                rotate(rotation(), pivot = Offset.Zero) {
                    drawTapestry(brush, tapestry, (HourWheelGeometry.TEXTURED_SECTOR_OUTER_RADIUS * unit).toFloat())
                    val inner = HourWheelGeometry.TIME_RING_INNER_RADIUS * unit
                    val outer = HourWheelGeometry.WHEEL_RADIUS * unit
                    drawCircle(
                        colors.timeRingFill.color,
                        radius = ((inner + outer) / 2).toFloat(),
                        center = Offset.Zero,
                        style = Stroke(width = (outer - inner).toFloat()),
                    )
                    drawPath(paths.numerals, colors.timeRingNumeral.color)
                    for ((hour, path) in paths.labels) {
                        drawPath(path, if (hour == selectedHour) colors.selectedLabel.color else colors.foreground.color)
                    }
                }
            }
        },
    )
}

/**
 * The painted disc within its ring (`HourWheelTextureRenderer`), drawn a little larger than the circle it shows
 * through and turned so that its noon stands at VI.
 */
private fun DrawScope.drawTapestry(brush: ShaderBrush, image: ImageBitmap, radius: Float) {
    val factor = 2 * radius * HourWheelGeometry.TAPESTRY_OVERSCAN.toFloat() / image.width
    rotate(HourWheelGeometry.tapestryRegistrationDegrees.toFloat(), pivot = Offset.Zero) {
        withTransform({
            scale(factor, factor, pivot = Offset.Zero)
            translate(-image.width / 2f, -image.height / 2f)
        }) {
            drawCircle(brush, radius = radius / factor, center = Offset(image.width / 2f, image.height / 2f))
        }
    }
}

/** The pointer above the Wheel, in the Wheel's ink, with a soft shadow beneath it. */
@Composable
private fun HourWheelPointer(color: Color, modifier: Modifier) {
    val pointer = painterResource(R.drawable.hour_dial_pointer)
    Box(modifier.padding(top = 3.dp).size(40.dp, 60.dp)) {
        if (Build.VERSION.SDK_INT >= 31) {
            Image(
                pointer,
                contentDescription = null,
                colorFilter = ColorFilter.tint(Color.Black.copy(alpha = 0.7f)),
                modifier = Modifier.matchParentSize().offset(y = 1.dp).blur(2.dp, BlurredEdgeTreatment.Unbounded),
            )
        }
        Image(pointer, contentDescription = null, colorFilter = ColorFilter.tint(color), modifier = Modifier.matchParentSize())
    }
}

/**
 * The names and numerals as outlines (`HourWheelCanvasArtwork`), set in EB Garamond: each name along its arc, letter
 * by letter, narrowed to its wedge where it is long, and each numeral upright from the centre. They are built for a
 * size of the face, and again only when it changes.
 */
private class HourWheelArtwork(private val typeface: Typeface) {
    class Paths(val labels: List<Pair<OfficeHour, Path>>, val numerals: Path)

    private var unit = 0f
    private var built: Paths? = null

    fun paths(unit: Float): Paths {
        built?.takeIf { this.unit == unit }?.let { return it }
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = this@HourWheelArtwork.typeface
            hinting = android.graphics.Paint.HINTING_OFF
            isSubpixelText = true
        }
        return Paths(OfficeHour.entries.map { it to label(it, paint, unit) }, numerals(paint, unit)).also {
            this.unit = unit
            built = it
        }
    }

    private fun label(hour: OfficeHour, paint: android.graphics.Paint, unit: Float): Path {
        val text = hour.latinName
        paint.textSize = (HourWheelGeometry.LABEL_FONT_SIZE * unit).toFloat()
        val maximumWidth = (HourWheelGeometry.maximumLabelArcWidth(hour) * unit).toFloat()
        paint.textSize *= min(1f, maximumWidth / max(paint.measureText(text), 0.001f))
        val metrics = paint.fontMetrics
        // The type's middle, between its ascent and descent, runs along the names' circle.
        val baselineRadius = (HourWheelGeometry.LABEL_RADIUS * unit).toFloat() - (-metrics.ascent - metrics.descent) / 2
        val lineWidth = paint.getRunAdvance(text, 0, text.length, 0, text.length, false, text.length)
        val centerAngle = Math.toRadians(HourDialMath.labelAngle(hour)).toFloat()
        val combined = android.graphics.Path()
        val glyph = android.graphics.Path()
        val matrix = Matrix()
        for (index in text.indices) {
            val start = paint.getRunAdvance(text, 0, text.length, 0, text.length, false, index)
            val end = paint.getRunAdvance(text, 0, text.length, 0, text.length, false, index + 1)
            val halfAdvance = (end - start) / 2
            val angle = centerAngle - (lineWidth / 2 - (start + halfAdvance)) / baselineRadius
            glyph.reset()
            paint.getTextPath(text, index, index + 1, 0f, 0f, glyph)
            // Upright from the centre, the letter's middle on the baseline's circle.
            matrix.setRotate(Math.toDegrees(angle.toDouble()).toFloat())
            matrix.postTranslate(
                sin(angle) * baselineRadius - cos(angle) * halfAdvance,
                -cos(angle) * baselineRadius - sin(angle) * halfAdvance,
            )
            glyph.transform(matrix)
            combined.addPath(glyph)
        }
        return combined.asComposePath()
    }

    private fun numerals(paint: android.graphics.Paint, unit: Float): Path {
        paint.textSize = (HourWheelGeometry.NUMERAL_FONT_SIZE * unit).toFloat()
        val combined = android.graphics.Path()
        val glyphs = android.graphics.Path()
        val bounds = RectF()
        val matrix = Matrix()
        for (marker in HourWheelGeometry.ancientTimeMarkers) {
            glyphs.reset()
            paint.getTextPath(marker.numeral, 0, marker.numeral.length, 0f, 0f, glyphs)
            glyphs.computeBounds(bounds, true)
            val (x, y) = HourWheelGeometry.offset(marker.dialAngle, HourWheelGeometry.NUMERAL_RADIUS)
            matrix.setTranslate(-bounds.centerX(), -bounds.centerY())
            matrix.postRotate(marker.dialAngle.toFloat())
            matrix.postTranslate((x * unit).toFloat(), (y * unit).toFloat())
            glyphs.transform(matrix)
            combined.addPath(glyphs)
        }
        return combined.asComposePath()
    }
}
