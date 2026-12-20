package com.matthewmccarty.neumes.core

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * Swift's string semantics, as the search reads text on iOS, written out for the JVM and Android alike.
 *
 * Swift reads a string by its characters (extended grapheme clusters): a letter with its combining accents is one
 * character, a letter as its first scalar is. Foundation's regular expressions are ICU's, whose `\s`, `\d` and `\b`
 * are Unicode-aware, where Java's are ASCII; and Android's ICU-backed `java.util.regex` refuses the flag that would
 * widen them. So the classes are spelt out here, and the characters walked by code point.
 */
internal object SearchStrings {
    private val marks = Regex("\\p{M}+")

    /** Whether a code point extends the character before it (a combining mark, a variation selector, a joiner). */
    private fun extendsCharacter(codePoint: Int): Boolean = when (Character.getType(codePoint)) {
        Character.NON_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt() -> true
        else -> codePoint == 0x200D
    }

    /**
     * The characters of a string, as Swift counts them, each the range of its UTF-16 units: a scalar and the marks
     * that extend it. (Swift's rules join more, Hangul syllables and emoji sequences among them, which the editions do
     * not hold.)
     */
    fun characters(value: String): List<IntRange> {
        val ranges = ArrayList<IntRange>(value.length)
        var index = 0
        while (index < value.length) {
            val start = index
            index += Character.charCount(value.codePointAt(index))
            // "\r\n" is one character.
            if (value[start] == '\r' && index < value.length && value[index] == '\n') index += 1
            while (index < value.length) {
                val next = value.codePointAt(index)
                if (!extendsCharacter(next)) break
                index += Character.charCount(next)
            }
            ranges += start until index
        }
        return ranges
    }

    /** The number of characters in a string, as Swift's `count` gives it. */
    fun characterCount(value: String): Int = characters(value).size

    /** The first `count` characters of a string, as Swift's `prefix` gives them. */
    fun characterPrefix(value: String, count: Int): String {
        val characters = characters(value)
        if (characters.size <= count) return value
        return value.substring(0, characters[count].first)
    }

    /** Swift's `Character.isLetter || Character.isNumber`: the character's first scalar is alphabetic or numeric. */
    fun isLetterOrNumber(codePoint: Int): Boolean = Character.isAlphabetic(codePoint) || isNumeric(codePoint)

    /** Unicode's numeric types (Swift's `numericType != nil`): decimal digits, letter numbers and other numbers. */
    fun isNumeric(codePoint: Int): Boolean = when (Character.getType(codePoint)) {
        Character.DECIMAL_DIGIT_NUMBER.toInt(), Character.LETTER_NUMBER.toInt(), Character.OTHER_NUMBER.toInt() -> true
        else -> false
    }

    /**
     * The White_Space property, which Swift's `Character.isWhitespace` reads and Foundation's
     * `CharacterSet.whitespacesAndNewlines` gives: unlike Java's `isWhitespace`, it holds the no-break spaces.
     */
    fun isWhitespace(codePoint: Int): Boolean = when (codePoint) {
        in 0x09..0x0D, 0x20, 0x85, 0xA0, 0x1680, in 0x2000..0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        else -> false
    }

    /** Swift's `query.contains(where: { $0.isLetter || $0.isNumber })`. */
    fun hasLetterOrNumber(value: String): Boolean =
        characters(value).any { isLetterOrNumber(value.codePointAt(it.first)) }

    /** Swift's `split { !$0.isLetter && !$0.isNumber }`: the runs of letters and numbers, accents kept with them. */
    fun words(value: String): List<String> {
        val words = ArrayList<String>()
        var start = -1
        for (character in characters(value)) {
            if (isLetterOrNumber(value.codePointAt(character.first))) {
                if (start < 0) start = character.first
            } else if (start >= 0) {
                words += value.substring(start, character.first)
                start = -1
            }
        }
        if (start >= 0) words += value.substring(start)
        return words
    }

    /** Swift's `split(whereSeparator: \.isWhitespace).joined(separator: " ")`. */
    fun collapsingWhitespace(value: String): String {
        val result = StringBuilder(value.length)
        var pendingSpace = false
        for (character in characters(value)) {
            if (isWhitespace(value.codePointAt(character.first))) {
                pendingSpace = result.isNotEmpty()
            } else {
                if (pendingSpace) result.append(' ')
                pendingSpace = false
                result.append(value, character.first, character.last + 1)
            }
        }
        return result.toString()
    }

    /** Foundation's `trimmingCharacters(in: .whitespacesAndNewlines)`, scalar by scalar. */
    fun trimmed(value: String): String {
        var start = 0
        var end = value.length
        while (start < end) {
            val codePoint = value.codePointAt(start)
            if (!isWhitespace(codePoint)) break
            start += Character.charCount(codePoint)
        }
        while (end > start) {
            val codePoint = value.codePointBefore(end)
            if (!isWhitespace(codePoint)) break
            end -= Character.charCount(codePoint)
        }
        return value.substring(start, end)
    }

    /** Swift's `split(separator:)` on a character: the parts between, the empty ones left out. */
    fun splitOmittingEmpty(value: String, separator: Char): List<String> = value.split(separator).filter { it.isNotEmpty() }

    /**
     * Foundation's `folding(options: [.caseInsensitive, .diacriticInsensitive], locale:)`: canonically decomposed,
     * its marks removed, and in lower case.
     */
    fun folded(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT)

    /**
     * A comparison as near as the JVM comes to Foundation's `localizedStandardCompare`, which orders as the Finder
     * does: by the root collation, case and accents only telling apart what is otherwise alike, and runs of digits by
     * their value ("Psalmus 9" before "Psalmus 10"). Strings that differ only as the collation cannot tell are equal.
     */
    val standardOrder: Comparator<String> = Comparator { left, right -> standardCompare(left, right) }

    /** The root collation at each strength: letters, then accents, then case. */
    private val collators: List<Collator> = listOf(Collator.PRIMARY, Collator.SECONDARY, Collator.TERTIARY).map { level ->
        Collator.getInstance(Locale.ROOT).apply {
            strength = level
            decomposition = Collator.CANONICAL_DECOMPOSITION
        }
    }

    fun standardCompare(left: String, right: String): Int {
        if (left == right) return 0
        val leftRuns = digitRuns(left)
        val rightRuns = digitRuns(right)
        // A difference of letters anywhere outweighs one of accents, which outweighs one of case.
        for (collator in collators) {
            for (index in 0 until minOf(leftRuns.size, rightRuns.size)) {
                val a = leftRuns[index]
                val b = rightRuns[index]
                val order = if (a[0].isAsciiDigit() && b[0].isAsciiDigit()) {
                    val x = a.trimStart('0')
                    val y = b.trimStart('0')
                    if (x.length != y.length) x.length.compareTo(y.length) else x.compareTo(y)
                } else {
                    synchronized(collator) { collator.compare(a, b) }
                }
                if (order != 0) return order
            }
            if (leftRuns.size != rightRuns.size) return leftRuns.size.compareTo(rightRuns.size)
        }
        return 0
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'

    private fun digitRuns(value: String): List<String> {
        val runs = ArrayList<String>()
        var start = 0
        for (index in 1..value.length) {
            if (index == value.length || value[index].isAsciiDigit() != value[index - 1].isAsciiDigit()) {
                runs += value.substring(start, index)
                start = index
            }
        }
        return runs
    }

    /** The characters ICU's `\w` holds (and so its `\b` reads), without Java's or Android's own reading of them. */
    const val WORD_CHARACTER = "[\\p{L}\\p{M}\\p{Nd}\\p{Nl}\\p{Pc}\\u200C\\u200D]"

    /** ICU's `\s`: `[\t\n\f\r\p{Z}]`. */
    const val SPACE = "[\\t\\n\\f\\r\\p{Z}]"
}
