package com.matthewmccarty.neumes.core.reader

import com.matthewmccarty.neumes.core.OfficeSection
import com.matthewmccarty.neumes.core.OfficeSectionKind

/**
 * What a breviary prints in red among the words of the Office, beside the signs and the marks of a line, as the iOS
 * reader finds it (`OfficeRubrics.swift`): the directions to the one who prays, and the parts that are a rubric in
 * their whole, a citation, a lesson's title, a note that the Glory be is omitted.
 */
object OfficeRubrics {
    /** The marks that open a line said or sung: a versicle's, a response's, an antiphon's. */
    private val spokenMark = Regex("""^(?:℣|℟|Ant\.|V/|R/)""")

    /**
     * The directions the editions print as lines of their own among the words to be said, in Latin and in English.
     * Each is the whole line, in lower case, its last stop aside.
     */
    private val directionLines = listOf(
        // Latin
        "secreto",
        "flexis genibus",
        "(?:sequens|prima) stropha(?: sequentis hymni)?(?:, si coram sanctissimo exposito officium persolvatur,)? dicitur flexis genibus",
        "et recto tono dicitur benedictio",
        "deinde dicitur secreto",
        "deinde dicitur tantum pater noster secreto, nisi sequatur alia hora",
        "et si tunc terminetur officium, dicitur tantum pater noster secreto",
        "si matutinum a laudibus separatur, tunc dicitur secreto",
        "«? ?pater noster ?»? dicitur (?:totum secreto|secreto usque ad .+)",
        "credo dicitur secreto usque ad .+",
        "examen conscientiæ vel «? ?pater noster ?»? totum secreto",
        "deinde, clara voce, dicitur versus",
        "et sub silentio concluditur",
        "gloria (?:omittitur|adduntur)",
        "secunda ['‘’]?domine, exaudi['‘’]? omittitur",
        "quæ non repetitur in psalmo",
        "reliqua omittuntur, nisi laudes separandæ sint",
        "extra chorum, quando ab uno tantum recitatur officium dicitur: .+",
        "in anno bissextili omittitur: .+",
        "post vesperas diei dicuntur vesper(?:æ|ae) defunctorum",
        "vesperæ ab iis qui .+ intersunt, hodie non dicuntur",
        "secus absolute incipiuntur, ut sequitur",
        "si post completorium immediate sequatur matutinum, .+",
        "romæ præcedens versus cum suo responsorio omittitur; .+",
        "in hac oratione, ad litteram n\\. exprimitur nomen titularis .+",
        // English
        "in secret",
        "silently",
        "kneel",
        "finish silently",
        "omit glory be",
        "the glory be is (?:omitted|added)",
        "skip (?:the )?second ['‘’]?o lord, hear my prayer['‘’]?",
        "the second ['‘’]?o lord, hear my prayer['‘’]? is omitted",
        "skip the rest, unless praying lauds separately",
        "it is not repeated in the psalm",
        "our father is said (?:silently until .+|completely in silence)",
        "credo is said silently until .+",
        "thereafter, with hearable voice, the versicle is said",
        "if matins and lauds are separated, then is said silently",
        "thereafter, only pater noster is said silently, unless another hour follows immediately",
        "and if thus the office is ended, only pater noster is said silently",
        "thereafter is said silently",
        "after vespers of the day, vespers of the dead are said",
        "if the office is celebrated before the exposed blessed sacrament, the following verses are said on bended knee",
        "the following verse is said on bended knee",
        "there follows an examination of conscience, or the our father said silently",
        "today, vespers are not said by those who assist at .+",
        "what follows is read in the usual lesson tone, and all stand",
        "otherwise, the hour is started directly as follows",
        "if right after compline, matins is said, .+",
        "in rome, the preceding versicle and its response are omitted\\. .+",
        "at the letter n\\., the name of the titular of the local church is said, .+",
    ).map { Regex("^(?:$it)[.:;,]?$") }

    /**
     * The directions printed within a line, between parentheses: the bow, the genuflexion, the striking of the
     * breast. The words between the parentheses are the whole direction, in lower case, its last stop aside; a
     * Father's aside in parentheses ("ut refert beátus Gregórius Papa") is his own words.
     */
    private val bracketedDirections = listOf(
        // Latin
        "genuflectitur",
        "fit reverentia(?:, secundum consuetudinem)?",
        "percutit sibi pectus",
        "secreto",
        "flexis genibus",
        "sequens versus dicitur flexis genibus",
        "prima stropha (?:hymni )?sequentis(?: hymni)? dicitur flex(?:is|ibus) genibus",
        "quod sequitur, legitur in tono lectionis consueto; et surgunt omnes",
        // English
        "genuflect",
        "bow head",
        "strikes his breast",
        "kneel for the following verse",
        "during the following verse,? (?:by local custom,? )?all make a profound bow",
        "the first verse of the following hymn is said genuflecting",
        "all kneel down",
        "what follows is read in the usual lesson tone, and all stand",
    ).map { Regex("^(?:$it)[.:;,]?$") }

    private val bracketed = Regex("""\(([^()]*)\)""")

    /**
     * The directions printed among a line's words, on no line of their own and between no parentheses: the
     * Martyrology's, as the Nativity is proclaimed. Each is found in any case, with its last stop.
     */
    private val inlineDirections = Regex(
        listOf(
            // Latin
            "hic vox elevatur, et omnes genua flectunt",
            "hic autem in priori voce dicitur, et in tono passionis",
            // English
            "here the voice is raised, and all kneel",
            "here, however, it is said in the former voice and in the passion tone",
        ).joinToString("|", prefix = """\b(?:""", postfix = """)\b[.:;,]?"""),
        RegexOption.IGNORE_CASE,
    )

    private fun List<Regex>.matchesAny(words: String): Boolean {
        val lowered = words.trim().lowercase()
        return any { it.matches(lowered) }
    }

    /** Whether a part is a rubric in its whole, printed as a part of its own and not sung. */
    fun isRubric(section: OfficeSection): Boolean = section.kind == OfficeSectionKind.Rubric && section.chant == null

    /**
     * The rubrics in a part's text, in order, as ranges of its UTF-16 indices: each line of a rubric's own part
     * ([isRubric]) but those said, a line that is a direction, a direction in parentheses, and one among a line's
     * words.
     */
    fun ranges(text: String, isRubric: Boolean = false): List<IntRange> {
        val result = mutableListOf<IntRange>()
        var start = 0
        for (line in text.split('\n')) {
            val words = line.trim()
            val lower = start + line.length - line.trimStart().length
            if (words.isNotEmpty() && (if (isRubric) !spokenMark.containsMatchIn(words) else directionLines.matchesAny(words))) {
                result += lower until lower + words.length
            } else {
                val found = mutableListOf<IntRange>()
                for (match in bracketed.findAll(words)) {
                    if (!bracketedDirections.matchesAny(match.groupValues[1])) continue
                    val at = lower + match.range.first
                    found += at until at + match.value.length
                }
                for (match in inlineDirections.findAll(words)) {
                    val range = (lower + match.range.first)..(lower + match.range.last)
                    if (found.any { it.first <= range.last && range.first <= it.last }) continue
                    found += range
                }
                result += found.sortedBy { it.first }
            }
            start += line.length + 1
        }
        return result
    }
}
