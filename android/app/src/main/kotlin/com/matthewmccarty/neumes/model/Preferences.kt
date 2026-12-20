package com.matthewmccarty.neumes.model

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** How Home and the reader take their light: from the canonical hours, or from the system (`AppDisplayMode`). */
enum class AppDisplayMode(val raw: String, val title: String) {
    Dynamic("dynamic", "Dynamic"),
    System("system", "System");

    companion object {
        fun fromRaw(raw: String?): AppDisplayMode? = entries.firstOrNull { it.raw == raw }
    }
}

/** How Home sets out the hours: the sundial's column, or the wheel (`HourSelectionViewMode`). */
enum class HourSelectionViewMode(val raw: String, val title: String) {
    SunDial("sunDial", "Dial"),
    Wheel("wheel", "Wheel");

    companion object {
        fun fromRaw(raw: String?): HourSelectionViewMode? = entries.firstOrNull { it.raw == raw }
    }
}

/** The languages the reader shows. */
enum class ReaderLanguage(val title: String) { Latin("Latin"), Both("Both"), English("English") }

/** A page of the reader: the Latin, or the English. A reader of both languages sets each on a page of its own. */
enum class ReaderPage(val raw: String, val title: String) {
    Latin("latin", "Latin"),
    English("english", "English");

    val facing: ReaderPage get() = if (this == Latin) English else Latin

    companion object {
        fun fromRaw(raw: String?): ReaderPage? = entries.firstOrNull { it.raw == raw }
    }
}

/** The app's settings, kept under the keys the iOS app keeps them under in its user defaults. */
class Preferences(context: Context) {
    val store: SharedPreferences = context.getSharedPreferences("hours", Context.MODE_PRIVATE)

    fun string(key: String): String? = store.getString(key, null)

    fun bool(key: String, default: Boolean): Boolean = store.getBoolean(key, default)

    fun double(key: String, default: Double): Double =
        if (store.contains(key)) java.lang.Double.longBitsToDouble(store.getLong(key, 0)) else default

    fun int(key: String): Int? = if (store.contains(key)) store.getInt(key, 0) else null

    fun set(key: String, value: String?) = store.edit { if (value == null) remove(key) else putString(key, value) }

    fun set(key: String, value: Boolean) = store.edit { putBoolean(key, value) }

    fun set(key: String, value: Double) = store.edit { putLong(key, java.lang.Double.doubleToRawLongBits(value)) }

    fun set(key: String, value: Int?) = store.edit { if (value == null) remove(key) else putInt(key, value) }

    fun remove(vararg keys: String) = store.edit { keys.forEach(::remove) }

    companion object {
        const val APPEARANCE_MODE = "appearanceMode"
        const val HOUR_SELECTION_VIEW = "hourSelectionView"
        const val AUTOMATIC_OFFICE_SELECTION = "automaticOfficeSelectionEnabled"
        const val MANUALLY_SELECTED_HOUR = "manuallySelectedOfficeHour"
        const val OFFICE_TRADITION = "officeTradition"
        const val SHOWS_ENGLISH = "prayerOptions.showsEnglish"
        const val SHOWS_LATIN = "prayerOptions.showsLatin"
        const val SHOWS_CHANT = "prayerOptions.showsChant"
        const val NOTATION_SCALE = "prayerOptions.notationScale"
        const val COMPACT_PSALMODY = "prayerOptions.compactPsalmody"
        const val PRIEST_OR_DEACON_PRESENT = "prayerOptions.priestOrDeaconPresent"
        const val SHOWS_MASS_ORDINARY = "prayerOptions.showsOrdinary"
        const val READER_IS_PRESENTED = "readerRestoration.isPresented"
        const val READER_DAY = "readerRestoration.day"
        const val READER_HOUR = "readerRestoration.hour"
        const val READER_MASS_INDEX = "readerRestoration.massIndex"
        const val READER_PAGE = "readerRestoration.page"
        const val READER_TRADITION = "readerRestoration.tradition"
        const val READER_SCROLL_INDEX = "readerRestoration.scrollIndex"
        const val READER_SCROLL_OFFSET = "readerRestoration.scrollOffset"
    }
}
