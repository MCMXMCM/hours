package com.matthewmccarty.neumes.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.app.appearanceIsDark
import com.matthewmccarty.neumes.app.homeHour
import com.matthewmccarty.neumes.core.HomeWheelLayout
import com.matthewmccarty.neumes.core.LiturgicalDay
import com.matthewmccarty.neumes.core.ObservanceTitle
import com.matthewmccarty.neumes.core.OfficeDocument
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.OfficeTradition
import com.matthewmccarty.neumes.design.AmbientSky
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.LocalHoursPalette
import com.matthewmccarty.neumes.model.AppDisplayMode
import com.matthewmccarty.neumes.model.HourSelectionViewMode
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Home (`TodaySidebarView`): the day's rank, title and date under a quiet bar with Search and Settings, the Hours
 * beneath on the Dial or the Wheel, and the sky of the Hour behind them. The heading opens the month's Offices, and a
 * swipe across it turns to the day before or after.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen() {
    val model = LocalAppModel.current
    val palette = LocalHoursPalette.current
    var showsMonth by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(palette.background)) {
        if (model.displayMode == AppDisplayMode.Dynamic) AmbientSky(homeHour(model))
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {},
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    actions = {
                        IconButton(onClick = { model.open(Route.Search) }) {
                            Icon(Icons.Outlined.Search, contentDescription = "Search prayers and readings", tint = palette.ink)
                        }
                        IconButton(onClick = { model.open(Route.Settings) }) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings", tint = palette.ink)
                        }
                    },
                )
            },
        ) { padding ->
            val day = model.selectedDay
            if (day == null) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    val error = model.errorMessage
                    if (error != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("Office unavailable", style = HoursFonts.garamond(24.sp), color = palette.ink)
                            Text(error, textAlign = TextAlign.Center, color = palette.secondaryInk, modifier = Modifier.padding(horizontal = 32.dp))
                            Button(onClick = { model.refreshAfterBecomingActive() }) { Text("Try Again") }
                        }
                    } else {
                        CircularProgressIndicator()
                    }
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                    if (model.hourSelectionView == HourSelectionViewMode.Wheel) {
                        WheelHome(day, model.office, maxWidth, maxHeight, onOpenMonth = { showsMonth = true })
                    } else {
                        val dialHeight = maxOf(SundialLayout.minimumHeight, minOf(maxHeight * 0.62f, maxWidth / 0.74f))
                        Column(Modifier.fillMaxSize()) {
                            DaySwipeRegion(
                                day = day,
                                office = model.office,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                onOpenMonth = { showsMonth = true },
                            )
                            SundialHours(
                                selection = model.selectedHour,
                                followsLocalTime = model.automaticallySelectsCurrentOffice,
                                showsShadow = !appearanceIsDark(model),
                                onSelect = { hour ->
                                    model.setAutomaticOfficeSelection(false)
                                    model.select(hour)
                                },
                                onOpen = { model.openOffice(it) },
                                // At midnight the day turns with the Hour.
                                onClockHourChange = { model.selectCurrentOffice() },
                                modifier = Modifier.fillMaxWidth().height(dialHeight).navigationBarsPadding().padding(bottom = 14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    if (showsMonth) {
        MonthDaysSheet(onDismiss = { showsMonth = false })
    }
}

/**
 * Home with the Wheel (`TodaySidebarView.wheelLayout`): the day at the top, Pray beneath it, and the Wheel's upper half
 * at the foot, its centre sunk beneath the navigation bar. The sky follows the Wheel as it turns.
 */
@Composable
private fun WheelHome(day: LiturgicalDay, office: OfficeDocument?, width: Dp, height: Dp, onOpenMonth: () -> Unit) {
    val model = LocalAppModel.current
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val diameter = HomeWheelLayout.dialDiameter(width.value.toDouble(), height.value.toDouble())
    val dialHeight = HomeWheelLayout.dialVisibleHeight(diameter)
    // The day's room above Pray grows with the size of type (`wheelHeaderRoom`).
    val headerRoom = 240.0 * LocalDensity.current.fontScale
    val layout = HomeWheelLayout(height.value.toDouble(), dialHeight, bottomInset.value.toDouble(), headerRoom)
    DisposableEffect(Unit) {
        onDispose { model.wheelDisplayedHour = null }
    }
    Box(Modifier.fillMaxSize()) {
        HourWheel(
            selection = model.selectedHour,
            followsLocalTime = model.automaticallySelectsCurrentOffice,
            onFollowsLocalTimeChange = { model.setAutomaticOfficeSelection(it) },
            onDisplayedHourChanged = { model.wheelDisplayedHour = it },
            onSelectionSettled = { hour ->
                if (model.automaticallySelectsCurrentOffice) model.selectCurrentOffice() else model.select(hour)
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = bottomInset + layout.dialDrop.dp)
                .requiredSize(diameter.dp, dialHeight.dp),
        )
        DaySwipeRegion(
            day = day,
            office = office,
            modifier = Modifier.fillMaxWidth().height(layout.headerRegionHeight.dp),
            bottomPadding = HomeWheelLayout.HEADER_BOTTOM_PADDING.dp,
            onOpenMonth = onOpenMonth,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .offset(y = (layout.prayButtonCenterY - HomeWheelLayout.PRAY_BUTTON_HEIGHT / 2).dp)
                .height(HomeWheelLayout.PRAY_BUTTON_HEIGHT.dp),
            contentAlignment = Alignment.Center,
        ) {
            PrayButton(model.selectedHour, onOpen = { model.openOffice(it) })
        }
    }
}

/** Pray and the Hour the Wheel has settled on, which opens it (`prayButton`). */
@Composable
private fun PrayButton(hour: OfficeHour, onOpen: (OfficeHour) -> Unit) {
    val palette = LocalHoursPalette.current
    TextButton(
        onClick = { onOpen(hour) },
        contentPadding = PaddingValues(horizontal = 16.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = palette.ink),
        modifier = Modifier.wrapContentHeight(unbounded = true).heightIn(min = HomeWheelLayout.PRAY_BUTTON_HEIGHT.dp),
    ) {
        AnimatedContent(
            targetState = hour,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
            label = "pray",
        ) { shown ->
            Text("Pray ${shown.englishTitle}", style = HoursFonts.garamond(23.sp), maxLines = 1)
        }
        Spacer(Modifier.width(7.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
    }
}

/**
 * The day's heading, which follows a horizontal swipe to the day before or after, and opens the month on a tap. As on
 * iOS (`daySwipeGesture`), the day a swipe turns to is drawn a width away beside the one shown and moves with it, so
 * that one swipe carries both headings.
 */
@Composable
private fun DaySwipeRegion(
    day: LiturgicalDay,
    office: OfficeDocument?,
    modifier: Modifier,
    bottomPadding: Dp = 34.dp,
    onOpenMonth: () -> Unit,
) {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val drag = remember { Animatable(0f) }
    val shownDay by rememberUpdatedState(day)
    // The day beside the one shown while it is dragged: the day after (1) or before (-1).
    var incoming by remember { mutableStateOf<LiturgicalDay?>(null) }
    var incomingOffset by remember { mutableStateOf(0) }
    var turning by remember { mutableStateOf(false) }

    // The days either side, read ahead so that a swipe has the one it turns to at hand.
    val repository = model.repository
    val neighbours by produceState(emptyMap<Int, LiturgicalDay>(), day.date, repository) {
        value = emptyMap()
        if (repository == null) return@produceState
        val dates = listOf(-1, 1).mapNotNull { offset -> model.availableDay(offset)?.let { offset to it } }
        value = withContext(Dispatchers.IO) {
            dates.mapNotNull { (offset, date) -> runCatching { offset to repository.day(date) }.getOrNull() }.toMap()
        }
    }

    fun step(offset: Int) {
        val target = model.availableDay(offset) ?: return
        model.select(target)
        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }

    suspend fun settle() {
        drag.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 224f))
        incoming = null
    }

    suspend fun turn(offset: Int, next: LiturgicalDay, width: Float) {
        turning = true
        incoming = next
        incomingOffset = offset
        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        drag.animateTo(-offset * width, spring(dampingRatio = 0.68f, stiffness = 187f))
        model.select(next.date)
        // The day is read before Home holds it; until then the heading turned to stays where the swipe left it.
        withTimeoutOrNull(2_000) { snapshotFlow { shownDay.date }.first { it == next.date } }
        incoming = null
        drag.snapTo(0f)
        turning = false
    }

    BoxWithConstraints(
        modifier
            .pointerInput(Unit) {
                var distance = 0f
                detectHorizontalDragGestures(
                    onDragStart = { distance = 0f },
                    onDragEnd = {
                        if (!turning) {
                            val width = size.width.toFloat()
                            val threshold = (width * 0.18f).coerceIn(64.dp.toPx(), 112.dp.toPx())
                            val offset = if (distance < 0) 1 else -1
                            val next = neighbours[offset]?.takeIf { abs(distance) >= threshold }
                            scope.launch { if (next != null) turn(offset, next, width) else settle() }
                        }
                    },
                    onDragCancel = { if (!turning) scope.launch { settle() } },
                ) { change, amount ->
                    if (!turning) {
                        change.consume()
                        distance += amount
                        val offset = if (distance < 0) 1 else -1
                        val next = neighbours[offset]
                        incoming = next
                        incomingOffset = offset
                        // Beyond the edition's first or last day the heading only gives a little.
                        val shown = if (next != null) distance else distance * 0.22f
                        scope.launch { drag.snapTo(shown) }
                    }
                }
            }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Next day") { step(1); true },
                    CustomAccessibilityAction("Previous day") { step(-1); true },
                )
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val width = constraints.maxWidth
        val headerLayout = Modifier
            .widthIn(max = 620.dp)
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = bottomPadding)
        DayHeader(
            day = day,
            office = office,
            tradition = model.officeTradition,
            modifier = Modifier
                .offset { IntOffset(drag.value.roundToInt(), 0) }
                .then(headerLayout)
                .clickable(onClickLabel = "Show the Offices of this month", onClick = onOpenMonth)
                .semantics { role = Role.Button },
            onOpenMass = { model.openMass(day.date) },
        )
        incoming?.let { next ->
            DayHeader(
                day = next,
                office = null,
                tradition = model.officeTradition,
                modifier = Modifier
                    .offset { IntOffset(drag.value.roundToInt() + incomingOffset * width, 0) }
                    .then(headerLayout)
                    .clearAndSetSemantics {},
                onOpenMass = {},
            )
        }
    }
}

@Composable
fun DayHeader(
    day: LiturgicalDay,
    office: OfficeDocument?,
    tradition: OfficeTradition,
    modifier: Modifier = Modifier,
    onOpenMass: (() -> Unit)? = null,
) {
    val palette = LocalHoursPalette.current
    val presentation = HomeHeaderPresentation.of(day, office)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (tradition != OfficeTradition.Roman1960 || presentation.rankDisplayName != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                presentation.rankDisplayName?.let {
                    Text(it, style = HoursFonts.garamond(18.sp), color = palette.rubric)
                }
                if (tradition != OfficeTradition.Roman1960) {
                    Text(tradition.title, style = HoursFonts.garamond(13.sp), color = palette.secondaryInk)
                }
            }
        }
        Text(
            presentation.titleLatin,
            style = HoursFonts.garamond(31.sp, lineHeight = 36.sp),
            color = palette.ink,
            textAlign = TextAlign.Center,
        )
        presentation.officeContext?.let {
            Text(it, style = HoursFonts.garamond(16.sp), color = palette.secondaryInk, textAlign = TextAlign.Center)
        }
        Text(
            headerDetail(day),
            style = HoursFonts.garamond(15.sp),
            color = palette.secondaryInk,
            textAlign = TextAlign.Center,
        )
        if (onOpenMass != null) {
            // The Mass of the day shown, which need not be today.
            TextButton(onClick = onOpenMass, modifier = Modifier.height(36.dp)) {
                Text("Mass", style = HoursFonts.garamond(17.sp), color = palette.rubric)
                Spacer(Modifier.width(3.dp))
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = palette.rubric,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

private val headerDateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

/** The civil date, and the day's commemorations after it. */
fun headerDetail(day: LiturgicalDay): String {
    val date = day.date.toLocalDate().format(headerDateFormat)
    if (day.commemorations.isEmpty()) return date
    return "$date · " + day.commemorations.joinToString(" · ") { ObservanceTitle.latin(it.titleLatin) }
}
