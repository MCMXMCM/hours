package com.matthewmccarty.neumes.core.reader

import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.OfficeDocument
import com.matthewmccarty.neumes.core.OfficeSection
import java.util.Objects

/** What a prepared presentation of an Office depends on. */
data class OfficeReaderPresentationKey(
    val officeID: String,
    val usesCompactPsalmody: Boolean,
    val showsOrdinary: Boolean,
    val showsScores: Boolean,
)

/** An Office as the reader shows it: its sections, the scores to prepare, and the outline to jump by. */
data class OfficeReaderPresentation(
    val officeID: String,
    val sections: List<OfficeSection>,
    /** The scores of [sections], each once, in order; none where the chant is not shown. */
    val scores: List<ChantScore>,
    /** A hash of what the scores' layouts depend on, by which prepared layouts may be kept. */
    val scoreSignature: Int,
    val outlineEntries: List<OfficeReaderOutlineEntry>,
) {
    companion object {
        /** The sections as shown, and the scores to prepare: none where the chant is not shown ([showsScores]). */
        fun prepare(
            office: OfficeDocument,
            usesCompactPsalmody: Boolean = false,
            showsOrdinary: Boolean = true,
            showsScores: Boolean = true,
        ): OfficeReaderPresentation {
            val sections = OfficeReaderSectionBuilder.displaySections(
                office.sections,
                office.format,
                usesCompactPsalmody = usesCompactPsalmody,
                showsOrdinary = showsOrdinary,
                showsScores = showsScores,
            )
            val seenScoreIDs = HashSet<String>()
            val scores = if (showsScores) {
                sections.mapNotNull { it.chant }.filter { seenScoreIDs.add(it.id) }
            } else {
                emptyList()
            }
            var signature = 1
            for (score in scores) {
                signature = 31 * signature + Objects.hash(score.id, score.gabc, score.mode, score.timeline.events.size)
            }
            return OfficeReaderPresentation(
                officeID = office.id,
                sections = sections,
                scores = scores,
                scoreSignature = signature,
                outlineEntries = OfficeReaderOutlineBuilder.entries(sections),
            )
        }
    }
}

/** A heading of the Office's outline, and the section it jumps to. */
data class OfficeReaderOutlineEntry(val id: String, val title: String)

object OfficeReaderOutlineBuilder {
    fun entries(sections: List<OfficeSection>): List<OfficeReaderOutlineEntry> = sections.mapNotNull { section ->
        val title = outlineTitle(section)
        if (title.isEmpty()) null else OfficeReaderOutlineEntry(section.id, title)
    }

    private fun outlineTitle(section: OfficeSection): String {
        val title = section.title.trimmingWhitespace()
        if (title.isNotEmpty()) return title

        // The ordered Matins source stores lesson and Te Deum labels as content inside the broader "Pater" part.
        // Repeated-heading suppression correctly hides that inherited part title, so recover these explicit
        // structural labels for the jump outline itself.
        val latin = section.latin.trimmingWhitespace()
        if (isNumberedLessonTitle(latin)) return latin
        if (latin.folded().alphanumericRuns().startsWith(listOf("te", "deum", "laudamus"))) return "Te Deum"
        return ""
    }

    private fun isNumberedLessonTitle(value: String): Boolean {
        val parts = value.splitOnWhitespace()
        if (parts.size != 2 || !parts[0].equals("Lectio", ignoreCase = true)) return false
        val number = parts[1].swiftInt() ?: return false
        return number > 0
    }
}
