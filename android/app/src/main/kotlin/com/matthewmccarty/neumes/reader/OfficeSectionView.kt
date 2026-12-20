package com.matthewmccarty.neumes.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.OfficeSection
import com.matthewmccarty.neumes.core.OfficeSectionKind
import com.matthewmccarty.neumes.core.reader.OfficeHeadingTranslation
import com.matthewmccarty.neumes.core.reader.OfficePrayerText
import com.matthewmccarty.neumes.core.reader.OfficeReaderSectionBuilder
import com.matthewmccarty.neumes.core.reader.PsalmTextFormatter
import com.matthewmccarty.neumes.core.reader.OfficeRubrics
import com.matthewmccarty.neumes.core.reader.PsalmTextLine
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.LocalHoursPalette
import io.github.mcmxmcm.gabc.compose.GregorianScoreCanvas

/**
 * A section of the reader (`OfficeSectionView`): its heading, its rubric, and its words, sung from its score or set
 * as text in the language of the page, a psalm verse by verse.
 */
@Composable
fun OfficeSectionView(
    section: OfficeSection,
    isMass: Boolean,
    isFollowedByContinuation: Boolean,
    showsLatin: Boolean,
    showsChant: Boolean,
    usesCompactPsalmody: Boolean,
    isPriestOrDeaconPresent: Boolean,
    contentScale: Float,
    scorePreparation: ScorePreparation?,
    onTapNeume: (ChantScore, String) -> Unit,
    modifier: Modifier = Modifier,
    highlightedEventId: String? = null,
    onActiveNeume: ((top: Float, bottom: Float) -> Unit)? = null,
) {
    val palette = LocalHoursPalette.current
    val showsScore = OfficeReaderSectionBuilder.isSungFromScore(section, showsLatin && showsChant, isPriestOrDeaconPresent)
    val usesPointedPsalmody = OfficeReaderSectionBuilder.usesPointedPsalmodyLayout(section, showsScore, usesCompactPsalmody)
    val isAntiphonText = OfficeReaderSectionBuilder.isAntiphonText(section, showsScore, isMass)
    val showsEnglishAlone = !showsLatin
    val titleEnglish = section.titleEnglish?.takeIf { it.isNotEmpty() } ?: OfficeHeadingTranslation.english(section.title)
    val heading = if (showsEnglishAlone) titleEnglish ?: section.title else section.title
    val rubric = when {
        !showsEnglishAlone -> section.userFacingRubric
        section.userFacingRubric == null -> null
        else -> section.rubricEnglish?.takeIf { it.isNotEmpty() } ?: section.userFacingRubric
    }

    Column(
        modifier.padding(
            bottom = when {
                isFollowedByContinuation -> 24.dp
                section.kind == OfficeSectionKind.Psalm || usesPointedPsalmody -> 34.dp
                else -> 52.dp
            },
        ),
    ) {
        if (section.title.isNotEmpty()) {
            when {
                section.kind == OfficeSectionKind.Psalm -> Text(
                    heading,
                    style = HoursFonts.garamond((20 * contentScale).sp),
                    color = palette.psalmRubric,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp),
                )
                isMass -> Text(
                    heading.uppercase(),
                    style = HoursFonts.garamond((17 * contentScale).sp, FontWeight.Medium).copy(letterSpacing = (3 * contentScale).sp),
                    color = palette.rubric,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 18.dp),
                )
                // A part's title, in red as a breviary prints it.
                else -> Text(
                    heading.uppercase(),
                    style = TextStyle(
                        fontFamily = FontFamily.SansSerif,
                        fontSize = (11 * contentScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (1.5 * contentScale).sp,
                    ),
                    color = palette.rubric,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp),
                )
            }
        }

        rubric?.let {
            Text(
                it,
                style = HoursFonts.garamond((17 * contentScale).sp).copy(fontStyle = FontStyle.Italic),
                color = palette.rubric,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp),
            )
        }

        val score = section.chant
        when {
            showsScore && score != null -> ScoreView(score, scorePreparation, highlightedEventId, onTapNeume, onActiveNeume)
            usesPointedPsalmody -> PsalmTextSection(section, showsLatin, isPriestOrDeaconPresent, contentScale)
            isMass -> MissalText(
                OfficePrayerText.adjusted(
                    if (showsEnglishAlone) section.english?.takeIf { it.isNotEmpty() } ?: section.latin else section.latin,
                    section,
                    isPriestOrDeaconPresent,
                ),
                fontSize = 23 * contentScale,
                lineSpacing = 7 * contentScale,
                opensWithInitial = true,
                isReading = section.kind in massReadings,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            )
            else -> {
                val prose = OfficePrayerText.adjusted(
                    if (showsEnglishAlone) section.english?.takeIf { it.isNotEmpty() } ?: section.latin else section.latin,
                    section,
                    isPriestOrDeaconPresent,
                )
                val size = if (isAntiphonText) 21f else 23f
                val lineSpacing = if (isAntiphonText) 3f else 7f
                SelectionContainer {
                    Text(
                        // A part that is a rubric in its whole, a citation or a direction, set as a breviary
                        // prints a rubric.
                        PrayerTextStyle.marked(prose, palette.rubric, italic = isAntiphonText, isRubric = OfficeRubrics.isRubric(section)),
                        style = HoursFonts.garamond((size * contentScale).sp, lineHeight = ((size * 1.18f + lineSpacing) * contentScale).sp)
                            .copy(fontStyle = if (isAntiphonText) FontStyle.Italic else FontStyle.Normal),
                        color = palette.ink,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    )
                }
            }
        }
    }
}

/** The parts of a Mass that are read, whose first line announces them (`isMassReading`). */
private val massReadings = setOf(OfficeSectionKind.Reading, OfficeSectionKind.Epistle, OfficeSectionKind.Gospel, OfficeSectionKind.LastGospel)

/**
 * The engraved score, a tap on a neume starting the cantor guide there. While the guide sings it, the neume being
 * sung is lit, and where it stands on the screen is told, so that the page can keep it in view.
 */
@Composable
private fun ScoreView(
    score: ChantScore,
    preparation: ScorePreparation?,
    highlightedEventId: String?,
    onTapNeume: (ChantScore, String) -> Unit,
    onActiveNeume: ((top: Float, bottom: Float) -> Unit)?,
) {
    when (preparation) {
        is ScorePreparation.Ready -> {
            val density = LocalDensity.current.density
            val layout = preparation.score.layout
            val active = highlightedEventId?.let { layout.neumeContaining(it) }
            // Where the score stands, kept as it scrolls, and told only as the guide moves to another neume, so that
            // the page follows the singing and never fights a reader's own scrolling.
            var top by remember { mutableFloatStateOf(Float.NaN) }
            LaunchedEffect(active) {
                if (active != null && !top.isNaN()) onActiveNeume?.invoke(top + active.hitFrame.top * density, top + active.hitFrame.bottom * density)
            }
            GregorianScoreCanvas(
                preparation.score,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .then(if (onActiveNeume != null) Modifier.onGloballyPositioned { top = it.positionInRoot().y } else Modifier),
                highlightedEventId = highlightedEventId,
                onTapNeume = { neume -> neume.eventIds.firstOrNull()?.let { onTapNeume(score, it) } },
            )
        }
        is ScorePreparation.Failed -> Text(
            "The chant could not be engraved: ${preparation.message}",
            style = HoursFonts.garamond(17.sp).copy(fontStyle = FontStyle.Italic),
            color = LocalHoursPalette.current.secondaryInk,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        // Not yet engraved: about as tall as it will be, some twenty notes to a staff.
        null -> Spacer(Modifier.height((((score.timeline.events.size + 19) / 20).coerceAtLeast(1) * 74).dp))
    }
}

/**
 * A psalm or canticle read without its chant (`PsalmTextSectionView`): its verses as a psalter sets them, a verse to
 * a paragraph, or, after the verse sung from its score in compact psalmody, pointed and numbered for singing.
 */
@Composable
private fun PsalmTextSection(section: OfficeSection, showsLatin: Boolean, isPriestOrDeaconPresent: Boolean, contentScale: Float) {
    val palette = LocalHoursPalette.current
    val lines = remember(section, isPriestOrDeaconPresent) {
        PsalmTextFormatter.lines(
            OfficePrayerText.adjusted(section.latin, section, isPriestOrDeaconPresent),
            section.english?.let { OfficePrayerText.adjusted(it, section, isPriestOrDeaconPresent) },
            section.title.isEmpty() && !PsalmTextFormatter.isSetVerseByLine(section.latin),
        )
    }
    val isPointed = section.id.endsWith(OfficeReaderSectionBuilder.compactContinuationSuffix)
    val textStyle = HoursFonts.garamond((21 * contentScale).sp, lineHeight = ((21 * 1.18f + 3) * contentScale).sp)

    if (isPointed) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            for (line in lines) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    line.number?.let { Text("$it.", style = textStyle, color = palette.ink) }
                    SelectionContainer {
                        Text(
                            PrayerTextStyle.marked(
                                line.latin,
                                palette.rubric,
                                emphasized = line.emphasizedRanges,
                                preparatory = line.preparatoryRanges,
                                asterisks = palette.psalmRubric,
                            ),
                            style = textStyle,
                            color = palette.ink,
                        )
                    }
                }
            }
        }
        return
    }

    val isStanza = section.kind == OfficeSectionKind.Hymn
    val spacing = if (isStanza) 18.dp else 12.dp
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(spacing * contentScale)) {
        val unaligned = if (!showsLatin) unalignedEnglish(section, lines, isPriestOrDeaconPresent) else null
        if (unaligned != null) {
            for (paragraph in unaligned) PsalterVerse(paragraph, isStanza, textStyle)
        } else {
            for (line in lines) {
                // A verse the English lacks keeps its Latin.
                val text = if (showsLatin) line.latin else line.english?.takeIf { it.isNotEmpty() } ?: line.latin
                PsalterVerse(text, isStanza, textStyle)
            }
        }
    }
}

/** The English in its own paragraphs, where its verses and the Latin's do not agree. */
private fun unalignedEnglish(section: OfficeSection, lines: List<PsalmTextLine>, isPriestOrDeaconPresent: Boolean): List<String>? {
    val english = section.english ?: return null
    if (lines.any { it.english != null }) return null
    val adjusted = OfficePrayerText.adjusted(english, section, isPriestOrDeaconPresent)
    val paragraphs = (if (section.kind == OfficeSectionKind.Psalm) PsalmTextFormatter.scriptureParagraphs(adjusted) else adjusted)
        .split("\n\n")
        .map { PsalmTextFormatter.strippingScriptureReference(it) }
        .filter { it.isNotBlank() }
    return paragraphs.ifEmpty { null }
}

/**
 * A verse set plainly (`PsalterVerseView`): every line at the left edge, a red asterisk at its pause kept to the word
 * before it. A verse of two lines breaks at its pause where its halves fit, a half-verse to a line.
 */
@Composable
private fun PsalterVerse(text: String, isStanza: Boolean, style: TextStyle) {
    val palette = LocalHoursPalette.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val marked = remember(text, palette) { PrayerTextStyle.psalterVerse(text, palette.rubric) }
        val shown = remember(marked, width, style, density) {
            if (isStanza) marked else broken(marked, width) { measurer.measure(it, style, constraints = Constraints()).size.width }
        }
        SelectionContainer {
            Text(shown, style = style, color = palette.ink)
        }
    }
}

/** The verse broken at its pause, where it runs past a line and each half fits one (`PsalterTypography.broken`). */
private fun broken(text: AnnotatedString, width: Int, measure: (AnnotatedString) -> Int): AnnotatedString {
    val asterisk = text.text.indexOf('*')
    val pause = asterisk + 1
    if (asterisk < 0 || pause >= text.length || text.text[pause] != ' ') return text
    if (measure(text) <= width) return text
    val first = text.subSequence(0, pause)
    val second = text.subSequence(pause + 1, text.length)
    if (measure(first) > width || measure(second) > width) return text
    return first + AnnotatedString("\n") + second
}
