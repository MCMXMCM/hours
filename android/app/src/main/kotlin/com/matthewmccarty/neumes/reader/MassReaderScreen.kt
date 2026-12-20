package com.matthewmccarty.neumes.reader

import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.ReaderPage
import com.matthewmccarty.neumes.model.Route

/**
 * The Mass of a day (`MassReaderView`), in the reader. A day of several Masses has a tab for each beneath the bar, by
 * the name that tells them apart ("Ad Missam in nocte").
 */
@Composable
fun MassReaderScreen(route: Route.Mass) {
    val model = LocalAppModel.current
    val mass = model.mass?.takeIf { it.date == route.date }
    val listings = model.massListings
    ReaderScreen(
        document = mass,
        // A Mass takes the light of the Hour chosen on Home.
        skyHour = model.selectedHour,
        isLoading = model.isLoadingMass,
        errorMessage = if (mass == null) model.massErrorMessage else null,
        subBar = if (listings.size > 1 && mass != null) {
            {
                PrimaryScrollableTabRow(selectedTabIndex = route.index.coerceIn(listings.indices)) {
                    for (listing in listings) {
                        val isEnglishPage = model.readerPage == ReaderPage.English
                        val tabTitle = if (isEnglishPage) {
                            listing.labelEnglish ?: listing.label ?: listing.titleEnglish ?: listing.titleLatin
                        } else {
                            listing.label ?: listing.titleLatin
                        }
                        Tab(
                            selected = listing.index == route.index,
                            onClick = { model.selectMass(route.date, listing.index) },
                            text = { Text(tabTitle) },
                        )
                    }
                }
            }
        } else {
            null
        },
    )
}
