package com.matthewmccarty.neumes.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.cantor.CantorGuideBar
import com.matthewmccarty.neumes.cantor.LocalCantorGuide
import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.OfficeDocument
import com.matthewmccarty.neumes.core.ObservanceTitle
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.OfficeTradition
import com.matthewmccarty.neumes.core.reader.OfficeReaderPresentation
import com.matthewmccarty.neumes.design.AmbientSky
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.HoursIcons
import com.matthewmccarty.neumes.design.LocalHoursPalette
import com.matthewmccarty.neumes.design.skyBackground
import com.matthewmccarty.neumes.model.AppDisplayMode
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.ReaderLanguage
import com.matthewmccarty.neumes.model.ReaderPage
import com.matthewmccarty.neumes.model.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The reader of an Hour of the day Home holds. */
@Composable
fun OfficeReaderScreen(route: Route.Office) {
    val model = LocalAppModel.current
    val office = model.office?.takeIf { it.date == route.date && it.hour == route.hour && !it.isMass }
    ReaderScreen(
        document = office,
        skyHour = route.hour,
        isLoading = office == null && model.isLoading,
        errorMessage = if (office == null) model.errorMessage else null,
    )
}

/**
 * The reader of an Office or a Mass (`OfficeReaderView`). Where it shows both languages, the Latin and the English are
 * each a page of their own, under tabs beneath the bar, turned by a tab or a swipe; else it shows the one page of the
 * language chosen. The bar holds the document's contents and its options.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    document: OfficeDocument?,
    skyHour: OfficeHour,
    isLoading: Boolean,
    errorMessage: String?,
    titleOverride: String? = null,
    subBar: (@Composable () -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null,
) {
    val model = LocalAppModel.current
    val palette = LocalHoursPalette.current
    val scope = rememberCoroutineScope()
    val isBoth = model.readerLanguage == ReaderLanguage.Both
    val pager = rememberPagerState(initialPage = model.readerPage.ordinal) { 2 }
    var showsContents by rememberSaveable { mutableStateOf(false) }
    var showsOptions by rememberSaveable { mutableStateOf(false) }
    val listStates = mapOf(ReaderPage.Latin to rememberLazyListState(), ReaderPage.English to rememberLazyListState())
    // The page reopens where it was left, as the app does after it has been closed with a reader open. The reader may
    // open before its document is read, so the place is taken once it is (and taken again by each page once the scores
    // about it are engraved), and the page's own place is recorded only after: else the top of the page still loading
    // would be kept in its stead.
    val place = remember { model.readerSession?.let { it.scrollIndex to it.scrollOffset } }
    val restoredPlace = place?.takeIf { it != 0 to 0 }
    var isPlaceRestored by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(document != null) {
        if (document == null || isPlaceRestored) return@LaunchedEffect
        place?.let { (index, offset) -> listStates.values.forEach { it.requestScrollToItem(index, offset) } }
        isPlaceRestored = true
    }
    val presentations = remember(document?.id) { mutableMapOf<ReaderPage, OfficeReaderPresentation>() }

    // The cantor guide: the score it sings, and the section that holds it, whose neume being sung is lit.
    val guide = LocalCantorGuide.current
    var cantorScore by remember(document?.id) { mutableStateOf<ChantScore?>(null) }
    var cantorSectionId by remember(document?.id) { mutableStateOf<String?>(null) }
    fun closeCantorGuide() {
        guide.stop()
        cantorScore = null
        cantorSectionId = null
    }
    val cantor = CantorState(
        sectionId = cantorSectionId,
        currentEventId = guide.currentEventId,
        onTap = { sectionId, score, eventId ->
            cantorScore = score
            cantorSectionId = sectionId
            guide.prepare(score)
            guide.play(score, eventId)
        },
    )
    DisposableEffect(Unit) { onDispose { guide.stop() } }
    // What lays the page out anew closes the guide, whose score may no longer stand where it did.
    val arrangement = listOf(model.isPriestOrDeaconPresent, model.usesCompactPsalmody, model.showsMassOrdinary, model.showsScores, model.readerPage)
    val arranged = remember { arrayOf(arrangement) }
    LaunchedEffect(arrangement) {
        if (arrangement != arranged[0]) {
            arranged[0] = arrangement
            closeCantorGuide()
        }
    }

    // The pager and the page the model holds follow one another.
    LaunchedEffect(isBoth, model.readerPage) {
        if (isBoth && pager.currentPage != model.readerPage.ordinal) pager.scrollToPage(model.readerPage.ordinal)
    }
    LaunchedEffect(pager, isBoth) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
            if (isBoth) model.turnReaderPage(ReaderPage.entries[page])
        }
    }

    val page = model.readerPage
    LaunchedEffect(page, document?.id, isPlaceRestored) {
        if (!isPlaceRestored) return@LaunchedEffect
        val state = listStates.getValue(page)
        snapshotFlow { state.isScrollInProgress }.distinctUntilChanged().collect { scrolling ->
            if (!scrolling) model.updateReaderScroll(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        }
    }
    val ground = if (model.displayMode == AppDisplayMode.Dynamic) skyBackground(skyHour) else palette.background
    // The bar, and the Latin and English tabs beneath it, let the sky show through until the page has gone up beneath
    // them, however it went: by the reader's hand, by the cantor guide following its neume, or to the place a reading
    // was left at. Then they take the ground.
    val shownList = listStates.getValue(page)
    val overlapped by remember(shownList) {
        derivedStateOf { shownList.firstVisibleItemIndex > 0 || shownList.firstVisibleItemScrollOffset > 0 }
    }
    val barColor by animateColorAsState(if (overlapped) ground else Color.Transparent, label = "reader bar")

    Box(Modifier.fillMaxSize().background(palette.background)) {
        if (model.displayMode == AppDisplayMode.Dynamic) AmbientSky(skyHour)
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Text(
                                titleOverride ?: document?.let { readerTitle(it, page) } ?: "",
                                style = HoursFonts.garamond(22.sp),
                                maxLines = 1,
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { model.goBack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        },
                        actions = {
                            if (document != null) {
                                IconButton(onClick = { showsContents = true }) {
                                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Contents")
                                }
                                IconButton(onClick = { showsOptions = true }) {
                                    Icon(HoursIcons.Tune, contentDescription = "Prayer options")
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = barColor),
                    )
                    subBar?.invoke()
                    if (isBoth && document != null) {
                        PrimaryTabRow(selectedTabIndex = pager.currentPage, containerColor = barColor) {
                            for (shown in ReaderPage.entries) {
                                Tab(
                                    selected = pager.currentPage == shown.ordinal,
                                    onClick = { scope.launch { pager.animateScrollToPage(shown.ordinal) } },
                                    text = { Text(shown.title) },
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            when {
                document != null -> {
                    if (isBoth) {
                        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
                            val shown = ReaderPage.entries[index]
                            ReaderPageContent(document, shown, listStates.getValue(shown), restoredPlace, padding, presentations, cantor, extraContent)
                        }
                    } else {
                        ReaderPageContent(document, page, listStates.getValue(page), restoredPlace, padding, presentations, cantor, extraContent)
                    }
                }
                errorMessage != null -> Unavailable(errorMessage, Modifier.padding(padding))
                else -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    if (isLoading) CircularProgressIndicator()
                }
            }
        }
        val sung = cantorScore
        AnimatedVisibility(
            visible = sung != null && page == ReaderPage.Latin,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (sung != null) CantorGuideBar(sung, onClose = ::closeCantorGuide)
        }
    }

    if (showsContents && document != null) {
        val entries = presentations[page]?.outlineEntries.orEmpty()
        ContentsSheet(entries, onDismiss = { showsContents = false }) { entry ->
            showsContents = false
            val sections = presentations[page]?.sections.orEmpty()
            val index = sections.indexOfFirst { it.id == entry.id }
            if (index >= 0) scope.launch { listStates.getValue(page).animateScrollToItem(index + 1) }
        }
    }
    if (showsOptions && document != null) {
        PrayerOptionsSheet(isMass = document.isMass, onDismiss = { showsOptions = false })
    }
}

/** What the reader's pages know of the cantor guide: where it sings, the note sung, and how to start it from a neume. */
private class CantorState(
    val sectionId: String?,
    val currentEventId: String?,
    val onTap: (sectionId: String, score: ChantScore, eventId: String) -> Unit,
)

/** The bar's title: the Hour's, in the language of the page, or the Mass's. */
private fun readerTitle(document: OfficeDocument, page: ReaderPage): String = when {
    document.isMass -> if (page == ReaderPage.Latin) "Missa" else "Holy Mass"
    page == ReaderPage.Latin -> document.hour.latinTitle
    else -> document.hour.englishTitle
}

/**
 * A page of the reader: its header and its sections as the reader arranges them, each score laid out before the page
 * is shown, so that nothing moves beneath the reader's eye.
 */
@Composable
private fun ReaderPageContent(
    document: OfficeDocument,
    page: ReaderPage,
    listState: LazyListState,
    restoredPlace: Pair<Int, Int>?,
    padding: PaddingValues,
    presentations: MutableMap<ReaderPage, OfficeReaderPresentation>,
    cantor: CantorState,
    extraContent: (@Composable () -> Unit)?,
) {
    val model = LocalAppModel.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val isLatin = page == ReaderPage.Latin
    val showsScores = isLatin && model.showsChant
    val isPriestOrDeaconPresent = if (document.isMass) false else model.isPriestOrDeaconPresent
    val compact = model.usesCompactPsalmody
    val ordinary = model.showsMassOrdinary

    val presentation by produceState<OfficeReaderPresentation?>(null, document.id, compact, ordinary, showsScores) {
        value = withContext(Dispatchers.Default) {
            OfficeReaderPresentation.prepare(document, compact, ordinary, showsScores)
        }.also { presentations[page] = it }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columnWidth = minOf(maxWidth, 820.dp)
        // A phone has little width to spare, so a staff runs to within 4dp of the page's edge, and the engraver's own
        // margin of 8dp; the reader's text keeps its wider margins.
        val scoreWidth = with(density) { (columnWidth - 8.dp).toPx() / density.density }
        val metrics = readerScoreMetrics(model.notationScale, density.fontScale, density.density)
        val prepared = presentation
        // The page is shown as soon as it is arranged, and its scores are engraved as it is read: those about the
        // place the page opens at first, a few at a time, each standing in its place until then at about its height.
        val readyScores = remember(prepared, scoreWidth, metrics) { mutableStateMapOf<String, ScorePreparation>() }
        // A place reopened at is taken before the scores about it are engraved, at their heights as they stand in;
        // once they are, it is taken again, unless the reader has moved the page meanwhile.
        var isPlaceSettled by rememberSaveable { mutableStateOf(restoredPlace == null) }
        LaunchedEffect(listState, isPlaceSettled) {
            if (isPlaceSettled) return@LaunchedEffect
            listState.interactionSource.interactions.first { it is DragInteraction.Start }
            isPlaceSettled = true
        }
        LaunchedEffect(prepared, scoreWidth, metrics, showsScores) {
            if (!showsScores) return@LaunchedEffect
            val shown = prepared ?: return@LaunchedEffect
            val start = (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
            val positions = shown.sections.withIndex().mapNotNull { (index, section) -> section.chant?.let { index to it } }
                .distinctBy { it.second.id }
            val pieces = shown.sections.filter { it.kind.opensPiece }.mapNotNull { it.chant?.id }.toSet()
            val ordered = positions.filter { it.first >= start } + positions.filter { it.first < start }.reversed()
            for (batch in ordered.map { it.second }.chunked(4)) {
                val done = withContext(Dispatchers.Default) {
                    batch.map { score ->
                        async { score.id to ScorePreparer.prepare(context, score, scoreWidth, metrics, opensPiece = score.id in pieces) }
                    }.awaitAll()
                }
                for ((id, preparation) in done) readyScores[id] = preparation
                if (!isPlaceSettled) {
                    restoredPlace?.let { (index, offset) -> listState.requestScrollToItem(index, offset) }
                    isPlaceSettled = true
                }
            }
        }
        if (prepared == null) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                if (showsScores) {
                    Text("Preparing chant notation…", style = HoursFonts.garamond(20.sp), color = LocalHoursPalette.current.secondaryInk)
                }
            }
        } else {
            val sections = prepared.sections
            val scope = rememberCoroutineScope()
            var viewport by remember { mutableStateOf(0f to 0f) }
            val barRoom = with(density) { 130.dp.toPx() }
            val topRoom = with(density) { padding.calculateTopPadding().toPx() + 24.dp.toPx() }
            // The neume being sung is kept in view above the guide's bar, brought to the middle of what is left.
            val follow: (Float, Float) -> Unit = { top, bottom ->
                val visibleTop = viewport.first + topRoom
                val visibleBottom = viewport.second - barRoom
                if (visibleBottom > visibleTop && (top < visibleTop || bottom > visibleBottom)) {
                    scope.launch { listState.animateScrollBy((top + bottom) / 2 - (visibleTop + visibleBottom) / 2) }
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 100.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize().onGloballyPositioned {
                    val top = it.positionInRoot().y
                    viewport = top to top + it.size.height
                },
            ) {
                item(key = "header") {
                    ReaderHeader(document, page, Modifier.widthIn(max = 820.dp))
                }
                itemsIndexed(sections, key = { _, section -> section.id }) { index, section ->
                    OfficeSectionView(
                        section = section,
                        isMass = document.isMass,
                        isFollowedByContinuation = index + 1 < sections.size && sections[index + 1].title.isEmpty(),
                        showsLatin = isLatin,
                        showsChant = model.showsChant,
                        usesCompactPsalmody = compact,
                        isPriestOrDeaconPresent = isPriestOrDeaconPresent,
                        contentScale = model.notationScale.toFloat(),
                        scorePreparation = section.chant?.let { readyScores[it.id] },
                        onTapNeume = { score, eventId ->
                            cantor.onTap(section.id, score, eventId)
                        },
                        modifier = Modifier.widthIn(max = 820.dp).fillMaxWidth(),
                        highlightedEventId = if (isLatin && section.id == cantor.sectionId) cantor.currentEventId else null,
                        onActiveNeume = if (isLatin && section.id == cantor.sectionId) follow else null,
                    )
                }
                if (extraContent != null) item(key = "extra") { extraContent() }
            }
        }
    }
}

/** The rank, the Office's title and its observance (`OfficeReaderHeader`). */
@Composable
private fun ReaderHeader(document: OfficeDocument, page: ReaderPage, modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val palette = LocalHoursPalette.current
    val scale = model.notationScale.toFloat()
    val isLatin = page == ReaderPage.Latin
    val observanceLatin = ObservanceTitle.latin(document.observance?.titleLatin ?: document.contextLabel)
    val observanceEnglish = document.observance?.titleEnglish?.let(ObservanceTitle::english)
    Column(
        modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 38.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val rank = document.observance?.rankLabel
            ?: model.selectedDay?.takeIf { !document.isMass || it.date == document.date }?.rankLabel
            ?: document.englishName
        Text(rank, style = HoursFonts.garamond((18 * scale).sp), color = palette.rubric, textAlign = TextAlign.Center)
        if (model.officeTradition != OfficeTradition.Roman1960) {
            Text(model.officeTradition.title, style = HoursFonts.garamond(13.sp), color = palette.secondaryInk)
        }
        // The Hour's name and its day's, in red as a breviary prints them.
        Text(
            if (isLatin) document.titleLatin else document.titleEnglish?.takeIf { it.isNotEmpty() } ?: document.titleLatin,
            style = HoursFonts.garamond((43 * scale).sp, FontWeight.SemiBold, lineHeight = (44 * scale).sp),
            color = palette.rubric,
            textAlign = TextAlign.Center,
        )
        Text(
            if (isLatin) observanceLatin else observanceEnglish ?: observanceLatin,
            style = HoursFonts.garamond((19 * scale).sp),
            color = palette.rubric,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Unavailable(message: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Office unavailable", style = HoursFonts.garamond(24.sp))
        Text(message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = LocalHoursPalette.current.secondaryInk)
    }
}
