package com.matthewmccarty.neumes.core

/**
 * Under fixed rubrics the Office of a civil year follows from two facts only: the date of Easter and whether the year
 * is a leap year. Thirty-five Easter dates and two lengths of year make seventy year types, and every year of one type
 * has, date for date, the same Office (the Martyrology's Moon and year excepted, which [RomanMartyrologyCalendar]
 * supplies).
 */
data class LiturgicalYearType(val easterMonth: Int, val easterDay: Int, val isLeapYear: Boolean) {
    companion object {
        /** The years for which the Gregorian computus is defined here. */
        val supportedYears = 1583..4099

        fun of(year: Int): LiturgicalYearType {
            val easter = Roman1960CalendarMath.gregorianEaster(year)
            return LiturgicalYearType(easter.month, easter.day, isLeapYear(year))
        }

        fun isLeapYear(year: Int): Boolean = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
    }
}

/**
 * The civil years a perennial edition stores, and the years it thereby serves: one stored year of each year type, from
 * which every served year of that type is read. A year the edition first serves is stored as itself wherever the
 * source could render it, so the plan is the identity over an edition's reviewed window.
 */
class PerennialYearPlan(val servedYears: IntRange, val storedYears: List<Int>) {
    private val storedYearByType: Map<LiturgicalYearType, Int>

    init {
        val supported = LiturgicalYearType.supportedYears
        if (servedYears.first !in supported || servedYears.last !in supported || storedYears.isEmpty() ||
            !storedYears.all { it in supported } || storedYears.zipWithNext().any { (a, b) -> a >= b }
        ) {
            throw ContentRepositoryException.InvalidContent("The corpus's stored years are not an ordered list of civil years.")
        }
        val byType = HashMap<LiturgicalYearType, Int>()
        for (year in storedYears) {
            val type = LiturgicalYearType.of(year)
            byType[type]?.let { throw ContentRepositoryException.InvalidContent("The corpus stores $it and $year, which are one year type.") }
            byType[type] = year
        }
        for (year in servedYears) {
            if (byType[LiturgicalYearType.of(year)] == null) {
                throw ContentRepositoryException.InvalidContent("The corpus serves $year but stores no year of its type.")
            }
        }
        storedYearByType = byType
    }

    /** The first and last civil dates served. */
    val coverage: ClosedRange<LocalDay>
        get() = LocalDay(servedYears.first, 1, 1)..LocalDay(servedYears.last, 12, 31)

    /** The stored year from which a year is read; null when it is not served. */
    fun storedYear(year: Int): Int? = if (year in servedYears) storedYearByType[LiturgicalYearType.of(year)] else null

    /**
     * The stored civil date from which a date is read; null when it is not served. Years of one type are of one
     * length, so the day of the month exists in both.
     */
    fun storedDay(day: LocalDay): LocalDay? = storedYear(day.year)?.let { LocalDay(it, day.month, day.day) }

    /** The first served year read from a stored year; null for a year the edition does not store, or serves from none. */
    fun firstServedYear(storedAs: Int): Int? {
        if (storedAs !in storedYears) return null
        val type = LiturgicalYearType.of(storedAs)
        return servedYears.firstOrNull { LiturgicalYearType.of(it) == type }
    }

    /** A segment of [storedRanges]: the served year, and the stored dates it is read from. */
    data class StoredRange(val servedYear: Int, val stored: ClosedRange<LocalDay>)

    /**
     * A range of served dates as the stored ranges that hold it, one for each civil year it touches, in order. Dates
     * outside the served years are left out.
     */
    fun storedRanges(range: ClosedRange<LocalDay>): List<StoredRange> {
        val coverage = coverage
        if (range.start > coverage.endInclusive || range.endInclusive < coverage.start) return emptyList()
        val lower = maxOf(range.start, coverage.start)
        val upper = minOf(range.endInclusive, coverage.endInclusive)
        return (lower.year..upper.year).mapNotNull { year ->
            val stored = storedYear(year) ?: return@mapNotNull null
            val first = maxOf(lower, LocalDay(year, 1, 1))
            val last = minOf(upper, LocalDay(year, 12, 31))
            StoredRange(year, LocalDay(stored, first.month, first.day)..LocalDay(stored, last.month, last.day))
        }
    }
}

/** Date arithmetic shared with the compiler's parity fixtures. It does not resolve occurrence or concurrence. */
object Roman1960CalendarMath {
    fun gregorianEaster(year: Int): LocalDay {
        require(year in 1583..4099) { "Gregorian computus year is unsupported" }
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDay(year, month, day)
    }
}
