package com.matthewmccarty.neumes.guides

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.design.LocalHoursPalette
import com.matthewmccarty.neumes.model.LocalAppModel
import com.matthewmccarty.neumes.model.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.Normalizer

/** A guide to the rubrics of an edition (`RubricsEdition`), as the iOS app's guides are exported. */
data class RubricsEdition(val id: String, val year: String, val subtitle: String, val introduction: String, val topics: List<RubricsTopic>)

data class RubricsTopic(val id: String, val title: String, val summary: String, val rules: List<RubricsRule>) {
    /** Whether every word of a query is found in the topic, its rules or their sources (`RubricsTopic.matches`). */
    fun matches(query: String): Boolean {
        val content = folded((listOf(title, summary) + rules.flatMap { listOf(it.title, it.text) + it.citations.map(RubricsCitation::label) }).joinToString(" "))
        return query.split(Regex("\\s+")).filter { it.isNotEmpty() }.all { content.contains(folded(it)) }
    }

    private fun folded(value: String) = Normalizer.normalize(value, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()
}

data class RubricsRule(val id: String, val title: String, val text: String, val citations: List<RubricsCitation>)

data class RubricsCitation(val label: String, val url: String)

/** The guides, read once from the assets the build exports them to. */
object RubricsGuides {
    @Volatile private var loaded: List<RubricsEdition>? = null

    fun load(context: Context): List<RubricsEdition> = loaded ?: synchronized(this) {
        loaded ?: run {
            val files = context.assets.list("guides").orEmpty().filter { it.startsWith("rubrics-") && it.endsWith(".json") }
            files.map { file ->
                val json = JSONObject(context.assets.open("guides/$file").bufferedReader().use { it.readText() })
                json.getInt("order") to edition(json.getJSONObject("edition"))
            }.sortedBy { it.first }.map { it.second }.also { loaded = it }
        }
    }

    private fun edition(json: JSONObject): RubricsEdition {
        val topics = json.getJSONArray("topics")
        return RubricsEdition(
            id = json.getString("id"),
            year = json.getString("year"),
            subtitle = json.getString("subtitle"),
            introduction = json.getString("introduction"),
            topics = (0 until topics.length()).map { index ->
                val topic = topics.getJSONObject(index)
                val rules = topic.getJSONArray("rules")
                RubricsTopic(
                    id = topic.getString("id"),
                    title = topic.getString("title"),
                    summary = topic.getString("summary"),
                    rules = (0 until rules.length()).map { r ->
                        val rule = rules.getJSONObject(r)
                        val citations = rule.getJSONArray("citations")
                        RubricsRule(
                            id = rule.getString("id"),
                            title = rule.getString("title"),
                            text = rule.getString("text"),
                            citations = (0 until citations.length()).map { c ->
                                val citation = citations.getJSONObject(c)
                                RubricsCitation(citation.getString("label"), citation.getString("url"))
                            },
                        )
                    },
                )
            },
        )
    }
}

@Composable
private fun rememberRubricsGuides(): List<RubricsEdition>? {
    val context = LocalContext.current
    val guides by produceState<List<RubricsEdition>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { RubricsGuides.load(context) }.getOrDefault(emptyList()) }
    }
    return guides
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GuidePage(title: String, content: @Composable (Modifier) -> Unit) {
    val model = LocalAppModel.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = { model.goBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding -> content(Modifier.padding(padding)) }
}

/** The editions whose rubrics may be consulted (`RubricsGuideView`). */
@Composable
fun RubricsScreen() {
    val model = LocalAppModel.current
    val palette = LocalHoursPalette.current
    val guides = rememberRubricsGuides()
    GuidePage("Rubrics") { modifier ->
        LazyColumn(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Rubrics", style = HoursFonts.garamond(34.sp), color = palette.ink)
                    Text("Choose an edition of the Roman Office to consult its principles and sources.", style = HoursFonts.garamond(19.sp), color = palette.ink)
                }
            }
            items(guides.orEmpty(), key = { it.id }) { edition ->
                ListItem(
                    headlineContent = { Text(edition.year, style = HoursFonts.garamond(24.sp)) },
                    supportingContent = { Text(edition.subtitle) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.widthIn(max = 720.dp).clickable { model.open(Route.RubricsEdition(edition.id)) },
                )
            }
            item {
                Text(
                    "Consulting a reference does not change the edition selected for prayer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(24.dp),
                )
            }
        }
    }
}

/** An edition's topics, with a search of them (`RubricsEditionGuideView`). */
@Composable
fun RubricsEditionScreen(id: String) {
    val model = LocalAppModel.current
    val palette = LocalHoursPalette.current
    val edition = rememberRubricsGuides()?.firstOrNull { it.id == id }
    var query by rememberSaveable { mutableStateOf("") }
    GuidePage("${edition?.year ?: ""} Rubrics") { modifier ->
        if (edition == null) return@GuidePage
        val topics = edition.topics.filter { it.matches(query) }
        LazyColumn(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("The Roman Office · ${edition.year}", style = MaterialTheme.typography.labelLarge, color = palette.secondaryInk)
                    Text(edition.introduction, style = HoursFonts.garamond(19.sp, lineHeight = 26.sp), color = palette.ink)
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search rubrics") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            items(topics, key = { it.id }) { topic ->
                ListItem(
                    headlineContent = { Text(topic.title, style = HoursFonts.garamond(20.sp)) },
                    supportingContent = { Text(topic.summary) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.widthIn(max = 720.dp).clickable { model.open(Route.RubricsTopic(edition.id, topic.id)) },
                )
            }
            if (topics.isEmpty()) {
                item { Text("No topics match “$query”.", modifier = Modifier.padding(24.dp), color = palette.secondaryInk) }
            }
        }
    }
}

/** A topic's rules, each with its sources (`RubricsTopicView`). */
@Composable
fun RubricsTopicScreen(editionId: String, topicId: String) {
    val palette = LocalHoursPalette.current
    val context = LocalContext.current
    val edition = rememberRubricsGuides()?.firstOrNull { it.id == editionId }
    val topic = edition?.topics?.firstOrNull { it.id == topicId }
    GuidePage(topic?.title ?: "") { modifier ->
        if (topic == null) return@GuidePage
        LazyColumn(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(topic.title, style = HoursFonts.garamond(32.sp, lineHeight = 36.sp), color = palette.ink)
                    Text("Roman Office · ${edition.year} rubrics", style = MaterialTheme.typography.labelMedium, color = palette.secondaryInk)
                }
            }
            items(topic.rules, key = { it.id }) { rule ->
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(rule.title, style = HoursFonts.garamond(24.sp), color = palette.ink)
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            // Paragraph boundaries are kept, for reading and for TalkBack.
                            for (paragraph in rule.text.split("\n\n")) {
                                Text(paragraph, style = HoursFonts.garamond(19.sp, lineHeight = 26.sp), color = palette.ink)
                            }
                        }
                    }
                    for (citation in rule.citations) {
                        Text(
                            citation.label,
                            style = MaterialTheme.typography.bodyMedium.copy(textDecoration = TextDecoration.Underline),
                            color = palette.rubric,
                            modifier = Modifier.clickable {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, citation.url.toUri()))
                                } catch (_: ActivityNotFoundException) {
                                }
                            },
                        )
                    }
                    HorizontalDivider(Modifier.padding(top = 12.dp))
                }
            }
        }
    }
}
