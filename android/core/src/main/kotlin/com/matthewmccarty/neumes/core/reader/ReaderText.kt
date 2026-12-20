package com.matthewmccarty.neumes.core.reader

import java.text.Normalizer
import java.util.Locale

// Foundation's reading of text, which the iOS reader's presentation relies on, for this package. The JDK's `\s` is
// ASCII alone, its `trim` and `isWhitespace` differ from Foundation's sets at their edges, and Android's regular
// expressions don't take the flag that widens the character classes; these say what the Swift says.

/** ICU's `\s` as NSRegularExpression reads it, as a character class: `[\t\n\f\r\p{Z}]`. */
internal const val SPACE = """[\t\n\f\r\p{Z}]"""

/** ICU's `\S`. */
internal const val NON_SPACE = """[^\t\n\f\r\p{Z}]"""

/** ICU's `\d`: any decimal digit. */
internal const val DIGIT = """\p{Nd}"""

/** What ICU's `\b` asks before a word character: that no word character (`\w`) precede it. */
internal const val WORD_START = """(?<![\p{L}\p{M}\p{Nd}\p{Nl}\p{Pc}\u200C\u200D])"""

/** Unicode's White_Space, as Swift's `Character.isWhitespace` and Foundation's `whitespacesAndNewlines` read it. */
internal fun isWhitespace(codePoint: Int): Boolean = when (codePoint) {
    in 0x09..0x0D, 0x85 -> true
    else -> when (Character.getType(codePoint)) {
        Character.SPACE_SEPARATOR.toInt(), Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt() -> true
        else -> false
    }
}

/** Foundation's `whitespaces`: spaces and the tab, not line breaks. */
private fun isHorizontalWhitespace(codePoint: Int): Boolean =
    codePoint == 0x09 || Character.getType(codePoint) == Character.SPACE_SEPARATOR.toInt()

/** Foundation's `newlines`. */
internal fun isNewline(codePoint: Int): Boolean = codePoint in 0x0A..0x0D || codePoint == 0x85 || codePoint == 0x2028 ||
    codePoint == 0x2029

private fun isPunctuation(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
    Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
    Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
    Character.OTHER_PUNCTUATION -> true
    else -> false
}

private fun isMark(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
    Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
    else -> false
}

/** Foundation's `letters`: letters and marks. */
private fun isLetterOrMark(codePoint: Int): Boolean = Character.isLetter(codePoint) || isMark(codePoint)

/** Foundation's `alphanumerics`: letters, marks and numbers. */
private fun isAlphanumeric(codePoint: Int): Boolean = isLetterOrMark(codePoint) || isNumber(codePoint)

/** Swift's `Character.isNumber`, of a character's first scalar. */
internal fun isNumber(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
    Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
    else -> false
}

/** Swift's `Character.isLetter`, of a character's first scalar. */
internal fun isLetter(codePoint: Int): Boolean = Character.isAlphabetic(codePoint)

private inline fun String.trimming(predicate: (Int) -> Boolean): String {
    var start = 0
    while (start < length) {
        val codePoint = codePointAt(start)
        if (!predicate(codePoint)) break
        start += Character.charCount(codePoint)
    }
    var end = length
    while (end > start) {
        val codePoint = codePointBefore(end)
        if (!predicate(codePoint)) break
        end -= Character.charCount(codePoint)
    }
    return if (start == 0 && end == length) this else substring(start, end)
}

/** `trimmingCharacters(in: .whitespacesAndNewlines)`. */
internal fun String.trimmingWhitespace(): String = trimming(::isWhitespace)

/** `trimmingCharacters(in: .whitespaces)`. */
internal fun String.trimmingHorizontalWhitespace(): String = trimming(::isHorizontalWhitespace)

/** `trimmingCharacters(in: .punctuationCharacters)`. */
internal fun String.trimmingPunctuation(): String = trimming(::isPunctuation)

/** `split(whereSeparator: \.isWhitespace)`: the runs between whitespace, none empty. */
internal fun String.splitOnWhitespace(): List<String> = runs { !isWhitespace(it) }

/** `components(separatedBy: .newlines)`, keeping the empty pieces. */
internal fun String.splitOnNewlines(): List<String> {
    val parts = ArrayList<String>()
    var start = 0
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        val next = index + Character.charCount(codePoint)
        if (isNewline(codePoint)) {
            parts += substring(start, index)
            start = next
        }
        index = next
    }
    parts += substring(start)
    return parts
}

/** The index of the first whitespace character, or -1. */
internal fun String.indexOfWhitespace(): Int {
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        if (isWhitespace(codePoint)) return index
        index += Character.charCount(codePoint)
    }
    return -1
}

private inline fun String.runs(belongs: (Int) -> Boolean): List<String> {
    val runs = ArrayList<String>()
    var start = -1
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        if (belongs(codePoint)) {
            if (start < 0) start = index
        } else if (start >= 0) {
            runs += substring(start, index)
            start = -1
        }
        index += Character.charCount(codePoint)
    }
    if (start >= 0) runs += substring(start)
    return runs
}

/** `components(separatedBy: CharacterSet.alphanumerics.inverted)`, without its empty pieces. */
internal fun String.alphanumericRuns(): List<String> = runs(::isAlphanumeric)

/** `components(separatedBy: CharacterSet.letters.inverted)`, without its empty pieces. */
internal fun String.letterRuns(): List<String> = runs(::isLetterOrMark)

private val marks = Regex("""\p{M}+""")

/**
 * `folding(options: [.caseInsensitive, .diacriticInsensitive], locale:)`: the text without its accents, in small
 * letters. Case is folded as Foundation folds it, through the capitals: "ß" as "ss", "ſ" as "s".
 */
internal fun String.folded(): String {
    if (all { it.code < 0x80 }) return lowercase(Locale.ROOT)
    return Normalizer.normalize(uppercase(Locale.ROOT).lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(marks, "")
}

/**
 * How many characters Swift counts in a text (`String.count`): a character is a scalar with the marks that follow
 * it, which is all a grapheme cluster comes to in the Latin and English of the editions.
 */
internal fun String.characterCount(): Int {
    var count = 0
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        if (index == 0 || !continuesCharacter(codePoint)) count += 1
        index += Character.charCount(codePoint)
    }
    return count
}

private fun continuesCharacter(codePoint: Int): Boolean = isMark(codePoint) || codePoint == 0x200D

/**
 * A text's characters as Swift reads them (see [characterCount]), by their UTF-16 offsets: character `i` is
 * `text.substring(bounds[i], bounds[i + 1])`.
 */
internal class Characters(val text: String) {
    val bounds: IntArray

    init {
        val starts = ArrayList<Int>()
        var index = 0
        var previous = -1
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            if (index == 0 || !(continuesCharacter(codePoint) || previous == 0x200D)) starts += index
            previous = codePoint
            index += Character.charCount(codePoint)
        }
        starts += text.length
        bounds = starts.toIntArray()
    }

    val size: Int get() = bounds.size - 1

    operator fun get(index: Int): String = text.substring(bounds[index], bounds[index + 1])

    /** The character's first scalar, by which Swift reads its properties. */
    fun scalar(index: Int): Int = text.codePointAt(bounds[index])

    fun isLetter(index: Int): Boolean = Character.isAlphabetic(scalar(index))

    /** Swift's `Character.isUppercase`. */
    fun isUppercase(index: Int): Boolean {
        val value = this[index]
        if (Character.charCount(scalar(index)) == value.length) return Character.isUpperCase(scalar(index))
        return value.uppercase(Locale.ROOT) == value && value.lowercase(Locale.ROOT) != value
    }
}

/**
 * Swift's `==` of two texts, which holds of texts canonically equivalent: an accent composed with its letter or
 * following it. Some of the editions' texts are stored decomposed.
 */
internal fun String.canonicallyEquals(other: String): Boolean =
    this == other || Normalizer.normalize(this, Normalizer.Form.NFC) == Normalizer.normalize(other, Normalizer.Form.NFC)

/** Swift's `contains(_:)` of a text, which finds it canonically equivalent (see [canonicallyEquals]). */
internal fun String.canonicallyContains(other: String, ignoreCase: Boolean = false): Boolean =
    contains(other, ignoreCase) ||
        Normalizer.normalize(this, Normalizer.Form.NFC).contains(Normalizer.normalize(other, Normalizer.Form.NFC), ignoreCase)

/** Swift's `Int(_:)` of a text: an optional sign and ASCII digits, nothing else. */
internal fun String.swiftInt(): Int? {
    if (isEmpty()) return null
    val digits = if (this[0] == '+' || this[0] == '-') substring(1) else this
    if (digits.isEmpty() || !digits.all { it in '0'..'9' }) return null
    return toIntOrNull()
}

/** A pattern that matches the text literally, as `NSRegularExpression.escapedPattern(for:)` writes it. */
internal fun escapedPattern(text: String): String = buildString {
    for (character in text) {
        if (character in """\^$.|?*+()[]{}""") append('\\')
        append(character)
    }
}

/** Swift's `max(by:)`: the first of the greatest elements, as `areInIncreasingOrder` orders them. */
internal inline fun <T> Iterable<T>.firstMaximum(areInIncreasingOrder: (T, T) -> Boolean): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var result = iterator.next()
    while (iterator.hasNext()) {
        val element = iterator.next()
        if (areInIncreasingOrder(result, element)) result = element
    }
    return result
}

/** Swift's `min(by:)`: the first of the least elements. */
internal inline fun <T> Iterable<T>.firstMinimum(areInIncreasingOrder: (T, T) -> Boolean): T? {
    val iterator = iterator()
    if (!iterator.hasNext()) return null
    var result = iterator.next()
    while (iterator.hasNext()) {
        val element = iterator.next()
        if (areInIncreasingOrder(element, result)) result = element
    }
    return result
}

/** Swift's `starts(with:)`. */
internal fun <T> List<T>.startsWith(prefix: List<T>): Boolean = size >= prefix.size && subList(0, prefix.size) == prefix
