package com.matthewmccarty.neumes.search

import com.matthewmccarty.neumes.core.LiturgicalSearchHit
import com.matthewmccarty.neumes.core.LiturgicalSearchLanguage
import com.matthewmccarty.neumes.core.OfficeSectionKind
import com.matthewmccarty.neumes.model.Preferences
import org.json.JSONArray
import org.json.JSONObject

/** The recent searches and the results recently viewed, kept as the iOS app keeps them, as JSON. */
object SearchHistory {
    private const val QUERIES = "search.recentQueries"
    private const val HITS = "search.recentHits"

    fun queries(preferences: Preferences): List<String> = runCatching {
        val array = JSONArray(preferences.string(QUERIES) ?: "[]")
        (0 until array.length()).map { array.getString(it) }
    }.getOrDefault(emptyList())

    fun saveQueries(preferences: Preferences, queries: List<String>) = preferences.set(QUERIES, JSONArray(queries).toString())

    fun hits(preferences: Preferences): List<LiturgicalSearchHit> = runCatching {
        val array = JSONArray(preferences.string(HITS) ?: "[]")
        (0 until array.length()).mapNotNull { index ->
            val item = array.getJSONObject(index)
            LiturgicalSearchHit(
                id = item.getString("id"),
                kind = OfficeSectionKind.fromRaw(item.getString("kind")) ?: return@mapNotNull null,
                titleLatin = item.getString("titleLatin"),
                titleEnglish = item.optString("titleEnglish").takeIf { item.has("titleEnglish") && !item.isNull("titleEnglish") },
                snippet = item.getString("snippet"),
                snippetLanguage = LiturgicalSearchLanguage.fromRaw(item.getString("snippetLanguage")) ?: LiturgicalSearchLanguage.All,
                hasScoredRealizations = item.optBoolean("hasScoredRealizations"),
                rank = if (item.has("rank") && !item.isNull("rank")) item.getInt("rank") else null,
            )
        }
    }.getOrDefault(emptyList())

    fun saveHits(preferences: Preferences, hits: List<LiturgicalSearchHit>) {
        val array = JSONArray()
        for (hit in hits) {
            array.put(
                JSONObject()
                    .put("id", hit.id)
                    .put("kind", hit.kind.raw)
                    .put("titleLatin", hit.titleLatin)
                    .put("titleEnglish", hit.titleEnglish ?: JSONObject.NULL)
                    .put("snippet", hit.snippet)
                    .put("snippetLanguage", hit.snippetLanguage.raw)
                    .put("hasScoredRealizations", hit.hasScoredRealizations)
                    .put("rank", hit.rank ?: JSONObject.NULL),
            )
        }
        preferences.set(HITS, array.toString())
    }
}
