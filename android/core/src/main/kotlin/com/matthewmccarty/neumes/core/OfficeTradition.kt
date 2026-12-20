package com.matthewmccarty.neumes.core

/** A corpus identity, independent of language, appearance, and civil date. */
enum class OfficeTradition(val raw: String) {
    Roman1954("roman1954"),
    Roman1960("roman1960");

    val title: String
        get() = when (this) {
            Roman1954 -> "Roman 1954"
            Roman1960 -> "Roman 1960"
        }

    val rubrics: String
        get() = when (this) {
            Roman1954 -> "Divino Afflatu - 1954"
            Roman1960 -> "Rubrics 1960 - 1960"
        }

    /** The edition's database, among the bundled resources. */
    val bundledResourceName: String
        get() = when (this) {
            Roman1954 -> "roman-1954-office"
            Roman1960 -> "base-office"
        }

    /** The edition's Missal, among the bundled resources. */
    val missalResourceName: String
        get() = when (this) {
            Roman1954 -> "roman-1954-missal"
            Roman1960 -> "roman-1960-missal"
        }

    val description: String
        get() = when (this) {
            Roman1954 ->
                "The Roman Divine Office under the pre-1955 Divino Afflatu rubrics. This edition follows Divinum " +
                    "Officium’s 1954 calendar: the general calendar as amended through 1954, including the Queenship " +
                    "of Our Lady and St Pius X."
            Roman1960 -> "The Roman Divine Office under the 1960 rubrics."
        }

    companion object {
        fun fromRaw(raw: String?): OfficeTradition? = entries.firstOrNull { it.raw == raw }

        fun fromRubrics(rubrics: String): OfficeTradition? = entries.firstOrNull { it.rubrics == rubrics }
    }
}

sealed class ContentRepositoryException(message: String) : Exception(message) {
    class DatabaseUnavailable(detail: String) : ContentRepositoryException("The office corpus could not be opened. $detail")

    class ContentUnavailable(val day: LocalDay, val hour: OfficeHour?) : ContentRepositoryException(
        if (hour != null) "${hour.englishTitle} is not available for $day." else "Liturgical content is not available for $day.",
    )

    class InvalidContent(detail: String) : ContentRepositoryException("The office corpus is invalid. $detail")

    class DateOutOfCoverage(val day: LocalDay, val coverage: ClosedRange<LocalDay>) : ContentRepositoryException(
        "$day is outside this corpus’s supported range, ${coverage.start} through ${coverage.endInclusive}.",
    )
}
