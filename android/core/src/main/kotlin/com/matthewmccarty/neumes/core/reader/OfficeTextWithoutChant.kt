package com.matthewmccarty.neumes.core.reader

import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.OfficeSection
import com.matthewmccarty.neumes.core.OfficeSectionKind
import io.github.mcmxmcm.gabc.parser.GregorianDivision
import io.github.mcmxmcm.gabc.parser.GregorianNotationElement
import io.github.mcmxmcm.gabc.parser.GregorianScore
import io.github.mcmxmcm.gabc.parser.GregorianScoreParser

/**
 * The words of an Hour as they are read without its chant.
 *
 * The Roman 1960 edition prints only the opening words of a psalm, canticle or hymn that it sings, and only the mark
 * of a versicle or a response: the words are in the score. Where the chant is not shown, those words are written out
 * from the score as the books set them: a psalm or canticle verse by verse, pointed as its tone points it; a hymn
 * stanza by stanza, line by line; each versicle and response on its line. An antiphon is marked "Ant." as a breviary
 * marks it. [OfficeReaderSectionBuilder] answers for these.
 */
internal object OfficeTextWithoutChant {
    private val looseResponse = Regex("""(?<=$NON_SPACE)[ \t]*\n[ \t]*\n$SPACE*(?=℟)""")
    private val numberedVerse = Regex("""^$SPACE*$DIGIT+[.:]""")
    private val spacedPunctuation = Regex("""[ \t\u00A0\u2009\u202F]+([:;?!])""")
    private val versicleMark = Regex("""(^|$SPACE)V/\.""")
    private val responseMark = Regex("""(^|$SPACE)R/\.""")
    private val leadingOrdinal = Regex("""^$DIGIT+\.$SPACE""")
    private val stanzaNumber = Regex("""^$DIGIT+\.$SPACE*""")
    private val trailingStanzaNumber = Regex("""$SPACE*$DIGIT+\.$""")
    private val formula = Regex("""(?<=\p{Ll}[.!?])$SPACE+(?=(?:Gl[oó]ria Patri|Sicut erat|Allel[uú][ij]a))""")

    fun writingOutSungWords(sections: List<OfficeSection>): List<OfficeSection> = sections.map { section ->
        val written = writtenOut(section)
        // A response follows its versicle on the next line, as a breviary sets them; psalmody keeps its verses apart.
        if (!isAntiphon(written) && written.kind in psalmody) return@map written
        val latin = tightened(written.latin)
        val english = written.english?.let(::tightened)
        if (latin == written.latin && english == written.english) written else written.with(latin, english)
    }

    private val psalmody = setOf(OfficeSectionKind.Psalm, OfficeSectionKind.Canticle, OfficeSectionKind.Hymn)

    private fun tightened(text: String): String = text.replace(looseResponse, "\n")

    fun isAntiphon(section: OfficeSection): Boolean {
        if (section.kind != OfficeSectionKind.Psalm && section.kind != OfficeSectionKind.Canticle &&
            section.kind != OfficeSectionKind.Antiphon
        ) {
            return false
        }
        if (OfficeReaderSectionBuilder.isAntiphonParagraph(section.latin)) return true
        val first = section.english?.let { OfficeReaderSectionBuilder.paragraphs(it).firstOrNull() }
        if (first == null || !OfficeReaderSectionBuilder.isAntiphonParagraph(first)) return false
        return !numberedVerse.containsMatchIn(section.latin)
    }

    /**
     * The English of the sung parts set as their Latin is set. A hymn's is without a second copy of the hymn, or the
     * versicle and response after it, which have their own sections, and its lines are in the stanzas of the Latin.
     * An antiphon's is without the "Let us pray" that some print after it, which its Latin does not say.
     */
    fun settingEnglishOfSungParts(sections: List<OfficeSection>): List<OfficeSection> = sections.mapIndexed { index, section ->
        val english = section.english ?: return@mapIndexed section
        if (isAntiphon(section)) {
            val values = OfficeReaderSectionBuilder.paragraphs(english)
            if (values.size <= 1 || values.last() != "Let us pray." ||
                section.latin.canonicallyContains("orémus", ignoreCase = true) ||
                section.latin.contains("oremus", ignoreCase = true)
            ) {
                return@mapIndexed section
            }
            return@mapIndexed section.with(section.latin, values.dropLast(1).joinToString("\n\n"))
        }
        if (section.kind != OfficeSectionKind.Hymn) return@mapIndexed section
        val score = section.chant?.let(::parsed) ?: return@mapIndexed section
        val following = sections.subList(index + 1, sections.size).take(3).mapNotNull { it.english }
        val set = hymnEnglish(
            english,
            hymnStanzas(OfficeReaderSectionBuilder.scoredVerseElements(score)).map { it.size },
            following,
        )
        if (set == english) section else section.with(section.latin, set)
    }

    fun hymnEnglish(english: String, counts: List<Int>, following: List<String> = emptyList()): String {
        val values = OfficeReaderSectionBuilder.paragraphs(english).toMutableList()
        // A second copy of the hymn, headed again.
        val heading = values.indices.drop(1).firstOrNull {
            values[it].lowercase().trimmingPunctuation() in setOf("hymn", "hymnus")
        }
        if (heading != null && heading + 1 < values.size && values[heading + 1] == values[0]) {
            values.subList(heading, values.size).clear()
        }
        // The versicle and response that follow the hymn in sections of their own.
        val followingParagraphs = following.flatMap { OfficeReaderSectionBuilder.paragraphs(it) }.toHashSet()
        while (values.size > 1) {
            val last = values.last()
            if (!(last.startsWith("℣.") || last.startsWith("℟.")) || last !in followingParagraphs) break
            values.removeAt(values.size - 1)
        }
        var amen: String? = null
        if (values.size > 1 && values.last().lowercase() in setOf("amen.", "amen")) amen = values.removeAt(values.size - 1)
        val stanzas: MutableList<MutableList<String>> = when {
            values.any { it.contains("\n") } -> values.map { it.split("\n").toMutableList() }.toMutableList()
            counts.isNotEmpty() && counts.sum() == values.size -> {
                var start = 0
                counts.map { count ->
                    values.subList(start, start + count).toMutableList().also { start += count }
                }.toMutableList()
            }
            counts.size > 1 && values.size % counts.size == 0 -> {
                val size = values.size / counts.size
                (0 until values.size step size).map { values.subList(it, it + size).toMutableList() }.toMutableList()
            }
            else -> values.map { mutableListOf(it) }.toMutableList()
        }
        if (amen != null && stanzas.isNotEmpty() && stanzas.last().isNotEmpty()) {
            val last = stanzas.last()
            last[last.size - 1] = last.last() + " " + amen
        }
        val set = stanzas.joinToString("\n\n") { it.joinToString("\n") }
        return if (set == OfficeReaderSectionBuilder.paragraphs(english).joinToString("\n\n")) english else set
    }

    private fun parsed(score: ChantScore): GregorianScore? = try {
        GregorianScoreParser.parse(score.gabc, score.timeline)
    } catch (_: Exception) {
        null
    }

    private fun writtenOut(section: OfficeSection): OfficeSection {
        val antiphon = isAntiphon(section)
        var latin = section.latin
        var english = section.english
        val score = section.chant?.let(::parsed)
        if (score != null && wordCount(score.lyricText) > wordCount(section.latin)) {
            val verses = OfficeReaderSectionBuilder.scoredVerseElements(score)
            if (section.kind == OfficeSectionKind.Hymn) {
                latin = hymnStanzas(verses).joinToString("\n\n") { it.joinToString("\n") }
            } else if (!antiphon && verses.size > 1 &&
                (section.kind == OfficeSectionKind.Psalm || section.kind == OfficeSectionKind.Canticle)
            ) {
                val pointed = numberingFirstVerse(
                    OfficeReaderSectionBuilder.normalizingTrailingVerseOrdinals(
                        verses.map { OfficeReaderSectionBuilder.pointedLyricText(it).trimmingWhitespace() },
                    ),
                )
                latin = pointed.joinToString("\n\n")
                val source = english
                if (source != null) {
                    val alignment = OfficeReaderSectionBuilder.aligningPsalmodyEnglish(
                        OfficeReaderSectionBuilder.paragraphs(source),
                        pointed.map(PsalmTextFormatter::removingEmphasisMarkers),
                    )
                    if (alignment != null) {
                        english = OfficeReaderSectionBuilder.serializedPsalmodyEnglish(alignment.verses, alignment.trailing)
                    }
                }
            } else {
                val lines = lines(verses, breaksBeforeFormulas = !antiphon)
                latin = lines.joinToString("\n")
                // The antiphon repeated after its psalm is printed without the mark where the cantor's intonation
                // ends.
                if (antiphon && !section.latin.contains("*")) latin = latin.replace(" * ", " ")
                // The English set line by line, as the Latin is.
                val source = english
                if (source != null && lines.size > 1) {
                    english = OfficeReaderSectionBuilder.paragraphs(source).joinToString("\n")
                }
            }
            // A score's transcription may space a colon as French printing spaces it.
            latin = withPlainOpening(latin).replace(spacedPunctuation, "$1")
        }
        // A versicle and response marked in the edition's own letters.
        latin = latin.replace(versicleMark, "$1℣.").replace(responseMark, "$1℟.")
        if (antiphon) {
            if (latin.isNotEmpty() && isLetter(lastCharacterScalar(latin))) latin += "."
            if (!OfficeReaderSectionBuilder.isAntiphonParagraph(latin)) latin = "Ant. $latin"
        } else {
            val first = english?.let { OfficeReaderSectionBuilder.paragraphs(it).firstOrNull() }
            if (first != null && first.startsWith("℟.br.") && !latin.startsWith("℟")) latin = "℟.br. $latin"
        }
        if (latin == section.latin && english == section.english) return section
        return section.with(latin, english)
    }

    private fun lastCharacterScalar(text: String): Int {
        val characters = Characters(text)
        return characters.scalar(characters.size - 1)
    }

    /** The words of a text, versicles' and responses' marks apart. */
    private fun wordCount(text: String): Int = text.letterRuns().count { it.characterCount() > 1 }

    /** A psalm's first verse numbered as the rest are. */
    private fun numberingFirstVerse(verses: List<String>): List<String> {
        if (verses.size <= 1 || !verses[1].startsWith("2. ") || leadingOrdinal.containsMatchIn(verses[0])) return verses
        return listOf("1. " + verses[0]) + verses.drop(1)
    }

    /**
     * The words of a score's verses, a line to each verse and to each versicle and response within one; the doxology
     * and the Alleluia that close an opening begin lines of their own.
     */
    private fun lines(verses: List<List<GregorianNotationElement>>, breaksBeforeFormulas: Boolean): List<String> {
        var result = ArrayList<String>()
        for (verse in verses) {
            val line = SungLine()
            for (element in verse) {
                when (element) {
                    is GregorianNotationElement.Neume ->
                        line.append(element.neume.lyric, element.neume.startsWord, isMark = false)
                    is GregorianNotationElement.LyricMark -> {
                        if (element.mark.text == "℣." || element.mark.text == "℟.") result.addAll(line.finished())
                        line.append(element.mark.text, element.mark.startsWord, isMark = true)
                    }
                    else -> Unit
                }
            }
            result.addAll(line.finished())
        }
        // A score may set the mark of the line that follows (℟., ℣., T.P.) at the bar that ends the line before.
        val carried = ArrayList<String>()
        var mark: String? = null
        for (original in result) {
            var line = original
            val held = mark
            if (held != null) {
                line = "$held $line"
                mark = null
            }
            if (line in setOf("℣.", "℟.", "T.P.")) {
                mark = line
                continue
            }
            if (line.endsWith(" T.P.")) {
                line = line.dropLast(" T.P.".length)
                mark = "T.P."
            }
            carried += line
        }
        mark?.let { carried += it }
        result = carried
        if (!breaksBeforeFormulas) return result
        return result.flatMap { it.replace(formula, "\n").split("\n") }
    }

    /**
     * A hymn's stanzas, each a list of its lines. A line ends at a division after which the words begin with a
     * capital, as the books begin each line of a hymn. The stanzas' numbers are left to the score; an Amen sung apart
     * closes the last stanza.
     */
    fun hymnStanzas(verses: List<List<GregorianNotationElement>>): List<List<String>> {
        val stanzas = ArrayList<MutableList<String>>()
        for (verse in verses) {
            var lines = ArrayList<String>()
            val line = SungLine()
            var divided = false
            for (element in verse) {
                when (element) {
                    is GregorianNotationElement.Neume -> {
                        val neume = element.neume
                        if (divided && neume.startsWord && startsWithCapital(neume.lyric)) lines.addAll(line.finished())
                        divided = false
                        line.append(neume.lyric, neume.startsWord, isMark = false)
                    }
                    is GregorianNotationElement.LyricMark ->
                        line.append(element.mark.text, element.mark.startsWord, isMark = true)
                    is GregorianNotationElement.Division -> divided = divided || element.division != GregorianDivision.Final
                    else -> Unit
                }
            }
            lines.addAll(line.finished())
            val lastIndex = lines.size - 1
            lines = lines.mapIndexed { index, value ->
                var stripped = value
                if (index == 0) stripped = stripped.replace(stanzaNumber, "")
                if (index == lastIndex) stripped = stripped.replace(trailingStanzaNumber, "")
                stripped
            }.filterTo(ArrayList()) { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            if (lines.size == 1 && lines[0].lowercase() in setOf("amen.", "amen") && stanzas.isNotEmpty()) {
                val last = stanzas.last()
                last[last.size - 1] = last.last() + " " + lines[0]
            } else {
                stanzas += lines
            }
        }
        return stanzas
    }

    /** Whether the first letter of a lyric is a capital. */
    private fun startsWithCapital(lyric: String): Boolean {
        val characters = Characters(lyric)
        val first = (0 until characters.size).firstOrNull { characters.isLetter(it) } ?: return false
        return characters.isUppercase(first)
    }

    /**
     * The first word as a book prints it in the text, its opening capitals (set large in a score, beside its initial)
     * in small letters again: "PAcíficus" as "Pacíficus". A word set wholly in capitals is left.
     */
    private fun withPlainOpening(text: String): String {
        val characters = Characters(text)
        val first = (0 until characters.size).firstOrNull { characters.isLetter(it) } ?: return text
        var wordEnd = first
        while (wordEnd < characters.size && characters.isLetter(wordEnd)) wordEnd += 1
        var capitalsEnd = first
        while (capitalsEnd < wordEnd && characters.isUppercase(capitalsEnd)) capitalsEnd += 1
        val capitals = capitalsEnd - first
        if (capitals <= 1 || capitalsEnd >= wordEnd) return text
        val bounds = characters.bounds
        return text.substring(0, bounds[first + 1]) +
            text.substring(bounds[first + 1], bounds[capitalsEnd]).lowercase() +
            text.substring(bounds[capitalsEnd])
    }

    /** A line of sung words, spaced as a score's lyric is spaced. */
    private class SungLine {
        private val text = StringBuilder()
        private var separatesFollowingLyric = false

        fun append(value: String, startsWord: Boolean, isMark: Boolean) {
            if (value.isEmpty()) return
            if (text.isNotEmpty() && (startsWord || separatesFollowingLyric) &&
                !isWhitespace(Character.codePointBefore(text, text.length))
            ) {
                text.append(' ')
            }
            text.append(value)
            separatesFollowingLyric = isMark
        }

        /** The line, if it holds any words; it is begun afresh. */
        fun finished(): List<String> {
            val value = text.toString().trimmingWhitespace()
            text.setLength(0)
            separatesFollowingLyric = false
            return if (value.isEmpty()) emptyList() else listOf(value)
        }
    }

    /** A copy with other words, all else kept. */
    private fun OfficeSection.with(latin: String, english: String?): OfficeSection = copy(latin = latin, english = english)
}

/** The English of the headings the Roman 1960 edition prints in Latin alone, for a reader that shows the English. */
object OfficeHeadingTranslation {
    private val psalm = Regex("Psalmus (.+)")
    private val lesson = Regex("Lectio ($DIGIT+)")
    private val responsory = Regex("Responsorium ($DIGIT+)")
    private val namedCanticle = Regex("""Canticum: Canticum (.+?)(?: \[$DIGIT+\])?""")
    private val canticle = Regex("Canticum: (.+)")
    private val commemoration = Regex("Commemoratio (.+)")

    fun english(title: String): String? {
        val trimmed = title.trimmingWhitespace()
        named[trimmed]?.let { return it }
        psalm.matchEntire(trimmed)?.let { return "Psalm ${it.groupValues[1]}" }
        lesson.matchEntire(trimmed)?.let { return "Reading ${it.groupValues[1]}" }
        responsory.matchEntire(trimmed)?.let { return "Responsory ${it.groupValues[1]}" }
        namedCanticle.matchEntire(trimmed)?.let { match ->
            val name = match.groupValues[1]
            canticles[name]?.let { return it }
            return "Canticle of ${canticleAuthors[name] ?: name}"
        }
        canticle.matchEntire(trimmed)?.let { return "Canticle: ${it.groupValues[1]}" }
        commemoration.matchEntire(trimmed)?.let { return "Commemoration: ${it.groupValues[1]}" }
        return null
    }

    private val named = mapOf(
        "Absolutio" to "Absolution",
        "Antiphona finalis B.M.V." to "Final Antiphon of the Blessed Virgin Mary",
        "Benedictio" to "Blessing",
        "Capitulum" to "Chapter",
        "Capitulum Hymnus Versus" to "Chapter Hymn Verse",
        "Capitulum Responsorium Versus" to "Chapter Responsory Verse",
        "Conclusio" to "Conclusion",
        "Hymnus" to "Hymn",
        "Incipit" to "Beginning",
        "Invitatorium" to "Invitatory",
        "Lectio brevis" to "Short reading",
        "Martyrologium" to "Martyrology",
        "Oratio" to "Prayer",
        "Pater" to "Our Father",
        "Prex poenitentialis" to "Penitential Prayer",
        "Psalmi" to "Psalms",
        "Psalmi cum lectionibus" to "Psalms with lections",
        "Psalmus" to "Psalm",
        "Te Deum" to "Te Deum",
        "Versus" to "Versicle",
    )

    /** The Gospel canticles, by the names the 1954 edition gives them. */
    private val canticles = mapOf(
        "B. Mariæ Virginis" to "Canticle: Magnificat",
        "Zachariæ" to "Canticle: Benedictus",
        "Simeonis" to "Canticle: Nunc dimittis",
        "Quicumque" to "Athanasian Creed",
    )

    private val canticleAuthors = mapOf(
        "Annæ" to "Anna",
        "David" to "David",
        "Ecclesiastici" to "Ecclesiasticus",
        "Ezechiæ" to "Ezechias",
        "Habacuc" to "Habacuc",
        "Ieremiæ" to "Jeremias",
        "Isaiæ" to "Isaias",
        "Iudith" to "Judith",
        "Moysis" to "Moses",
        "Tobiæ" to "Tobias",
        "Trium Puerorum" to "the Three Children",
    )
}
