package com.matthewmccarty.neumes.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.retain.retainRetainedValuesStoreRegistry
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.SundialTimeMath
import com.matthewmccarty.neumes.guides.ChantGuideScreen
import com.matthewmccarty.neumes.guides.ChantLessonScreen
import com.matthewmccarty.neumes.guides.RubricsEditionScreen
import com.matthewmccarty.neumes.guides.RubricsScreen
import com.matthewmccarty.neumes.guides.RubricsTopicScreen
import com.matthewmccarty.neumes.home.HomeScreen
import com.matthewmccarty.neumes.model.AppDisplayMode
import com.matthewmccarty.neumes.model.AppModel
import com.matthewmccarty.neumes.model.HourSelectionViewMode
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.Route
import com.matthewmccarty.neumes.reader.MassReaderScreen
import com.matthewmccarty.neumes.reader.OfficeReaderScreen
import com.matthewmccarty.neumes.search.SearchChantScreen
import com.matthewmccarty.neumes.search.SearchResultScreen
import com.matthewmccarty.neumes.search.SearchScreen
import com.matthewmccarty.neumes.settings.AboutScreen
import com.matthewmccarty.neumes.settings.LicenseScreen
import com.matthewmccarty.neumes.settings.SettingsScreen

/**
 * The app's pages (RootView on iOS): Home, and above it the reader of an Hour or a Mass, Search, Settings and its
 * pages. They come and go as Android's pages do, with the system's back gesture.
 */
@Composable
fun HoursApp() {
    val model = LocalAppModel.current
    NavDisplay(
        backStack = model.backStack.toList(),
        onBack = { model.goBack() },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberRetainedValuesNavEntryDecorator()),
        entryProvider = { route: Route ->
            when (route) {
                Route.Home -> NavEntry(route) { HomeScreen() }
                is Route.Office -> NavEntry(route) { OfficeReaderScreen(route) }
                is Route.Mass -> NavEntry(route) { MassReaderScreen(route) }
                Route.Settings -> NavEntry(route) { SettingsScreen() }
                Route.About -> NavEntry(route) { AboutScreen() }
                Route.License -> NavEntry(route) { LicenseScreen() }
                Route.Search -> NavEntry(route) { SearchScreen() }
                is Route.SearchResult -> NavEntry(route) { SearchResultScreen(route.id) }
                is Route.SearchChant -> NavEntry(route) { SearchChantScreen(route.scoreId) }
                Route.ChantGuide -> NavEntry(route) { ChantGuideScreen() }
                is Route.ChantLesson -> NavEntry(route) { ChantLessonScreen(route.sectionId) }
                Route.Rubrics -> NavEntry(route) { RubricsScreen() }
                is Route.RubricsEdition -> NavEntry(route) { RubricsEditionScreen(route.id) }
                is Route.RubricsTopic -> NavEntry(route) { RubricsTopicScreen(route.editionId, route.topicId) }
            }
        },
    )
}

/**
 * Keeps what a page [retain]s while another page covers it, as a page beneath another stays whole on iOS, and forgets it
 * once the page is closed: Search keeps its results while a result is read.
 */
@Composable
private fun rememberRetainedValuesNavEntryDecorator(): NavEntryDecorator<Route> {
    val registry = retainRetainedValuesStoreRegistry()
    return remember(registry) {
        NavEntryDecorator(onPop = { contentKey -> registry.clearChild(contentKey) }) { entry ->
            registry.LocalRetainedValuesStoreProvider(entry.contentKey) { entry.Content() }
        }
    }
}

/**
 * The Hour whose light the app takes (`RootView.appearanceHour`): the Hour read, where a reader is open, the Hour
 * chosen on Home under a Mass, or else the Hour Home shows.
 */
fun appearanceHour(model: AppModel): OfficeHour =
    when (val top = model.backStack.lastOrNull { it is Route.Office || it is Route.Mass }) {
        is Route.Office -> top.hour
        is Route.Mass -> model.selectedHour
        else -> homeHour(model)
    }

/** The Hour Home shows: the Hour chosen, or, with the Wheel, the Hour it has turned to before it settles. */
fun homeHour(model: AppModel): OfficeHour =
    model.wheelDisplayedHour?.takeIf { model.hourSelectionView == HourSelectionViewMode.Wheel } ?: model.selectedHour

/** Whether the app is dark: under the Dynamic appearance, for the night Hours; else as the system is. */
@Composable
fun appearanceIsDark(model: AppModel): Boolean {
    val system = isSystemInDarkTheme()
    return when (model.displayMode) {
        AppDisplayMode.Dynamic -> SundialTimeMath.prefersDarkAppearance(appearanceHour(model))
        AppDisplayMode.System -> system
    }
}
