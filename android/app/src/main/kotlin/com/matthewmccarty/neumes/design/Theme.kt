package com.matthewmccarty.neumes.design

import android.content.res.AssetManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.mcmxmcm.gabc.compose.GregorianScoreStyle
import io.github.mcmxmcm.gabc.compose.GregorianScoreStyleProvider

/**
 * The page's colors, as the iOS app names them: its ink (`neumesPrimaryText`), the rubrics' red, and the ground. The
 * app chooses light or dark itself under its Dynamic appearance, so these are resolved from that choice, not from the
 * system's alone.
 */
@Immutable
data class HoursPalette(
    val isDark: Boolean,
    val background: Color,
    val ink: Color,
    val secondaryInk: Color,
    /** The red of the rubrics and the rank (`MissalTypography.rubric`). */
    val rubric: Color,
    /** The brighter red of a psalm's heading and the pause's asterisk. */
    val psalmRubric: Color,
    /** Today's red, as the month's days mark the day chosen (`neumesTodayAccent`). */
    val todayAccent: Color,
) {
    companion object {
        val Light = HoursPalette(
            isDark = false,
            background = Color.White,
            ink = Color(0xFF000000),
            secondaryInk = Color(0x993C3C43),
            rubric = Color(red = 0.68f, green = 0.12f, blue = 0.09f),
            psalmRubric = Color(red = 0.82f, green = 0.13f, blue = 0.08f),
            todayAccent = Color(red = 0.68f, green = 0.12f, blue = 0.09f),
        )

        val Dark = HoursPalette(
            isDark = true,
            background = Color.Black,
            ink = Color(red = 0.85f, green = 0.84f, blue = 0.82f),
            secondaryInk = Color(red = 0.85f, green = 0.84f, blue = 0.82f, alpha = 0.6f),
            rubric = Color(red = 0.87f, green = 0.27f, blue = 0.20f),
            psalmRubric = Color(red = 0.90f, green = 0.30f, blue = 0.22f),
            todayAccent = Color(red = 0.87f, green = 0.27f, blue = 0.20f),
        )
    }
}

val LocalHoursPalette = staticCompositionLocalOf { HoursPalette.Light }

/**
 * The book's face: EB Garamond, roman and italic, variable fonts set along their weight axis. They are the copies
 * gabc-parser's lyric font library carries among its assets, which the chant's words are measured and drawn in, so the
 * app carries one of each.
 */
object HoursFonts {
    private const val ASSET = "EBGaramond-VariableFont_wght.ttf"
    private const val ITALIC_ASSET = "EBGaramond-Italic-VariableFont_wght.ttf"

    lateinit var garamond: FontFamily
        private set

    /** Reads the faces from the assets, once, as the application starts. */
    fun install(assets: AssetManager) {
        fun weight(value: Int, weight: FontWeight, style: FontStyle) = Font(
            if (style == FontStyle.Italic) ITALIC_ASSET else ASSET, assets, weight, style,
            variationSettings = FontVariation.Settings(FontVariation.weight(value)),
        )
        val weights = listOf(400 to FontWeight.Normal, 500 to FontWeight.Medium, 600 to FontWeight.SemiBold, 700 to FontWeight.Bold)
        garamond = FontFamily(
            listOf(FontStyle.Normal, FontStyle.Italic).flatMap { style -> weights.map { (value, w) -> weight(value, w, style) } },
        )
    }

    fun garamond(size: TextUnit, weight: FontWeight = FontWeight.Normal, lineHeight: TextUnit = TextUnit.Unspecified) =
        TextStyle(fontFamily = garamond, fontSize = size, fontWeight = weight, lineHeight = lineHeight)
}

private fun lightScheme(palette: HoursPalette): ColorScheme = lightColorScheme(
    primary = palette.rubric,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF8E3E0),
    onPrimaryContainer = Color(0xFF5C0A05),
    secondary = Color(0xFF5E5654),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF1E4E1),
    onSecondaryContainer = Color(0xFF3B1A16),
    tertiary = palette.rubric,
    background = palette.background,
    onBackground = palette.ink,
    surface = palette.background,
    onSurface = palette.ink,
    surfaceVariant = Color(0xFFF2EFEE),
    onSurfaceVariant = Color(0xFF59514F),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAF8F7),
    surfaceContainer = Color(0xFFF6F3F2),
    surfaceContainerHigh = Color(0xFFF1EDEC),
    surfaceContainerHighest = Color(0xFFEBE7E6),
    outline = Color(0xFF8C8482),
    outlineVariant = Color(0xFFDDD6D4),
)

private fun darkScheme(palette: HoursPalette): ColorScheme = darkColorScheme(
    primary = palette.rubric,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF5C1510),
    onPrimaryContainer = Color(0xFFFFDAD5),
    secondary = Color(0xFFD3C4C1),
    onSecondary = Color(0xFF3B2D2A),
    secondaryContainer = Color(0xFF3A2C29),
    onSecondaryContainer = Color(0xFFF0DEDA),
    tertiary = palette.rubric,
    background = palette.background,
    onBackground = palette.ink,
    surface = palette.background,
    onSurface = palette.ink,
    surfaceVariant = Color(0xFF2A2524),
    onSurfaceVariant = Color(0xFFCFC6C4),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF141212),
    surfaceContainer = Color(0xFF1B1918),
    surfaceContainerHigh = Color(0xFF242120),
    surfaceContainerHighest = Color(0xFF2E2B2A),
    outline = Color(0xFF948C8A),
    outlineVariant = Color(0xFF443E3C),
)

/**
 * Material 3 in Hours' own colors: its ink and paper, with the rubrics' red for what is chosen. [dark] is the
 * appearance the app has chosen (see `AppDisplayMode`); null follows the system.
 */
@Composable
fun HoursTheme(dark: Boolean? = null, content: @Composable () -> Unit) {
    val isDark = dark ?: isSystemInDarkTheme()
    val palette = if (isDark) HoursPalette.Dark else HoursPalette.Light
    val scores = if (isDark) {
        // The palette's red, as the prose's rubrics: the package's darker red falls to about 3:1 on black.
        GregorianScoreStyle.Dark.copy(ink = palette.ink, rubric = palette.rubric)
    } else {
        GregorianScoreStyle.Light.copy(ink = Color(red = 0.11f, green = 0.10f, blue = 0.08f))
    }
    MaterialTheme(colorScheme = if (isDark) darkScheme(palette) else lightScheme(palette)) {
        CompositionLocalProvider(LocalHoursPalette provides palette) {
            GregorianScoreStyleProvider(scores, content)
        }
    }
}

/** Sizes of the reader's type, at the reader's scale (`notationScale`, which scales its text too on iOS). */
object HoursType {
    val headingTracking = 1.5.sp
}
