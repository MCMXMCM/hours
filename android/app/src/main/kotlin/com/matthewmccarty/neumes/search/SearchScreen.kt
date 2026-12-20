package com.matthewmccarty.neumes.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.core.LiturgicalSearchHit
import com.matthewmccarty.neumes.core.LiturgicalSearchLanguage
import com.matthewmccarty.neumes.core.ObservanceTitle
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.missal.LiturgicalTitleResult
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.HoursIcons
import com.matthewmccarty.neumes.design.LocalHoursPalette
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.Route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter

private sealed interface SearchPhase {
    data object Idle : SearchPhase
    data class Content(val hits: List<LiturgicalSearchHit>) : SearchPhase
    data class Titles(val results: List<LiturgicalTitleResult>) : SearchPhase
    data class Failed(val message: String) : SearchPhase
}

/**
 * Search (`PrayerSearchView`): feast days, prayers, readings, psalms, hymns, responsories, chants and the parts of the
 * Mass, in Latin or English. The field heads the page; the categories, the Hour (or the part of the Mass) and the
 * language are chips beneath it; before a search, the recent searches and the results recently viewed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen() {
    val model = LocalAppModel.current
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf(LiturgicalSearchLanguage.All) }
    var category by rememberSaveable { mutableStateOf(SearchCategory.All) }
    var hour by rememberSaveable { mutableStateOf<OfficeHour?>(null) }
    var massPart by rememberSaveable { mutableStateOf(MassPartChoice.Any) }
    // The results, and the search that found them, are kept while a result is read: the return finds them as they were,
    // and is not searched again.
    var phase by retain { mutableStateOf<SearchPhase>(SearchPhase.Idle) }
    var searched by retain { mutableStateOf<List<Any?>?>(null) }
    var hasFocused by retain { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val trimmed = query.trim()

    LaunchedEffect(Unit) {
        // The field is ready for typing as Search opens, not again on the return from a result.
        if (!hasFocused) {
            hasFocused = true
            focus.requestFocus()
        }
        model.prepareMassPartSearch()
    }
    LaunchedEffect(trimmed, language, category, hour, massPart) {
        val search = listOf(trimmed, language, category, hour, massPart)
        if (search == searched) return@LaunchedEffect
        if (trimmed.isEmpty()) {
            phase = SearchPhase.Idle
            searched = search
            isSearching = false
            return@LaunchedEffect
        }
        delay(225)
        isSearching = true
        phase = try {
            // The Mass is of no Hour; a part of it is chosen instead.
            val searchHour = if (category == SearchCategory.Mass) null else hour
            if (category == SearchCategory.Titles) {
                SearchPhase.Titles(model.searchTitles(trimmed, language, searchHour))
            } else {
                SearchPhase.Content(model.searchContent(trimmed, language, category, searchHour, if (category == SearchCategory.Mass) massPart else MassPartChoice.Any))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            SearchPhase.Failed(error.message ?: "The search could not be made.")
        }
        searched = search
        isSearching = false
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { model.goBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    },
                    title = {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Search prayers and readings") },
                            singleLine = true,
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Clear") }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                model.recordRecentQuery(trimmed)
                                keyboard?.hide()
                            }),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    },
                )
                if (trimmed.isNotEmpty()) {
                    FilterBar(
                        category = category,
                        onCategory = { category = it },
                        hour = hour,
                        onHour = { hour = it },
                        massPart = massPart,
                        onMassPart = { massPart = it },
                        language = language,
                        onLanguage = { language = it },
                        isSearching = isSearching,
                    )
                }
                HorizontalDivider()
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            when (val shown = phase) {
                SearchPhase.Idle -> RecentContent(onQuery = { query = it })
                is SearchPhase.Failed -> Message("Search unavailable", shown.message)
                is SearchPhase.Content -> if (shown.hits.isEmpty()) {
                    Message("No results", "Nothing was found for “$trimmed”.")
                } else {
                    LazyColumn(Modifier.widthIn(max = 820.dp).fillMaxSize()) {
                        items(shown.hits, key = { it.id }) { hit ->
                            HitRow(hit) {
                                model.recordRecentQuery(trimmed)
                                model.recordRecentlyViewed(hit)
                                model.open(Route.SearchResult(hit.id))
                            }
                        }
                    }
                }
                is SearchPhase.Titles -> if (shown.results.isEmpty()) {
                    Message("No results", "Nothing was found for “$trimmed”.")
                } else {
                    LazyColumn(Modifier.widthIn(max = 820.dp).fillMaxSize()) {
                        items(shown.results) { result ->
                            when (result) {
                                is LiturgicalTitleResult.Office -> OfficeTitleRow(result) {
                                    model.recordRecentQuery(trimmed)
                                    model.openOffice(result.context.date, result.context.hour)
                                }
                                is LiturgicalTitleResult.Mass -> MassTitleRow(result) {
                                    model.recordRecentQuery(trimmed)
                                    model.openMass(result.context.firstDate, result.context.index)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterBar(
    category: SearchCategory,
    onCategory: (SearchCategory) -> Unit,
    hour: OfficeHour?,
    onHour: (OfficeHour?) -> Unit,
    massPart: MassPartChoice,
    onMassPart: (MassPartChoice) -> Unit,
    language: LiturgicalSearchLanguage,
    onLanguage: (LiturgicalSearchLanguage) -> Unit,
    isSearching: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (option in SearchCategory.entries) {
            FilterChip(selected = category == option, onClick = { onCategory(option) }, label = { Text(option.title) })
        }
        if (category == SearchCategory.Mass) {
            // The Mass is of no Hour: its parts are chosen instead.
            MenuChip(massPart.title, active = massPart != MassPartChoice.Any, options = MassPartChoice.entries.map { it.title }) {
                onMassPart(MassPartChoice.entries[it])
            }
        } else {
            MenuChip(hour?.englishTitle ?: "Any Office", active = hour != null, options = listOf("Any Office") + OfficeHour.entries.map { it.englishTitle }) {
                onHour(if (it == 0) null else OfficeHour.entries[it - 1])
            }
        }
        val languageTitles = listOf("Both Languages", "Latin", "English")
        MenuChip(languageTitles[language.ordinal], active = language != LiturgicalSearchLanguage.All, options = languageTitles) {
            onLanguage(LiturgicalSearchLanguage.entries[it])
        }
        if (isSearching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
}

/** A chip that opens a menu of the values it may take. */
@Composable
private fun MenuChip(title: String, active: Boolean, options: List<String>, onChoose: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = active,
            onClick = { open = true },
            label = { Text(title) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(text = { Text(option) }, onClick = {
                    open = false
                    onChoose(index)
                })
            }
        }
    }
}

@Composable
private fun RecentContent(onQuery: (String) -> Unit) {
    val model = LocalAppModel.current
    if (model.recentQueries.isEmpty() && model.recentHits.isEmpty()) {
        Message(
            "Search the Office",
            "Find feast days, prayers, readings, psalms, hymns, responsories, chants, and the parts of the Mass in Latin or English.",
        )
        return
    }
    LazyColumn(Modifier.widthIn(max = 820.dp).fillMaxSize()) {
        if (model.recentQueries.isNotEmpty()) {
            item { HistoryHeader("Recently Searched") { model.clearRecentQueries() } }
            items(model.recentQueries) { recent ->
                ListItem(
                    headlineContent = { Text(recent) },
                    leadingContent = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onQuery(recent) },
                )
            }
        }
        if (model.recentHits.isNotEmpty()) {
            item { HistoryHeader("Recently Viewed") { model.clearRecentHits() } }
            items(model.recentHits, key = { "recent-${it.id}" }) { hit ->
                HitRow(hit) {
                    model.recordRecentlyViewed(hit)
                    model.open(Route.SearchResult(hit.id))
                }
            }
        }
    }
}

@Composable
private fun HistoryHeader(title: String, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = HoursFonts.garamond(24.sp), modifier = Modifier.weight(1f))
        TextButton(onClick = onClear) { Text("Clear") }
    }
}

/** A text found: what it is, whether it is of the Mass or sung, and the words that answer the search. */
@Composable
private fun HitRow(hit: LiturgicalSearchHit, onClick: () -> Unit) {
    val palette = LocalHoursPalette.current
    ListItem(
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(SearchResultPresentation.title(hit), style = HoursFonts.garamond(19.sp))
                if (hit.isOfTheMass) {
                    // Told from the Office's as the Masses among titles are: by the word "Mass", in red.
                    Text("Mass", style = MaterialTheme.typography.labelMedium, color = palette.rubric)
                }
                if (hit.hasScoredRealizations) {
                    Icon(HoursIcons.MusicNote, contentDescription = "Chant settings available", modifier = Modifier.size(16.dp), tint = palette.secondaryInk)
                }
            }
        },
        supportingContent = {
            Text(
                hit.snippet,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontFamily = if (hit.snippetLanguage == LiturgicalSearchLanguage.Latin) HoursFonts.garamond else FontFamily.Default,
                fontSize = if (hit.snippetLanguage == LiturgicalSearchLanguage.Latin) 16.sp else 14.sp,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

private val monthDay = DateTimeFormatter.ofPattern("MMMM d")

@Composable
private fun OfficeTitleRow(result: LiturgicalTitleResult.Office, onClick: () -> Unit) {
    val context = result.context
    ListItem(
        headlineContent = { Text(ObservanceTitle.latin(context.observanceTitleLatin), style = HoursFonts.garamond(19.sp)) },
        supportingContent = {
            Column {
                context.observanceTitleEnglish?.takeIf { it != context.observanceTitleLatin }?.let { Text(ObservanceTitle.english(it)) }
                Text("${context.hour.englishTitle} · ${context.firstDate.toLocalDate().format(monthDay)}", style = MaterialTheme.typography.bodySmall)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** A Mass found by its title, told from the Hours by the word "Mass", red as Home's link to the Mass is. */
@Composable
private fun MassTitleRow(result: LiturgicalTitleResult.Mass, onClick: () -> Unit) {
    val palette = LocalHoursPalette.current
    val mass = result.context
    ListItem(
        headlineContent = { Text(ObservanceTitle.latin(mass.titleLatin), style = HoursFonts.garamond(19.sp)) },
        supportingContent = {
            Column {
                mass.titleEnglish?.takeIf { it != mass.titleLatin }?.let { Text(ObservanceTitle.english(it)) }
                Row {
                    Text("Mass", style = MaterialTheme.typography.bodySmall, color = palette.rubric)
                    Text(" · ${mass.firstDate.toLocalDate().format(monthDay)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun Message(title: String, detail: String) {
    Column(
        Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(40.dp), tint = LocalHoursPalette.current.secondaryInk)
        Text(title, style = HoursFonts.garamond(24.sp), textAlign = TextAlign.Center)
        Text(detail, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = LocalHoursPalette.current.secondaryInk)
    }
}
