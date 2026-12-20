package com.matthewmccarty.neumes.core

import java.time.temporal.ChronoUnit
import kotlin.math.floor

object RomanMartyrologyCalendar {
    const val LATIN_PROCLAMATION_TOKEN = "{{hours:prime-martyrology-latin-proclamation}}"
    const val ENGLISH_PROCLAMATION_TOKEN = "{{hours:prime-martyrology-english-proclamation}}"

    /**
     * The Moon and the year in words, as the approved exceptional readings give them: "The sixteenth day of the Moon.
     * In the year of our Lord 2026."
     */
    const val ENGLISH_FORMAL_PROCLAMATION_TOKEN = "{{hours:prime-martyrology-english-formal-proclamation}}"

    private val latinLunarOrdinals = listOf(
        "prima", "secúnda", "tértia", "quarta", "quinta", "sexta",
        "séptima", "octáva", "nona", "décima", "undécima", "duodécima",
        "tértia décima", "quarta décima", "quinta décima", "sexta décima",
        "décima séptima", "duodevicésima", "undevicésima", "vicésima",
        "vicésima prima", "vicésima secúnda", "vicésima tértia",
        "vicésima quarta", "vicésima quinta", "vicésima sexta",
        "vicésima séptima", "vicésima octáva", "vicésima nona", "tricésima",
    )

    private val englishLunarOrdinals = listOf(
        "first", "second", "third", "fourth", "fifth", "sixth", "seventh",
        "eighth", "ninth", "tenth", "eleventh", "twelfth", "thirteenth",
        "fourteenth", "fifteenth", "sixteenth", "seventeenth", "eighteenth",
        "nineteenth", "twentieth", "twenty-first", "twenty-second",
        "twenty-third", "twenty-fourth", "twenty-fifth", "twenty-sixth",
        "twenty-seventh", "twenty-eighth", "twenty-ninth", "thirtieth",
    )

    private val englishMonths = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    /**
     * The ecclesiastical age of the Moon proclaimed in the Martyrology, computed from the Gregorian calendar of epacts
     * (handling bissextile leap years, the saltus lunae, and century solar/lunar equations).
     */
    fun lunarDay(day: LocalDay): Int {
        val age = epactCalendarLunarDay(day)
        // The calendar of epacts has exceptions this does not model (a golden number of 19 with the epact xix). None
        // falls before 2300; an age it cannot give is taken from the mean Moon instead.
        return if (age in 1..30) age else continuousLunarDay(day)
    }

    fun latinProclamation(day: LocalDay): String = "Luna ${latinLunarOrdinals[lunarDay(day) - 1]} Anno Dómini ${day.year}"

    fun englishProclamation(day: LocalDay): String {
        val lunarDay = lunarDay(day)
        return "${englishMonths[day.month - 1]} ${day.day}${ordinalSuffix(day.day)} " +
            "${day.year}, the $lunarDay${ordinalSuffix(lunarDay)} day of the Moon,"
    }

    fun englishFormalProclamation(day: LocalDay): String =
        "The ${englishLunarOrdinals[lunarDay(day) - 1]} day of the Moon. In the year of our Lord ${day.year}."

    private val proclamationTokens = listOf(LATIN_PROCLAMATION_TOKEN, ENGLISH_PROCLAMATION_TOKEN, ENGLISH_FORMAL_PROCLAMATION_TOKEN)

    /** Whether a stored text leaves the Moon and the year to be named. */
    fun awaitsProclamation(text: String): Boolean = text.contains("{{hours:prime-martyrology-")

    /** A stored text naming the Moon and the year of `day`, as it is read at Prime of the day before. */
    fun proclaiming(text: String, day: LocalDay): String {
        if (!awaitsProclamation(text)) return text
        var result = text
        if (result.contains(LATIN_PROCLAMATION_TOKEN)) {
            result = result.replace(LATIN_PROCLAMATION_TOKEN, latinProclamation(day))
        }
        if (result.contains(ENGLISH_PROCLAMATION_TOKEN)) {
            result = result.replace(ENGLISH_PROCLAMATION_TOKEN, englishProclamation(day))
        }
        if (result.contains(ENGLISH_FORMAL_PROCLAMATION_TOKEN)) {
            result = result.replace(ENGLISH_FORMAL_PROCLAMATION_TOKEN, englishFormalProclamation(day))
        }
        return result
    }

    /**
     * A stored text where no day is in view, as among the results of a search: the Moon and the year are left unsaid,
     * and a line that held nothing else is omitted.
     */
    fun withoutProclamation(text: String): String {
        if (!awaitsProclamation(text)) return text
        val lines = mutableListOf<String>()
        var omittedLine = false
        for (line in text.split("\n")) {
            // The blank line that set an omitted line apart goes with it.
            if (omittedLine && line.isEmpty()) {
                omittedLine = false
                continue
            }
            omittedLine = false
            if (!awaitsProclamation(line)) {
                lines += line
                continue
            }
            val rest = proclamationTokens.fold(line) { value, token -> value.replace(token, "") }.trim(' ', '\t')
            if (rest.any { it.isLetterOrDigit() }) lines += rest else omittedLine = true
        }
        return lines.joinToString("\n")
    }

    fun materialize(office: OfficeDocument): OfficeDocument {
        if (office.hour != OfficeHour.Prime) return office
        val followingDay = office.date.plusDays(1)
        return office.copy(
            sections = office.sections.map { section ->
                section.copy(
                    latin = proclaiming(section.latin, followingDay),
                    english = section.english?.let { proclaiming(it, followingDay) },
                )
            },
        )
    }

    /** The epact of a Gregorian year, the epact * being written 30. */
    fun gregorianEpact(year: Int): Int {
        val golden = year % 19
        val century = year / 100
        val value = (11 * golden + 8 - century + century / 4 + (8 * century + 13) / 25) % 30
        val epact = (value + 30) % 30
        return if (epact == 0) 30 else epact
    }

    /**
     * Where the calendar of epacts begins each run of its labels (* xxix … i), as days of a common year counted from
     * 1 January as zero. The runs are alternately of thirty days and of twenty-nine.
     */
    private val epactCycleStarts = listOf(0, 30, 59, 89, 118, 148, 177, 207, 236, 266, 295, 325, 354)

    /** The days of a common year on which the calendar sets a year's epact, and so its new Moons. */
    private fun newMoons(year: Int): List<Int> {
        val epact = gregorianEpact(year)
        // With a golden number above eleven the epact 25 is the calendar's "25", which stands a day earlier in the
        // runs of twenty-nine days.
        val isArabic25 = epact == 25 && year % 19 + 1 > 11
        return epactCycleStarts.mapIndexedNotNull { cycle, start ->
            val offset = when {
                cycle % 2 == 0 -> 30 - epact
                isArabic25 -> 4
                epact >= 26 -> 30 - epact
                // xxv and xxiv share a day.
                epact == 25 -> 5
                else -> 29 - epact
            }
            if (start + offset <= 364) start + offset else null
        }
    }

    /**
     * Whether a year's epact follows the preceding year's by the ordinary eleven (or, after the nineteenth year of the
     * cycle, twelve), with no solar or lunar equation between them.
     */
    private fun epactContinues(year: Int): Boolean {
        val step = if ((year - 1) % 19 == 18) 12 else 11
        return (gregorianEpact(year - 1) + step - 1) % 30 + 1 == gregorianEpact(year)
    }

    fun epactCalendarLunarDay(input: LocalDay): Int {
        // The bissextile day is counted with February 24, so it has no place of its own in the calendar, and later
        // days stand one place earlier.
        var position = ordinalDay(input) - 1
        if (isLeapYear(input.year) && (input.month > 2 || (input.month == 2 && input.day >= 25))) position -= 1
        val moons = newMoons(input.year)
        moons.lastOrNull { it <= position }?.let { return position - it + 1 }
        val first = moons.firstOrNull() ?: return 0
        val previous = newMoons(input.year - 1).lastOrNull() ?: return 0
        // Before the year's first new Moon the count runs on from the last of the preceding year, which also shortens
        // the last lunation of a nineteenth year. Where an equation has moved the epacts between the two years it is
        // counted back from the new Moon instead.
        return if (epactContinues(input.year)) position + (365 - previous) + 1 else 30 - (first - position) + 1
    }

    private fun continuousLunarDay(day: LocalDay): Int {
        val elapsed = ChronoUnit.DAYS.between(LocalDay(2008, 1, 1).toLocalDate(), day.toLocalDate()).toInt()
        val position = (elapsed + 23).toDouble()
        val lunarMonth = 29.53059
        val multiple = floor(position / lunarMonth)
        var distance = floor(position - multiple * lunarMonth - 0.25).toInt()
        if (distance <= 0) distance += 30
        return distance
    }

    private fun ordinalDay(day: LocalDay): Int = day.toLocalDate().dayOfYear

    private fun isLeapYear(year: Int): Boolean = LiturgicalYearType.isLeapYear(year)

    private fun ordinalSuffix(value: Int): String {
        if (value % 100 in 11..13) return "th"
        return when (value % 10) {
            1 -> "st"
            2 -> "nd"
            3 -> "rd"
            else -> "th"
        }
    }
}
