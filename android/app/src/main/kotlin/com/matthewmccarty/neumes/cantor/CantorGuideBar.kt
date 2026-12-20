package com.matthewmccarty.neumes.cantor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.cantor.CantorGuideTitle
import com.matthewmccarty.neumes.core.cantor.ChantRegister
import com.matthewmccarty.neumes.core.cantor.ScholaPitch
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.HoursIcons
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The cantor guide, floating over the foot of the page while a chant is sung (`PlaybackControlsView`): what is being
 * sung, play and pause, and close. How it sings (its tempo, pitch, register, and sound, and whether it repeats a phrase)
 * is seldom changed, so those wait in a sheet behind the options button. Drawn down, or closed, the guide stops.
 *
 * [offersPhraseLoop] is false where there is no phrase to repeat, as in the Guide to Chant's short examples.
 */
@Composable
fun CantorGuideBar(score: ChantScore, onClose: () -> Unit, modifier: Modifier = Modifier, offersPhraseLoop: Boolean = true) {
    val guide = LocalCantorGuide.current
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val title = remember(score) { CantorGuideTitle.text(score) }
    var showsOptions by remember { mutableStateOf(false) }

    // A change of pace, or of repeating, is heard at once.
    val settings = guide.tempo to guide.loopsPhrase
    val heard = remember { arrayOf(settings) }
    LaunchedEffect(settings) {
        if (settings != heard[0]) {
            heard[0] = settings
            guide.restartIfPlaying(score)
        }
    }

    Surface(
        modifier = modifier
            .navigationBarsPadding()
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 8.dp)
            .offset { IntOffset(0, drag.value.roundToInt()) }
            .pointerInput(Unit) {
                // Drawn down far enough, or flicked, the guide closes; let go short of that, it settles back. The flick
                // is measured by the drag's own travel, since the bar, and so the touch within it, moves with the finger.
                val velocity = VelocityTracker()
                var travelled = 0f
                detectVerticalDragGestures(
                    onDragStart = {
                        velocity.resetTracking()
                        travelled = 0f
                    },
                    onDragEnd = {
                        // Where a flick would carry it, as iOS predicts a drag's end.
                        val carried = drag.value + velocity.calculateVelocity().y * 0.2f
                        if (drag.value > 84.dp.toPx() || carried > 150.dp.toPx()) onClose() else scope.launch { drag.animateTo(0f, tween(300)) }
                    },
                    onDragCancel = { scope.launch { drag.animateTo(0f, tween(300)) } },
                ) { change, amount ->
                    change.consume()
                    travelled += amount
                    velocity.addPosition(change.uptimeMillis, Offset(0f, travelled))
                    scope.launch { drag.snapTo((drag.value + amount).coerceAtLeast(0f)) }
                }
            },
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    title,
                    style = HoursFonts.garamond(19.sp, weight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = "Cantor guide, $title"
                        // A screen reader closes it from here, as iOS's escape gesture closes it.
                        dismiss("Close the cantor guide") {
                            onClose()
                            true
                        }
                    },
                )
                IconButton(onClick = { showsOptions = true }) {
                    Icon(HoursIcons.Tune, contentDescription = "Cantor guide options")
                }
                FilledIconButton(onClick = { guide.toggle(score) }) {
                    Icon(
                        if (guide.isPlaying) HoursIcons.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (guide.isPlaying) "Pause cantor guide" else "Play cantor guide",
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Close cantor guide",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            guide.errorMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
    }

    if (showsOptions) CantorGuideOptions(guide, offersPhraseLoop) { showsOptions = false }
}

/** How the cantor guide sings, in a sheet over the page: its tempo, its pitch, register, and sound, and whether it repeats a phrase. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CantorGuideOptions(guide: ChantPlaybackController, offersPhraseLoop: Boolean, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Text(
                "Cantor guide options",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            )

            Header("Tempo")
            Tempo(guide)
            Footer("A slower tempo helps in learning a new melody.")

            Header("Voice")
            Choice("Schola pitch", guide.scholaPitch.displayName, ScholaPitch.entries.map { it.displayName }) { guide.scholaPitch = ScholaPitch.entries[it] }
            Choice("Register", guide.chantRegister.displayName, ChantRegister.entries.map { it.displayName }) { guide.chantRegister = ChantRegister.entries[it] }
            Choice("Sound", guide.guideSound.displayName, guide.availableSounds.map { it.displayName }) { guide.guideSound = guide.availableSounds[it] }
            Footer("Each chant is sung as it is written, its do at the selected schola pitch and register.")

            if (offersPhraseLoop) {
                ListItem(
                    headlineContent = { Text("Loop phrase") },
                    leadingContent = { Icon(HoursIcons.Repeat, contentDescription = null) },
                    trailingContent = { Switch(checked = guide.loopsPhrase, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.padding(top = 8.dp).toggleable(guide.loopsPhrase, role = Role.Switch) { guide.loopsPhrase = it }.padding(horizontal = 8.dp),
                )
                Footer("Repeats the phrase the guide starts from until it is paused.")
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun Footer(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )
}

/** The pace: from 65% to 145%, a twentieth at a time. */
@Composable
private fun Tempo(guide: ChantPlaybackController) {
    val percent = (guide.tempo * 100).roundToInt()
    Row(Modifier.padding(start = 24.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(HoursIcons.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 16.dp))
        Slider(
            value = guide.tempo.toFloat(),
            onValueChange = { guide.tempo = (Math.round(it * 20) / 20.0).coerceIn(0.65, 1.45) },
            valueRange = 0.65f..1.45f,
            steps = 15,
            colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
            modifier = Modifier.weight(1f).semantics {
                contentDescription = "Tempo"
                stateDescription = "$percent percent"
            },
        )
        Text(
            "$percent%",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp).padding(start = 12.dp),
        )
    }
}

/** One of a few values: its name, the value as it stands, and the others in a menu beneath it. */
@Composable
private fun Choice(label: String, current: String, names: List<String>, onChoose: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = {
            Box {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(current, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                DropdownMenu(open, onDismissRequest = { open = false }) {
                    names.forEachIndexed { index, name ->
                        DropdownMenuItem(
                            text = { Text(name) },
                            onClick = {
                                open = false
                                onChoose(index)
                            },
                            leadingIcon = { Box(Modifier.size(24.dp)) { if (name == current) Icon(Icons.Filled.Check, contentDescription = null) } },
                            modifier = Modifier.semantics { selected = name == current },
                        )
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .clickable(role = Role.DropdownList) { open = true }
            .semantics { stateDescription = current }
            .padding(horizontal = 8.dp),
    )
}
