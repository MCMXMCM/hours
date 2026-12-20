package com.matthewmccarty.neumes.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.SundialTimeMath

/**
 * The sky behind Home and the reader under the Dynamic appearance (`AmbientSkyView`): the hour's ground, darkened a
 * little at night, with its light falling from the top of the screen and fading before the middle. It passes from
 * hour to hour as the hour chosen changes.
 */
@Composable
fun AmbientSky(hour: OfficeHour, modifier: Modifier = Modifier) {
    val sky = SundialTimeMath.ambientSky(hour)
    val animation = tween<Color>(720)
    val background by animateColorAsState(Color(sky.backgroundRed.toFloat(), sky.backgroundGreen.toFloat(), sky.backgroundBlue.toFloat()), animation)
    val upper by animateColorAsState(Color(sky.upperRed.toFloat(), sky.upperGreen.toFloat(), sky.upperBlue.toFloat()), animation)
    val lower by animateColorAsState(Color(sky.lowerRed.toFloat(), sky.lowerGreen.toFloat(), sky.lowerBlue.toFloat()), animation)
    val accent by animateFloatAsState((0.18 * sky.accentStrength).toFloat(), tween(720))
    val night by animateFloatAsState((0.08 * sky.darkness).toFloat(), tween(720))

    Canvas(modifier.fillMaxSize()) {
        drawRect(background)
        drawRect(Color(red = 0.035f, green = 0.055f, blue = 0.13f, alpha = night))
        // SwiftUI blurs the band; a gradient that fades softly to clear reads the same.
        val height = (size.height * 0.34f).coerceIn(200f * density, 320f * density) + 36f * density
        drawRect(
            brush = Brush.verticalGradient(
                0f to upper.copy(alpha = accent),
                0.34f to lower.copy(alpha = accent * 0.72f),
                0.7f to lower.copy(alpha = accent * 0.18f),
                1f to Color.Transparent,
                startY = 0f,
                endY = height,
            ),
            topLeft = Offset.Zero,
            size = Size(size.width, height),
        )
    }
}

/** The ground of the sky at an hour, for bars and sheets laid over it. */
fun skyBackground(hour: OfficeHour): Color {
    val sky = SundialTimeMath.ambientSky(hour)
    return Color(sky.backgroundRed.toFloat(), sky.backgroundGreen.toFloat(), sky.backgroundBlue.toFloat())
}
