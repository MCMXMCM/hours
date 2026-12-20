package com.matthewmccarty.neumes.guides

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.cantor.CantorGuideBar
import com.matthewmccarty.neumes.cantor.LocalCantorGuide
import com.matthewmccarty.neumes.core.guide.ChantGuideAnnotation
import com.matthewmccarty.neumes.core.guide.ChantGuideBlock
import com.matthewmccarty.neumes.core.guide.ChantGuideDocument
import com.matthewmccarty.neumes.core.guide.ChantGuideExample
import com.matthewmccarty.neumes.core.guide.ChantGuideFormulaNote
import com.matthewmccarty.neumes.core.guide.ChantGuideSolfege
import com.matthewmccarty.neumes.core.guide.ChantGuideVariant
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.HoursIcons
import com.matthewmccarty.neumes.design.LocalHoursPalette
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.Route
import com.matthewmccarty.neumes.reader.ScorePreparation
import com.matthewmccarty.neumes.reader.ScorePreparer
import io.github.mcmxmcm.gabc.compose.GregorianScoreCanvas
import io.github.mcmxmcm.gabc.compose.lyricScale
import io.github.mcmxmcm.gabc.layout.GregorianLayoutMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The Guide to Chant, read once from the assets. */
object ChantGuide {
    @Volatile private var loaded: ChantGuideDocument? = null

    fun load(context: Context): ChantGuideDocument = loaded ?: synchronized(this) {
        loaded ?: ChantGuideDocument.decode(context.assets.open("chant-guide.json").use { it.readBytes() }).also { loaded = it }
    }
}

@Composable
private fun rememberChantGuide(): ChantGuideDocument? {
    val context = LocalContext.current
    val document by produceState<ChantGuideDocument?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { ChantGuide.load(context) }.getOrNull() }
    }
    return document
}

/**
 * The Guide to Chant (`ChantGuideView`): its introduction and its lessons, and the glossary, whose terms open the
 * lesson that teaches them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChantGuideScreen() {
    val model = LocalAppModel.current
    val palette = LocalHoursPalette.current
    val document = rememberChantGuide()
    var showsGlossary by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Guide to Chant") },
                navigationIcon = { IconButton(onClick = { model.goBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { TextButton(onClick = { showsGlossary = true }, enabled = document != null) { Text("Glossary") } },
            )
        },
    ) { padding ->
        if (document == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(document.title, style = HoursFonts.garamond(32.sp, lineHeight = 36.sp), color = palette.ink)
                    Text(document.introduction, style = HoursFonts.garamond(19.sp, lineHeight = 26.sp), color = palette.ink)
                }
            }
            items(document.sections, key = { it.id }) { section ->
                ListItem(
                    headlineContent = { Text(section.title, style = HoursFonts.garamond(20.sp)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.widthIn(max = 760.dp).clickable(onClickLabel = "Open this lesson") { model.open(Route.ChantLesson(section.id)) },
                )
            }
        }
    }
    if (showsGlossary && document != null) {
        ModalBottomSheet(onDismissRequest = { showsGlossary = false }) {
            Text("Chant glossary", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            LazyColumn {
                items(document.glossary, key = { it.term }) { term ->
                    ListItem(
                        headlineContent = { Text(term.term) },
                        supportingContent = { Text(term.definition) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            showsGlossary = false
                            model.open(Route.ChantLesson(term.sectionID))
                        },
                    )
                }
            }
        }
    }
}

/**
 * A lesson (`ChantGuideLessonView`): its prose, its pronunciation notes, and its examples, each drawn, sung from any
 * neume or note by note, compared in its versions, and explored with its annotations. The cantor guide's bar comes
 * up beneath the example being sung.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChantLessonScreen(sectionId: String) {
    val model = LocalAppModel.current
    val guide = LocalCantorGuide.current
    val palette = LocalHoursPalette.current
    val document = rememberChantGuide()
    val section = document?.sections?.firstOrNull { it.id == sectionId }
    // Each example's version shown; the staff positions open on the clef of the fourth line, as on iOS.
    val versions = remember { mutableStateMapOf("clef-staff-positions" to "guide-clef-staff-positions-c4") }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showsBar by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        guide.stop()
        onDispose { guide.stop() }
    }
    fun variantOf(example: ChantGuideExample): ChantGuideVariant =
        example.variants.firstOrNull { it.id == versions[example.id] } ?: example.variants[0]
    fun select(example: ChantGuideExample) {
        selectedId = example.id
        showsBar = true
        guide.prepare(variantOf(example).score)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(section?.title ?: "", maxLines = 1) },
                navigationIcon = { IconButton(onClick = { model.goBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        if (document == null || section == null) return@Scaffold
        Box(Modifier.fillMaxSize().padding(padding)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                // An example's staff runs past the lesson's margins to within 4dp of the page's edge, as in the reader.
                val width = with(density) { (minOf(maxWidth, 760.dp) - 8.dp).toPx() / density.density }.coerceAtLeast(160f)
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = if (showsBar) 120.dp else 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item {
                        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(section.title, style = HoursFonts.garamond(32.sp, lineHeight = 36.sp), color = palette.ink)
                            Text("Liber Usualis · ${section.source}", style = MaterialTheme.typography.labelMedium, color = palette.secondaryInk)
                        }
                    }
                    items(section.blocks, key = { it.id }) { block ->
                        Box(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                            when (block.kind) {
                                ChantGuideBlock.Kind.Prose -> Prose(block)
                                ChantGuideBlock.Kind.Pronunciation -> Pronunciation(block)
                                ChantGuideBlock.Kind.Example -> block.exampleID?.let(document::example)?.let { example ->
                                    ExampleCard(
                                        example = example,
                                        variant = variantOf(example),
                                        width = width,
                                        isSelected = selectedId == example.id,
                                        onVariant = { id ->
                                            guide.stop()
                                            versions[example.id] = id
                                            select(example)
                                        },
                                        onPlay = { eventId ->
                                            select(example)
                                            guide.play(variantOf(example).score, eventId)
                                        },
                                        onPlayNote = { eventId ->
                                            select(example)
                                            guide.playNote(variantOf(example).score, eventId)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val example = selectedId?.let(document::example)
            AnimatedVisibility(
                visible = showsBar && example != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                if (example != null) {
                    CantorGuideBar(variantOf(example).score, offersPhraseLoop = false, onClose = {
                        guide.stop()
                        showsBar = false
                    })
                }
            }
        }
    }
}

@Composable
private fun Prose(block: ChantGuideBlock) {
    val palette = LocalHoursPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        block.title?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = palette.ink) }
        SelectionContainer {
            Text(block.text.orEmpty(), style = HoursFonts.garamond(19.sp, lineHeight = 27.sp), color = palette.ink)
        }
    }
}

/** A note on pronunciation, opened beneath its title. */
@Composable
private fun Pronunciation(block: ChantGuideBlock) {
    val palette = LocalHoursPalette.current
    var open by rememberSaveable(block.id) { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(block.title ?: "Pronunciation", style = MaterialTheme.typography.titleMedium, color = palette.ink)
                Text(block.text.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = palette.secondaryInk)
            }
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = if (open) "Collapse" else "Expand", tint = palette.rubric)
        }
        AnimatedVisibility(open) {
            Text(block.detail.orEmpty(), style = HoursFonts.garamond(19.sp, lineHeight = 26.sp), color = palette.ink, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** An example (`ChantGuideExampleView`): its title and play, its versions, its staff, and its notation to explore. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ExampleCard(
    example: ChantGuideExample,
    variant: ChantGuideVariant,
    width: Float,
    isSelected: Boolean,
    onVariant: (String) -> Unit,
    onPlay: (String?) -> Unit,
    onPlayNote: (String) -> Unit,
) {
    val guide = LocalCantorGuide.current
    val palette = LocalHoursPalette.current
    val context = LocalContext.current
    val density = LocalDensity.current
    var explores by rememberSaveable(example.id) { mutableStateOf(false) }
    var selectedAnnotation by remember(variant.id) { mutableStateOf<ChantGuideAnnotation?>(null) }
    var selectedEventId by remember(variant.id) { mutableStateOf<String?>(null) }
    val isPlaying = isSelected && guide.isPlaying
    // The notes grow with the text, and the words are set at the text size: the layout scales the lyrics by the
    // notation's scale, which would otherwise square it.
    val lyricScale = GregorianLayoutMetrics.lyricScale(density.fontScale)
    val notationScale = lyricScale.coerceIn(1.0, GregorianLayoutMetrics.MAXIMUM_NOTATION_SCALE)
    val metrics = GregorianLayoutMetrics(
        notationScale = notationScale,
        lyricScale = lyricScale / notationScale,
        displayScale = density.density.toDouble(),
    )
    val preparation by produceState<ScorePreparation?>(null, variant.id, width) {
        value = withContext(Dispatchers.Default) { ScorePreparer.prepare(context, variant.score, width, metrics) }
    }
    // Staff positions are shown from the top down, without changing the first version, which gives the pitch.
    val choices = if (example.id == "clef-staff-positions") example.variants.reversed() else example.variants

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HorizontalDivider(color = palette.rubric.copy(alpha = 0.35f))
        Row(verticalAlignment = Alignment.Top) {
            Text(example.title, style = HoursFonts.garamond(21.sp, lineHeight = 26.sp), color = palette.ink, modifier = Modifier.weight(1f))
            FilledTonalIconButton(onClick = { if (isPlaying) guide.stop() else onPlay(null) }) {
                Icon(if (isPlaying) HoursIcons.Pause else Icons.Filled.PlayArrow, contentDescription = "${if (isPlaying) "Pause" else "Play"} ${example.title}")
            }
        }
        if (example.caption != variant.explanation) {
            Text(example.caption, style = MaterialTheme.typography.bodyMedium, color = palette.secondaryInk)
        }
        if (example.variants.size > 1) {
            if (example.id == "modal-formulas") Text("Rest On", style = MaterialTheme.typography.labelLarge)
            if (example.variants.size <= 3) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    choices.forEachIndexed { index, choice ->
                        SegmentedButton(
                            selected = choice.id == variant.id,
                            onClick = { onVariant(choice.id) },
                            shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                        ) { Text(tabTitle(example, choice), maxLines = 1) }
                    }
                }
            } else {
                VariantMenu(choices, variant, example, onVariant)
            }
        }
        variant.formula?.let { FormulaView(it) }
        Box(Modifier.fillMaxWidth().padding(top = if (explores) 20.dp else 0.dp)) {
            when (val ready = preparation) {
                is ScorePreparation.Ready -> {
                    val layout = ready.score.layout
                    val selectedIds = selectedAnnotation?.eventIDs ?: listOfNotNull(selectedEventId)
                    Box(Modifier.fillMaxWidth().wrapContentWidth(unbounded = true)) {
                        GregorianScoreCanvas(
                            ready.score,
                            highlightedEventId = if (isSelected && guide.preparedScoreId == variant.score.id) guide.currentEventId else null,
                            onTapNeume = { neume -> onPlay(neume.eventIds.firstOrNull()) },
                        )
                        if (explores && selectedIds.isNotEmpty()) {
                            val accent = palette.todayAccent
                            Canvas(Modifier.size(layout.size.width.dp, layout.size.height.dp)) {
                                val placements = layout.events.filter { it.eventId in selectedIds }
                                val d = density.density
                                for (placement in placements) {
                                    val f = placement.frame
                                    drawRoundRect(
                                        accent,
                                        topLeft = Offset((f.left - 3) * d, (f.top - 3) * d),
                                        size = Size((f.width + 6) * d, (f.height + 6) * d),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(3 * d),
                                        style = Stroke(1.5f * d),
                                    )
                                }
                                // Brackets split at the system breaks; annotation geometry never enters the timeline.
                                for (staff in layout.staffs) {
                                    val onLine = placements.filter { it.lineIndex == staff.index }
                                    if (onLine.size < 2) continue
                                    val left = onLine.minOf { it.frame.left }
                                    val right = onLine.maxOf { it.frame.right }
                                    val y = minOf(staff.frame.top - 9, onLine.minOf { it.frame.top } - 9)
                                    val path = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(left * d, (y + 4) * d)
                                        lineTo(left * d, y * d)
                                        lineTo(right * d, y * d)
                                        lineTo(right * d, (y + 4) * d)
                                    }
                                    drawPath(path, accent, style = Stroke(1.5f * d))
                                }
                            }
                        }
                    }
                }
                is ScorePreparation.Failed -> Text(ready.message, color = palette.secondaryInk)
                null -> Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
        Text(variant.explanation, style = HoursFonts.garamond(19.sp, lineHeight = 26.sp), color = palette.ink)
        Row(Modifier.fillMaxWidth().clickable { explores = !explores }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Explore notation", style = MaterialTheme.typography.labelLarge, color = palette.rubric, modifier = Modifier.weight(1f))
            Icon(if (explores) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = palette.rubric)
        }
        AnimatedVisibility(explores) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Singing order · select a note to hear it and locate it on the staff", style = MaterialTheme.typography.bodySmall, color = palette.secondaryInk)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    variant.score.timeline.events.forEachIndexed { index, event ->
                        val name = ChantGuideSolfege.name(event, variant.score)
                        val chosen = selectedEventId == event.id
                        Column(
                            Modifier
                                .width(62.dp)
                                .background(if (chosen) palette.todayAccent.copy(alpha = 0.16f) else palette.ink.copy(alpha = 0.07f), RoundedCornerShape(8.dp))
                                .clickable {
                                    selectedEventId = event.id
                                    selectedAnnotation = null
                                    onPlayNote(event.id)
                                }
                                .padding(vertical = 6.dp)
                                .semantics { contentDescription = "Note ${index + 1}, $name, ${event.syllable}" },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("${index + 1}", style = MaterialTheme.typography.labelSmall, color = palette.secondaryInk)
                            Text(name, style = MaterialTheme.typography.labelLarge, color = palette.ink)
                        }
                    }
                }
                for (annotation in variant.annotations) {
                    val open = selectedAnnotation?.id == annotation.id
                    OutlinedButton(onClick = {
                        selectedAnnotation = if (open) null else annotation
                        selectedEventId = null
                    }) { Text(annotation.label) }
                    if (open) Text(annotation.explanation, style = MaterialTheme.typography.bodyMedium, color = palette.ink)
                }
            }
        }
        Text(example.source, style = MaterialTheme.typography.bodySmall, color = palette.secondaryInk)
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun VariantMenu(choices: List<ChantGuideVariant>, variant: ChantGuideVariant, example: ChantGuideExample, onVariant: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(tabTitle(example, variant))
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for (choice in choices) {
                DropdownMenuItem(text = { Text(choice.title) }, onClick = {
                    open = false
                    onVariant(choice.id)
                })
            }
        }
    }
}

private fun tabTitle(example: ChantGuideExample, choice: ChantGuideVariant): String {
    if (example.id == "modal-formulas" && choice.title.startsWith("Rest on ")) return choice.title.removePrefix("Rest on ")
    if (example.id == "clef-staff-positions") {
        when (choice.score.timeline.events.firstOrNull()?.clef?.line) {
            4 -> return "Fourth line"
            3 -> return "Third line"
            2 -> return "Second line"
        }
    }
    return choice.title
}

/** A formula's notes on a staff, the optional ones hollow (`ChantGuideFormulaView`). */
@Composable
private fun FormulaView(notes: List<ChantGuideFormulaNote>) {
    val palette = LocalHoursPalette.current
    val measurer: TextMeasurer = rememberTextMeasurer()
    val label = TextStyle(fontSize = 11.sp, color = palette.ink)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Formula · hollow notes are used only when needed", style = MaterialTheme.typography.bodySmall, color = palette.secondaryInk)
        Canvas(
            Modifier.fillMaxWidth().height(96.dp).semantics {
                contentDescription = notes.joinToString("; ") { it.label + if (it.optional) ", additional note" else "" }
            },
        ) {
            val d = density
            for (line in 0 until 4) {
                val y = (18 + line * 12) * d
                drawLine(palette.secondaryInk, Offset(8 * d, y), Offset(size.width - 8 * d, y), strokeWidth = 0.8f * d)
            }
            notes.forEachIndexed { index, note ->
                val x = 20 * d + index * (size.width - 40 * d) / maxOf(1, notes.size - 1)
                val top = (50 - note.step * 6) * d
                if (note.optional) {
                    drawRect(palette.ink, Offset(x - 4 * d, top), Size(8 * d, 8 * d), style = Stroke(1.5f * d))
                } else {
                    drawRect(palette.ink, Offset(x - 4 * d, top), Size(8 * d, 8 * d))
                }
                val text = measurer.measure(note.label, label)
                drawText(text, topLeft = Offset(x - text.size.width / 2f, 72 * d))
            }
        }
    }
}
