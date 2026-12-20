package com.matthewmccarty.neumes.core

import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/** An Hour's wedge of the Wheel, in degrees clockwise from midnight at the top (`HourDialSector`). */
data class HourDialSector(val hour: OfficeHour, val angleRange: ClosedFloatingPointRange<Double>)

/**
 * The Wheel's turning (`HourDialMath` on iOS). Its face is the twenty-four hours of the day, midnight at the top,
 * each Hour a wedge as long as its customary time; a rotation in degrees, clockwise as on screen, brings an Hour under
 * the pointer at the top. Following the clock, the Wheel turns once a day.
 */
object HourDialMath {
    /** Below this, in degrees a second, a released Wheel settles at once instead of coasting. */
    const val MINIMUM_COAST_VELOCITY = 40.0
    const val MAXIMUM_VELOCITY = 420.0

    val sectors = listOf(
        HourDialSector(OfficeHour.Matins, 0.0..60.0),
        HourDialSector(OfficeHour.Lauds, 60.0..90.0),
        HourDialSector(OfficeHour.Prime, 90.0..120.0),
        HourDialSector(OfficeHour.Terce, 120.0..150.0),
        HourDialSector(OfficeHour.Sext, 150.0..195.0),
        HourDialSector(OfficeHour.None, 195.0..240.0),
        HourDialSector(OfficeHour.Vespers, 240.0..300.0),
        HourDialSector(OfficeHour.Compline, 300.0..360.0),
    )
    private val sectorByHour = sectors.associateBy { it.hour }

    fun sectorAngleRange(hour: OfficeHour): ClosedFloatingPointRange<Double> = sectorByHour.getValue(hour).angleRange

    /** The middle of an Hour's wedge, where its name is set and where it rests under the pointer. */
    fun labelAngle(hour: OfficeHour): Double {
        val range = sectorAngleRange(hour)
        return (range.start + range.endInclusive) / 2
    }

    /** The rotation that brings the time of day under the pointer. */
    fun liveRotation(time: LocalTime): Double {
        val seconds = time.hour * 3_600.0 + time.minute * 60.0 + time.second
        return -(seconds / (24 * 60 * 60) * 360)
    }

    /** The Hour under the pointer at a rotation: the one whose wedge holds it, or else the nearest. */
    fun nearestHour(rotation: Double): OfficeHour {
        val dialAngle = -rotation
        var nearestHour = OfficeHour.Matins
        var nearestDistance = Double.POSITIVE_INFINITY
        var containingHour: OfficeHour? = null
        var containingDistance = Double.POSITIVE_INFINITY

        for (hour in OfficeHour.entries) {
            val distance = abs(targetRotation(hour, near = rotation) - rotation)
            if (distance < nearestDistance) {
                nearestHour = hour
                nearestDistance = distance
            }
            val revolutions = rounded((labelAngle(hour) - dialAngle) / 360)
            val adjustedAngle = dialAngle + revolutions * 360
            if (adjustedAngle in sectorAngleRange(hour) && distance < containingDistance) {
                containingHour = hour
                containingDistance = distance
            }
        }
        return containingHour ?: nearestHour
    }

    fun nearestDetent(rotation: Double): Double = targetRotation(nearestHour(rotation), near = rotation)

    /** The rotation, of those a whole turn apart, that rests [hour] under the pointer nearest [near]. */
    fun targetRotation(hour: OfficeHour, near: Double): Double {
        val canonical = -labelAngle(hour)
        return canonical + rounded((near - canonical) / 360) * 360
    }

    /** The Hour under a point of the face [screenAngle] degrees clockwise from the top, at a rotation. */
    fun hourAt(screenAngle: Double, rotation: Double): OfficeHour = nearestHour(rotation - screenAngle)

    /** A drag across the Wheel turns its rim with the finger. */
    fun dragRotation(translation: Double, diameter: Double): Double {
        if (diameter <= 0) return 0.0
        return translation / diameter * (360 / PI)
    }

    /**
     * The Wheel's speed as the finger leaves it, in degrees a second, from the finger's own speed across it. The iOS
     * app takes it from SwiftUI's predicted end of the drag; Android's velocity tracker measures it, so the Wheel
     * carries on as fast as it was turned. Bounded, as on iOS.
     */
    fun angularVelocity(velocity: Double, diameter: Double): Double =
        dragRotation(velocity, diameter).coerceIn(-MAXIMUM_VELOCITY, MAXIMUM_VELOCITY)

    /** How long a released Wheel coasts, the faster the longer. */
    fun coastDuration(initialVelocity: Double): Double = min(max(abs(initialVelocity) / 170, 0.6), 2.8)

    /** Where a coasting Wheel has turned to, slowing evenly to rest at the end of [duration]. */
    fun coastRotation(start: Double, initialVelocity: Double, elapsed: Double, duration: Double): Double {
        if (duration <= 0) return start
        val progress = elapsed.coerceIn(0.0, duration) / duration
        return start + initialVelocity * duration * (progress - 0.5 * progress * progress)
    }

    /** Swift's `rounded()`: to the nearest whole number, halves away from zero. */
    private fun rounded(value: Double): Double = sign(value) * floor(abs(value) + 0.5)
}

/**
 * When the Wheel redraws itself (`HourDialRefreshPolicy`): every frame while it coasts, now and then while it follows
 * the clock, and not at all at rest or while the app is in the background.
 */
sealed interface HourDialRefreshPolicy {
    data object EveryFrame : HourDialRefreshPolicy
    data class Periodic(val intervalSeconds: Double) : HourDialRefreshPolicy
    data object Stationary : HourDialRefreshPolicy

    companion object {
        const val LIVE_INTERVAL_SECONDS = 15.0

        fun resolve(isSpinning: Boolean, isLive: Boolean, isSceneActive: Boolean): HourDialRefreshPolicy = when {
            !isSceneActive -> Stationary
            isSpinning -> EveryFrame
            isLive -> Periodic(LIVE_INTERVAL_SECONDS)
            else -> Stationary
        }
    }
}

enum class HourWheelTimePeriod { Daylight, Night }

/** One of the twenty-four ancient hours on the Wheel's ring, by its numeral (`HourWheelTimeMarker`). */
data class HourWheelTimeMarker(val period: HourWheelTimePeriod, val numeral: String, val dialAngle: Double)

/**
 * The Wheel's drawing, in units of its face (`HourWheelGeometry`): the painted disc within a dark ring of the ancient
 * hours, twelve of the day and twelve of the night, and the Hours' names set just outside it. Points are offsets from
 * the centre, x to the right and y down, as Android draws.
 */
object HourWheelGeometry {
    const val WHEEL_RADIUS = 0.5
    const val TIME_RING_INNER_RADIUS = 0.458
    const val LABEL_RADIUS = 0.520
    const val TEXTURED_SECTOR_OUTER_RADIUS = TIME_RING_INNER_RADIUS
    const val NUMERAL_RADIUS = 0.476
    const val CENTER_BORDER_RADIUS = 0.086

    /** Half the side of the square the whole face is drawn in, the names included. */
    const val CANVAS_ARTWORK_EXTENT = 0.555

    /** The size of the names and numerals, before a name is narrowed to its wedge. */
    const val LABEL_FONT_SIZE = 0.041
    const val NUMERAL_FONT_SIZE = 0.027

    /** The painted disc puts noon at the bottom, while VI and Sexta stand at 172.5°: it is turned to the ring. */
    val tapestryRegistrationDegrees = HourDialMath.labelAngle(OfficeHour.Sext) - 180

    /** The painted disc is drawn this much larger than the circle it shows through, to hide its own rim. */
    const val TAPESTRY_OVERSCAN = 1.035

    fun canRender(width: Double, height: Double): Boolean =
        width >= 1 && height >= 1 && width.isFinite() && height.isFinite()

    val ancientTimeMarkers: List<HourWheelTimeMarker> = run {
        val numerals = listOf("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII")
        // From midnight, the seventh hour of the night; the first of the day begins at six in the morning.
        (0 until 24).map { index ->
            val sinceSix = (index + 18) % 24
            HourWheelTimeMarker(
                period = if (sinceSix < 12) HourWheelTimePeriod.Daylight else HourWheelTimePeriod.Night,
                numeral = numerals[sinceSix % 12],
                dialAngle = 7.5 + index * 15,
            )
        }
    }

    /** A point of the face at a dial angle, clockwise from the top, and a radius. */
    fun offset(dialAngle: Double, radius: Double): Pair<Double, Double> {
        val angle = dialAngle * PI / 180
        return radius * sin(angle) to -radius * cos(angle)
    }

    fun offset(hour: OfficeHour, radius: Double): Pair<Double, Double> = offset(HourDialMath.labelAngle(hour), radius)

    /** The widest a name may run along its arc, keeping clear of its wedge's edges. */
    fun maximumLabelArcWidth(hour: OfficeHour): Double {
        val range = HourDialMath.sectorAngleRange(hour)
        val labelAngle = HourDialMath.labelAngle(hour)
        val angularMargin = min(labelAngle - range.start, range.endInclusive - labelAngle)
        return LABEL_RADIUS * (2 * angularMargin * PI / 180) * 0.79
    }

    /**
     * The Hour a tap on the face chooses, from the centre's border out to the names: the Hour of the wedge tapped. [x]
     * and [y] are the tap's offset from the centre in units of the face.
     */
    fun hourAt(x: Double, y: Double, rotation: Double): OfficeHour? {
        val radius = hypot(x, y)
        if (radius < CENTER_BORDER_RADIUS || radius > CANVAS_ARTWORK_EXTENT) return null
        val screenAngle = atan2(x, -y) * 180 / PI
        return HourDialMath.hourAt(screenAngle, rotation)
    }
}

/** The Wheel's colors in a light or dark appearance, and between them as it changes (`HourWheelPalette`). */
data class HourWheelPalette(
    val foreground: Rgb,
    val timeRingFill: Rgb,
    val timeRingNumeral: Rgb,
    val selectedLabel: Rgb,
) {
    data class Rgb(val red: Double, val green: Double, val blue: Double) {
        constructor(gray: Double) : this(gray, gray, gray)

        fun mix(other: Rgb, progress: Double) = Rgb(
            red * (1 - progress) + other.red * progress,
            green * (1 - progress) + other.green * progress,
            blue * (1 - progress) + other.blue * progress,
        )
    }

    companion object {
        /** How long the Wheel takes to pass from light to dark (`HourWheelAppearanceTransition`). */
        const val TRANSITION_SECONDS = 0.72

        val Light = HourWheelPalette(
            foreground = Rgb(0.06),
            timeRingFill = Rgb(0.06),
            timeRingNumeral = Rgb(0.92),
            selectedLabel = Rgb(0.68, 0.12, 0.09),
        )
        val Dark = HourWheelPalette(
            foreground = Rgb(0.92),
            timeRingFill = Rgb(0.04),
            timeRingNumeral = Rgb(0.92),
            selectedLabel = Rgb(0.68, 0.12, 0.09),
        )

        /** The colors [blend] of the way from light (0) to dark (1). */
        fun interpolated(blend: Double): HourWheelPalette {
            val progress = blend.coerceIn(0.0, 1.0)
            return HourWheelPalette(
                foreground = Light.foreground.mix(Dark.foreground, progress),
                timeRingFill = Light.timeRingFill.mix(Dark.timeRingFill, progress),
                timeRingNumeral = Light.timeRingNumeral.mix(Dark.timeRingNumeral, progress),
                selectedLabel = Light.selectedLabel.mix(Dark.selectedLabel, progress),
            )
        }
    }
}

/**
 * The day, the Pray button and the Wheel, from the top of Home down (`HomeWheelLayout`), in density-independent
 * pixels. On a tall screen Pray stands a little above the middle and the Wheel's centre at the foot. On a short one,
 * as a tablet turned sideways, Pray rises toward the Wheel's pointer as far as the day's room allows, and the Wheel
 * sinks beneath the foot of the screen rather than run under Pray.
 */
class HomeWheelLayout(height: Double, dialHeight: Double, dialBottomInset: Double = 0.0, headerRoom: Double) {
    val prayButtonCenterY: Double
    val headerRegionHeight: Double

    /** How far the Wheel sinks beneath its place at the foot of the screen. */
    val dialDrop: Double

    init {
        val halfPrayButton = PRAY_BUTTON_HEIGHT / 2
        val dialTop = height + dialBottomInset - dialHeight
        val centered = height / 2 + CENTERED_PRAY_BUTTON_OFFSET
        val aboveDial = dialTop - POINTER_SPACING - halfPrayButton
        val belowHeader = headerRoom + HEADER_BOTTOM_PADDING + halfPrayButton
        prayButtonCenterY = min(centered, max(aboveDial, belowHeader))
        headerRegionHeight = max(0.0, prayButtonCenterY - halfPrayButton)
        dialDrop = max(0.0, prayButtonCenterY + halfPrayButton + POINTER_SPACING - dialTop)
    }

    companion object {
        const val PRAY_BUTTON_HEIGHT = 52.0
        const val HEADER_BOTTOM_PADDING = 18.0

        /** Between the foot of the Pray button and the top of the Wheel's pointer. */
        const val POINTER_SPACING = 12.0

        /** Above the Wheel's face, for its pointer (`CanonicalHourDialView.pointerClearance`). */
        const val POINTER_CLEARANCE = 64.0
        private const val CENTERED_PRAY_BUTTON_OFFSET = -24.0

        fun dialDiameter(width: Double, height: Double): Double = minOf(max(0.0, width * 1.38), height * 1.17, 900.0)

        /** The Wheel shows its upper half beneath its pointer (`CanonicalHourDialView.visibleHeight`). */
        fun dialVisibleHeight(diameter: Double): Double = diameter / 2 + POINTER_CLEARANCE
    }
}
