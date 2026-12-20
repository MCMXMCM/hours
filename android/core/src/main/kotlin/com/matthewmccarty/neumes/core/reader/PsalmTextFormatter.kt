package com.matthewmccarty.neumes.core.reader

import io.github.mcmxmcm.gabc.parser.GregorianLyricStyle

/** A verse of a psalm, canticle or hymn as the reader sets it. */
data class PsalmTextLine(
    val id: Int,
    val number: Int?,
    val latin: String,
    val english: String?,
    /**
     * The syllables sung to a cadence's accented notes, set in heavy type, as ranges of UTF-16 indices into [latin]
     * (`latin.substring(range.first, range.last + 1)`), in order.
     */
    val emphasizedRanges: List<IntRange>,
    /** The syllables sung to the notes preparatory to an accent, set in italics as the Liber Usualis sets them. */
    val preparatoryRanges: List<IntRange> = emptyList(),
)

object PsalmTextFormatter {
    const val MISSING_TRANSLATION_PLACEHOLDER = "\u2063"
    val emphasisStartMarker: String = String(Character.toChars(0xF0000))
    val emphasisEndMarker: String = String(Character.toChars(0xF0001))
    val preparatoryStartMarker: String = String(Character.toChars(0xF0002))
    val preparatoryEndMarker: String = String(Character.toChars(0xF0003))

    /** The markers around a syllable of the style in pointed text: an accented syllable's, a preparatory one's, or none. */
    fun markers(style: GregorianLyricStyle): Pair<String, String>? = when (style) {
        GregorianLyricStyle.Accented -> emphasisStartMarker to emphasisEndMarker
        GregorianLyricStyle.Preparatory -> preparatoryStartMarker to preparatoryEndMarker
        GregorianLyricStyle.Regular, GregorianLyricStyle.Rubric -> null
    }

    private val scriptureReference = Regex("""$WORD_START[0-9]+:[0-9]+[a-z]?$SPACE+""")
    private val pointingMarks = Regex("""[†‡*]""")
    private val spaces = Regex("$SPACE+")

    fun lines(latin: String, english: String?, startsAfterScoredVerse: Boolean): List<PsalmTextLine> {
        val latinParagraphs = versesOfLines(paragraphs(latin))
        val englishParagraphs = english?.let { versesOfLines(paragraphs(it)) }
        val translationsAlign = englishParagraphs?.size == latinParagraphs.size
        var verseNumber = if (startsAfterScoredVerse) 2 else 1

        return latinParagraphs.mapIndexed { index, paragraph ->
            val latinVerse = versePrefix(paragraph)
            val pointedLatin = extractingEmphasis(latinVerse.text)
            val number = if (latinVerse.isNumbered) {
                (latinVerse.explicitNumber ?: verseNumber).also { verseNumber = it + 1 }
            } else {
                null
            }
            PsalmTextLine(
                id = index,
                number = number,
                latin = pointedLatin.text,
                english = if (translationsAlign) {
                    englishParagraphs[index].takeIf { it != MISSING_TRANSLATION_PLACEHOLDER }?.let(::strippingVersePrefix)
                } else {
                    null
                },
                emphasizedRanges = pointedLatin.accents,
                preparatoryRanges = pointedLatin.preparatory,
            )
        }
    }

    /**
     * Whether a text is set a verse to a line, each opening with its reference, or with the mark of the doxology's
     * versicle or response, as the 1954 edition sets its psalms and canticles.
     */
    fun isSetVerseByLine(text: String): Boolean {
        val lines = text.splitOnNewlines().map { it.trimmingHorizontalWhitespace() }.filter { it.isNotEmpty() }
        return lines.size > 1 &&
            lines.any { scriptureVerseNumber(it) != null } &&
            lines.all { scriptureVerseNumber(it) != null || it.startsWith("℣.") || it.startsWith("℟.") }
    }

    /** A text set a verse to a line, as a verse to a paragraph. */
    private fun versesOfLines(paragraphs: List<String>): List<String> {
        if (paragraphs.size != 1 || !isSetVerseByLine(paragraphs[0])) return paragraphs
        return paragraphs[0].splitOnNewlines().map { it.trimmingHorizontalWhitespace() }.filter { it.isNotEmpty() }
    }

    fun removingEmphasisMarkers(value: String): String = value
        .replace(emphasisStartMarker, "").replace(emphasisEndMarker, "")
        .replace(preparatoryStartMarker, "").replace(preparatoryEndMarker, "")

    /** A verse's text without its markers, and the ranges of its accented and its preparatory syllables. */
    private class PointedText(val text: String, val accents: List<IntRange>, val preparatory: List<IntRange>)

    /**
     * The text without its markers, and the ranges of its accented and preparatory syllables. Syllables of one kind
     * that meet are one range (dex-tris), so that they are set as one word.
     */
    private fun extractingEmphasis(value: String): PointedText {
        val text = StringBuilder()
        val accents = ArrayList<IntRange>()
        val preparatory = ArrayList<IntRange>()
        var accentStart: Int? = null
        var preparatoryStart: Int? = null

        fun close(start: Int?, ranges: ArrayList<IntRange>) {
            if (start == null || start >= text.length) return
            val last = ranges.lastOrNull()
            if (last != null && last.last + 1 == start) {
                ranges[ranges.size - 1] = last.first until text.length
            } else {
                ranges += start until text.length
            }
        }

        val characters = Characters(value)
        for (index in 0 until characters.size) {
            val character = characters[index]
            when (character) {
                emphasisStartMarker -> accentStart = text.length
                emphasisEndMarker -> {
                    close(accentStart, accents)
                    accentStart = null
                }
                preparatoryStartMarker -> preparatoryStart = text.length
                preparatoryEndMarker -> {
                    close(preparatoryStart, preparatory)
                    preparatoryStart = null
                }
                else -> text.append(character)
            }
        }
        return PointedText(text.toString(), accents, preparatory)
    }

    fun scriptureVerseNumber(value: String): Int? {
        val trimmed = value.trimmingWhitespace()
        val separator = trimmed.indexOfWhitespace()
        if (separator < 0) return null
        val parts = trimmed.substring(0, separator).split(":")
        if (parts.size != 2 || !parts.all { part -> part.isNotEmpty() && part.codePoints().allMatch(::isNumber) }) {
            return null
        }
        return parts[1].swiftInt()
    }

    private fun paragraphs(value: String): List<String> =
        value.split("\n\n").map { it.trimmingWhitespace() }.filter { it.isNotEmpty() }

    /**
     * The stored paragraphs follow chant divisions; explicit inline Scripture references come from the compiler's
     * checked Bible concordance. Full-score translations follow those references instead, joining verse
     * continuations. Never infer a missing reference from a mediant or a numerical gap here.
     */
    fun scriptureParagraphs(value: String): String {
        val output = ArrayList<Pair<String?, String>>()
        for (rawLine in value.splitOnNewlines()) {
            val line = rawLine.trimmingWhitespace()
            if (line.isEmpty()) continue
            val matches = scriptureReference.findAll(line).toList()
            if (matches.firstOrNull()?.range?.first != 0) {
                output += null to line
                continue
            }
            for ((index, match) in matches.withIndex()) {
                val label = match.value.trimmingHorizontalWhitespace()
                val start = match.range.last + 1
                val end = if (index + 1 < matches.size) matches[index + 1].range.first else line.length
                val text = line.substring(start, end)
                    .replace(pointingMarks, "")
                    .replace(spaces, " ")
                    .trimmingWhitespace()
                if (text.isEmpty()) continue
                val last = output.lastOrNull()
                if (last != null && last.first == label) {
                    output[output.size - 1] = label to last.second + " " + text
                } else {
                    output += label to text
                }
            }
        }
        return output.joinToString("\n\n") { (reference, text) ->
            if (reference == null) return@joinToString text
            // A biblical verse may begin inside a chant line (87:6, for example). Capitalize its paragraph opening
            // only after joining continuations, retaining the source's case everywhere else.
            val characters = Characters(text)
            val firstLetter = (0 until characters.size).firstOrNull { characters.isLetter(it) }
            val capitalized = if (firstLetter == null) {
                text
            } else {
                text.substring(0, characters.bounds[firstLetter]) + characters[firstLetter].uppercase() +
                    text.substring(characters.bounds[firstLetter + 1])
            }
            "$reference $capitalized"
        }
    }

    private fun removingScriptureReferences(value: String): String = value.replace(scriptureReference, "")

    fun strippingScriptureReference(value: String): String {
        val result = versePrefix(value)
        return if (result.isScriptureReference) removingScriptureReferences(result.text) else value
    }

    fun strippingVersePrefix(value: String): String = removingScriptureReferences(versePrefix(value).text)

    private class VersePrefix(
        val text: String,
        val explicitNumber: Int?,
        val isNumbered: Boolean,
        val isScriptureReference: Boolean,
    )

    private fun versePrefix(value: String): VersePrefix {
        val trimmed = value.trimmingWhitespace()
        val separator = trimmed.indexOfWhitespace()
        if (separator < 0) return VersePrefix(trimmed, null, isNumbered = false, isScriptureReference = false)
        val prefix = trimmed.substring(0, separator)
        val afterSeparator = separator + Character.charCount(trimmed.codePointAt(separator))
        val remainder = trimmed.substring(afterSeparator).trimmingWhitespace()

        if (prefix.endsWith(".")) {
            val number = prefix.dropLast(1).swiftInt()
            if (number != null && number > 0) {
                return VersePrefix(remainder, number, isNumbered = true, isScriptureReference = false)
            }
        }

        // A reference is two numbers and the one colon between them: empty pieces are kept, so that "76::15" and
        // "76:15:" are not references.
        val scriptureParts = prefix.split(":")
        if (scriptureParts.size == 2 && scriptureParts.all { it.isNotEmpty() && it.codePoints().allMatch(::isNumber) }) {
            return VersePrefix(remainder, null, isNumbered = true, isScriptureReference = true)
        }
        return VersePrefix(trimmed, null, isNumbered = false, isScriptureReference = false)
    }
}
