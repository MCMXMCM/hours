package com.matthewmccarty.neumes.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Star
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.matthewmccarty.neumes.R
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.design.LocalHoursPalette
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalTime

/** About Hours (`AboutSettingsView`): the hours of the day, the two guides, contact and the license. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen() {
    val model = LocalAppModel.current
    val context = LocalContext.current
    fun openLink(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (_: ActivityNotFoundException) {
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = {
                    IconButton(onClick = { model.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    HoursBrand()
                    HourSchedule(Modifier.width(232.dp))
                }
                HorizontalDivider()
                LinkRow(Icons.AutoMirrored.Filled.List, "Guide to Chant", "Learn to read, hear, and sing Gregorian chant") { model.open(Route.ChantGuide) }
                LinkRow(Icons.Outlined.Info, "Rubrics", "The order of the Office, its psalms, and its chant") { model.open(Route.Rubrics) }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionHeader("Contact")
                LinkRow(Icons.Outlined.Home, "Website", "horarum.com/about", external = true) { openLink("https://horarum.com/about") }
                LinkRow(Icons.Outlined.FavoriteBorder, "Contribute", "horarum.com/support", external = true) { openLink("https://horarum.com/support") }
                LinkRow(Icons.Outlined.Email, "Email", "help@horarum.com", external = true) { openLink("mailto:help@horarum.com") }
                LinkRow(Icons.Outlined.Star, "Source Code", "github.com/MCMXMCM/hours", external = true) { openLink("https://github.com/MCMXMCM/hours") }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionHeader("License")
                Text(
                    "Hours is free software, copyright © 2026 Matthew McCarty. You may redistribute and modify it under " +
                        "the terms of the GNU General Public License, version 3 only. It comes with absolutely no warranty.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                Text(
                    "Its chant includes transcriptions from the Nocturnale Romanum, the Vesperale Romanum, and the " +
                        "Antiphonale Romanum, published under the same license, which Hours has modified. Their editable " +
                        "source, and the changes made to them and when, are published with the source code.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                LinkRow(null, "License", "GNU GPL v3") { model.open(Route.License) }
                LinkRow(null, "Notices", "NOTICE.md", external = true) { openLink("https://github.com/MCMXMCM/hours/blob/main/NOTICE.md") }
                LinkRow(null, "Third-party software", "THIRD_PARTY_NOTICES.md", external = true) {
                    openLink("https://github.com/MCMXMCM/hours/blob/main/THIRD_PARTY_NOTICES.md")
                }
            }
        }
    }
}

/** The H of the icon, its clef on the staff, with OURS beside it (`HoursBrandView`). */
@Composable
private fun HoursBrand() {
    val palette = LocalHoursPalette.current
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "Hours" },
    ) {
        Image(
            painterResource(if (palette.isDark) R.drawable.hours_brand_dark else R.drawable.hours_brand),
            contentDescription = null,
            modifier = Modifier.size(width = 104.dp, height = 82.dp),
        )
        Text(
            "OURS",
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Light,
            fontSize = 49.sp,
            letterSpacing = (-2).sp,
            color = palette.ink,
            modifier = Modifier.offset(y = 8.dp),
        )
    }
}

/** The Hours and their customary times, the current one in bold (`AutomaticHourTable`). */
@Composable
private fun HourSchedule(modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            now = LocalTime.now()
        }
    }
    val current = OfficeHour.current(now)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (hour in OfficeHour.entries) {
            val isCurrent = hour == current
            val color = if (isCurrent) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            val weight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
            Row {
                Text(hour.englishTitle, color = color, fontWeight = weight, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(hour.customaryTimeRange, color = color, fontWeight = weight, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector?, title: String, value: String, external: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(value) },
        leadingContent = icon?.let { { Icon(it, contentDescription = null) } },
        trailingContent = {
            if (!external) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** The GNU General Public License, as the app carries it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicenseScreen() {
    val model = LocalAppModel.current
    val context = LocalContext.current
    val text by produceState<String?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("GPL-3.0.txt").bufferedReader().use { it.readText() } }.getOrNull()
        } ?: "The license is at https://www.gnu.org/licenses/gpl-3.0.txt."
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("License") },
                navigationIcon = {
                    IconButton(onClick = { model.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        SelectionContainer(Modifier.padding(padding)) {
            Text(
                text.orEmpty(),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            )
        }
    }
}
