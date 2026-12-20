package com.matthewmccarty.neumes.core

import io.github.mcmxmcm.gabc.parser.GregorianTimeline
import io.github.mcmxmcm.gabc.parser.GregorianTimelineEvent
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** A civil date, as the editions key their days: no time and no zone. */
data class LocalDay(val year: Int, val month: Int, val day: Int) : Comparable<LocalDay> {
    override fun compareTo(other: LocalDay): Int =
        compareValuesBy(this, other, LocalDay::year, LocalDay::month, LocalDay::day)

    override fun toString(): String = "%04d-%02d-%02d".format(year, month, day)

    fun toLocalDate(): LocalDate = LocalDate.of(year, month, day)

    /** The civil date `days` after this one (before it, when negative). */
    fun plusDays(days: Long): LocalDay = of(toLocalDate().plusDays(days))

    /**
     * The church-calendar year containing this day, from the First Sunday of Advent through the day before the
     * following First Sunday of Advent.
     */
    val liturgicalYearRange: ClosedRange<LocalDay>
        get() {
            val adventThisCivilYear = firstSundayOfAdvent(year)
            val startYear = if (this < adventThisCivilYear) year - 1 else year
            val start = firstSundayOfAdvent(startYear)
            val nextStart = firstSundayOfAdvent(startYear + 1)
            return start..nextStart.plusDays(-1)
        }

    /**
     * The days searched for the Offices to come: from this day through the end of the church-calendar year after the
     * one containing it. Whatever a church year holds lies within them, so the first occurrence found of an Office is
     * its next. A span of twelve months would not serve: the days that follow Easter fall later in some years than in
     * the year before, and those just past would lie beyond it.
     */
    val upcomingOfficesRange: ClosedRange<LocalDay>
        get() {
            val thisYear = liturgicalYearRange
            val nextStart = thisYear.endInclusive.plusDays(1)
            return this..nextStart.liturgicalYearRange.endInclusive
        }

    companion object {
        fun of(date: LocalDate): LocalDay = LocalDay(date.year, date.monthValue, date.dayOfMonth)

        fun parse(iso8601: String): LocalDay? {
            val parts = iso8601.split("-")
            if (parts.size != 3) return null
            val year = parts[0].toIntOrNull() ?: return null
            val month = parts[1].toIntOrNull() ?: return null
            val day = parts[2].toIntOrNull() ?: return null
            return LocalDay(year, month, day)
        }

        /**
         * The date Hours selects while following the current canonical hour.
         *
         * Matins opens the liturgical day, so the automatic Office date is the civil date: Matins said after midnight
         * is that of the new day. The following day's First Vespers and Compline are already stored under the
         * evening's civil date.
         */
        fun currentOfficeDay(today: LocalDate = LocalDate.now()): LocalDay = of(today)

        private fun firstSundayOfAdvent(year: Int): LocalDay =
            of(LocalDate.of(year, 11, 27).with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)))
    }
}

enum class OfficeHour(val raw: String) {
    Matins("matins"),
    Lauds("lauds"),
    Prime("prime"),
    Terce("terce"),
    Sext("sext"),
    None("none"),
    Vespers("vespers"),
    Compline("compline");

    val latinTitle: String
        get() = when (this) {
            Matins -> "Ad Matutinum"
            Lauds -> "Ad Laudes"
            Prime -> "Ad Primam"
            Terce -> "Ad Tertiam"
            Sext -> "Ad Sextam"
            None -> "Ad Nonam"
            Vespers -> "Ad Vesperas"
            Compline -> "Ad Completorium"
        }

    val latinName: String
        get() = when (this) {
            Matins -> "Matutinum"
            Lauds -> "Laudes"
            Prime -> "Prima"
            Terce -> "Tertia"
            Sext -> "Sexta"
            None -> "Nona"
            Vespers -> "Vesperae"
            Compline -> "Completorium"
        }

    val englishTitle: String
        get() = when (this) {
            Matins -> "Matins"
            Lauds -> "Lauds"
            Prime -> "Prime"
            Terce -> "Terce"
            Sext -> "Sext"
            None -> "None"
            Vespers -> "Vespers"
            Compline -> "Compline"
        }

    /** The customary span of the Hour, as minutes of the day. */
    val customaryMinuteRange: IntRange
        get() = when (this) {
            Matins -> 0 until 4 * 60
            Lauds -> 4 * 60 until 6 * 60
            Prime -> 6 * 60 until 8 * 60
            Terce -> 8 * 60 until 10 * 60
            Sext -> 10 * 60 until 13 * 60
            None -> 13 * 60 until 16 * 60
            Vespers -> 16 * 60 until 20 * 60
            Compline -> 20 * 60 until 24 * 60
        }

    val customaryTimeRange: String
        get() = "${timeLabel(customaryMinuteRange.first)} – ${timeLabel(customaryMinuteRange.last + 1)}"

    companion object {
        fun fromRaw(raw: String): OfficeHour? = entries.firstOrNull { it.raw == raw }

        fun current(at: LocalTime = LocalTime.now()): OfficeHour {
            val minuteOfDay = at.hour * 60 + at.minute
            return entries.firstOrNull { minuteOfDay in it.customaryMinuteRange } ?: Matins
        }

        private fun timeLabel(minuteOfDay: Int): String {
            val normalized = minuteOfDay % (24 * 60)
            val hour24 = normalized / 60
            val minute = normalized % 60
            val hour12 = if (hour24 % 12 == 0) 12 else hour24 % 12
            val suffix = if (hour24 < 12) "am" else "pm"
            return if (minute == 0) "$hour12$suffix" else "%d:%02d%s".format(hour12, minute, suffix)
        }
    }
}

enum class LiturgicalRank(val raw: String) {
    FirstClass("firstClass"),
    SecondClass("secondClass"),
    ThirdClass("thirdClass"),
    FourthClass("fourthClass");

    val displayName: String
        get() = when (this) {
            FirstClass -> "I. classis"
            SecondClass -> "II. classis"
            ThirdClass -> "III. classis"
            FourthClass -> "IV. classis"
        }

    val englishDisplayName: String get() = displayName.replace("classis", "Class")

    companion object {
        fun fromRaw(raw: String): LiturgicalRank? = entries.firstOrNull { it.raw == raw }
    }
}

enum class LiturgicalColor(val raw: String) {
    White("white"), Red("red"), Green("green"), Violet("violet"), Rose("rose"), Black("black");

    companion object {
        fun fromRaw(raw: String): LiturgicalColor? = entries.firstOrNull { it.raw == raw }
    }
}

enum class EveningContext(val raw: String) {
    FirstVespers("firstVespers"),
    SecondVespers("secondVespers"),
    FerialVespers("ferialVespers");

    val displayName: String
        get() = when (this) {
            FirstVespers -> "First Vespers"
            SecondVespers -> "Second Vespers"
            FerialVespers -> "Vespers"
        }

    companion object {
        fun fromRaw(raw: String): EveningContext? = entries.firstOrNull { it.raw == raw }
    }
}

data class Commemoration(val id: String, val titleLatin: String, val titleEnglish: String? = null)

data class LiturgicalDay(
    val date: LocalDay,
    val observanceID: String,
    val titleLatin: String,
    val titleEnglish: String? = null,
    val rank: LiturgicalRank? = null,
    val sourceRank: String? = null,
    val color: LiturgicalColor? = null,
    val season: String,
    val eveningContext: EveningContext? = null,
    val commemorations: List<Commemoration> = emptyList(),
    val sourceVersion: String = "Rubrics 1960 - 1960",
) {
    val rankDisplayName: String? get() = sourceRank ?: rank?.displayName

    /** The rank as shown to readers: the 1960 class in English, otherwise the source's own rite ("Duplex II. classis"). */
    val rankLabel: String? get() = rank?.englishDisplayName ?: sourceRank

    /** The same day record under another civil date. */
    fun on(date: LocalDay): LiturgicalDay = if (date == this.date) this else copy(date = date)
}

enum class OfficeSectionKind(val raw: String) {
    Opening("opening"),
    Invitatory("invitatory"),
    Prayer("prayer"),
    Rubric("rubric"),
    Reading("reading"),
    Absolution("absolution"),
    Blessing("blessing"),
    Psalm("psalm"),
    Antiphon("antiphon"),
    Chapter("chapter"),
    Responsory("responsory"),
    Hymn("hymn"),
    Versicle("versicle"),
    Canticle("canticle"),
    Collect("collect"),
    Preces("preces"),
    Conclusion("conclusion"),
    MarianAntiphon("marianAntiphon"),

    // The parts of the Mass, beside the Office's own.
    Introit("introit"),
    Kyrie("kyrie"),
    Gloria("gloria"),
    Epistle("epistle"),
    Gradual("gradual"),
    Alleluia("alleluia"),
    Tract("tract"),
    Sequence("sequence"),
    Gospel("gospel"),
    Credo("credo"),
    Offertory("offertory"),
    Secret("secret"),
    Preface("preface"),
    Sanctus("sanctus"),
    Canon("canon"),
    PaterNoster("paterNoster"),
    AgnusDei("agnusDei"),
    Communion("communion"),
    Postcommunion("postcommunion"),
    Dismissal("dismissal"),
    LastGospel("lastGospel");

    /**
     * Whether a chant in a section of this kind is a piece the chant books open with an initial: an antiphon, a hymn,
     * a responsory, or a sung part of the Mass. A psalm or canticle, a versicle, and the tones of prayers and readings
     * take none (`OfficeSectionKind.opensPiece`).
     */
    val opensPiece: Boolean
        get() = when (this) {
            Invitatory, Antiphon, Responsory, Hymn, MarianAntiphon,
            Introit, Kyrie, Gloria, Gradual, Alleluia, Tract, Sequence, Credo, Offertory, Sanctus, AgnusDei, Communion,
            -> true
            Opening, Prayer, Rubric, Reading, Absolution, Blessing, Psalm, Chapter, Versicle, Canticle, Collect, Preces,
            Conclusion, Epistle, Gospel, Secret, Preface, Canon, PaterNoster, Postcommunion, Dismissal, LastGospel,
            -> false
        }

    companion object {
        fun fromRaw(raw: String): OfficeSectionKind? = entries.firstOrNull { it.raw == raw }
    }
}

enum class ChantReviewStatus(val raw: String) {
    ExactMatch("exactMatch"),
    HumanReviewed("humanReviewed"),
    GeneratedFormula("generatedFormula"),
    SourceTranscription("sourceTranscription"),
    Ambiguous("ambiguous"),
    Missing("missing");

    val isReleaseReady: Boolean
        get() = this == ExactMatch || this == HumanReviewed || this == GeneratedFormula

    companion object {
        fun fromRaw(raw: String): ChantReviewStatus? = entries.firstOrNull { it.raw == raw }
    }
}

enum class ChantNotationModifier(val raw: String) {
    Mora("mora"),
    Episema("episema"),
    Quilisma("quilisma"),
    Liquescent("liquescent"),
    Flat("flat"),
    Natural("natural"),
    Sharp("sharp"),
    PhraseBoundary("phraseBoundary");

    companion object {
        fun fromRaw(raw: String): ChantNotationModifier? = entries.firstOrNull { it.raw == raw }
    }
}

data class ChantClef(val kind: Kind, val line: Int, val flattensB: Boolean = false) {
    enum class Kind(val raw: String) {
        C("c"), F("f");

        companion object {
            fun fromRaw(raw: String): Kind? = entries.firstOrNull { it.raw == raw }
        }
    }
}

data class ChantEvent(
    override val id: String,
    val phraseID: String,
    val syllableID: String,
    val syllable: String,
    override val relativePitch: Int,
    val durationWeight: Double = 1.0,
    val modifiers: List<ChantNotationModifier> = emptyList(),
    val clef: ChantClef? = null,
) : GregorianTimelineEvent {
    override val syllableId: String get() = syllableID
}

/** A score's compiled events, which name its notes for the engraver as for playback. */
data class ChantTimeline(override val events: List<ChantEvent>) : GregorianTimeline<ChantEvent> {
    val phraseIDs: List<String>
        get() = buildList {
            for (event in events) if (lastOrNull() != event.phraseID) add(event.phraseID)
        }

    val totalDurationWeight: Double get() = events.sumOf { it.durationWeight }
}

data class ChantProvenance(
    val collection: String,
    val sourceBook: String,
    val sourceURL: String? = null,
    val license: String,
    val snapshot: String,
)

/**
 * A complete, indivisible pairing of GABC lyrics, neumes, and event identity. Hours never applies the notation to a
 * separately syllabified text.
 */
data class ChantScore(
    val id: String,
    val incipit: String,
    val gabc: String,
    val mode: String? = null,
    val reviewStatus: ChantReviewStatus,
    val provenance: ChantProvenance,
    val timeline: ChantTimeline,
)

typealias ScoredChantRealization = ChantScore

data class OfficeSection(
    val id: String,
    val kind: OfficeSectionKind,
    val title: String,
    val titleEnglish: String? = null,
    val rubric: String? = null,
    val rubricEnglish: String? = null,
    val latin: String,
    val english: String? = null,
    val chant: ChantScore? = null,
    /**
     * In a Mass, whether the section is of the Ordinary rather than proper to the day, as the Missal's compiler marks
     * it; the reader can show the propers alone.
     */
    val ordinary: Boolean? = null,
    /**
     * Whether these are words that all say, whoever is present, though a priest or deacon says otherwise where they
     * stand elsewhere: the versicle Dómine, exáudi before the direction to omit the second greeting. The reader marks
     * such a section as it arranges an Hour; no edition stores the mark.
     */
    val isSaidByAll: Boolean = false,
) {
    /** Whether the section is of the Ordinary of the Mass. */
    val isOrdinary: Boolean get() = ordinary == true

    val userFacingRubric: String?
        get() {
            val rubric = rubric ?: return null
            val collection = chant?.provenance?.collection ?: return rubric
            if (rubric == collection || rubric.startsWith("$collection · ")) return null
            return rubric
        }

    companion object {
        private val breveMark = Regex("""(?m)^([℟℣])\.br\.""")

        /**
         * A text with the mark of a short responsory's first respond, ℟. br., set as ℟., the mark of the respond
         * repeated. The breviary prints ℟. br. (*responsorium breve*) before the first respond, and the editions keep
         * it; the chant opens without it, as the Liber Usualis prints it.
         */
        fun withoutBreveMarks(text: String): String =
            if (!text.contains(".br.")) text else breveMark.replace(text, "\$1.")
    }
}

data class OfficeObservance(
    val observanceID: String,
    val titleLatin: String,
    val titleEnglish: String? = null,
    val rank: LiturgicalRank? = null,
    val sourceRank: String? = null,
    val color: LiturgicalColor? = null,
    val season: String? = null,
    val eveningContext: EveningContext? = null,
    val commemorations: List<Commemoration> = emptyList(),
) {
    val rankDisplayName: String? get() = sourceRank ?: rank?.displayName

    /** The rank as shown to readers: the 1960 class in English, otherwise the source's own rite. */
    val rankLabel: String? get() = rank?.englishDisplayName ?: sourceRank
}

data class OfficeDocument(
    val id: String,
    val date: LocalDay,
    val hour: OfficeHour,
    val titleLatin: String,
    val titleEnglish: String? = null,
    val contextLabel: String,
    val sourceVersion: String = "Rubrics 1960 - 1960",
    val format: Format? = null,
    val visibleContentDigest: String? = null,
    val observance: OfficeObservance? = null,
    val sections: List<OfficeSection>,
) {
    enum class Format(val raw: String) {
        AuthoritativeOrdered("authoritativeOrdered"),

        /** Faithful ordered source import, awaiting independent liturgical review. */
        SourceOrdered("sourceOrdered"),
        LegacyReconstructed("legacyReconstructed"),
        ContentUnavailable("contentUnavailable"),

        /** A Mass of the Missal, in the order of its source, sung where the books set its words to chant. */
        Missal("missal");

        val preservesSourceOrder: Boolean
            get() = this == AuthoritativeOrdered || this == SourceOrdered || this == Missal

        companion object {
            fun fromRaw(raw: String): Format? = entries.firstOrNull { it.raw == raw }
        }
    }

    val playableScores: List<ChantScore>
        get() = sections.mapNotNull { it.chant }.filter { it.timeline.events.isNotEmpty() }

    /** Whether the document is a Mass of the Missal rather than an Hour. */
    val isMass: Boolean get() = format == Format.Missal

    /**
     * The document's name in English, as a print job or a heading names it: the Hour's, or Holy Mass. A Mass is
     * stored at Terce, after which it is sung, but is not named for it.
     */
    val englishName: String get() = if (isMass) "Holy Mass" else hour.englishTitle
}

data class ContentSourcePin(
    val name: String,
    val url: String,
    val revision: String,
    val license: String,
    val notice: String? = null,
    val modifications: String? = null,
    val correspondingSource: String? = null,
)

data class ContentCoverage(
    val startDate: LocalDay,
    val endDate: LocalDay,
    /**
     * The civil years a perennial corpus stores, in order. Such a corpus serves every date from [startDate] through
     * [endDate], reading each from the stored year of its year type ([PerennialYearPlan]). Null where every date
     * served is stored.
     */
    val storedYears: List<Int>? = null,
    val reviewedCenterYear: Int? = null,
    val isSample: Boolean,
) {
    /** The plan of a perennial edition; null where every date served is stored. */
    fun yearPlan(): PerennialYearPlan? {
        val storedYears = storedYears ?: return null
        if (startDate.month != 1 || startDate.day != 1 || endDate.month != 12 || endDate.day != 31 ||
            startDate.year > endDate.year
        ) {
            throw ContentRepositoryException.InvalidContent("A perennial corpus must serve whole civil years.")
        }
        return PerennialYearPlan(startDate.year..endDate.year, storedYears)
    }
}

/** What the app reads of an edition's manifest. */
data class ContentManifest(
    val schemaVersion: Int,
    val corpusVersion: String,
    val minimumAppVersion: String,
    val rubrics: String,
    val sources: List<ContentSourcePin>,
    val coverage: ContentCoverage,
    val notices: List<String>?,
)

enum class LiturgicalSearchLanguage(val raw: String) {
    All("all"), Latin("latin"), English("english");

    companion object {
        fun fromRaw(raw: String): LiturgicalSearchLanguage? = entries.firstOrNull { it.raw == raw }
    }
}

data class LiturgicalSearchHit(
    val id: String,
    val kind: OfficeSectionKind,
    val titleLatin: String,
    val titleEnglish: String? = null,
    val snippet: String,
    val snippetLanguage: LiturgicalSearchLanguage,
    val hasScoredRealizations: Boolean = false,
    /**
     * How nearly it answers the query as a phrase (`searchPhraseRank`), by which the Mass's results are merged with
     * the Office's; null for a hit recorded before it was kept.
     */
    val rank: Int? = null,
) {
    /** Whether it is a part of the Mass, found in the Missal. */
    val isOfTheMass: Boolean get() = id.startsWith(MASS_PART_ID_PREFIX)

    companion object {
        /** The prefix of a part of the Mass's identifier among search hits (`MassPartSearch.idPrefix`). */
        const val MASS_PART_ID_PREFIX = "missa:"

        /**
         * The Office's results and the Mass's, as one list: by how nearly each answers the query, and, among those
         * that answer it alike, the Office's and the Mass's in turn, each in its own order.
         */
        fun merged(office: List<LiturgicalSearchHit>, mass: List<LiturgicalSearchHit>, limit: Int = 50): List<LiturgicalSearchHit> {
            val ranks = (office + mass).map { it.rank ?: Int.MAX_VALUE }.toSortedSet()
            val merged = mutableListOf<LiturgicalSearchHit>()
            for (rank in ranks) {
                val left = office.filter { (it.rank ?: Int.MAX_VALUE) == rank }
                val right = mass.filter { (it.rank ?: Int.MAX_VALUE) == rank }
                for (index in 0 until maxOf(left.size, right.size)) {
                    if (index < left.size) merged += left[index]
                    if (index < right.size) merged += right[index]
                }
            }
            return merged.take(maxOf(0, limit))
        }
    }
}

data class LiturgicalUsageContext(
    val observanceID: String? = null,
    val firstDate: LocalDay,
    val lastDate: LocalDay,
    val hour: OfficeHour,
    val observanceTitleLatin: String,
    val observanceTitleEnglish: String? = null,
    val occurrenceCount: Int = 1,
    val settingModes: List<String> = emptyList(),
) {
    val date: LocalDay get() = firstDate
}

/** A Mass a part of the Mass is said in, at its next occurrence. */
data class MassUsageContext(
    val firstDate: LocalDay,
    val lastDate: LocalDay,
    /** Its place among the Masses of its first day, from zero. */
    val index: Int,
    val titleLatin: String,
    val titleEnglish: String? = null,
    /** The name that tells a day's Masses apart ("Ad Missam in nocte"). */
    val label: String? = null,
    val labelEnglish: String? = null,
    val occurrenceCount: Int = 1,
    /** For a part of the Ordinary, the settings this Mass sings it to ("Kyrie XI"); empty otherwise. */
    val settings: List<String> = emptyList(),
)

data class LiturgicalSearchResult(
    val id: String,
    val kind: OfficeSectionKind,
    val titleLatin: String,
    val titleEnglish: String? = null,
    val rubricLatin: String? = null,
    val rubricEnglish: String? = null,
    val latin: String,
    val english: String? = null,
    val scoredRealizations: List<ScoredChantRealization> = emptyList(),
    val contexts: List<LiturgicalUsageContext> = emptyList(),
    /** The Masses a part of the Mass is said in, each at its next occurrence; the Office's results have none. */
    val massContexts: List<MassUsageContext> = emptyList(),
    /**
     * What names a setting beyond its incipit and mode, by its score's identifier: the Mass of the Kyriale it belongs
     * to, or its trope ("Cunctipotens Genitor Deus", "Summe Deus").
     */
    val settingNotes: Map<String, String> = emptyMap(),
)

/**
 * How an observance title is shown, wherever it appears.
 *
 * Source titles may carry the week-of-month marker that selects the week's Scripture ("Dominica XIX Post Pentecosten
 * I. Octobris"), or its ordinal alone once the month was removed ("… Post Pentecosten I."); neither is part of the
 * title. English titles are stored for use after "of" ("the First Sunday of Advent") and begin with a capital when
 * they stand alone.
 */
object ObservanceTitle {
    private const val MONTHS =
        "Januarii|Februarii|Martii|Aprilis|Maii|Iunii|Junii|Iulii|Julii|Augusti|Septembris|Octobris|Novembris|Decembris"
    private val weekOfMonth = Regex("""\s+[IVX]+\.\s+(?:$MONTHS)\s*$""", RegexOption.IGNORE_CASE)
    private val pentecostOrdinal =
        Regex("""(\b(?:Post Pentecosten|post Octavam Pentecostes))\s+[IVXLCDM]+\.\s*$""", RegexOption.IGNORE_CASE)
    private val englishOrdinal = Regex(
        """(\b(?:Sunday after Pentecost|Week after the Octave of Pentecost)),\s*(?:the\s+)?(?:First|Second|Third|Fourth|Fifth)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    fun latin(title: String): String = title.replace(weekOfMonth, "").replace(pentecostOrdinal, "$1")

    fun english(title: String): String {
        val value = title.replace(englishOrdinal, "$1")
        val first = value.firstOrNull() ?: return value
        if (!first.isLowerCase()) return value
        return first.uppercase() + value.drop(1)
    }
}
