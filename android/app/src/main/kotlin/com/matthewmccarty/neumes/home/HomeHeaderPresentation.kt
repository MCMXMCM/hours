package com.matthewmccarty.neumes.home

import com.matthewmccarty.neumes.core.Commemoration
import com.matthewmccarty.neumes.core.EveningContext
import com.matthewmccarty.neumes.core.LiturgicalDay
import com.matthewmccarty.neumes.core.LiturgicalRank
import com.matthewmccarty.neumes.core.ObservanceTitle
import com.matthewmccarty.neumes.core.OfficeDocument
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.OfficeObservance

/** What Home's heading shows of a day and its Office (`HomeHeaderPresentation`). */
data class HomeHeaderPresentation(
    val rank: LiturgicalRank?,
    val rankDisplayName: String?,
    val titleLatin: String,
    val commemorations: List<Commemoration>,
    val officeContext: String?,
) {
    companion object {
        fun of(day: LiturgicalDay, office: OfficeDocument?) = HomeHeaderPresentation(
            rank = day.rank,
            rankDisplayName = day.rankLabel,
            titleLatin = ObservanceTitle.latin(day.titleLatin),
            commemorations = day.commemorations,
            officeContext = officeContext(day, office),
        )

        private fun officeContext(day: LiturgicalDay, office: OfficeDocument?): String? {
            val observance = office?.observance ?: return null
            val eveningContext = observance.eveningContext ?: return null
            val followsEveningOffice = office.hour == OfficeHour.Compline
            val prefix = if (followsEveningOffice) "After " else ""
            val namesAnotherObservance = !sameObservance(day, observance)
            val title = ObservanceTitle.latin(observance.titleLatin)
            return when (eveningContext) {
                EveningContext.FirstVespers -> {
                    val label = "${prefix}First Vespers"
                    if (namesAnotherObservance) "$label · $title" else label
                }
                EveningContext.SecondVespers -> if (namesAnotherObservance) "${prefix}Second Vespers · $title" else null
                EveningContext.FerialVespers -> {
                    if (!namesAnotherObservance) return null
                    "${if (followsEveningOffice) "After Vespers" else "Vespers"} · $title"
                }
            }
        }

        private fun sameObservance(day: LiturgicalDay, officeObservance: OfficeObservance): Boolean {
            if (officeObservance.observanceID == day.observanceID) return true
            return normalizedObservanceTitle(officeObservance.titleLatin) == normalizedObservanceTitle(day.titleLatin)
        }

        private val hebdomadam = Regex("""\bHebd\b""", RegexOption.IGNORE_CASE)
        private val quadragesima = Regex("""\bQuadr\b""", RegexOption.IGNORE_CASE)

        private fun normalizedObservanceTitle(value: String): String =
            value.replace(hebdomadam, "Hebdomadam").replace(quadragesima, "Quadragesima")
    }
}
