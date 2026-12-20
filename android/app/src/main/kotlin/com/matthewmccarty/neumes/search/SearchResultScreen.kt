package com.matthewmccarty.neumes.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.cantor.CantorGuideBar
import com.matthewmccarty.neumes.cantor.LocalCantorGuide
import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.LiturgicalSearchHit
import com.matthewmccarty.neumes.core.LiturgicalSearchResult
import com.matthewmccarty.neumes.core.LiturgicalUsageContext
import com.matthewmccarty.neumes.core.MassUsageContext
import com.matthewmccarty.neumes.core.ObservanceTitle
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.missal.MassPartSearch
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.LocalHoursPalette
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.Route
import com.matthewmccarty.neumes.reader.ScorePreparation
import com.matthewmccarty.neumes.reader.ScorePreparer
import com.matthewmccarty.neumes.reader.readerScoreMetrics
import io.github.mcmxmcm.gabc.compose.GregorianScoreCanvas
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

private sealed interface DetailPhase {
    data object Loading : DetailPhase
    data class Loaded(val result: LiturgicalSearchResult) : DetailPhase
    data class Failed(val message: String) : DetailPhase
}

/**
 * A result of Search (`PrayerSearchDetailView`): its words in Latin and English, the chants it is sung to, and the
 * Offices and Masses that next say it, each opening where it is said.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchResultScreen(id: String) {
    val model = LocalAppModel.current
    val phase by produceState<DetailPhase>(DetailPhase.Loading, id) {
        value = try {
            DetailPhase.Loaded(model.searchDetail(id))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            DetailPhase.Failed(error.message ?: "The result could not be read.")
        }
    }
    val title = (phase as? DetailPhase.Loaded)?.result?.let(SearchResultPresentation::title)
        ?: model.recentHits.firstOrNull { it.id == id }?.let(SearchResultPresentation::title) ?: ""
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = { model.goBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        when (val shown = phase) {
            DetailPhase.Loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is DetailPhase.Failed -> Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(shown.message, color = LocalHoursPalette.current.secondaryInk)
            }
            is DetailPhase.Loaded -> DetailContent(shown.result, padding)
        }
    }
}

private val monthDay = DateTimeFormatter.ofPattern("MMMM d")

@Composable
private fun DetailContent(result: LiturgicalSearchResult, padding: PaddingValues) {
    val model = LocalAppModel.current
    val palette = LocalHoursPalette.current
    val isOfTheMass = result.id.startsWith(LiturgicalSearchHit.MASS_PART_ID_PREFIX)
    // The words of the Ordinary are the same at every Mass: its settings are what is looked for, and come first.
    val leadsWithSettings = result.id.startsWith(MassPartSearch.ORDINARY_ID_PREFIX)
    // The Kyriale numbers its settings itself ("Kyrie IV").
    val settings = remember(result) { ChantSetting.settings(result.scoredRealizations, result.settingNotes, numbered = !isOfTheMass) }
    // The Missal prints every word its chants sing; an Office's text may print only "V/" where its words are sung.
    val latin = remember(result) {
        val sung = if (isOfTheMass) null else result.scoredRealizations.mapNotNull {
            runCatching { ScorePreparer.parse(it).lyricText }.getOrNull()
        }.maxByOrNull { it.length }
        if (sung != null && sung.length > result.latin.length) sung else result.latin
    }
    val usageGroups = remember(result) {
        val byHour = result.contexts.groupBy { it.hour }
        OfficeHour.entries.mapNotNull { hour -> byHour[hour]?.sortedBy { it.date }?.let { hour to it } }
    }

    LazyColumn(
        contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
    ) {
        val openChant: (ChantScore) -> Unit = {
            model.presentChant(it, opensPiece = result.kind.opensPiece)
            model.open(Route.SearchChant(it.id))
        }
        if (leadsWithSettings) settingsSection(settings, openChant)
        item { Heading("Latin") }
        item {
            SelectionContainer {
                Text(latin, style = HoursFonts.garamond(20.sp, lineHeight = 27.sp), color = palette.ink, modifier = Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(horizontal = 20.dp))
            }
        }
        result.english?.let { english ->
            item { Heading("English") }
            item {
                SelectionContainer {
                    Text(english, style = MaterialTheme.typography.bodyLarge, color = palette.ink, modifier = Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(horizontal = 20.dp))
                }
            }
        }
        if (!leadsWithSettings) settingsSection(settings, openChant)
        if (result.massContexts.isNotEmpty()) {
            item { Heading("Used in the Mass") }
            items(result.massContexts) { mass -> MassUsageRow(mass) { model.openMass(mass.firstDate, mass.index) } }
        }
        usageGroups.forEachIndexed { index, (hour, contexts) ->
            item { Heading(if (index == 0) "Used in the Office · ${hour.englishTitle}" else hour.englishTitle) }
            items(contexts) { context -> UsageRow(context) { model.openOffice(context.date, context.hour) } }
        }
    }
}

private fun LazyListScope.settingsSection(settings: List<ChantSetting>, onOpen: (ChantScore) -> Unit) {
    if (settings.isEmpty()) return
    item { Heading("Chant settings") }
    items(settings, key = { "setting-${it.score.id}" }) { setting ->
        ListItem(
            headlineContent = { Text(setting.score.incipit, style = HoursFonts.garamond(18.sp)) },
            supportingContent = {
                Column {
                    Text(setting.label)
                    Text(setting.score.provenance.sourceBook, style = MaterialTheme.typography.bodySmall)
                }
            },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.widthIn(max = 820.dp).clickable { onOpen(setting.score) },
        )
    }
}

@Composable
private fun Heading(title: String) {
    Column(Modifier.widthIn(max = 820.dp).fillMaxWidth()) {
        HorizontalDivider(Modifier.padding(top = 12.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 6.dp))
    }
}

@Composable
private fun UsageRow(context: LiturgicalUsageContext, onClick: () -> Unit) {
    val detail = buildList {
        add(context.firstDate.toLocalDate().format(monthDay))
        if (context.occurrenceCount > 1) add("${context.occurrenceCount} times")
        if (context.settingModes.isNotEmpty()) add(context.settingModes.joinToString(", ") { "Mode $it" })
    }.joinToString(" · ")
    ListItem(
        headlineContent = { Text(ObservanceTitle.latin(context.observanceTitleLatin), style = HoursFonts.garamond(18.sp)) },
        supportingContent = {
            Column {
                context.observanceTitleEnglish?.takeIf { it != context.observanceTitleLatin }?.let { Text(ObservanceTitle.english(it)) }
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
        },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.widthIn(max = 820.dp).clickable(onClick = onClick),
    )
}

@Composable
private fun MassUsageRow(mass: MassUsageContext, onClick: () -> Unit) {
    val detail = (listOfNotNull(mass.label, mass.firstDate.toLocalDate().format(monthDay)) + mass.settings).joinToString(" · ")
    ListItem(
        headlineContent = { Text(ObservanceTitle.latin(mass.titleLatin), style = HoursFonts.garamond(18.sp)) },
        supportingContent = {
            Column {
                mass.titleEnglish?.takeIf { it != mass.titleLatin }?.let { Text(ObservanceTitle.english(it)) }
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
        },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.widthIn(max = 820.dp).clickable(onClick = onClick),
    )
}

/** A chant a result is sung to, drawn whole, a tap on a neume singing it from there (`SearchChantView`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchChantScreen(scoreId: String) {
    val model = LocalAppModel.current
    val guide = LocalCantorGuide.current
    val context = LocalContext.current
    val score = model.presentedChant?.takeIf { it.id == scoreId }
    var showsCantorGuide by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { guide.stop() } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(score?.incipit ?: "", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { model.goBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        if (score == null) return@Scaffold
        Box(Modifier.fillMaxSize().padding(padding)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val width = with(density) { (minOf(maxWidth, 820.dp) - 8.dp).toPx() / density.density }.coerceAtLeast(280f)
                val metrics = readerScoreMetrics(model.notationScale, density.fontScale, density.density)
                val opensPiece = model.presentedChantOpensPiece
                val preparation by produceState<ScorePreparation?>(null, score, width, metrics, opensPiece) {
                    value = withContext(Dispatchers.Default) { ScorePreparer.prepare(context, score, width, metrics, opensPiece) }
                }
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = if (showsCantorGuide) 120.dp else 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (val ready = preparation) {
                        is ScorePreparation.Ready -> GregorianScoreCanvas(
                            ready.score,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                            highlightedEventId = if (showsCantorGuide) guide.currentEventId else null,
                            onTapNeume = { neume ->
                                showsCantorGuide = true
                                guide.play(score, neume.eventIds.firstOrNull())
                            },
                        )
                        is ScorePreparation.Failed -> Text(ready.message, modifier = Modifier.padding(24.dp))
                        null -> CircularProgressIndicator(Modifier.padding(48.dp))
                    }
                    Text(
                        score.provenance.sourceBook,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalHoursPalette.current.secondaryInk,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = showsCantorGuide,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                CantorGuideBar(score, onClose = {
                    guide.stop()
                    showsCantorGuide = false
                })
            }
        }
    }
}
