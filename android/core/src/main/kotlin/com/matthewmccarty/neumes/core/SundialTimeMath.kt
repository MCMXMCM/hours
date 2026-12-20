package com.matthewmccarty.neumes.core

import java.time.LocalTime
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** The sundial's shadow and the sky behind Home and the reader, through the day (`SundialTimeMath` on iOS). */
object SundialTimeMath {
    data class Shadow(
        val angleDegrees: Double,
        val length: Double,
        val centerlineDepth: Double,
        val verticalProgress: Double,
    )

    data class AmbientSky(
        val backgroundRed: Double,
        val backgroundGreen: Double,
        val backgroundBlue: Double,
        val upperRed: Double,
        val upperGreen: Double,
        val upperBlue: Double,
        val lowerRed: Double,
        val lowerGreen: Double,
        val lowerBlue: Double,
        val darkness: Double,
        val accentStrength: Double,
        val shadowStrength: Double,
    )

    fun shadow(hour: OfficeHour): Shadow = shadow(canonicalSeconds(hour))

    fun ambientSky(hour: OfficeHour): AmbientSky = ambientSky(canonicalSeconds(hour))

    /** Matins and Compline are prayed in the dark, and the Dynamic appearance is dark for them. */
    fun prefersDarkAppearance(hour: OfficeHour): Boolean = hour == OfficeHour.Matins || hour == OfficeHour.Compline

    fun shadow(at: LocalTime): Shadow = shadow(localSeconds(at))

    fun ambientSky(at: LocalTime): AmbientSky = ambientSky(localSeconds(at))

    fun ambientSky(secondsAfterMidnight: Double): AmbientSky {
        val day = 24.0 * 3_600
        val normalized = ((secondsAfterMidnight % day) + day) % day
        val segmentDuration = 3.0 * 3_600
        val segment = (normalized / segmentDuration).toInt()
        val nextSegment = (segment + 1) % ambientSkyKeyframes.size
        val rawProgress = (normalized - segment * segmentDuration) / segmentDuration
        return interpolate(ambientSkyKeyframes[segment], ambientSkyKeyframes[nextSegment], smoothstep(rawProgress))
    }

    fun shadow(secondsAfterMidnight: Double): Shadow {
        val day = 24.0 * 3_600
        val threeHours = 3.0 * 3_600
        val normalized = ((secondsAfterMidnight % day) + day) % day
        val complineStart = 21.0 * 3_600
        if (normalized < threeHours) {
            return projectedShadow(-90.0, normalized / threeHours, normalized / complineStart)
        }
        val vespersStart = 18.0 * 3_600
        if (normalized <= vespersStart) {
            val progress = (normalized - threeHours) / (vespersStart - threeHours)
            return projectedShadow(-90 + 150 * progress, 1.0, normalized / complineStart)
        }
        if (normalized < complineStart) {
            val progress = (normalized - vespersStart) / threeHours
            return projectedShadow(60 + 30 * progress, 1 - smoothstep(progress), normalized / complineStart)
        }
        return projectedShadow(90.0, 0.0, 1.0)
    }

    private fun localSeconds(at: LocalTime): Double =
        at.hour * 3_600.0 + at.minute * 60.0 + at.second + at.nano / 1_000_000_000.0

    private fun projectedShadow(angleDegrees: Double, length: Double, verticalProgress: Double): Shadow {
        val radians = angleDegrees * Math.PI / 180
        val elevationProjection = max(cos(radians), 0.0)
        val fullCenterlineDepth = 0.035 + 0.28 * elevationProjection.pow(1.2)
        return Shadow(angleDegrees, length, length * fullCenterlineDepth, verticalProgress)
    }

    fun smoothstep(value: Double): Double {
        val clamped = min(max(value, 0.0), 1.0)
        return clamped * clamped * (3 - 2 * clamped)
    }

    private fun interpolate(start: AmbientSky, end: AmbientSky, progress: Double): AmbientSky {
        fun channel(a: Double, b: Double) = a + (b - a) * progress
        return AmbientSky(
            backgroundRed = channel(start.backgroundRed, end.backgroundRed),
            backgroundGreen = channel(start.backgroundGreen, end.backgroundGreen),
            backgroundBlue = channel(start.backgroundBlue, end.backgroundBlue),
            upperRed = channel(start.upperRed, end.upperRed),
            upperGreen = channel(start.upperGreen, end.upperGreen),
            upperBlue = channel(start.upperBlue, end.upperBlue),
            lowerRed = channel(start.lowerRed, end.lowerRed),
            lowerGreen = channel(start.lowerGreen, end.lowerGreen),
            lowerBlue = channel(start.lowerBlue, end.lowerBlue),
            darkness = channel(start.darkness, end.darkness),
            accentStrength = channel(start.accentStrength, end.accentStrength),
            shadowStrength = channel(start.shadowStrength, end.shadowStrength),
        )
    }

    private val night = AmbientSky(0.025, 0.030, 0.055, 0.05, 0.09, 0.22, 0.12, 0.17, 0.33, 1.0, 0.54, 0.0)

    private val ambientSkyKeyframes = listOf(
        night,
        AmbientSky(0.93, 0.92, 0.91, 0.26, 0.30, 0.56, 0.83, 0.49, 0.34, 0.24, 0.72, 0.26),
        AmbientSky(0.96, 0.97, 0.98, 0.28, 0.56, 0.86, 0.68, 0.76, 0.82, 0.12, 0.82, 0.76),
        AmbientSky(0.985, 0.99, 1.0, 0.20, 0.57, 0.91, 0.50, 0.74, 0.89, 0.0, 0.78, 0.92),
        AmbientSky(1.0, 1.0, 1.0, 0.16, 0.58, 0.94, 0.57, 0.78, 0.92, 0.0, 0.82, 1.0),
        AmbientSky(0.98, 0.97, 0.94, 0.28, 0.57, 0.86, 0.66, 0.72, 0.79, 0.04, 0.76, 0.84),
        AmbientSky(0.93, 0.91, 0.90, 0.32, 0.28, 0.54, 0.86, 0.39, 0.27, 0.18, 0.70, 0.30),
        night,
    )

    private fun canonicalSeconds(hour: OfficeHour): Double = hour.ordinal * 3 * 3_600.0
}
