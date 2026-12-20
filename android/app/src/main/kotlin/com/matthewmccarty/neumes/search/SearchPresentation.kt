package com.matthewmccarty.neumes.search

import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.LiturgicalSearchHit
import com.matthewmccarty.neumes.core.LiturgicalSearchLanguage
import com.matthewmccarty.neumes.core.LiturgicalSearchResult
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.OfficeSectionKind
import com.matthewmccarty.neumes.core.OfficeSectionKind.AgnusDei
import com.matthewmccarty.neumes.core.OfficeSectionKind.Alleluia
import com.matthewmccarty.neumes.core.OfficeSectionKind.Canon
import com.matthewmccarty.neumes.core.OfficeSectionKind.Communion
import com.matthewmccarty.neumes.core.OfficeSectionKind.Credo
import com.matthewmccarty.neumes.core.OfficeSectionKind.Dismissal
import com.matthewmccarty.neumes.core.OfficeSectionKind.Epistle
import com.matthewmccarty.neumes.core.OfficeSectionKind.Gloria
import com.matthewmccarty.neumes.core.OfficeSectionKind.Gospel
import com.matthewmccarty.neumes.core.OfficeSectionKind.Gradual
import com.matthewmccarty.neumes.core.OfficeSectionKind.Introit
import com.matthewmccarty.neumes.core.OfficeSectionKind.Kyrie
import com.matthewmccarty.neumes.core.OfficeSectionKind.LastGospel
import com.matthewmccarty.neumes.core.OfficeSectionKind.Offertory
import com.matthewmccarty.neumes.core.OfficeSectionKind.Postcommunion
import com.matthewmccarty.neumes.core.OfficeSectionKind.Preface
import com.matthewmccarty.neumes.core.OfficeSectionKind.Sanctus
import com.matthewmccarty.neumes.core.OfficeSectionKind.Secret
import com.matthewmccarty.neumes.core.OfficeSectionKind.Sequence
import com.matthewmccarty.neumes.core.OfficeSectionKind.Tract
import com.matthewmccarty.neumes.core.missal.MassPartFilter
import java.text.Normalizer

/** What a search looks for (`PrayerSearchCategory`). */
enum class SearchCategory(val title: String, val kind: OfficeSectionKind?) {
    All("All", null),
    Titles("Titles", null),
    Mass("Mass", null),
    Readings("Readings", OfficeSectionKind.Reading),
    Hymns("Hymns", OfficeSectionKind.Hymn),
    Chants("Chants", null),
    Psalms("Psalms", OfficeSectionKind.Psalm),
    Antiphons("Antiphons", OfficeSectionKind.Antiphon),
    Responsories("Responsories", OfficeSectionKind.Responsory),
    Collects("Collects", OfficeSectionKind.Collect);

    val requiresScore: Boolean get() = this == Chants

    /** Whether the Office's texts are searched: all but the Mass's own. */
    val searchesOffice: Boolean get() = this != Mass

    /**
     * The parts of the Mass searched beside the Office's texts, as the category names them among the Mass's. None for
     * titles, whose Masses are found by their titles.
     */
    fun massFilter(part: MassPartChoice): MassPartFilter? = when (this) {
        All -> MassPartFilter.EveryPart
        Titles -> null
        Mass -> part.filter
        Readings -> MassPartFilter(kinds = setOf(Epistle, OfficeSectionKind.Reading, Gospel, LastGospel))
        Hymns -> MassPartFilter(kinds = setOf(OfficeSectionKind.Hymn))
        Chants -> MassPartFilter(requiresScore = true)
        Psalms -> MassPartFilter(kinds = setOf(OfficeSectionKind.Psalm))
        Antiphons -> MassPartFilter(kinds = setOf(OfficeSectionKind.Antiphon))
        Responsories -> MassPartFilter(kinds = setOf(OfficeSectionKind.Responsory))
        Collects -> MassPartFilter(kinds = setOf(OfficeSectionKind.Collect))
    }
}

/** The parts of the Mass the Mass category may be narrowed to, in the order of the Mass (`MassPartChoice`). */
enum class MassPartChoice(val title: String, val filter: MassPartFilter) {
    Any("Any Part", MassPartFilter.EveryPart),
    Ordinary("Ordinary", MassPartFilter(ordinary = true)),
    Propers("Propers", MassPartFilter(ordinary = false)),
    IntroitPart("Introit", MassPartFilter(kinds = setOf(Introit))),
    KyriePart("Kyrie", MassPartFilter(kinds = setOf(Kyrie))),
    GloriaPart("Gloria", MassPartFilter(kinds = setOf(Gloria))),
    CollectPart("Collect", MassPartFilter(kinds = setOf(OfficeSectionKind.Collect))),
    EpistlePart("Epistle", MassPartFilter(kinds = setOf(Epistle, OfficeSectionKind.Reading))),
    GradualPart("Gradual", MassPartFilter(kinds = setOf(Gradual))),
    AlleluiaPart("Alleluia", MassPartFilter(kinds = setOf(Alleluia))),
    TractPart("Tract", MassPartFilter(kinds = setOf(Tract))),
    SequencePart("Sequence", MassPartFilter(kinds = setOf(Sequence))),
    GospelPart("Gospel", MassPartFilter(kinds = setOf(Gospel))),
    CredoPart("Credo", MassPartFilter(kinds = setOf(Credo))),
    OffertoryPart("Offertory", MassPartFilter(kinds = setOf(Offertory))),
    SecretPart("Secret", MassPartFilter(kinds = setOf(Secret))),
    PrefacePart("Preface", MassPartFilter(kinds = setOf(Preface))),
    SanctusPart("Sanctus", MassPartFilter(kinds = setOf(Sanctus))),
    CanonPart("Canon", MassPartFilter(kinds = setOf(Canon))),
    AgnusDeiPart("Agnus Dei", MassPartFilter(kinds = setOf(AgnusDei))),
    CommunionPart("Communion", MassPartFilter(kinds = setOf(Communion))),
    PostcommunionPart("Postcommunion", MassPartFilter(kinds = setOf(Postcommunion))),
    DismissalPart("Dismissal", MassPartFilter(kinds = setOf(Dismissal))),
}

/** How a result is named in the list and atop its page (`SearchResultPresentation`). */
object SearchResultPresentation {
    fun title(hit: LiturgicalSearchHit): String = title(
        LiturgicalSearchResult(
            id = hit.id,
            kind = hit.kind,
            titleLatin = hit.titleLatin,
            titleEnglish = hit.titleEnglish,
            latin = if (hit.snippetLanguage == LiturgicalSearchLanguage.Latin) hit.snippet else "",
            english = if (hit.snippetLanguage == LiturgicalSearchLanguage.English) hit.snippet else null,
        ),
    )

    fun title(result: LiturgicalSearchResult): String {
        if (result.id.startsWith(LiturgicalSearchHit.MASS_PART_ID_PREFIX)) return massPartTitle(result)
        if (isLikelyMatinsReading(result)) return readingTitle(result)
        return when (result.kind) {
            OfficeSectionKind.Opening -> if (normalized(result.titleLatin) == "incipit") "Incipit" else "Opening"
            OfficeSectionKind.Invitatory -> "Invitatory"
            OfficeSectionKind.Prayer -> {
                val latin = normalized(result.latin)
                when {
                    latin.startsWith("confiteor deo") -> "Confiteor"
                    latin.startsWith("pater noster") -> "Our Father"
                    else -> "Prayer"
                }
            }
            OfficeSectionKind.Rubric -> "Rubric"
            OfficeSectionKind.Reading -> readingTitle(result)
            OfficeSectionKind.Absolution -> "Absolution"
            OfficeSectionKind.Blessing -> "Blessing"
            OfficeSectionKind.Psalm -> if (normalized(result.titleLatin).startsWith("psalm")) result.titleLatin else "Psalm"
            OfficeSectionKind.Antiphon -> if (normalized(result.titleLatin).contains("antiphona finalis")) "Marian Antiphon" else "Antiphon"
            OfficeSectionKind.Chapter -> "Chapter"
            OfficeSectionKind.Responsory -> "Responsory"
            OfficeSectionKind.Hymn -> "Hymn"
            OfficeSectionKind.Versicle -> "Versicle"
            OfficeSectionKind.Canticle -> if (normalized(result.titleLatin).startsWith("canticum")) result.titleLatin else "Canticle"
            OfficeSectionKind.Collect -> "Collect"
            OfficeSectionKind.Preces -> "Preces"
            OfficeSectionKind.Conclusion -> "Conclusion"
            OfficeSectionKind.MarianAntiphon -> "Marian Antiphon"
            // The parts of the Mass are named below.
            else -> "Office Text"
        }
    }

    /** A part of the Mass, named as the Missal names its parts. */
    private fun massPartTitle(result: LiturgicalSearchResult): String = when (result.kind) {
        Introit -> "Introit"
        Kyrie -> "Kyrie"
        Gloria -> "Gloria"
        OfficeSectionKind.Collect -> "Collect"
        Epistle -> "Epistle"
        OfficeSectionKind.Reading -> "Lesson"
        Gradual -> "Gradual"
        Alleluia -> "Alleluia"
        Tract -> "Tract"
        Sequence -> "Sequence"
        Gospel -> "Gospel"
        Credo -> "Credo"
        Offertory -> "Offertory"
        Secret -> "Secret"
        Preface -> "Preface"
        Sanctus -> "Sanctus"
        Canon -> "Canon"
        OfficeSectionKind.PaterNoster -> "Pater Noster"
        AgnusDei -> "Agnus Dei"
        Communion -> "Communion"
        Postcommunion -> "Postcommunion"
        Dismissal -> "Dismissal"
        LastGospel -> "Last Gospel"
        OfficeSectionKind.Psalm -> "Psalm"
        OfficeSectionKind.Antiphon -> "Antiphon"
        OfficeSectionKind.Responsory -> "Responsory"
        OfficeSectionKind.Hymn -> "Hymn"
        OfficeSectionKind.Versicle -> "Versicle"
        OfficeSectionKind.Blessing -> "Blessing"
        OfficeSectionKind.Rubric -> "Rubric"
        else -> "Prayer"
    }

    private fun readingTitle(result: LiturgicalSearchResult): String {
        val hours = result.contexts.map { it.hour }.toSet()
        return if (hours.size == 1) "${hours.first().englishTitle} Reading" else "Reading"
    }

    private fun isLikelyMatinsReading(result: LiturgicalSearchResult): Boolean {
        if (result.contexts.map { it.hour }.toSet() != setOf(OfficeHour.Matins)) return false
        if (result.kind == OfficeSectionKind.Reading) return true
        val title = normalized(result.titleLatin)
        if (result.kind == OfficeSectionKind.Blessing && title.contains("lectio")) return true
        if (result.kind != OfficeSectionKind.Prayer || title != "pater") return false
        val latin = normalized(result.latin)
        return !latin.startsWith("pater noster") && !latin.startsWith("confiteor deo")
    }

    private fun normalized(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase().trim()
}

/** A chant a result is sung to, named by its mode, and by its place among those of its mode (`PrayerSearchChantSetting`). */
data class ChantSetting(val score: ChantScore, val variantIndex: Int, val variantCount: Int, val note: String?, val isNumbered: Boolean) {
    val label: String
        get() {
            if (!isNumbered) return listOfNotNull(note, score.mode?.let { "Mode $it" }).joinToString(" · ")
            val mode = score.mode?.let { "Mode $it" } ?: "Mode unspecified"
            if (variantCount <= 1) return mode
            return "$mode · Setting $variantIndex of $variantCount"
        }

    companion object {
        fun settings(scores: List<ChantScore>, notes: Map<String, String> = emptyMap(), numbered: Boolean = true): List<ChantSetting> {
            val counts = scores.groupingBy { it.mode }.eachCount()
            val indices = HashMap<String?, Int>()
            return scores.map { score ->
                val index = (indices[score.mode] ?: 0) + 1
                indices[score.mode] = index
                ChantSetting(score, index, counts[score.mode] ?: 1, notes[score.id], numbered)
            }
        }
    }
}
