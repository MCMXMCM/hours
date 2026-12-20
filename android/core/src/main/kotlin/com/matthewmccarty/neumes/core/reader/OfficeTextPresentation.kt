package com.matthewmccarty.neumes.core.reader

import com.matthewmccarty.neumes.core.OfficeSection
import com.matthewmccarty.neumes.core.OfficeSectionKind

/** What is said where a priest or deacon is present, and where none is. */
object OfficePrayerText {
    private const val LAY_LATIN_GREETING = "℣. Dómine, exáudi oratiónem meam.\n\n℟. Et clamor meus ad te véniat."
    private const val CLERICAL_LATIN_GREETING = "℣. Dóminus vobíscum.\n\n℟. Et cum spíritu tuo."
    private const val LAY_ENGLISH_GREETING = "℣. O Lord, hear my prayer.\n\n℟. And let my cry come unto thee."
    private const val CLERICAL_ENGLISH_GREETING = "℣. The Lord be with you.\n\n℟. And with thy spirit."

    /** The direction to omit the second lay greeting, as each edition prints it. */
    private val omittedLatinGreetings = listOf(
        "secunda Domine, exaudi omittitur",
        "secunda 'Domine, exaudi' omittitur",
    )
    private val omittedEnglishGreetings = listOf(
        "skip second O Lord, hear my prayer",
        "The second ‘O Lord, hear my prayer’ is omitted.",
    )

    /**
     * The request for a blessing as one who recites the Office alone makes it, of the Lord. A reader makes it of the
     * priest who presides: Jube, domne, benedícere. A rubric that quotes the words has no versicle mark before them
     * and is left as it is.
     */
    private val layLatinRequest = Regex("""(℣\.$SPACE*[IJ]ube,?$SPACE+)Dómine(,?$SPACE+benedícere)""")

    /** The lay greeting as a text may hold it, on lines or in paragraphs. */
    private const val LAY_LATIN_VERSICLE =
        """℣\. Dómine, exáudi oratiónem meam\.$SPACE+℟\. Et clamor meus ad te véniat\."""
    private val layLatinVersicle = Regex(LAY_LATIN_VERSICLE)
    private val endsWithLayLatinVersicle = Regex("$LAY_LATIN_VERSICLE$")
    private val layGreetingWords =
        listOf("domine", "exaudi", "orationem", "meam", "et", "clamor", "meus", "ad", "te", "veniat")
    private val layRequestWords = listOf("iube", "domine", "benedicere")

    private val latinGreeting = greetingReplacement(LAY_LATIN_GREETING, CLERICAL_LATIN_GREETING)
    private val englishGreeting = greetingReplacement(LAY_ENGLISH_GREETING, CLERICAL_ENGLISH_GREETING)

    private val notation = Regex("""\([^)]*\)""")
    private val tags = Regex("""<[^>]+>""")

    fun adjusted(text: String, isPriestOrDeaconPresent: Boolean): String {
        if (!isPriestOrDeaconPresent) return text
        val requested = layLatinRequest.replace(text, "$1domne$2")

        // The Office of the Dead retains Domine exaudi as a versicle; clergy add their greeting where the second lay
        // greeting is omitted.
        for (direction in omittedLatinGreetings) {
            if (requested.contains(direction)) return requested.replace(direction, CLERICAL_LATIN_GREETING)
        }
        for (direction in omittedEnglishGreetings) {
            if (requested.contains(direction)) return requested.replace(direction, CLERICAL_ENGLISH_GREETING)
        }
        return englishGreeting.replace(latinGreeting.replace(requested))
    }

    /**
     * Older source packs store the required versicle and the omitted second greeting separately. Keep that
     * distinction when presenting them, including while another tradition still uses its older pack.
     */
    fun groupingDeadOfficeGreeting(sections: List<OfficeSection>): List<OfficeSection> {
        val result = ArrayList<OfficeSection>()
        for (section in sections) {
            val previous = result.lastOrNull()
            if (section.latin.trimmingWhitespace() == "secunda Domine, exaudi omittitur" &&
                previous != null && previous.latin.canonicallyContains("Et clamor meus ad te véniat.")
            ) {
                // Where neither part is translated the greeting has no English.
                val english = listOfNotNull(previous.english, section.english)
                result.removeAt(result.size - 1)
                result += OfficeSection(
                    id = previous.id,
                    kind = previous.kind,
                    title = previous.title,
                    titleEnglish = previous.titleEnglish,
                    rubric = previous.rubric,
                    rubricEnglish = previous.rubricEnglish,
                    latin = previous.latin + "\n" + section.latin,
                    english = if (english.isEmpty()) null else english.joinToString("\n"),
                    chant = null,
                )
            } else {
                result += section
            }
        }
        return result
    }

    fun requiresTextFallback(latin: String, isPriestOrDeaconPresent: Boolean): Boolean =
        adjusted(latin, isPriestOrDeaconPresent) != latin

    /** A text of a section, as it is said by those present: what all say is left as it stands. */
    fun adjusted(text: String, section: OfficeSection, isPriestOrDeaconPresent: Boolean): String =
        if (section.isSaidByAll) text else adjusted(text, isPriestOrDeaconPresent)

    /** Whether a section's words are set as text in place of its score. */
    fun requiresTextFallback(section: OfficeSection, isPriestOrDeaconPresent: Boolean): Boolean =
        !section.isSaidByAll && requiresTextFallback(section.latin, isPriestOrDeaconPresent)

    /**
     * The lay greeting's words are also a versicle: the last of the ferial preces, and in the Office of the Dead.
     * There all say them, and the direction that follows (the second greeting is omitted) is what a priest's greeting
     * replaces. A section that ends with those words and stands before that direction is marked as said by all. (A
     * section that holds the direction with its own versicle needs no mark: the rule keeps the one and replaces the
     * other.)
     */
    fun markingWhatAllSay(sections: List<OfficeSection>): List<OfficeSection> = sections.mapIndexed { index, section ->
        if (index + 1 >= sections.size) return@mapIndexed section
        val following = sections[index + 1].latin
        if (omittedLatinGreetings.none { following.contains(it) } ||
            layLatinVersicle.containsMatchIn(following) ||
            omittedLatinGreetings.any { section.latin.contains(it) }
        ) {
            return@mapIndexed section
        }
        val endsWithTheVersicle = endsWithLayLatinVersicle.containsMatchIn(section.latin.trimmingWhitespace())
        val singsTheVersicle = section.chant?.let { sungWords(sungText(it.gabc)) == layGreetingWords } ?: false
        if (endsWithTheVersicle || singsTheVersicle) section.copy(isSaidByAll = true) else section
    }

    /**
     * A section may print only its versicle mark where its words are sung, as the Roman 1960 edition's greeting and
     * request for a blessing do. Such a section is given those words for its Latin, so that they give place to what is
     * said where a priest or deacon is present. The versicle that stands before the direction to omit the second
     * greeting is said by all, and is left as it is.
     */
    fun writingOutSungLayForms(sections: List<OfficeSection>): List<OfficeSection> = sections.mapIndexed { index, section ->
        val chant = section.chant
        if (chant == null || section.latin.trimmingWhitespace() !in listOf("V/", "V/.", "℣", "℣.")) {
            return@mapIndexed section
        }
        val sung = sungText(chant.gabc)
        val words = sungWords(sung)
        val latin = when (words) {
            layGreetingWords -> {
                val following = if (index + 1 < sections.size) sections[index + 1].latin.trimmingWhitespace() else ""
                if (omittedLatinGreetings.any { following.contains(it) }) return@mapIndexed section
                LAY_LATIN_GREETING
            }
            // The first letter is the edition's own, as it is sung.
            layRequestWords ->
                if (sung.contains("Iube")) "℣. Iube, Dómine, benedícere." else "℣. Jube, Dómine, benedícere."
            else -> return@mapIndexed section
        }
        OfficeSection(
            id = section.id,
            kind = section.kind,
            title = section.title,
            titleEnglish = section.titleEnglish,
            rubric = section.rubric,
            rubricEnglish = section.rubricEnglish,
            latin = latin,
            english = section.english,
            chant = section.chant,
        )
    }

    /** The words of a score, without its notes, tags and header. */
    private fun sungText(gabc: String): String {
        val body = gabc.split("%%").drop(1).joinToString("%%")
        return body.ifEmpty { gabc }.replace(notation, "").replace(tags, "")
    }

    /** Sung words without accents or case, a `j` read as `i`. The versicle marks, being single letters, are no words. */
    private fun sungWords(sung: String): List<String> =
        sung.folded().replace("j", "i").letterRuns().filter { it.characterCount() > 1 }

    /** The greeting replaced in a text, its lines' spacing kept, including single-newline imports. */
    private class GreetingReplacement(val pattern: Regex, val replacement: String) {
        fun replace(text: String): String = pattern.replace(text, replacement)
    }

    private fun greetingReplacement(greeting: String, replacement: String): GreetingReplacement {
        val lines = greeting.split("\n\n")
        val pattern = lines.joinToString("($SPACE+)") { escapedPattern(it) }
        return GreetingReplacement(Regex(pattern), replacement.split("\n\n").joinToString("$1"))
    }
}

object OfficeBilingualText {
    fun distinctEnglish(english: String?, latin: String): String? {
        if (english == null) return null
        val englishComparison = english.trimmingWhitespace()
        if (englishComparison.isEmpty()) return null
        if (englishComparison.equals(latin.trimmingWhitespace(), ignoreCase = true)) return null
        return english
    }
}

/**
 * Presentation of source-edition annotations, after the stored digest has been checked. Prayer words, psalm divisions
 * and all score/timeline data stay intact.
 */
object SourceOfficeTextPresentation {
    private val doxologyTrace = Regex("""$SPACE*\{Doxology: (?:Special|Pasch|Corp|Epi|Nat|Asc|Pent|Heart)\}""")
    private val laudsSelector = Regex("""\{Laudes:[12] """)
    private val sourceSelection = Regex(
        """\{((?:(?:Antiphon(?:a|æ|s)?|Psalmi|Psalms|ex|from) [^{}\n]+)|anticipatur|anticipated|Per Annum|""" +
            """Throughout the Year|paschale|for Easter time|habentur|included|specialis|special|per annum)\}""",
    )
    private val psalmOrdinal = Regex(
        """(?m)^((?:Psalmus|Psalm) $DIGIT+(?:\([0-9a-b,–-]+\))?|(?:Canticum|Canticle) [^\n\[\]]+) \[$DIGIT+\]$""",
    )
    private val verse = Regex("""^$DIGIT+:$DIGIT+[a-z]? """)
    private val latinPsalmHeading = Regex("""^(?:Psalmus $DIGIT+|Canticum )""")
    private val englishPsalmHeading = Regex("""^(?:Psalm $DIGIT+|Canticle )""")
    private val bracedAnnotation = Regex("""^\{[^{}\n]+\}$""")
    private val latinPsalmName = Regex("""^Psalmus $DIGIT+(?:\([0-9a-b,–-]+\))?$""")
    private val englishPsalmName = Regex("""^Psalm $DIGIT+(?:\([0-9a-b,–-]+\))?$""")

    private const val SOLO_DIRECTION =
        "Extra Chorum, quando ab uno tantum recitatur Officium dicitur: Jube, Dómine, benedícere; et subjungitur congruens Benedictio."
    private const val SOLO_DIRECTION_ENGLISH =
        "Outside choir, when the Office is recited by one person alone, Jube, Dómine, benedícere is said; the appropriate blessing follows."

    fun text(source: String): String {
        var value = source
        // These are source-engine trace labels; the selected doxology is already written out in the hymn
        // (specials/hymni.pl).
        value = value.replace(doxologyTrace, "")
        value = value.replace("{default}", "")
        // Four witnessed typographical errors in English source readings.
        for (annotation in listOf(
            "Here ends St Bernard.",
            "Comm. on Matth. xxv.",
            "Bk. x, Chap. xvi, on Job xii.",
            "Here, if necessary, the Lesson is divided.",
        )) {
            value = value.replace("{$annotation)", "($annotation)")
        }
        // The braces mark source-selection rubrics, not spoken prayer text. Keep their words; hide only the internal
        // Lauds-psalter selector.
        value = value.replace(laudsSelector, "{")
        value = value.replace(sourceSelection, "($1)")
        // Bracketed ordinal numbers are the position within this hour's psalmody, not verses or footnotes. Anchor to
        // a complete heading.
        value = value.replace(psalmOrdinal, "$1")
        return value.trimmingWhitespace()
    }

    /** A psalm's verses, each a paragraph, and the heading the reader gives it. */
    data class VersedPsalmody(val latin: String, val english: String?, val title: String, val titleEnglish: String?)

    /**
     * Unscored psalmody in the source edition prints one verse per line, under the psalm's name. The reader pairs
     * Latin and English by verse paragraph, so each verse becomes a paragraph and the name becomes the heading — only
     * where the two languages have the same lines, so that no verse is ever paired with the wrong translation.
     */
    fun versedPsalmody(latin: String, english: String?, title: String, titleEnglish: String?): VersedPsalmody? {
        if (latin.contains("\n\n") || english?.contains("\n\n") == true) return null
        fun lines(value: String): List<String> = value.split("\n").filter { it.trimmingHorizontalWhitespace().isNotEmpty() }
        val latinLines = lines(latin).toMutableList()
        val englishLines = english?.let { lines(it).toMutableList() }
        if (latinLines.count { verse.containsMatchIn(it) } < 2) return null
        var heading = title
        var headingEnglish = titleEnglish
        val first = latinLines.firstOrNull()
        if (heading.isEmpty() && first != null && latinPsalmHeading.containsMatchIn(first)) {
            heading = first
            latinLines.removeAt(0)
            val firstEnglish = englishLines?.firstOrNull()
            if (firstEnglish != null && englishPsalmHeading.containsMatchIn(firstEnglish)) {
                headingEnglish = firstEnglish
                englishLines.removeAt(0)
            }
        }
        if (englishLines != null && englishLines.size != latinLines.size) return null
        return VersedPsalmody(latinLines.joinToString("\n\n"), englishLines?.joinToString("\n\n"), heading, headingEnglish)
    }

    fun sections(source: List<OfficeSection>): List<OfficeSection> {
        val displayed = source.mapNotNull { section ->
            val latin = text(section.latin)
            val english = section.english?.let(::text)
                ?: if (section.latin == SOLO_DIRECTION) SOLO_DIRECTION_ENGLISH else null
            // "Psalmi" is the source table's inherited part label, not the title of each antiphon, psalm and
            // doxology in that table.
            val isPsalmGroup = section.title == "Psalmi"
            val title = if (isPsalmGroup) "" else text(section.title)
            val titleEnglish = if (isPsalmGroup) null else section.titleEnglish?.let(::text)
            if (latin.isEmpty() && english.isNullOrEmpty() && title.isEmpty() && titleEnglish.isNullOrEmpty() &&
                section.chant == null
            ) {
                return@mapNotNull null
            }
            val annotationOnly = section.chant == null && section.rubric == null &&
                latin.startsWith("(") && latin.endsWith(")") &&
                bracedAnnotation.containsMatchIn(section.latin.trimmingWhitespace())
            // Every standalone source rubric needs rubric typography, including unbraced directions such as Gloria
            // omittitur and Extra Chorum.
            val directionOnly = annotationOnly ||
                (section.kind == OfficeSectionKind.Rubric && section.chant == null && section.rubric == null)
            if (section.chant == null && !directionOnly) {
                val psalmody = versedPsalmody(latin, english, title, titleEnglish)
                if (psalmody != null) {
                    return@mapNotNull OfficeSection(
                        id = section.id,
                        kind = OfficeSectionKind.Psalm,
                        title = psalmody.title,
                        titleEnglish = psalmody.titleEnglish,
                        rubric = section.rubric?.let(::text),
                        rubricEnglish = section.rubricEnglish?.let(::text),
                        latin = psalmody.latin,
                        english = psalmody.english,
                    )
                }
            }
            if (section.kind == OfficeSectionKind.Psalm && section.chant == null &&
                latinPsalmName.containsMatchIn(latin) &&
                (english == null || englishPsalmName.containsMatchIn(english))
            ) {
                return@mapNotNull OfficeSection(
                    id = section.id,
                    kind = OfficeSectionKind.Psalm,
                    title = latin,
                    titleEnglish = english,
                    rubric = section.rubric?.let(::text),
                    rubricEnglish = section.rubricEnglish?.let(::text),
                    latin = "",
                    english = null,
                )
            }
            OfficeSection(
                id = section.id,
                kind = if (directionOnly) OfficeSectionKind.Rubric else section.kind,
                title = title,
                titleEnglish = titleEnglish,
                rubric = if (directionOnly) latin else section.rubric?.let(::text),
                rubricEnglish = if (directionOnly) english else section.rubricEnglish?.let(::text),
                latin = if (directionOnly) "" else latin,
                english = if (directionOnly) null else english,
                chant = section.chant,
            )
        }
        // Keep a standalone heading with its content. This also joins a hymn's title to its score when a hidden
        // doxology trace occupied the source's first text block.
        val result = ArrayList<OfficeSection>()
        for (section in displayed) {
            val heading = result.lastOrNull()
            if (heading != null && heading.title.isNotEmpty() && heading.latin.isEmpty() &&
                heading.english.isNullOrEmpty() && heading.chant == null && heading.rubric == null &&
                heading.rubricEnglish == null && section.kind == heading.kind && section.title.isEmpty()
            ) {
                result.removeAt(result.size - 1)
                result += OfficeSection(
                    id = section.id,
                    kind = section.kind,
                    title = heading.title,
                    titleEnglish = heading.titleEnglish,
                    rubric = section.rubric,
                    rubricEnglish = section.rubricEnglish,
                    latin = section.latin,
                    english = section.english,
                    chant = section.chant,
                )
            } else {
                result += section
            }
        }
        return result
    }
}
