package com.matthewmccarty.neumes.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.matthewmccarty.neumes.core.LocalDay
import com.matthewmccarty.neumes.core.OfficeTradition
import com.matthewmccarty.neumes.core.SundialTimeMath
import com.matthewmccarty.neumes.model.AppDisplayMode
import com.matthewmccarty.neumes.model.HourSelectionViewMode
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.Route

/**
 * Settings (`HomeSettingsView`): Synchronize, Display, Appearance and Rubrics, with About. On Android they are a page of their
 * own under a collapsing bar, each a row of the kind Android's own settings use.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val model = LocalAppModel.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { model.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { model.open(Route.About) }) {
                        Icon(Icons.Outlined.Info, contentDescription = "About Hours")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                SectionHeader("Synchronize")
                val isAtLocalTime = model.automaticallySelectsCurrentOffice &&
                    model.selectedDay?.date == LocalDay.currentOfficeDay()
                ListItem(
                    headlineContent = { Text("Follow the current hour") },
                    supportingContent = {
                        Text(
                            if (isAtLocalTime) "Displaying the current canonical hour for your device’s current time."
                            else "Turn on to synchronize and automatically keep the current hour displayed.",
                        )
                    },
                    trailingContent = { Switch(checked = isAtLocalTime, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.toggleable(isAtLocalTime, role = Role.Switch) { on ->
                        if (on) model.resetToLocalTime() else model.setAutomaticOfficeSelection(false)
                    },
                )

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionHeader("Display")
                Column(Modifier.selectableGroup()) {
                    for (view in HourSelectionViewMode.entries) {
                        val subtitle = when (view) {
                            HourSelectionViewMode.SunDial -> "The Hours in a column, and the sundial’s shadow at the hour."
                            HourSelectionViewMode.Wheel -> "The Hours on a wheel that turns with the day."
                        }
                        ChoiceRow(view.title, subtitle, selected = model.hourSelectionView == view) { model.updateHourSelectionView(view) }
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionHeader("Appearance")
                Column(Modifier.selectableGroup()) {
                    val systemIsDark = isSystemInDarkTheme()
                    for (mode in AppDisplayMode.entries) {
                        val subtitle = when (mode) {
                            AppDisplayMode.Dynamic -> {
                                val dark = SundialTimeMath.prefersDarkAppearance(model.selectedHour)
                                "Follows the canonical hours: ${if (dark) "dark for night Hours" else "light for day Hours"}."
                            }
                            AppDisplayMode.System -> "Follows your device’s appearance, now ${if (systemIsDark) "dark" else "light"}."
                        }
                        ChoiceRow(mode.title, subtitle, selected = model.displayMode == mode) { model.updateDisplayMode(mode) }
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionHeader("Rubrics", Modifier.weight(1f))
                    if (model.isChangingTradition) {
                        CircularProgressIndicator(Modifier.padding(end = 24.dp).size(20.dp), strokeWidth = 2.dp)
                    }
                }
                Column(Modifier.selectableGroup()) {
                    for (tradition in OfficeTradition.entries.reversed()) {
                        val note = if (tradition == OfficeTradition.Roman1960) tradition.description else
                            tradition.description + "\n\nSource edition: Latin and English from Divinum Officium. Chant is " +
                                "included where it can be matched to the text; some passages are text-only. Independent " +
                                "liturgical and musical review is pending."
                        ChoiceRow(
                            tradition.title,
                            note,
                            selected = model.officeTradition == tradition,
                            enabled = !model.isChangingTradition,
                        ) { model.changeOfficeTradition(tradition) }
                    }
                }
                model.traditionErrorMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 24.dp))
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                ListItem(
                    headlineContent = { Text("About Hours") },
                    supportingContent = { Text("The hours, the guides, contact and license") },
                    leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(role = Role.Button) { model.open(Route.About) },
                )
            }
        }
    }
}

@Composable
internal fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun ChoiceRow(title: String, subtitle: String, selected: Boolean, enabled: Boolean = true, onSelect: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
    )
}
