package com.matthewmccarty.neumes.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matthewmccarty.neumes.core.reader.OfficeReaderOutlineEntry
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.LocalHoursPalette
import com.matthewmccarty.neumes.model.AppModel
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.ReaderLanguage
import io.github.mcmxmcm.gabc.layout.GregorianLayoutMetrics
import kotlin.math.roundToInt

/** The document's parts, to jump to (`OfficeSectionsSheet`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(entries: List<OfficeReaderOutlineEntry>, onDismiss: () -> Unit, onSelect: (OfficeReaderOutlineEntry) -> Unit) {
    val palette = LocalHoursPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Contents",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
        )
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxWidth()) {
            items(entries, key = { it.id }) { entry ->
                Text(
                    entry.title,
                    style = HoursFonts.garamond(21.sp),
                    color = palette.ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(onClickLabel = "Jump to ${entry.title}") { onSelect(entry) }
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                )
            }
        }
    }
}

/**
 * Prayer options (`PrayerOptionsView`): who is present, the languages and the chant, compact psalmody, the Mass's
 * Ordinary, and the reader's size.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrayerOptionsSheet(isMass: Boolean, onDismiss: () -> Unit) {
    val model = LocalAppModel.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Prayer options", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

            if (!isMass) {
                OptionsHeader("Celebration")
                SwitchRow("Priest or deacon present", null, model.isPriestOrDeaconPresent, model::updatePriestOrDeaconPresent)
            }

            OptionsHeader("Display")
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Text", style = MaterialTheme.typography.bodyLarge)
                LanguageChoice(model)
            }
            // The English alone has no chant to show.
            if (model.showsLatin) {
                SwitchRow("Show chant", null, model.showsChant, model::updateShowsChant)
            }
            if (isMass) {
                SwitchRow(
                    "Show Ordinary",
                    "Off, the Mass shows only its propers: the parts proper to the day.",
                    model.showsMassOrdinary,
                    model::updateShowsMassOrdinary,
                )
            }
            if (!isMass && model.showsScores) {
                SwitchRow(
                    "Compact psalmody",
                    "Show notation for the first verse, followed by pointed text for the remaining verses.",
                    model.usesCompactPsalmody,
                    model::updateCompactPsalmody,
                )
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Reader size", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("${(model.notationScale * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val range = GregorianLayoutMetrics.notationScaleRange
                Slider(
                    value = model.notationScale.toFloat(),
                    onValueChange = { model.updateNotationScale((it * 10).roundToInt() / 10.0) },
                    valueRange = range.start.toFloat()..range.endInclusive.toFloat(),
                    steps = ((range.endInclusive - range.start) * 10).roundToInt() - 1,
                    colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
                    modifier = Modifier.semantics { contentDescription = "Reader size" },
                )
                TextButton(
                    onClick = { model.updateNotationScale(AppModel.DEFAULT_NOTATION_SCALE) },
                    enabled = model.notationScale != AppModel.DEFAULT_NOTATION_SCALE,
                ) { Text("Reset reader size") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageChoice(model: AppModel) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val languages = ReaderLanguage.entries
        languages.forEachIndexed { index, language ->
            SegmentedButton(
                selected = model.readerLanguage == language,
                onClick = { model.updateReaderLanguage(language) },
                shape = SegmentedButtonDefaults.itemShape(index, languages.size),
            ) { Text(language.title) }
        }
    }
}

@Composable
private fun OptionsHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
    )
}
