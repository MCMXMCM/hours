package com.matthewmccarty.neumes.core.reader

import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.ChantTimeline
import com.matthewmccarty.neumes.core.OfficeDocument
import com.matthewmccarty.neumes.core.OfficeSection
import com.matthewmccarty.neumes.core.OfficeSectionKind
import io.github.mcmxmcm.gabc.parser.GregorianDivision
import io.github.mcmxmcm.gabc.parser.GregorianLyricStyle
import io.github.mcmxmcm.gabc.parser.GregorianNotationElement
import io.github.mcmxmcm.gabc.parser.GregorianScore
import io.github.mcmxmcm.gabc.parser.GregorianScoreParser
import kotlin.math.abs

/** How the reader arranges an Office's sections, as the iOS reader arranges them. */
object OfficeReaderSectionBuilder {
    /** The end of the identifier of the rest of a psalm that compact psalmody sets after the verse sung from its score. */
    const val compactContinuationSuffix = "-compact-continuation"

    private val psalmDivisionCounter = Regex("""$SPACE*\[$DIGIT+\]$""")
    private val sectionNumber = Regex("""^Section $DIGIT+$""")
    private val normalizedSectionNumber = Regex("""^section [0-9]+$""")
    private val direction = Regex(
        """^(?:secreto|flexis genibus|Sequens stropha dicitur flexis genibus\.|Et recto tono dicitur benedictio:|""" +
            """Deinde dicitur secreto|Deinde dicitur tantum Pater Noster secreto, nisi sequatur alia Hora\.)$""",
        RegexOption.IGNORE_CASE,
    )
    private val finalDivision = Regex("""\($SPACE*::$SPACE*\)""")
    private val trailingNextOrdinal = Regex("""$SPACE+2\.$SPACE*(?=\($SPACE*::$SPACE*\)$SPACE*$)""")
    private val lessonTitle = Regex("Lectio [1-9]")
    private val notation = Regex("""\([^)]*\)""")

    /**
     * The sections as the reader shows them. A Mass shows its Ordinary unless [showsOrdinary] is false, when it shows
     * the propers alone. Where the chant is not shown ([showsScores]), the words its scores alone hold are written out
     * ([writingOutSungWords]).
     */
    fun displaySections(
        source: List<OfficeSection>,
        format: OfficeDocument.Format?,
        usesCompactPsalmody: Boolean = false,
        showsOrdinary: Boolean = true,
        showsScores: Boolean = true,
    ): List<OfficeSection> {
        if (format == OfficeDocument.Format.Missal) {
            // A Mass is set out by its compiler in the Missal's order and words; none of the Office's arrangements
            // applies to it.
            return showingCrossSigns(if (showsOrdinary) source else source.filter { !it.isOrdinary })
        }
        val arranged = arrangedSections(source, format, usesCompactPsalmody && showsScores)
        // Last of all, so that the words a chant alone holds are read by nothing that arranges the sections, and a
        // mark is lost in no rearrangement.
        val sections = settingEnglishOfSungParts(
            OfficePrayerText.markingWhatAllSay(OfficePrayerText.writingOutSungLayForms(arranged)),
        )
        return markingRespondsPlainly(if (showsScores) sections else writingOutSungWords(sections))
    }

    /**
     * The mark of a short responsory's first respond, ℟. br., is set as ℟. ([OfficeSection.withoutBreveMarks]), last
     * of all: what arranges an Hour, and what writes out its words where the chant is not shown, reads the mark as the
     * edition prints it.
     */
    private fun markingRespondsPlainly(sections: List<OfficeSection>): List<OfficeSection> = sections.map { section ->
        val latin = OfficeSection.withoutBreveMarks(section.latin)
        val english = section.english?.let { OfficeSection.withoutBreveMarks(it) }
        if (latin == section.latin && english == section.english) section else section.copy(latin = latin, english = english)
    }

    private fun arrangedSections(
        source: List<OfficeSection>,
        format: OfficeDocument.Format?,
        usesCompactPsalmody: Boolean,
    ): List<OfficeSection> {
        if (format == OfficeDocument.Format.SourceOrdered) {
            // Source imports are already in liturgical order. Never run the Roman reconstruction/correction
            // heuristics over a source-ordered office: its antiphons, including those repeated between the strophes
            // of a psalm, are printed in both languages and none is spurious.
            val sourceSections = suppressingRepeatedHeadings(
                SourceOfficeTextPresentation.sections(OfficePrayerText.groupingDeadOfficeGreeting(source)),
            )
            val compacted = if (usesCompactPsalmody) {
                compactingPsalmody(sourceSections, usesSourceLineBreaks = true)
            } else {
                sourceSections
            }
            return showingDirectionsAsRubrics(showingCrossSigns(compacted))
        }
        val presentationSource = if (format == OfficeDocument.Format.AuthoritativeOrdered) {
            correctedSource(source, preservesUnnumberedAntiphons = true)
        } else {
            source
        }
        val corrected = withCorrectedHeadings(
            withoutPrintedHeadings(correctingNumberedLessonTranslations(presentationSource)),
        )
        val displayed = if (format == OfficeDocument.Format.AuthoritativeOrdered) {
            // The authoritative corpus repeats a part's title on each atomic prayer or score across every hour.
            // Preserve its order, fold prose that is actually covered by a score into that score, and present one
            // heading for the whole office part.
            suppressingRepeatedHeadings(interleavingTextWithNonPsalmChants(corrected, allowsTitleFallback = false))
        } else {
            sections(corrected)
        }
        val restored = restoringPsalmodyEnglish(displayed)
        if (!usesCompactPsalmody) return showingDirectionsAsRubrics(showingCrossSigns(restored))
        return showingDirectionsAsRubrics(showingCrossSigns(compactingPsalmody(restored)))
    }

    /**
     * The ordered corpus repeats a part's heading, with its source note, as the first line of the part's text
     * ("Oratio {ex Proprio Sanctorum}"). The heading and the note are shown already, so that line is omitted; a
     * psalm-division counter ("Canticum Isaiæ [4]") is not part of a heading.
     */
    private fun withoutPrintedHeadings(sections: List<OfficeSection>): List<OfficeSection> {
        fun withoutHeading(value: String?, heading: String?, note: String?): String? {
            if (value == null || heading.isNullOrEmpty()) return value
            val parts = value.split("\n\n").toMutableList()
            val first = parts.firstOrNull()?.trimmingWhitespace()
            val printed = listOf(heading) + (note?.let { listOf("$heading {$it}", "$heading ($it)") } ?: emptyList())
            if (first == null || printed.none { it.canonicallyEquals(first) }) return value
            parts.removeAt(0)
            return parts.joinToString("\n\n")
        }
        return sections.map { section ->
            val title = section.title.replace(psalmDivisionCounter, "")
            val latin = withoutHeading(section.latin, section.title, section.rubric) ?: section.latin
            val english = withoutHeading(section.english, section.titleEnglish, section.rubricEnglish)
            if (title == section.title && latin == section.latin && english == section.english) return@map section
            // An unchanged title is not replaced: replacing an empty one would remove its translation with it.
            section.replacingPresentation(
                title = if (title == section.title) null else title,
                latin = latin,
                english = Change.To(english),
            )
        }
    }

    /**
     * Headings the source supplies mechanically: a numbered "Section" where it has none, "Capitulum Responsorium
     * Versus" over a chapter that no short responsory follows (Lauds and Vespers, where the hymn comes next), and
     * "Start" as the English of a short lesson or an opening.
     */
    fun withCorrectedHeadings(sections: List<OfficeSection>): List<OfficeSection> {
        // The chapter, its short responsory and versicle are consecutive parts under one heading; a run without the
        // responsory's versicle is a chapter alone.
        val combined = "Capitulum Responsorium Versus"
        val chapterOnly = HashSet<Int>()
        var start = 0
        while (start < sections.size) {
            if (sections[start].title != combined) {
                start += 1
                continue
            }
            var end = start
            while (end < sections.size && sections[end].title == combined) end += 1
            val hasVersicle = (start until end).any {
                sections[it].latin.trimmingWhitespace().startsWith("V/") || sections[it].latin.contains("℣.")
            }
            if (!hasVersicle) chapterOnly.addAll(start until end)
            start = end
        }
        return sections.mapIndexed { index, section ->
            if (sectionNumber.containsMatchIn(section.title)) {
                return@mapIndexed section.replacingPresentation(title = "", titleEnglish = Change.To(null))
            }
            if (index in chapterOnly) {
                return@mapIndexed section.replacingPresentation(title = "Capitulum", titleEnglish = Change.To("Chapter"))
            }
            if (section.titleEnglish == "Start") {
                when (section.title) {
                    "Lectio brevis" ->
                        return@mapIndexed section.replacingPresentation(titleEnglish = Change.To("Short reading"))
                    "Incipit" -> return@mapIndexed section.replacingPresentation(titleEnglish = Change.To("Beginning"))
                }
            }
            section
        }
    }

    /**
     * Directions printed in the source as a part of their own ("secreto", "Sequens stropha dicitur flexis genibus.")
     * govern the part that follows, so they are shown as its rubric rather than as words to be said.
     */
    fun showingDirectionsAsRubrics(sections: List<OfficeSection>): List<OfficeSection> {
        val result = ArrayList<OfficeSection>()
        var pending: OfficeSection? = null
        for (section in sections) {
            val held = pending
            if (held != null) {
                pending = null
                if (section.rubric == null) {
                    val inheritsHeading = section.title.isEmpty() && held.title.isNotEmpty()
                    result += section.replacingPresentation(
                        title = if (inheritsHeading) held.title else null,
                        titleEnglish = if (inheritsHeading) Change.To(held.titleEnglish) else Change.Keep,
                        rubric = Change.To(held.latin.trimmingWhitespace()),
                        rubricEnglish = Change.To(held.english?.trimmingWhitespace()),
                    )
                    continue
                }
                result += held
            }
            if (section.chant == null && section.kind != OfficeSectionKind.Rubric &&
                direction.containsMatchIn(section.latin.trimmingWhitespace())
            ) {
                pending = section
            } else {
                result += section
            }
        }
        pending?.let { result += it }
        return result
    }

    /**
     * Some sources print the sign of the cross as a plus sign held in text presentation ("lábia +\uFE0E mea"); show it as
     * the cross it stands for.
     */
    private fun showingCrossSigns(sections: List<OfficeSection>): List<OfficeSection> {
        val plus = "\uFE0E+\uFE0E"
        fun crossed(value: String): String = value.replace(plus, "✠")
        return sections.map { section ->
            val latin = crossed(section.latin)
            val english = section.english?.let(::crossed)
            if (latin == section.latin && english == section.english) return@map section
            section.replacingPresentation(latin = latin, english = Change.To(english))
        }
    }

    private fun restoringPsalmodyEnglish(source: List<OfficeSection>): List<OfficeSection> = source.map { section ->
        val english = section.english
        if ((section.kind != OfficeSectionKind.Psalm && section.kind != OfficeSectionKind.Canticle) || english == null) {
            return@map section
        }
        val restored = removingEmbeddedAntiphonParagraphs(english)
        if (restored == english) section else section.replacingPresentation(english = Change.To(restored))
    }

    private fun removingEmbeddedAntiphonParagraphs(english: String): String {
        val values = paragraphs(english)
        if (values.size <= 2) return english
        val retained = values.filterIndexed { index, paragraph ->
            if (!isAntiphonParagraph(paragraph) || index <= 0 || index >= values.size - 1) return@filterIndexed true
            val previous = scriptureReference(values[index - 1]) ?: return@filterIndexed true
            val next = scriptureReference(values[index + 1]) ?: return@filterIndexed true
            !(previous.first == next.first && next.second == previous.second + 1)
        }
        return if (retained == values) english else retained.joinToString("\n\n")
    }

    private fun correctingNumberedLessonTranslations(source: List<OfficeSection>): List<OfficeSection> = source.map { section ->
        val latinParts = section.latin.trimmingWhitespace().splitOnWhitespace()
        val ordinal = latinParts.getOrNull(1)?.swiftInt()
        if (latinParts.size != 2 || !latinParts[0].equals("Lectio", ignoreCase = true) || ordinal == null || ordinal <= 0) {
            return@map section
        }

        fun corrected(value: String?): String? {
            if (value == null) return null
            val parts = value.trimmingWhitespace().splitOnWhitespace()
            if (parts.size != 2 || !parts[0].equals("Reading", ignoreCase = true) || parts[1].swiftInt() == null) {
                return value
            }
            return "Reading $ordinal"
        }

        OfficeSection(
            id = section.id,
            kind = section.kind,
            title = section.title,
            titleEnglish = corrected(section.titleEnglish),
            rubric = section.rubric,
            rubricEnglish = section.rubricEnglish,
            latin = section.latin,
            english = corrected(section.english),
            chant = section.chant,
        )
    }

    fun sections(source: List<OfficeSection>): List<OfficeSection> =
        suppressingRepeatedHeadings(interleavingTextWithNonPsalmChants(interleavingCompactPsalmody(correctedSource(source))))

    private fun compactingPsalmody(
        sections: List<OfficeSection>,
        usesSourceLineBreaks: Boolean = false,
    ): List<OfficeSection> = sections.flatMap { compactPsalmodySection(it, usesSourceLineBreaks) ?: listOf(it) }

    private fun parsed(score: ChantScore): GregorianScore? = try {
        GregorianScoreParser.parse(score.gabc, score.timeline)
    } catch (_: Exception) {
        null
    }

    private fun compactPsalmodySection(section: OfficeSection, usesSourceLineBreaks: Boolean): List<OfficeSection>? {
        if (section.kind != OfficeSectionKind.Psalm && section.kind != OfficeSectionKind.Canticle) return null
        val score = section.chant ?: return null
        val parsed = parsed(score) ?: return null

        val verseElements = scoredVerseElements(parsed)
        if (verseElements.size <= 1) return null
        val compactGABC = firstVerseGABC(score.gabc) ?: return null
        val rawPointedVerseTexts = verseElements.map { pointedLyricText(it).trimmingWhitespace() }
        val pointedVerseTexts = normalizingTrailingVerseOrdinals(rawPointedVerseTexts)
        val verseTexts = pointedVerseTexts.map { PsalmTextFormatter.removingEmphasisMarkers(it) }
        if (!verseTexts.all { it.isNotEmpty() }) return null

        val englishAlignment = section.english?.let { english ->
            aligningPsalmodyEnglish(
                if (usesSourceLineBreaks) {
                    english.split("\n").map { it.trimmingWhitespace() }.filter { it.isNotEmpty() }
                } else {
                    paragraphs(english)
                },
                verseTexts,
            )
            // Preserve the complete bilingual section when alignment is uncertain; compacting must never discard its
            // translation.
                ?: return null
        }

        val firstVerse = GregorianScore(verseElements[0])
        val firstVerseEventIDs = firstVerse.eventIds
        val firstEventIDs = firstVerseEventIDs.toHashSet()
        val firstEvents = score.timeline.events.filter { it.id in firstEventIDs }
        if (firstEvents.map { it.id } != firstVerseEventIDs) return null
        val compactTimeline = ChantTimeline(firstEvents)
        val validatedCompactScore = try {
            GregorianScoreParser.parse(compactGABC, compactTimeline)
        } catch (_: Exception) {
            return null
        }
        if (validatedCompactScore.eventIds != firstVerseEventIDs) return null

        val firstLatin = PsalmTextFormatter.strippingVersePrefix(verseTexts[0])
        val compactScore = ChantScore(
            id = "${score.id}-compact-${section.id}",
            incipit = firstLatin,
            gabc = compactGABC,
            mode = score.mode,
            reviewStatus = score.reviewStatus,
            provenance = score.provenance,
            timeline = compactTimeline,
        )
        val firstSection = OfficeSection(
            id = section.id,
            kind = section.kind,
            title = section.title,
            titleEnglish = section.titleEnglish,
            rubric = section.rubric,
            rubricEnglish = section.rubricEnglish,
            latin = firstLatin,
            english = englishAlignment?.verses?.get(0)?.let(PsalmTextFormatter::strippingVersePrefix),
            chant = compactScore,
        )
        val continuation = OfficeSection(
            id = section.id + compactContinuationSuffix,
            kind = section.kind,
            title = "",
            latin = pointedVerseTexts.drop(1).joinToString("\n\n"),
            english = englishAlignment?.let { serializedPsalmodyEnglish(it.verses.drop(1), it.trailing) },
        )
        return listOf(firstSection, continuation)
    }

    /** A psalm's English, a paragraph to each verse its score sings, and what follows the last. */
    data class PsalmodyEnglishAlignment(val verses: List<String?>, val trailing: List<String>)

    fun aligningPsalmodyEnglish(english: List<String>, latin: List<String>): PsalmodyEnglishAlignment? {
        if (latin.isEmpty()) return null
        if (english.size == latin.size) return PsalmodyEnglishAlignment(english, emptyList())

        val latinDoxologyCount = latin.asReversed().takeWhile(::isDoxologyParagraph).size
        if (latinDoxologyCount <= 0) return null

        val latinPsalmCount = latin.size - latinDoxologyCount
        val trailingCount = english.asReversed().takeWhile(::isSafePsalmodyPostlude).size
        val doxologyEnd = english.size - trailingCount
        if (doxologyEnd < latinDoxologyCount) return null
        val doxologyStart = doxologyEnd - latinDoxologyCount
        val psalmEnglish = english.subList(0, doxologyStart)
        val doxologyEnglish = english.subList(doxologyStart, doxologyEnd)
        val trailing = english.takeLast(trailingCount)
        if (!doxologyEnglish.all(::isDoxologyParagraph)) return null
        val filteredPsalmEnglish = psalmEnglish.filter { !isSafePsalmodyInterlude(it) }
        val alignedPsalmEnglish = aligningNumberedPsalmodyEnglish(psalmEnglish, latinPsalmCount)
            ?: aligningNumberedPsalmodyEnglish(filteredPsalmEnglish, latinPsalmCount)
            ?: return null

        return PsalmodyEnglishAlignment(alignedPsalmEnglish + doxologyEnglish, trailing)
    }

    private fun aligningNumberedPsalmodyEnglish(english: List<String>, count: Int): List<String?>? {
        // Biblical verse gaps do not locate missing chant lines. If the paragraph count cannot be verified, retain
        // the full bilingual score.
        if (english.size != count) return null
        return english
    }

    fun serializedPsalmodyEnglish(verses: List<String?>, trailing: List<String>): String {
        val paragraphs = verses.map { it ?: PsalmTextFormatter.MISSING_TRANSLATION_PLACEHOLDER }.toMutableList()
        if (trailing.isNotEmpty() && paragraphs.isNotEmpty()) {
            paragraphs[paragraphs.size - 1] = paragraphs.last() + "\n" + trailing.joinToString("\n")
        }
        return paragraphs.joinToString("\n\n")
    }

    private fun isDoxologyParagraph(value: String): Boolean {
        val folded = PsalmTextFormatter.strippingVersePrefix(value).folded()
        return folded.startsWith("gloria patri") ||
            folded.startsWith("sicut erat") ||
            folded.startsWith("glory be to the father") ||
            folded.startsWith("as it was in the beginning")
    }

    private fun isSafePsalmodyPostlude(value: String): Boolean {
        val trimmed = value.trimmingWhitespace()
        return trimmed.startsWith("℟.") || trimmed.startsWith("℣.") || trimmed.equals("Amen.", ignoreCase = true)
    }

    private fun isSafePsalmodyInterlude(value: String): Boolean {
        val lowercased = value.trimmingWhitespace().lowercase()
        return lowercased == "ant." ||
            lowercased.startsWith("ant. ") ||
            lowercased.startsWith("℟.br. ") ||
            lowercased.startsWith("℣.br. ")
    }

    /** A score's verses, each the elements up to and including its final division, that sing any words. */
    fun scoredVerseElements(score: GregorianScore): List<List<GregorianNotationElement>> {
        val verses = ArrayList<List<GregorianNotationElement>>()
        var current = ArrayList<GregorianNotationElement>()

        for (element in score.elements) {
            current += element
            if (element is GregorianNotationElement.Division && element.division == GregorianDivision.Final) {
                if (GregorianScore(current).lyricText.isNotEmpty()) verses += current
                current = ArrayList()
            }
        }
        if (GregorianScore(current).lyricText.isNotEmpty()) verses += current
        return verses
    }

    /**
     * A verse's words, spaced as its lyric is spaced, each accented syllable between the emphasis markers and each
     * preparatory one between the preparatory markers.
     */
    fun pointedLyricText(elements: List<GregorianNotationElement>): String {
        val result = StringBuilder()
        var separatesFollowingLyric = false

        fun append(text: String, style: GregorianLyricStyle, startsWord: Boolean, isLyricMark: Boolean) {
            if (text.isEmpty()) return
            if (result.isNotEmpty() && (startsWord || separatesFollowingLyric) &&
                !isWhitespace(Character.codePointBefore(result, result.length))
            ) {
                result.append(' ')
            }
            val markers = PsalmTextFormatter.markers(style)
            if (markers != null) result.append(markers.first)
            result.append(text)
            if (markers != null) result.append(markers.second)
            separatesFollowingLyric = isLyricMark
        }

        for (element in elements) {
            when (element) {
                is GregorianNotationElement.Neume ->
                    append(element.neume.lyric, element.neume.lyricStyle, element.neume.startsWord, isLyricMark = false)
                is GregorianNotationElement.LyricMark ->
                    append(element.mark.text, element.mark.style, element.mark.startsWord, isLyricMark = true)
                else -> Unit
            }
        }
        return result.toString()
    }

    private fun firstVerseGABC(gabc: String): String? {
        val bodyMarker = gabc.indexOf("%%")
        if (bodyMarker < 0) return null
        val verseEnd = finalDivision.find(gabc, bodyMarker + 2) ?: return null
        val firstVerse = gabc.substring(0, verseEnd.range.last + 1)
        val trailing = trailingNextOrdinal.find(firstVerse) ?: return firstVerse
        return firstVerse.removeRange(trailing.range)
    }

    /** A verse's number printed at the end of the verse before it ("… méam. 2."), moved to the verse it numbers. */
    fun normalizingTrailingVerseOrdinals(verses: List<String>): List<String> {
        if (verses.size <= 1) return verses
        val result = verses.toMutableList()

        for (index in 0 until result.size - 1) {
            val words = result[index].splitOnWhitespace()
            val last = words.lastOrNull() ?: continue
            if (!last.endsWith(".") || last.dropLast(1).swiftInt() != index + 2) continue
            result[index] = words.dropLast(1).joinToString(" ")
            val ordinal = "${index + 2}."
            if (!result[index + 1].startsWith("$ordinal ")) result[index + 1] = "$ordinal ${result[index + 1]}"
        }
        return result
    }

    private fun interleavingTextWithNonPsalmChants(
        source: List<OfficeSection>,
        allowsTitleFallback: Boolean = true,
    ): List<OfficeSection> {
        // A heading names an office part; it does not prove that every prayer under that heading is present in a
        // score. Associate chants by Latin content and remove only paragraphs that the GABC actually covers.
        val textIndices = source.indices.filter { source[it].chant == null && source[it].kind != OfficeSectionKind.Psalm }
        val chantIndicesByTextIndex = LinkedHashMap<Int, MutableList<Int>>()

        for (chantIndex in source.indices) {
            if (source[chantIndex].chant == null || source[chantIndex].kind == OfficeSectionKind.Psalm) continue
            val chant = source[chantIndex]
            val contentMatch = bestTextIndex(chant, chantIndex, source, textIndices)
            val title = normalizedTitle(chant.title)
            val titleMatch = textIndices
                .filter { normalizedTitle(source[it].title) == title && title.isNotEmpty() }
                .firstMinimum { left, right -> abs(left - chantIndex) < abs(right - chantIndex) }

            val textIndex = contentMatch ?: (if (allowsTitleFallback) titleMatch else null)
            if (textIndex != null) chantIndicesByTextIndex.getOrPut(textIndex) { ArrayList() } += chantIndex
        }

        if (!allowsTitleFallback) {
            // An ordered office already places every score. Fold a score into a text only where it replaces
            // paragraphs which that text prints, with no other prayer between them, and give each paragraph to its
            // nearest score. Otherwise a versicle repeating the opening of a chapter, an antiphon quoted in a lesson,
            // or the Tu autem of one lesson would be moved to another place in the Hour.
            for ((textIndex, chantIndices) in chantIndicesByTextIndex.entries.toList()) {
                val textParagraphs = paragraphs(source[textIndex].latin)
                // Some imported offices print a conclusion again after the blessing. Such a text only repeats what
                // the scores sing, so it may be folded into them wherever it stands.
                val repeatsScores = textOnlyRepeats(source[textIndex], chantIndices.map { source[it] })
                val claimed = HashSet<Int>()
                val claimedWords = HashSet<List<String>>()
                val retained = chantIndices
                    .sortedWith { left, right -> abs(left - textIndex).compareTo(abs(right - textIndex)) }
                    .filter { chantIndex ->
                        if (!repeatsScores && isSeparatedByPrayer(chantIndex, textIndex, source)) return@filter false
                        val covered = textParagraphs.indices.filter {
                            it !in claimed && scoreCoversParagraph(source[chantIndex], textParagraphs[it])
                        }
                        // A repeated antiphon may print the same words twice; each occurrence remains available to
                        // its own score.
                        var newlyClaimed = false
                        for (paragraph in covered) {
                            val words = normalizedLatinWords(textParagraphs[paragraph])
                            if (!claimedWords.add(words)) continue
                            claimed += paragraph
                            newlyClaimed = true
                        }
                        newlyClaimed
                    }
                if (retained.isEmpty()) {
                    chantIndicesByTextIndex.remove(textIndex)
                } else {
                    chantIndicesByTextIndex[textIndex] = retained.sorted().toMutableList()
                }
            }
        }

        val groupsByAnchor = HashMap<Int, Pair<Int, List<Int>>>()
        val groupedIndices = HashSet<Int>()
        for ((textIndex, chantIndices) in chantIndicesByTextIndex) {
            val anchor = (listOf(textIndex) + chantIndices).min()
            groupsByAnchor[anchor] = textIndex to chantIndices.sorted()
            groupedIndices += textIndex
            groupedIndices.addAll(chantIndices)
        }

        val result = ArrayList<OfficeSection>()
        for (index in source.indices) {
            val group = groupsByAnchor[index]
            if (group != null) {
                result += presentationSections(source[group.first], group.second.map { source[it] })
            } else if (index !in groupedIndices) {
                result += source[index]
            }
        }
        return result
    }

    /**
     * Whether a text opens with words the score sings, as Compline's Deus in adiutórium does after the confession. A
     * Glória Patri at the end of a canticle does not make the opening score belong there.
     */
    private fun textOpensWith(text: OfficeSection, chant: OfficeSection): Boolean {
        val heading = normalizedTitle(text.title)
        val first = paragraphs(text.latin).firstOrNull { normalizedTitle(it) != heading } ?: return false
        return scoreCoversParagraph(chant, first)
    }

    /**
     * Whether every paragraph of a text is sung by these scores, and every score is contained in the text: the text
     * then adds nothing to them.
     */
    private fun textOnlyRepeats(text: OfficeSection, chants: List<OfficeSection>): Boolean {
        val heading = normalizedTitle(text.title)
        val textParagraphs = paragraphs(text.latin).filter { normalizedTitle(it) != heading }
        val textWords = normalizedLatinWords(text.latin)
        if (textParagraphs.isEmpty() || chants.isEmpty()) return false
        return textParagraphs.all { paragraph -> chants.any { scoreCoversParagraph(it, paragraph) } } &&
            chants.all { chant ->
                val words = scoredWords(chant)
                words.isNotEmpty() && longestSharedRun(words, textWords) * 10 >= words.size * 7
            }
    }

    /** Whether another printed prayer stands between a score and a text. Rubrics and other scores do not separate them. */
    private fun isSeparatedByPrayer(chantIndex: Int, textIndex: Int, source: List<OfficeSection>): Boolean {
        val lower = minOf(chantIndex, textIndex) + 1
        val upper = maxOf(chantIndex, textIndex)
        if (lower >= upper) return false
        return (lower until upper).any {
            val section = source[it]
            section.chant == null && section.kind != OfficeSectionKind.Rubric &&
                section.latin.trimmingWhitespace().isNotEmpty()
        }
    }

    private fun bestTextIndex(
        chant: OfficeSection,
        chantIndex: Int,
        source: List<OfficeSection>,
        candidates: List<Int>,
    ): Int? {
        val scoreWords = scoredWords(chant)
        if (scoreWords.size < 4) return null

        return candidates
            .mapNotNull { index ->
                substantialSharedRun(scoreWords, normalizedLatinWords(source[index].latin))?.let { index to it }
            }
            .firstMaximum { left, right ->
                if (left.second == right.second) {
                    abs(left.first - chantIndex) > abs(right.first - chantIndex)
                } else {
                    left.second < right.second
                }
            }
            ?.first
    }

    private fun presentationSections(text: OfficeSection, chants: List<OfficeSection>): List<OfficeSection> {
        val latinParagraphs = paragraphs(text.latin)
        val englishParagraphs = text.english?.let(::paragraphs)
        val translationsAlign = englishParagraphs?.size == latinParagraphs.size
        val textTitle = normalizedTitle(text.title)
        val presentationTitle = if (normalizedSectionNumber.containsMatchIn(textTitle)) {
            chants.asSequence().map { it.title }.firstOrNull { normalizedTitle(it).isNotEmpty() } ?: text.title
        } else {
            text.title
        }
        val headingIndices = latinParagraphs.indices.filter {
            val paragraph = normalizedTitle(latinParagraphs[it])
            paragraph == textTitle || paragraph == normalizedTitle(presentationTitle)
        }.toHashSet()
        val coveredIndices = HashSet(headingIndices)
        val chantsByParagraph = HashMap<Int, MutableList<OfficeSection>>()
        val matchedParagraphs = chants.map { chant ->
            latinParagraphs.indices.filter { it !in headingIndices && scoreCoversParagraph(chant, latinParagraphs[it]) }
        }
        val chantsCoveringText = chants.zip(matchedParagraphs).mapNotNull { (chant, matches) ->
            if (matches.isEmpty()) null else chant.id
        }.toHashSet()

        for ((chantIndex, chant) in chants.withIndex()) {
            val matches = matchedParagraphs[chantIndex]
            if (matches.isNotEmpty()) coveredIndices.addAll(matches)
            val previousAnchor = matchedParagraphs.subList(0, chantIndex).asReversed()
                .firstNotNullOfOrNull { it.lastOrNull() }
            val nextAnchor = matchedParagraphs.subList(chantIndex + 1, matchedParagraphs.size)
                .firstNotNullOfOrNull { it.firstOrNull() }
            val anchor = presentationAnchor(matches, latinParagraphs)
                ?: previousAnchor
                ?: nextAnchor
                ?: latinParagraphs.indices.firstOrNull { it !in headingIndices }
                ?: 0
            chantsByParagraph.getOrPut(anchor) { ArrayList() } += chant
        }

        val result = ArrayList<OfficeSection>()
        val residualIndices = ArrayList<Int>()

        fun appendResidual() {
            if (residualIndices.isEmpty()) return
            val suffix = if (result.isEmpty()) "" else "-continuation-${result.size}"
            result += text.replacingPresentation(
                id = "${text.id}$suffix",
                title = if (result.isEmpty()) presentationTitle else "",
                rubric = Change.To(if (result.isEmpty()) text.rubric else null),
                rubricEnglish = Change.To(if (result.isEmpty()) text.rubricEnglish else null),
                latin = residualIndices.joinToString("\n\n") { latinParagraphs[it] },
                english = Change.To(
                    if (translationsAlign) {
                        residualIndices.map { englishParagraphs[it] }.joinToString("\n\n")
                    } else {
                        text.english
                    },
                ),
            )
            residualIndices.clear()
        }

        fun appendChants(sections: List<OfficeSection>, paragraphIndex: Int?) {
            appendResidual()
            for (chant in sections) {
                val english = if (translationsAlign && paragraphIndex != null &&
                    chant.id in chantsCoveringText
                ) {
                    // A single lesson score can cover both an attribution and the reading.
                    val indices = if (chants.size == 1 && lessonTitle.matches(text.title)) {
                        matchedParagraphs[0]
                    } else listOf(paragraphIndex)
                    indices.joinToString("\n\n") { presentationTranslation(englishParagraphs[it]) }
                } else {
                    chant.english
                }
                result += chant.replacingPresentation(
                    title = if (result.isEmpty()) presentationTitle else "",
                    titleEnglish = Change.To(if (result.isEmpty()) text.titleEnglish else null),
                    rubric = Change.To(if (result.isEmpty()) text.rubric else null),
                    rubricEnglish = Change.To(if (result.isEmpty()) text.rubricEnglish else null),
                    english = Change.To(english),
                )
            }
        }

        for (paragraphIndex in latinParagraphs.indices) {
            chantsByParagraph[paragraphIndex]?.let { appendChants(it, paragraphIndex) }
            if (paragraphIndex !in coveredIndices) residualIndices += paragraphIndex
        }
        appendResidual()
        if (latinParagraphs.isEmpty()) {
            // A text left without words still gives its heading to its scores.
            appendChants(chants, null)
        }
        return result
    }

    private fun presentationAnchor(matches: List<Int>, paragraphs: List<String>): Int? {
        if (matches.size <= 1) return matches.firstOrNull()

        // Compact office books print a repeated antiphon's full score after the psalm or canticle, while omitting its
        // prose announcement.
        if (matches.all { isAntiphonParagraph(paragraphs[it]) }) return matches.last()
        return matches.first()
    }

    private fun suppressingRepeatedHeadings(sections: List<OfficeSection>): List<OfficeSection> {
        var lastVisibleHeading: String? = null
        return sections.map { section ->
            val heading = normalizedTitle(section.title)
            if (heading.isEmpty()) return@map section
            val repeats = heading == lastVisibleHeading
            lastVisibleHeading = heading
            if (repeats) section.replacingPresentation(title = "") else section
        }
    }

    private fun interleavingCompactPsalmody(source: List<OfficeSection>): List<OfficeSection> {
        val result = ArrayList<OfficeSection>()
        var index = 0

        while (index < source.size) {
            if (source[index].kind != OfficeSectionKind.Psalm) {
                result += source[index]
                index += 1
                continue
            }

            val blockStart = index
            while (index < source.size && source[index].kind == OfficeSectionKind.Psalm) index += 1
            result += interleavingCompactPsalmBlock(source.subList(blockStart, index))
        }
        return result
    }

    private fun interleavingCompactPsalmBlock(block: List<OfficeSection>): List<OfficeSection> {
        val chants = block.withIndex().filter { it.value.chant != null }
        val texts = block.withIndex().filter { it.value.chant == null }
        val firstTextIndex = texts.firstOrNull()?.index
        val lastChantIndex = chants.lastOrNull()?.index
        if (firstTextIndex == null || lastChantIndex == null || lastChantIndex >= firstTextIndex) return block

        val textSections = texts.map { it.value }
        val chantsByTextID = LinkedHashMap<String, MutableList<OfficeSection>>()
        val unmatchedChants = ArrayList<OfficeSection>()
        for ((_, chant) in chants) {
            val targetID = psalmContentTargetID(chant, textSections)
            if (targetID == null) {
                unmatchedChants += chant
                continue
            }
            chantsByTextID.getOrPut(targetID) { ArrayList() } += chant
        }

        val reordered = ArrayList<OfficeSection>(unmatchedChants)
        for ((_, text) in texts) {
            val matchingChants = chantsByTextID.remove(text.id) ?: mutableListOf()
            val coveringIndex = matchingChants.indices.firstMaximum { left, right ->
                scoredWordCount(matchingChants[left]) < scoredWordCount(matchingChants[right])
            }
            if (coveringIndex != null && scoreCovers(matchingChants[coveringIndex], text)) {
                matchingChants[coveringIndex] = matchingChants[coveringIndex].mergingTextMetadata(text)
                reordered += matchingChants
            } else {
                reordered += compactPsalmPresentation(matchingChants, text, chants.map { it.value })
            }
        }
        for (remaining in chantsByTextID.values) reordered += remaining
        return reordered
    }

    private fun compactPsalmPresentation(
        chants: List<OfficeSection>,
        text: OfficeSection,
        reusableChants: List<OfficeSection>,
    ): List<OfficeSection> {
        val latinParagraphs = paragraphs(text.latin)
        val englishParagraphs = text.english?.let(::paragraphs)
        val translationsAlign = englishParagraphs?.size == latinParagraphs.size
        val consumedIndices = latinParagraphs.indices.filter { isPsalmHeading(latinParagraphs[it]) }.toHashSet()
        val preparedChants = ArrayList<OfficeSection>()

        for ((chantIndex, chant) in chants.withIndex()) {
            val paragraphIndex = bestParagraphIndex(chant.latin, latinParagraphs, consumedIndices)
            if (paragraphIndex != null) consumedIndices += paragraphIndex
            val english = if (translationsAlign && paragraphIndex != null) {
                presentationTranslation(englishParagraphs[paragraphIndex])
            } else {
                chant.english
            }
            val repeatsTitle = chantIndex > 0 && normalizedTitle(chants[chantIndex - 1].title) == normalizedTitle(chant.title)
            preparedChants += chant.replacingPresentation(
                title = if (repeatsTitle) "" else chant.title,
                rubric = Change.To(null),
                english = Change.To(english),
            )
        }

        val repeatedAntiphons = ArrayList<OfficeSection>()
        for (paragraphIndex in latinParagraphs.indices) {
            if (paragraphIndex in consumedIndices || !isAntiphonParagraph(latinParagraphs[paragraphIndex])) continue
            val paragraphWords = normalizedLatinWords(latinParagraphs[paragraphIndex])
            val chant = reusableChants.firstMaximum { left, right ->
                longestSharedRun(normalizedLatinWords(left.latin), paragraphWords) <
                    longestSharedRun(normalizedLatinWords(right.latin), paragraphWords)
            } ?: continue
            if (longestSharedRun(normalizedLatinWords(chant.latin), paragraphWords) < 4) continue
            consumedIndices += paragraphIndex
            val english = if (translationsAlign) {
                presentationTranslation(englishParagraphs[paragraphIndex])
            } else {
                null
            }
            repeatedAntiphons += chant.replacingPresentation(
                id = "${chant.id}-repeat-${text.id}-$paragraphIndex",
                title = "",
                rubric = Change.To(null),
                english = Change.To(english),
            )
        }

        val remainingIndices = latinParagraphs.indices.filter { it !in consumedIndices }
        val result = ArrayList<OfficeSection>(preparedChants)
        if (remainingIndices.isNotEmpty()) {
            result += text.replacingPresentation(
                title = "",
                rubric = Change.To(null),
                latin = remainingIndices.joinToString("\n\n") { latinParagraphs[it] },
                english = Change.To(
                    if (translationsAlign) {
                        remainingIndices.map { englishParagraphs[it] }.joinToString("\n\n")
                    } else {
                        text.english
                    },
                ),
            )
        }
        result += repeatedAntiphons
        return result
    }

    /** A text's paragraphs, each trimmed, none empty. */
    fun paragraphs(value: String): List<String> =
        value.split("\n\n").map { it.trimmingWhitespace() }.filter { it.isNotEmpty() }

    private fun bestParagraphIndex(incipit: String, paragraphs: List<String>, excludedIndices: Set<Int>): Int? {
        val incipitWords = normalizedLatinWords(incipit)
        if (incipitWords.size < 4) return null
        return paragraphs.indices
            .filter { it !in excludedIndices }
            .map { it to longestSharedRun(incipitWords, normalizedLatinWords(paragraphs[it])) }
            .filter { it.second >= 4 }
            .firstMaximum { left, right -> left.second < right.second }
            ?.first
    }

    private fun isPsalmHeading(paragraph: String): Boolean {
        val value = normalizedTitle(paragraph)
        return value == "psalmi" ||
            value.startsWith("psalmi ") ||
            value == "psalms" ||
            value.startsWith("psalms ") ||
            value.startsWith("psalmus ") ||
            value.startsWith("psalm ")
    }

    fun isAntiphonParagraph(paragraph: String): Boolean {
        val value = paragraph.trimmingWhitespace()
        return value.startsWith("Ant.") || value.startsWith("Ant ")
    }

    private fun presentationTranslation(paragraph: String): String {
        val value = PsalmTextFormatter.strippingScriptureReference(paragraph)
        return when {
            value.startsWith("Ant. ") -> value.substring("Ant. ".length)
            value.startsWith("Ant ") -> value.substring("Ant ".length)
            else -> value
        }
    }

    private fun psalmContentTargetID(chant: OfficeSection, sections: List<OfficeSection>): String? {
        val incipitWords = normalizedLatinWords(chant.latin)
        if (incipitWords.size >= 4) {
            var best: Pair<String, Int>? = null
            for (section in sections) {
                val run = longestSharedRun(incipitWords, normalizedLatinWords(section.latin))
                if (run >= 4 && run > (best?.second ?: 3)) best = section.id to run
            }
            if (best != null) return best.first
        }
        return contentTargetID(chant, sections)
    }

    private fun correctedSource(
        source: List<OfficeSection>,
        preservesUnnumberedAntiphons: Boolean = false,
    ): List<OfficeSection> {
        val standaloneAntiphonTranslations = source.mapNotNull { section ->
            val english = section.english ?: return@mapNotNull null
            val values = paragraphs(english)
            if (values.size != 1 || !isAntiphonParagraph(values[0])) return@mapNotNull null
            presentationTranslation(values[0])
        }.toHashSet()
        val corrected = source.map { section ->
            val english = section.english
            if (section.kind != OfficeSectionKind.Psalm || section.chant == null || english == null) return@map section
            val values = paragraphs(english)
            if (values.size <= 1) return@map section
            val retained = values.mapIndexedNotNull { index, paragraph ->
                if (!isAntiphonParagraph(paragraph) ||
                    presentationTranslation(paragraph) !in standaloneAntiphonTranslations
                ) {
                    return@mapIndexedNotNull paragraph
                }
                if (index > 0 && index < values.size - 1) {
                    val previous = scriptureReference(values[index - 1])
                    val next = scriptureReference(values[index + 1])
                    if (previous != null && next != null && previous.first == next.first) {
                        if (next.second == previous.second + 1) return@mapIndexedNotNull null
                        if (next.second == previous.second + 2) {
                            return@mapIndexedNotNull "${previous.first}:${previous.second + 1} " +
                                presentationTranslation(paragraph)
                        }
                    }
                }
                if (preservesUnnumberedAntiphons) paragraph else null
            }
            if (retained == values) {
                section
            } else {
                section.replacingPresentation(english = Change.To(retained.joinToString("\n\n")))
            }
        }.toMutableList()

        val firstTextIndex = corrected.indexOfFirst { it.chant == null }
        if (firstTextIndex >= 0 &&
            normalizedTitle(corrected[firstTextIndex].title) == "incipit" &&
            normalizedLatinWords(corrected[firstTextIndex].latin).startsWith(listOf("incipit", "iube", "domine")) &&
            corrected.any { normalizedTitle(it.title) == "lectio brevis" }
        ) {
            val section = corrected[firstTextIndex]
            corrected[firstTextIndex] = OfficeSection(
                id = section.id,
                kind = section.kind,
                title = "Lectio brevis",
                titleEnglish = section.titleEnglish,
                rubric = section.rubric,
                rubricEnglish = section.rubricEnglish,
                latin = withoutLeadingParagraph(section.latin, listOf("Incipit")),
                english = section.english?.let { withoutLeadingParagraph(it, listOf("Start", "Beginning")) },
                chant = null,
            )
        }

        val opening = corrected.firstOrNull()
        if (opening != null && opening.chant != null && normalizedTitle(opening.title) == "incipit") {
            val targetID = contentTargetID(opening, corrected)
            val targetIndexBeforeRemoval = if (targetID == null) -1 else corrected.indexOfFirst { it.id == targetID }
            if (targetIndexBeforeRemoval > 1 && textOpensWith(corrected[targetIndexBeforeRemoval], opening)) {
                corrected.removeAt(0)
                val targetIndex = corrected.indexOfFirst { it.id == targetID }
                if (targetIndex >= 0) corrected.add(targetIndex, opening)
            }
        }

        return corrected
    }

    /** A paragraph's Scripture reference ("76:15 …"), as its psalm and verse. */
    private fun scriptureReference(value: String): Pair<Int, Int>? {
        val trimmed = value.trimmingWhitespace()
        val separator = trimmed.indexOfWhitespace()
        if (separator < 0) return null
        // Empty pieces are kept, so that "76::15" is not read as "76:15".
        val parts = trimmed.substring(0, separator).split(":")
        if (parts.size != 2) return null
        val psalm = parts[0].swiftInt() ?: return null
        val verse = parts[1].swiftInt() ?: return null
        return psalm to verse
    }

    private fun contentTargetID(chant: OfficeSection, sections: List<OfficeSection>): String? {
        val gabc = chant.chant?.gabc ?: return null
        val body = gabc.split("%%").drop(1).joinToString("%%")
        val scoredWords = normalizedLatinWords(body.ifEmpty { gabc }.replace(notation, ""))
        if (scoredWords.size < 4) return null

        var best: Pair<String, Int>? = null
        for (section in sections) {
            if (section.chant != null) continue
            val run = substantialSharedRun(scoredWords, normalizedLatinWords(section.latin)) ?: continue
            if (run <= (best?.second ?: 0)) continue
            best = section.id to run
        }
        return best?.first
    }

    private fun scoredWordCount(section: OfficeSection): Int = scoredWords(section).size

    private fun scoredWords(section: OfficeSection): List<String> {
        val gabc = section.chant?.gabc ?: return emptyList()
        val body = gabc.split("%%").drop(1).joinToString("%%")
        return normalizedLatinWords(body.ifEmpty { gabc }.replace(notation, ""))
    }

    private fun scoreCovers(chant: OfficeSection, text: OfficeSection): Boolean {
        val scoredCount = scoredWordCount(chant)
        val textCount = normalizedLatinWords(text.latin).size
        if (textCount <= 0) return true
        return scoredCount >= 8 && scoredCount.toDouble() / textCount.toDouble() >= 0.7
    }

    private fun scoreCoversParagraph(chant: OfficeSection, paragraph: String): Boolean {
        val scoreWords = scoredWords(chant)
        val paragraphWords = normalizedLatinWords(paragraph)
        if (scoreWords.isEmpty() || paragraphWords.isEmpty()) return false
        val sharedRun = longestSharedRun(scoreWords, paragraphWords)

        if (paragraphWords.size <= 3) return sharedRun == paragraphWords.size
        return sharedRun >= 4 && sharedRun.toDouble() / paragraphWords.size.toDouble() >= 0.7
    }

    private fun normalizedLatinWords(value: String): List<String> =
        value
            // Parentheses in prose enclose spoken words. Only strip GABC notation from scores.
            // GABC emphasis may divide a single word, as in *tu*(k)um. Remove its inline markers instead of treating
            // them as word boundaries, while the surrounding whitespace still separates genuine flex/mediant markers
            // in prose.
            .replace("*", "")
            .replace("_", "")
            .folded()
            .replace('j', 'i')
            .replace('v', 'u')
            .alphanumericRuns()
            .filter { it.characterCount() > 1 }

    /**
     * The shared word run between a score and a text, when it is long enough to identify the one with the other: at
     * least four words, covering at least half of the score or of the text. A common formula such as "in sǽcula
     * sæculórum. Amen" or "Glória Patri" does not by itself make a score part of another prayer.
     */
    fun substantialSharedRun(scoreWords: List<String>, textWords: List<String>): Int? {
        val run = longestSharedRun(scoreWords, textWords)
        if (run < 4 || (run * 2 < scoreWords.size && run * 2 < textWords.size)) return null
        return run
    }

    /** The length of the longest run of words the two share, in order and unbroken. */
    fun longestSharedRun(left: List<String>, right: List<String>): Int {
        if (left.isEmpty() || right.isEmpty()) return 0
        if (left == right) return left.size
        val (scanned, indexed) = if (left.size >= right.size) left to right else right to left
        val positions = HashMap<String, MutableList<Int>>()
        for ((index, word) in indexed.withIndex()) positions.getOrPut(word) { ArrayList() } += index
        var previous = HashMap<Int, Int>()
        var longest = 0
        for (word in scanned) {
            // Only equal words can extend a contiguous run. Each length extends the preceding row and column, never
            // the current row; mismatches therefore break a run rather than joining gaps.
            val current = HashMap<Int, Int>()
            for (index in positions[word] ?: emptyList()) {
                val length = (previous[index - 1] ?: 0) + 1
                current[index] = length
                longest = maxOf(longest, length)
            }
            if (longest == indexed.size) return longest
            previous = current
        }
        return longest
    }

    private fun withoutLeadingParagraph(value: String, headings: List<String>): String {
        val paragraphs = value.split("\n\n")
        if (paragraphs.size <= 1 || headings.none { paragraphs[0].folded() == it.folded() }) return value
        return paragraphs.drop(1).joinToString("\n\n")
    }

    private fun normalizedTitle(value: String): String = value.folded().alphanumericRuns().joinToString(" ")

    // The words the scores alone hold, and how a section is set without its chant (OfficeTextWithoutChant.kt).

    /**
     * Whether a section is an antiphon: one marked "Ant." in its Latin, or whose English opens with the antiphon, so
     * marked, and whose Latin is not a psalm's numbered verses.
     */
    fun isAntiphon(section: OfficeSection): Boolean = OfficeTextWithoutChant.isAntiphon(section)

    /**
     * Whether a section is sung from its score: the chant is shown, and the words those present say need not stand as
     * text in its place.
     */
    fun isSungFromScore(section: OfficeSection, showsScores: Boolean, isPriestOrDeaconPresent: Boolean): Boolean =
        showsScores && section.chant != null &&
            !OfficePrayerText.requiresTextFallback(section, isPriestOrDeaconPresent)

    /**
     * Whether a section is set as a psalter sets it: psalms, and canticles set as psalms, verse by verse, and hymns
     * stanza by stanza, those without chant and those whose chant is not shown. An antiphon is set as prose. The
     * reader and print set them alike.
     */
    fun usesPointedPsalmodyLayout(section: OfficeSection, isSungFromScore: Boolean, usesCompactPsalmody: Boolean): Boolean =
        !isSungFromScore && !isAntiphon(section) &&
            (
                section.kind == OfficeSectionKind.Psalm ||
                    section.kind == OfficeSectionKind.Canticle &&
                    (usesCompactPsalmody || section.chant != null || PsalmTextFormatter.isSetVerseByLine(section.latin)) ||
                    section.kind == OfficeSectionKind.Hymn && section.chant != null
                )

    /**
     * Whether a section is an antiphon read without its chant, set as a psalter sets one: in italic after its red
     * "Ant.", at the size of the psalm's verses.
     */
    fun isAntiphonText(section: OfficeSection, isSungFromScore: Boolean, isMass: Boolean): Boolean =
        !isSungFromScore && !isMass && isAntiphon(section)

    /** The sections with the words their scores alone hold written out, as they are read without the chant. */
    fun writingOutSungWords(sections: List<OfficeSection>): List<OfficeSection> =
        OfficeTextWithoutChant.writingOutSungWords(sections)

    /** The English of the sung parts set as their Latin is set. */
    fun settingEnglishOfSungParts(sections: List<OfficeSection>): List<OfficeSection> =
        OfficeTextWithoutChant.settingEnglishOfSungParts(sections)

    /** A hymn's English in the stanzas of its Latin, without a second copy or the versicles that follow it. */
    fun hymnEnglish(english: String, stanzaLineCounts: List<Int>, versiclesFollowing: List<String> = emptyList()): String =
        OfficeTextWithoutChant.hymnEnglish(english, stanzaLineCounts, versiclesFollowing)

    /** A hymn's stanzas, each a list of its lines. */
    fun hymnStanzas(verses: List<List<GregorianNotationElement>>): List<List<String>> =
        OfficeTextWithoutChant.hymnStanzas(verses)
}

/**
 * A change to an optional field of a section, as Swift's double optionals (`String??`) say it: [Keep] leaves the
 * section's own value; [To] sets it, `To(null)` removing it.
 */
internal sealed class Change<out T> {
    data object Keep : Change<Nothing>()
    data class To<out T>(val value: T) : Change<T>()

    fun valueOr(current: @UnsafeVariance T): T = if (this is To) value else current
}

internal fun OfficeSection.mergingTextMetadata(textSection: OfficeSection): OfficeSection = OfficeSection(
    id = id,
    kind = kind,
    title = title,
    titleEnglish = textSection.titleEnglish ?: titleEnglish,
    rubric = textSection.rubric ?: rubric,
    rubricEnglish = textSection.rubricEnglish ?: rubricEnglish,
    latin = latin,
    english = textSection.english ?: english,
    chant = chant,
)

/**
 * A copy with some of its presentation replaced. A null [id], [title] or [latin], or [Change.Keep], keeps the
 * section's own value; `Change.To(null)` removes a value. An empty title removes the title's English unless
 * [titleEnglish] says otherwise, and a removed rubric its English unless [rubricEnglish] does. As in the Swift, the copy
 * is a new section: whether it is of the Ordinary, and whether all say it, are not carried over.
 */
internal fun OfficeSection.replacingPresentation(
    id: String? = null,
    title: String? = null,
    titleEnglish: Change<String?> = Change.Keep,
    rubric: Change<String?> = Change.Keep,
    rubricEnglish: Change<String?> = Change.Keep,
    latin: String? = null,
    english: Change<String?> = Change.Keep,
): OfficeSection = OfficeSection(
    id = id ?: this.id,
    kind = kind,
    title = title ?: this.title,
    titleEnglish = titleEnglish.valueOr(if (title == "") null else this.titleEnglish),
    rubric = rubric.valueOr(this.rubric),
    rubricEnglish = rubricEnglish.valueOr(if (rubric is Change.To && rubric.value == null) null else this.rubricEnglish),
    latin = latin ?: this.latin,
    english = english.valueOr(this.english),
    chant = chant,
)
