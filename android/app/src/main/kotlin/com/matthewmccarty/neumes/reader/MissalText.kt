package com.matthewmccarty.neumes.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.LocalHoursPalette

/** How the words of a Mass are set (`MissalTypography`). */
object MissalTypography {
    /** The marks that say who speaks a line: the priest, the server, the deacon, all; the versicle and the response. */
    private val marks = setOf("℣.", "℟.", "S.", "M.", "D.", "C.", "P.", "A.")

    /** The words that announce a reading: a lesson or an epistle, the gospel or the passion, in Latin or in English. */
    private val readingAnnouncements = listOf(
        "Léctio", "Lectio", "Sequéntia", "Sequentia", "Inítium", "Initium",
        "Pássio", "Passio", "Lesson", "Reading", "A reading", "From the",
        "Continuation", "The beginning", "Beginning", "The Passion", "Passion",
    )

    /** The bidding before a prayer, which the prayer's initial follows. */
    private val biddings = setOf(
        "Orémus.", "Oremus.", "Orémus:", "Oremus:", "Orémus", "Oremus",
        "Let us pray.", "Let us pray:", "Let us pray",
    )

    private val inlineResponsePattern = Regex("(?<=[.!?]\\s)R\\.(?=\\s)")

    /** The mark that opens a line, with the space after it, if it has one. */
    fun mark(line: String): String? {
        val space = line.indexOf(' ')
        if (space < 0) return null
        return line.substring(0, space + 1).takeIf { line.substring(0, space) in marks }
    }

    /** A response given within a line, as a litany's ("Saint Agatha. R. Pray for us."), with its proper mark. */
    fun withResponses(line: String): String {
        if (!line.contains("R.")) return line
        return inlineResponsePattern.replace(line, "℟.")
    }

    /** Whether a line announces a reading rather than beginning it. */
    fun announcesReading(line: String): Boolean = readingAnnouncements.any { opening ->
        line.startsWith(opening) && line.getOrNull(opening.length)?.isLetter() != true
    }

    /**
     * The line that opens with the part's initial: its first prayer, the first line neither marked nor a direction
     * that begins with a capital. In a reading the line that announces it is passed over, so that the initial opens
     * the reading itself, as a missal sets it.
     */
    fun initialParagraph(lines: List<String>, isReading: Boolean = false): Int? {
        val candidates = lines.indices.filter { index ->
            val line = lines[index]
            mark(line) == null && line.firstOrNull()?.let { it.isUpperCase() && it.isLetter() } == true &&
                line.length >= 12 && line.trim() !in biddings
        }
        val first = candidates.firstOrNull() ?: return null
        if (isReading && candidates.size > 1 && announcesReading(lines[first])) return candidates[1]
        return first
    }

    /** The words marked: each line's mark in red, crosses, versicles and responses in red, directions in red italic. */
    fun marked(line: String, rubric: Color): AnnotatedString = buildAnnotatedString {
        append(line)
        mark(line)?.let { addStyle(SpanStyle(color = rubric), 0, it.length) }
        var start = 0
        while (true) {
            val open = line.indexOf('(', start)
            if (open < 0) break
            val close = line.indexOf(')', open).let { if (it < 0) line.length else it + 1 }
            addStyle(SpanStyle(color = rubric, fontStyle = FontStyle.Italic), open, close)
            start = close
        }
        for (sign in listOf("✠", "℣.", "℟.")) {
            var from = 0
            while (true) {
                val found = line.indexOf(sign, from)
                if (found < 0) break
                addStyle(SpanStyle(color = rubric), found, found + sign.length)
                from = found + sign.length
            }
        }
    }
}

/**
 * The words of a Mass set plainly (`MissalTextView`): every line at the left edge, a space between them, each line's
 * mark in red; the part's first prayer opening with a red initial two lines tall, the rest of its first word in small
 * capitals.
 */
@Composable
fun MissalText(text: String, fontSize: Float, lineSpacing: Float, opensWithInitial: Boolean, isReading: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalHoursPalette.current
    val style = HoursFonts.garamond(fontSize.sp, lineHeight = (fontSize * 1.18f + lineSpacing).sp)
    val lines = remember(text) { text.split("\n").map(MissalTypography::withResponses) }
    val initialLine = if (opensWithInitial) MissalTypography.initialParagraph(lines, isReading) else null
    val paragraphGap = (fontSize * 0.45f + lineSpacing * 0.6f).dp

    SelectionContainer(modifier) {
        Column {
            lines.forEachIndexed { index, line ->
                val gap = if (index < lines.lastIndex) Modifier.padding(bottom = paragraphGap) else Modifier
                if (line.isBlank()) {
                    Box(Modifier.padding(bottom = paragraphGap))
                } else if (index == initialLine) {
                    InitialParagraph(line, style, palette.rubric, palette.ink, gap)
                } else {
                    Text(MissalTypography.marked(line, palette.rubric), style = style, color = palette.ink, modifier = gap.fillMaxWidth())
                }
            }
        }
    }
}

/**
 * A paragraph under its initial: the red letter two lines tall at its left, the first two lines beside it, and the
 * rest beneath at the full width, as the text flows around the initial on iOS.
 */
@Composable
private fun InitialParagraph(line: String, style: TextStyle, rubric: Color, ink: Color, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val letter = line.take(1)
    val wordEnd = line.indexOfFirst { !it.isLetter() && it != '́' }.let { if (it < 0) line.length else maxOf(it, 1) }
    val body = buildAnnotatedString {
        append(MissalTypography.marked(line.drop(1), rubric))
        if (wordEnd > 1) addStyle(SpanStyle(fontFeatureSettings = "smcp"), 0, wordEnd - 1)
    }
    val lineHeight = with(density) { style.lineHeight.toPx() }
    val initialStyle = style.copy(
        fontSize = with(density) { (lineHeight * 1.62f).toSp() },
        lineHeight = with(density) { (lineHeight * 2f).toSp() },
        fontWeight = FontWeight.Medium,
        color = rubric,
    )
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val full = constraints.maxWidth
        val initialWidth = remember(letter, initialStyle) { measurer.measure(letter, initialStyle).size.width + with(density) { 6.dp.roundToPx() } }
        // The text beside the initial is the first two lines it makes at the narrower width.
        val split = remember(body, full, initialWidth, style) {
            val layout = measurer.measure(body, style, constraints = Constraints(maxWidth = (full - initialWidth).coerceAtLeast(1)))
            if (layout.lineCount <= 2) body.length else layout.getLineEnd(1, visibleEnd = false)
        }
        Column {
            Row {
                Box(Modifier.width(with(density) { initialWidth.toDp() })) {
                    Text(letter, style = initialStyle)
                }
                Text(body.subSequence(0, split), style = style, color = ink)
            }
            if (split < body.length) {
                Text(body.subSequence(split, body.length).trimStart(), style = style, color = ink)
            }
        }
    }
}

private fun AnnotatedString.trimStart(): AnnotatedString {
    val leading = text.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) text.length else it }
    return subSequence(leading, length)
}
