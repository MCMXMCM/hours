package com.matthewmccarty.neumes.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.matthewmccarty.neumes.core.LiturgicalDay
import com.matthewmccarty.neumes.core.LiturgicalSearchHit
import com.matthewmccarty.neumes.core.LiturgicalSearchLanguage
import com.matthewmccarty.neumes.core.LiturgicalSearchResult
import com.matthewmccarty.neumes.core.officeTitleDays
import com.matthewmccarty.neumes.core.searchDetail
import com.matthewmccarty.neumes.core.searchHits
import com.matthewmccarty.neumes.core.searchOfficeTitles
import com.matthewmccarty.neumes.search.MassPartChoice
import com.matthewmccarty.neumes.search.SearchCategory
import com.matthewmccarty.neumes.search.SearchHistory
import com.matthewmccarty.neumes.core.LocalDay
import com.matthewmccarty.neumes.core.OfficeDocument
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.OfficeTradition
import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.ContentRepositoryException
import com.matthewmccarty.neumes.core.SQLiteContentRepository
import com.matthewmccarty.neumes.core.missal.KyrialeCatalog
import com.matthewmccarty.neumes.core.missal.LiturgicalTitleResult
import com.matthewmccarty.neumes.core.missal.MassListing
import com.matthewmccarty.neumes.core.missal.SQLiteMissalRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime

/** A page of the app, as the back stack holds it. */
sealed interface Route {
    data object Home : Route

    /** The reader of the Office Home holds: an Hour of a day. */
    data class Office(val date: LocalDay, val hour: OfficeHour) : Route

    /** The reader of a Mass: one of a day's Masses, by its place among them. */
    data class Mass(val date: LocalDay, val index: Int) : Route

    data object Settings : Route
    data object About : Route
    data object License : Route
    data object Search : Route
    data class SearchResult(val id: String) : Route
    data class SearchChant(val scoreId: String) : Route
    data object ChantGuide : Route
    data class ChantLesson(val sectionId: String) : Route
    data object Rubrics : Route
    data class RubricsEdition(val id: String) : Route
    data class RubricsTopic(val editionId: String, val topicId: String) : Route
}

val LocalAppModel = staticCompositionLocalOf<AppModel> { error("No AppModel") }

/**
 * The app's state (`AppModel` on iOS): the edition, the day and Hour chosen, the Office Home holds, the reader's
 * options and the pages open. It holds Compose snapshot state, and is made once by the application, outliving the
 * window.
 */
class AppModel(
    private val editions: Editions,
    private val preferences: Preferences,
    private val scope: CoroutineScope,
    /** Draws the home screen widgets again (`WidgetCenter.reloadAllTimelines` on iOS). */
    private val reloadWidgets: suspend () -> Unit = {},
) {
    // MARK: Pages

    val backStack = mutableStateListOf<Route>(Route.Home)

    fun open(route: Route) {
        backStack.add(route)
    }

    fun goBack() {
        if (backStack.size <= 1) return
        val closed = backStack.removeAt(backStack.lastIndex)
        // A reader closed, Home follows the clock again where it was following it (`RootView`).
        if ((closed is Route.Office || closed is Route.Mass) && backStack.none { it is Route.Office || it is Route.Mass }) {
            endReaderSession()
            if (automaticallySelectsCurrentOffice) selectCurrentOffice()
        }
    }

    /** Back to Home, closing every page above it. */
    fun goHome() {
        while (backStack.size > 1) goBack()
    }

    // MARK: The edition, the day and the Office

    var officeTradition by mutableStateOf(OfficeTradition.fromRaw(preferences.string(Preferences.OFFICE_TRADITION)) ?: OfficeTradition.Roman1960)
        private set
    var isChangingTradition by mutableStateOf(false)
        private set
    var traditionErrorMessage by mutableStateOf<String?>(null)
        private set

    var repository by mutableStateOf<SQLiteContentRepository?>(null)
        private set
    var selectedDay by mutableStateOf<LiturgicalDay?>(null)
        private set
    var office by mutableStateOf<OfficeDocument?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    /** Whether the model has read its edition and first Office, which the launch screen waits for. */
    var isStarted by mutableStateOf(false)
        private set

    var automaticallySelectsCurrentOffice by mutableStateOf(preferences.bool(Preferences.AUTOMATIC_OFFICE_SELECTION, true))
        private set

    var selectedHour by mutableStateOf(
        if (!automaticallySelectsCurrentOffice) {
            OfficeHour.fromRaw(preferences.string(Preferences.MANUALLY_SELECTED_HOUR) ?: "") ?: OfficeHour.current()
        } else {
            OfficeHour.current()
        },
    )
        private set

    // MARK: Appearance and display

    var displayMode by mutableStateOf(AppDisplayMode.fromRaw(preferences.string(Preferences.APPEARANCE_MODE)) ?: AppDisplayMode.Dynamic)
        private set
    var hourSelectionView by mutableStateOf(HourSelectionViewMode.fromRaw(preferences.string(Preferences.HOUR_SELECTION_VIEW)) ?: HourSelectionViewMode.Wheel)
        private set

    /**
     * The Hour under the Wheel's pointer as it turns (`RootView.displayedHour`), which Home's sky and the appearance
     * follow before the Wheel settles; null while the Wheel is not shown.
     */
    var wheelDisplayedHour by mutableStateOf<OfficeHour?>(null)

    fun updateDisplayMode(mode: AppDisplayMode) {
        displayMode = mode
        preferences.set(Preferences.APPEARANCE_MODE, mode.raw)
        reloadWidgetTimelines()
    }

    /** Draws the home screen widgets again, which take the edition and the appearance from the app's settings. */
    private fun reloadWidgetTimelines() {
        scope.launch {
            try {
                reloadWidgets()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // A widget not drawn again is drawn at the next Hour's beginning.
            }
        }
    }

    fun updateHourSelectionView(mode: HourSelectionViewMode) {
        hourSelectionView = mode
        preferences.set(Preferences.HOUR_SELECTION_VIEW, mode.raw)
    }

    // MARK: The reader's options

    var showsEnglish by mutableStateOf(preferences.bool(Preferences.SHOWS_ENGLISH, false))
        private set

    /** Whether the reader shows the Latin; without it, the English alone. One language at least is shown. */
    var showsLatin by mutableStateOf(preferences.bool(Preferences.SHOWS_LATIN, true) || !showsEnglish)
        private set

    /** Whether the Latin is shown with its chant, where it has one. */
    var showsChant by mutableStateOf(preferences.bool(Preferences.SHOWS_CHANT, true))
        private set
    var notationScale by mutableStateOf(preferences.double(Preferences.NOTATION_SCALE, DEFAULT_NOTATION_SCALE))
        private set
    var usesCompactPsalmody by mutableStateOf(preferences.bool(Preferences.COMPACT_PSALMODY, false))
        private set
    var isPriestOrDeaconPresent by mutableStateOf(preferences.bool(Preferences.PRIEST_OR_DEACON_PRESENT, false))
        private set

    /** Whether a Mass shows its Ordinary, or the propers of the day alone. */
    var showsMassOrdinary by mutableStateOf(preferences.bool(Preferences.SHOWS_MASS_ORDINARY, true))
        private set

    /** The page a reader of both languages is turned to. */
    var turnedPage by mutableStateOf(ReaderPage.fromRaw(preferences.string(Preferences.READER_PAGE)) ?: ReaderPage.Latin)
        private set

    val readerLanguage: ReaderLanguage
        get() = when {
            showsLatin && !showsEnglish -> ReaderLanguage.Latin
            !showsLatin && showsEnglish -> ReaderLanguage.English
            else -> ReaderLanguage.Both
        }

    /** The page the reader shows: the language chosen, or, where both are, the page it is turned to. */
    val readerPage: ReaderPage
        get() = when (readerLanguage) {
            ReaderLanguage.Latin -> ReaderPage.Latin
            ReaderLanguage.English -> ReaderPage.English
            ReaderLanguage.Both -> turnedPage
        }

    /** Whether the reader shows chant: the Latin is shown, and its chant. */
    val showsScores: Boolean get() = showsLatin && showsChant

    fun updateReaderLanguage(language: ReaderLanguage) {
        when (language) {
            ReaderLanguage.Latin -> setLanguages(latin = true, english = false)
            ReaderLanguage.English -> setLanguages(latin = false, english = true)
            ReaderLanguage.Both -> setLanguages(latin = true, english = true)
        }
    }

    private fun setLanguages(latin: Boolean, english: Boolean) {
        showsLatin = latin
        showsEnglish = english
        preferences.set(Preferences.SHOWS_LATIN, latin)
        preferences.set(Preferences.SHOWS_ENGLISH, english)
    }

    /** Turns a reader of both languages to one of its pages, which it shows again on its return. */
    fun turnReaderPage(page: ReaderPage) {
        if (readerLanguage != ReaderLanguage.Both) return
        turnedPage = page
        preferences.set(Preferences.READER_PAGE, page.raw)
    }

    fun updateShowsChant(value: Boolean) {
        showsChant = value
        preferences.set(Preferences.SHOWS_CHANT, value)
    }

    fun updateNotationScale(value: Double) {
        notationScale = value
        preferences.set(Preferences.NOTATION_SCALE, value)
    }

    fun updateCompactPsalmody(value: Boolean) {
        usesCompactPsalmody = value
        preferences.set(Preferences.COMPACT_PSALMODY, value)
    }

    fun updatePriestOrDeaconPresent(value: Boolean) {
        isPriestOrDeaconPresent = value
        preferences.set(Preferences.PRIEST_OR_DEACON_PRESENT, value)
    }

    fun updateShowsMassOrdinary(value: Boolean) {
        showsMassOrdinary = value
        preferences.set(Preferences.SHOWS_MASS_ORDINARY, value)
    }

    // MARK: Starting

    /** Reads the edition and selects the Office of the hour, or of the Hour chosen by hand. */
    fun start() {
        if (isStarted || isLoading) return
        isLoading = true
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { SQLiteContentRepository(editions.office(officeTradition), officeTradition) }
                repository = loaded
                val today = LocalDay.currentOfficeDay()
                // An Hour left open is opened again where the edition has its day; a Mass left open, on its day.
                val session = readerSession?.takeIf { it.day in loaded.coverage }
                val initialHour = session?.hour ?: if (automaticallySelectsCurrentOffice) OfficeHour.current() else selectedHour
                selectedHour = initialHour
                val initialDay = session?.day ?: today.coerceIn(loaded.coverage)
                select(initialDay, initialHour)
                when {
                    session?.hour != null -> backStack.add(Route.Office(session.day, session.hour))
                    session?.massIndex != null -> {
                        backStack.add(Route.Mass(session.day, session.massIndex))
                        loadMass(session.day, session.massIndex)
                    }
                    else -> endReaderSession()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                errorMessage = error.message
                isLoading = false
            } finally {
                isStarted = true
            }
        }
    }

    /** On return to the app: Home follows the clock again, unless a reader is open. */
    fun refreshAfterBecomingActive() {
        if (!isStarted) return
        if (backStack.any { it is Route.Office || it is Route.Mass }) return
        if (repository == null) {
            isStarted = false
            start()
            return
        }
        if (automaticallySelectsCurrentOffice) selectCurrentOffice() else if (office == null) select(selectedHour)
    }

    // MARK: Choosing the day and the Hour

    fun setAutomaticOfficeSelection(isEnabled: Boolean) {
        automaticallySelectsCurrentOffice = isEnabled
        preferences.set(Preferences.AUTOMATIC_OFFICE_SELECTION, isEnabled)
        if (!isEnabled) preferences.set(Preferences.MANUALLY_SELECTED_HOUR, selectedHour.raw)
    }

    /** Follows the clock: today's Office at the hour. */
    fun selectCurrentOffice(now: LocalTime = LocalTime.now(), today: LocalDate = LocalDate.now()) {
        if (!automaticallySelectsCurrentOffice) return
        val hour = OfficeHour.current(now)
        updateSelectedHour(hour)
        select(LocalDay.currentOfficeDay(today), hour)
    }

    /** Resets Home to the clock, as Synchronize's Automatic does. */
    fun resetToLocalTime() {
        setAutomaticOfficeSelection(true)
        selectCurrentOffice()
    }

    fun select(hour: OfficeHour) {
        updateSelectedHour(hour)
        val day = selectedDay ?: return
        select(day.date, hour)
    }

    /** A day chosen by hand: Home stops following the clock. */
    fun select(day: LocalDay) {
        if (automaticallySelectsCurrentOffice) setAutomaticOfficeSelection(false)
        select(day, selectedHour)
    }

    /** The Office of another day and Hour, as Search opens it. */
    fun selectOffice(day: LocalDay, hour: OfficeHour) {
        if (automaticallySelectsCurrentOffice && day != LocalDay.currentOfficeDay()) setAutomaticOfficeSelection(false)
        updateSelectedHour(hour)
        select(day, hour)
    }

    /** The day a number of days from the one chosen, where the edition serves it. */
    fun availableDay(offsetFromSelected: Int): LocalDay? {
        val repository = repository ?: return null
        val day = selectedDay?.date?.plusDays(offsetFromSelected.toLong()) ?: return null
        return day.takeIf { it in repository.coverage }
    }

    private fun updateSelectedHour(hour: OfficeHour) {
        if (selectedHour == hour) return
        selectedHour = hour
        if (!automaticallySelectsCurrentOffice) preferences.set(Preferences.MANUALLY_SELECTED_HOUR, hour.raw)
    }

    private var selection: Job? = null
    private var selectionKey: Pair<LocalDay, OfficeHour>? = null

    private fun select(day: LocalDay, hour: OfficeHour) {
        val repository = repository ?: return
        if (selectedDay?.date == day && office?.date == day && office?.hour == hour) {
            selection?.cancel()
            selection = null
            selectionKey = null
            isLoading = false
            errorMessage = null
            return
        }
        if (selectionKey == day to hour && selection?.isActive == true) return
        selection?.cancel()
        selectionKey = day to hour
        if (selectedDay?.date != day) office = null
        isLoading = true
        errorMessage = null
        selection = scope.launch {
            try {
                val (resolvedDay, resolvedOffice) = withContext(Dispatchers.IO) {
                    val known = selectedDay?.takeIf { it.date == day }
                    (known ?: repository.day(day)) to repository.office(day, hour)
                }
                selectedDay = resolvedDay
                office = resolvedOffice
                isLoading = false
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // A selection given up may fail as its edition is closed beneath it; its failure is not shown.
                ensureActive()
                if (selectedDay?.date != day) {
                    selectedDay = runCatching { withContext(Dispatchers.IO) { repository.day(day) } }.getOrNull()
                }
                office = null
                errorMessage = error.message
                isLoading = false
            } finally {
                if (selectionKey == day to hour) selectionKey = null
            }
        }
    }

    /**
     * Opens an Hour of the day Home holds in the reader, once its Office is read. A reader opened over the Office
     * Home holds shows that Office.
     */
    fun openOffice(hour: OfficeHour) {
        select(hour)
        val day = selectedDay?.date ?: return
        beginReading(ReaderSession(day, hour = hour))
        open(Route.Office(day, hour))
    }

    /** Opens the Office of a day and Hour found in Search. */
    fun openOffice(day: LocalDay, hour: OfficeHour) {
        selectOffice(day, hour)
        beginReading(ReaderSession(day, hour = hour))
        open(Route.Office(day, hour))
    }

    // MARK: The reader left open

    /**
     * The reader that is open, and where it stands (`ReaderSession`): kept as the iOS app keeps it, so that the app
     * opens again at the page and the passage it was closed on.
     */
    data class ReaderSession(
        val day: LocalDay,
        val hour: OfficeHour? = null,
        val massIndex: Int? = null,
        val scrollIndex: Int = 0,
        val scrollOffset: Int = 0,
    )

    var readerSession: ReaderSession? = readSession()
        private set

    private fun readSession(): ReaderSession? {
        if (!preferences.bool(Preferences.READER_IS_PRESENTED, false)) return null
        if (preferences.string(Preferences.READER_TRADITION) != officeTradition.raw) return null
        val day = preferences.string(Preferences.READER_DAY)?.let(LocalDay::parse) ?: return null
        val hour = preferences.string(Preferences.READER_HOUR)?.let(OfficeHour::fromRaw)
        val massIndex = preferences.int(Preferences.READER_MASS_INDEX)
        if (hour == null && massIndex == null) return null
        return ReaderSession(
            day,
            hour,
            massIndex,
            preferences.int(Preferences.READER_SCROLL_INDEX) ?: 0,
            preferences.int(Preferences.READER_SCROLL_OFFSET) ?: 0,
        )
    }

    /** A newly opened reader begins on its Latin page, at its top. */
    private fun beginReading(session: ReaderSession) {
        turnedPage = ReaderPage.Latin
        readerSession = session
        preferences.set(Preferences.READER_PAGE, ReaderPage.Latin.raw)
        preferences.set(Preferences.READER_IS_PRESENTED, true)
        preferences.set(Preferences.READER_TRADITION, officeTradition.raw)
        preferences.set(Preferences.READER_DAY, session.day.toString())
        preferences.set(Preferences.READER_HOUR, session.hour?.raw)
        preferences.set(Preferences.READER_MASS_INDEX, session.massIndex)
        preferences.set(Preferences.READER_SCROLL_INDEX, 0)
        preferences.set(Preferences.READER_SCROLL_OFFSET, 0)
    }

    /** Where the reader stands, as its page settles. */
    fun updateReaderScroll(index: Int, offset: Int) {
        val session = readerSession ?: return
        readerSession = session.copy(scrollIndex = index, scrollOffset = offset)
        preferences.set(Preferences.READER_SCROLL_INDEX, index)
        preferences.set(Preferences.READER_SCROLL_OFFSET, offset)
    }

    /** Closes the reader, at an Hour or at a Mass, and forgets its place. */
    private fun endReaderSession() {
        readerSession = null
        preferences.remove(
            Preferences.READER_IS_PRESENTED, Preferences.READER_DAY, Preferences.READER_HOUR, Preferences.READER_MASS_INDEX,
            Preferences.READER_TRADITION, Preferences.READER_SCROLL_INDEX, Preferences.READER_SCROLL_OFFSET,
        )
    }

    /** Load the complete replacement before changing the selected tradition; a failure leaves the current one. */
    fun changeOfficeTradition(tradition: OfficeTradition) {
        if (tradition == officeTradition || isChangingTradition) return
        isChangingTradition = true
        traditionErrorMessage = null
        val day = selectedDay?.date ?: LocalDay.currentOfficeDay()
        val hour = selectedHour
        scope.launch {
            try {
                val (replacement, newDay, newOffice) = withContext(Dispatchers.IO) {
                    val loaded = SQLiteContentRepository(editions.office(tradition), tradition)
                    val targetDay = day.coerceIn(loaded.coverage)
                    Triple(loaded, loaded.day(targetDay), loaded.office(targetDay, hour))
                }
                selection?.cancel()
                massLoad?.cancel()
                mass = null
                massListings = emptyList()
                massErrorMessage = null
                isLoadingMass = false
                val previous = repository
                repository = replacement
                officeTradition = tradition
                selectedDay = newDay
                office = newOffice
                errorMessage = null
                isLoading = false
                preferences.set(Preferences.OFFICE_TRADITION, tradition.raw)
                // The pages above Home close only now, so that the Office Home reads on a reader's closing is the new
                // edition's, and nothing is read from the one about to close.
                goHome()
                // Search hit IDs are local to a corpus. Queries themselves remain useful.
                clearRecentHits()
                reloadWidgetTimelines()
                withContext(Dispatchers.IO) { previous?.close() }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                traditionErrorMessage = error.message
            } finally {
                isChangingTradition = false
            }
        }
    }

    // MARK: The Mass

    /** The Masses of the day the Mass is read on: one, or (at Christmas, on All Souls, on Maundy Thursday) several. */
    var massListings by mutableStateOf<List<MassListing>>(emptyList())
        private set
    var mass by mutableStateOf<OfficeDocument?>(null)
        private set
    var isLoadingMass by mutableStateOf(false)
        private set
    var massErrorMessage by mutableStateOf<String?>(null)
        private set

    private var missal: SQLiteMissalRepository? = null
    private var kyriale: KyrialeCatalog? = null
    private val missalLoading = Mutex()

    /**
     * The edition's Missal, read the first time a Mass or a part of the Mass is wanted. Those who ask for it at once
     * (Search as it opens, and its first query) wait for the one reading, rather than each read a Missal of their own
     * and the last close the others'.
     */
    suspend fun loadedMissal(): SQLiteMissalRepository = missalLoading.withLock {
        val tradition = officeTradition
        missal?.takeIf { it.tradition == tradition }?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            // Without the Kyriale, search offers the settings the Missal sings, and nothing else is lost.
            val catalog = kyriale ?: runCatching { KyrialeCatalog(editions.kyriale()) }.getOrNull()?.also { kyriale = it }
            SQLiteMissalRepository(editions.missal(tradition), tradition, catalog)
        }
        val previous = missal
        missal = loaded
        if (previous != null) withContext(Dispatchers.IO) { previous.close() }
        loaded
    }

    /** Opens the Mass of a day in the reader: the first of its Masses, or another the day has. */
    fun openMass(day: LocalDay, index: Int = 0) {
        beginReading(ReaderSession(day, massIndex = index))
        open(Route.Mass(day, index))
        loadMass(day, index)
    }

    /** Shows another of the day's Masses in place of the one open. */
    fun selectMass(day: LocalDay, index: Int) {
        val top = backStack.lastOrNull() as? Route.Mass ?: return
        if (top.index == index) return
        backStack[backStack.lastIndex] = Route.Mass(day, index)
        beginReading(ReaderSession(day, massIndex = index))
        loadMass(day, index)
    }

    private var massLoad: Job? = null

    private fun loadMass(day: LocalDay, index: Int) {
        massLoad?.cancel()
        mass = null
        massErrorMessage = null
        isLoadingMass = true
        massLoad = scope.launch {
            try {
                val missal = loadedMissal()
                val (listings, document) = withContext(Dispatchers.IO) {
                    val listings = missal.masses(day)
                    if (listings.isEmpty()) throw ContentRepositoryException.ContentUnavailable(day, null)
                    val chosen = if (index in listings.indices) index else 0
                    listings to missal.mass(day, chosen)
                }
                massListings = listings
                mass = document
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                massErrorMessage = error.message
            } finally {
                isLoadingMass = false
            }
        }
    }

    // MARK: Search

    /** The days searched for the Offices to come: from today through the end of the following church year. */
    private val usageRange get() = LocalDay.currentOfficeDay().upcomingOfficesRange

    private fun searchRepository(): SQLiteContentRepository =
        repository ?: throw ContentRepositoryException.DatabaseUnavailable("The office corpus has not finished loading.")

    /** The Office's texts and the Mass's parts that answer a query, as one list. */
    suspend fun searchContent(
        query: String,
        language: LiturgicalSearchLanguage,
        category: SearchCategory,
        hour: OfficeHour?,
        massPart: MassPartChoice,
    ): List<LiturgicalSearchHit> {
        val repository = searchRepository()
        val office = if (category.searchesOffice) {
            runInterruptible(Dispatchers.IO) { repository.searchHits(query, language, category.kind, hour, category.requiresScore, 50) }
        } else {
            emptyList()
        }
        // The Mass is of no Hour, and is not found under one. The Missal is a database of its own: where it cannot be
        // read, the Office's results stand without its Masses, and only a search of the Mass alone fails.
        val filter = category.massFilter(massPart)
        val mass = if (hour == null && filter != null) {
            try {
                val missal = loadedMissal()
                runInterruptible(Dispatchers.IO) { missal.searchMassParts(query, language, filter, 50) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!category.searchesOffice) throw error
                emptyList()
            }
        } else {
            emptyList()
        }
        return LiturgicalSearchHit.merged(office, mass)
    }

    /** The Offices, and the Masses, whose titles answer a query, each at its next occurrence. */
    suspend fun searchTitles(query: String, language: LiturgicalSearchLanguage, hour: OfficeHour?): List<LiturgicalTitleResult> {
        val repository = searchRepository()
        val range = usageRange
        val offices = runInterruptible(Dispatchers.IO) { repository.searchOfficeTitles(query, language, hour, range, 50) }
        val masses = if (hour == null) {
            runCatching {
                val missal = loadedMissal()
                runInterruptible(Dispatchers.IO) {
                    val days = repository.officeTitleDays(query, language, LiturgicalTitleResult.massDayHour, range)
                    missal.searchMassTitles(query, language, range, days, 50)
                }
            }.getOrElse { if (it is CancellationException) throw it else emptyList() }
        } else {
            emptyList()
        }
        return LiturgicalTitleResult.merged(offices, masses)
    }

    /** A result's words, its chant settings and where it is next said. */
    suspend fun searchDetail(id: String): LiturgicalSearchResult {
        val range = usageRange
        if (id.startsWith(LiturgicalSearchHit.MASS_PART_ID_PREFIX)) {
            val missal = loadedMissal()
            return runInterruptible(Dispatchers.IO) { missal.massPartDetail(id, range) }
        }
        val repository = searchRepository()
        return runInterruptible(Dispatchers.IO) { repository.searchDetail(id, range) }
    }

    /** Reads the Missal for a search of its parts, as Search opens, so that the first search need not wait for it. */
    suspend fun prepareMassPartSearch() {
        runCatching {
            val missal = loadedMissal()
            withContext(Dispatchers.IO) { missal.prepareMassPartSearch() }
        }
    }

    var recentQueries by mutableStateOf(SearchHistory.queries(preferences))
        private set
    var recentHits by mutableStateOf(SearchHistory.hits(preferences))
        private set

    fun recordRecentQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        recentQueries = (listOf(trimmed) + recentQueries.filter { it != trimmed }).take(8)
        SearchHistory.saveQueries(preferences, recentQueries)
    }

    fun recordRecentlyViewed(hit: LiturgicalSearchHit) {
        recentHits = (listOf(hit) + recentHits.filter { it.id != hit.id }).take(8)
        SearchHistory.saveHits(preferences, recentHits)
    }

    fun clearRecentQueries() {
        recentQueries = emptyList()
        SearchHistory.saveQueries(preferences, recentQueries)
    }

    /** The chant a result of Search is sung to, as its page shows it. */
    var presentedChant by mutableStateOf<ChantScore?>(null)
        private set

    /** Whether the chant presented is a piece the books open with an initial. */
    var presentedChantOpensPiece by mutableStateOf(false)
        private set

    fun presentChant(score: ChantScore, opensPiece: Boolean = false) {
        presentedChant = score
        presentedChantOpensPiece = opensPiece
    }

    fun clearRecentHits() {
        recentHits = emptyList()
        SearchHistory.saveHits(preferences, recentHits)
    }

    companion object {
        const val DEFAULT_NOTATION_SCALE = 1.0
    }
}
