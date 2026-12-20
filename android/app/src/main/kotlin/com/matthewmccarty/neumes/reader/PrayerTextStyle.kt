package com.matthewmccarty.neumes.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.matthewmccarty.neumes.core.reader.OfficeRubrics

/** How the reader marks its text (`SelectableTextView`, `PsalterTypography`): what a breviary prints in red. */
object PrayerTextStyle {
    /** The marks that open a line: a versicle's and a response's, a short responsory's, an antiphon's, the Paschal addition's. */
    private val lineMarks = listOf("℟.br. ", "℣.br. ", "℣. ", "℟. ", "Ant. ", "T.P. ")

    /** The signs coloured wherever they stand. */
    private val signs = listOf('✠', '✙', '†', '*')

    /**
     * Prose with its rubrics marked: each line's opening mark, and the cross and the chant's pause signs wherever they
     * stand, and the rubrics among the words ([OfficeRubrics]) in red italic; all of a rubric's own part, if
     * [isRubric]. An antiphon's "Ant." stays upright in italic words. [emphasized] ranges (UTF-16 indices) are set in
     * semibold, as a pointed psalm marks its accented syllables, and [preparatory] ranges in the italic, as it marks
     * the syllables preparatory to them.
     */
    fun marked(
        text: String,
        rubric: Color,
        italic: Boolean = false,
        emphasized: List<IntRange> = emptyList(),
        preparatory: List<IntRange> = emptyList(),
        asterisks: Color? = null,
        isRubric: Boolean = false,
    ): AnnotatedString = buildAnnotatedString {
        append(text)
        for (range in emphasized) {
            if (range.first >= 0 && range.last < text.length) {
                addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), range.first, range.last + 1)
            }
        }
        for (range in preparatory) {
            if (range.first >= 0 && range.last < text.length) {
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), range.first, range.last + 1)
            }
        }
        var lineStart = 0
        while (lineStart <= text.length) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
            val line = text.substring(lineStart, lineEnd)
            lineMarks.firstOrNull { line.startsWith(it) }?.let { mark ->
                val end = lineStart + mark.length - 1
                addStyle(SpanStyle(color = rubric), lineStart, end)
                if (italic && mark == "Ant. ") addStyle(SpanStyle(fontStyle = FontStyle.Normal), lineStart, end)
            }
            if (lineEnd == text.length) break
            lineStart = lineEnd + 1
        }
        text.forEachIndexed { index, c ->
            if (c in signs) addStyle(SpanStyle(color = if (c == '*' && asterisks != null) asterisks else rubric), index, index + 1)
        }
        for (range in OfficeRubrics.ranges(text, isRubric)) {
            addStyle(SpanStyle(color = rubric, fontStyle = FontStyle.Italic), range.first, range.last + 1)
        }
    }

    /**
     * A psalter's verse, set plainly (`PsalterTypography.setting`): the asterisk at its pause kept to the word before
     * it, it and the cross in red, a versicle's or a response's opening mark in red, and its rubrics in red italic.
     */
    fun psalterVerse(text: String, rubric: Color): AnnotatedString {
        val words = text.replace(" *", " *")
        return buildAnnotatedString {
            append(words)
            words.forEachIndexed { index, c ->
                if (c == '*' || c == '✠') addStyle(SpanStyle(color = rubric), index, index + 1)
            }
            listOf("℣. ", "℟. ").firstOrNull { words.startsWith(it) }?.let { addStyle(SpanStyle(color = rubric), 0, it.length - 1) }
            for (range in OfficeRubrics.ranges(text)) {
                addStyle(SpanStyle(color = rubric, fontStyle = FontStyle.Italic), range.first, range.last + 1)
            }
        }
    }
}
