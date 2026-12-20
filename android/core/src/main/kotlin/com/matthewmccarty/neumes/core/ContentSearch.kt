package com.matthewmccarty.neumes.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.WeakHashMap

// The Office's search (`SQLiteContentRepository`'s search on iOS, in ContentRepository.swift): its texts by the
// full-text index, the Offices by their titles, and where each text is said.
//
// On iOS the bundled edition is read through temporary views that SQLite functions expand into the standalone tables.
// Android's drivers register no functions, so these queries read the packed tables and join in Kotlin what a view
// joined by a function: a text's recipes, a recipe's sections, a payload's shared values. They block, as the
// repository's methods do, and give what iOS gives. Each checks for interruption, so that a coroutine running one in
// `runInterruptible` is cancelled as a cancelled task is on iOS.

/** The most results a page of search holds. */
private const val PAGE_LIMIT = 50

/**
 * The texts whose words hold the query's, by how nearly each answers it as a phrase (`searchPhraseRank`), then by the
 * index's rank: of the given kind, said at the given Hour, or sung, where these are asked. Several resources that
 * print one passage are one result, the one with notation preferred. A list of results has no day in view, so the
 * Martyrology names no Moon or year.
 */
fun SQLiteContentRepository.searchHits(
    query: String,
    language: LiturgicalSearchLanguage = LiturgicalSearchLanguage.All,
    kind: OfficeSectionKind? = null,
    hour: OfficeHour? = null,
    requiresScore: Boolean = false,
    limit: Int = PAGE_LIMIT,
): List<LiturgicalSearchHit> {
    checkInterrupted()
    val match = ContentSearch.ftsQuery(query, language)
    if (match.isEmpty()) return emptyList()
    val cappedLimit = limit.coerceIn(1, PAGE_LIMIT)
    return read {
        // Several resources can print one passage; they are collapsed after ranking. Widen the candidate set only
        // when that leaves the page short.
        var candidateLimit = minOf(cappedLimit * 5, 250)
        var hits: List<LiturgicalSearchHit>
        do {
            val (ranked, exhausted) = rankedHits(match, query, language, kind, hour, requiresScore, candidateLimit)
            hits = ContentSearch.deduplicatedSearchHits(ranked, cappedLimit)
            val done = hits.size >= cappedLimit || exhausted || candidateLimit >= 2_000
            candidateLimit = minOf(candidateLimit * 4, 2_000)
        } while (!done)
        hits
    }
}

/**
 * A text that search found, with its chants and where it is said within the range, each Office once at its first
 * occurrence there. The Martyrology names the Moon and the year of the day after the Prime at which it is read: here
 * the first within the range asked.
 */
fun SQLiteContentRepository.searchDetail(id: String, usageRange: ClosedRange<LocalDay>? = null): LiturgicalSearchResult {
    checkInterrupted()
    return read {
        val (textID, payload) = prepare("SELECT id, payload FROM text_resources WHERE stable_key = ? LIMIT 1").use {
            it.bindText(1, id)
            if (!it.step() || it.isNull(1)) throw ContentRepositoryException.InvalidContent("Search resource $id is missing.")
            it.getLong(0) to it.getBlob(1)
        }
        val stored = StoredTextResource.of(
            expand(payload) as? JsonObject ?: throw ContentRepositoryException.InvalidContent("A text resource is not an object."),
        )
        val scores = textScores(textID)
        checkInterrupted()
        val contexts = textContexts(textID, usageRange)
        checkInterrupted()
        val proclaimedDay = if (usageRange == null) {
            null
        } else {
            contexts.filter { it.hour == OfficeHour.Prime }.minOfOrNull { it.firstDate }?.plusDays(1)
        }
        val resource = stored.proclaiming(proclaimedDay)
        LiturgicalSearchResult(
            id = id,
            kind = resource.kind,
            titleLatin = resource.title,
            titleEnglish = resource.titleEnglish,
            rubricLatin = resource.rubric,
            rubricEnglish = resource.rubricEnglish,
            latin = resource.latin,
            english = resource.english,
            scoredRealizations = scores,
            contexts = contexts,
        )
    }
}

/** The search's hits with each one's detail (the protocol's default `search` on iOS). */
fun SQLiteContentRepository.search(
    query: String,
    language: LiturgicalSearchLanguage = LiturgicalSearchLanguage.All,
    kind: OfficeSectionKind? = null,
    limit: Int = PAGE_LIMIT,
): List<LiturgicalSearchResult> = searchHits(query, language, kind, limit = limit).map {
    checkInterrupted()
    searchDetail(it.id)
}

/**
 * The Offices whose titles hold every word of the query, at an Hour or at each, within the range: each title once at
 * an Hour, named and dated as its first occurrence is. Usages are gathered from each stored range in turn and dated as
 * the range is served, so that they are grouped by the dates prayed.
 */
fun SQLiteContentRepository.searchOfficeTitles(
    query: String,
    language: LiturgicalSearchLanguage = LiturgicalSearchLanguage.All,
    hour: OfficeHour? = null,
    usageRange: ClosedRange<LocalDay>? = null,
    limit: Int = PAGE_LIMIT,
): List<LiturgicalUsageContext> {
    if (!SearchStrings.hasLetterOrNumber(query)) return emptyList()
    checkInterrupted()
    val contexts = read {
        val contexts = ArrayList<LiturgicalUsageContext>()
        for (segment in usageSegments(usageRange)) officeTitleContexts(query, language, hour, segment, contexts)
        contexts
    }
    return ContentSearch.groupedUsageContexts(contexts).take(limit.coerceIn(1, PAGE_LIMIT))
}

/**
 * The days, dated as they are prayed, on which the Office of an Hour bears a title the query matches. By these the
 * Masses of a day are found under the day's title.
 */
fun SQLiteContentRepository.officeTitleDays(
    query: String,
    language: LiturgicalSearchLanguage = LiturgicalSearchLanguage.All,
    hour: OfficeHour,
    usageRange: ClosedRange<LocalDay>? = null,
): Set<LocalDay> {
    if (!SearchStrings.hasLetterOrNumber(query)) return emptySet()
    checkInterrupted()
    return read {
        val days = HashSet<LocalDay>()
        // Whether each recipe's title answers, decided once.
        val matched = HashMap<Long, Boolean>()
        for (segment in usageSegments(usageRange)) {
            val sql = "SELECT s.date, s.recipe_id, o.title_latin, o.title_english FROM office_schedule s " +
                "JOIN recipes r ON r.id = s.recipe_id JOIN recipe_observances o ON o.id = r.observance " +
                "WHERE s.hour = ?" + if (segment.stored != null) " AND s.date BETWEEN ? AND ?" else ""
            prepare(sql).use { statement ->
                statement.bindText(1, hour.raw)
                segment.stored?.let {
                    statement.bindText(2, it.start.toString())
                    statement.bindText(3, it.endInclusive.toString())
                }
                while (statement.step()) {
                    checkInterrupted()
                    val date = LocalDay.parse(statement.getText(0))
                        ?: throw ContentRepositoryException.InvalidContent("An office title search row is malformed.")
                    val isMatched = matched.getOrPut(statement.getLong(1)) {
                        ContentSearch.matchesOfficeTitle(
                            latin = statement.getText(2),
                            english = if (statement.isNull(3)) null else statement.getText(3),
                            query = query,
                            language = language,
                        )
                    }
                    if (isMatched) days += segment.served(date)
                }
            }
        }
        days
    }
}

/**
 * The search's text semantics, shared with the Missal's search: how a query and a text are folded, matched, ranked and
 * shown (the static helpers of `SQLiteContentRepository` on iOS).
 */
object ContentSearch {
    /**
     * A text as the index holds it: case and accents folded, the ligatures written out, and in Latin j read as i.
     * Diacritics are folded before the ligatures are written out, in the order the compiler indexes Latin: an accented
     * ligature (ǽ) folds to the plain one, which a replacement made first would pass over.
     */
    fun searchNormalized(value: String, latin: Boolean): String {
        val normalized = SearchStrings.folded(value).replace("æ", "ae").replace("œ", "oe")
        return if (latin) normalized.replace('j', 'i') else normalized
    }

    /** Whether every word of the query is found in a title, Latin or English. The Missal's search of titles asks it too. */
    fun matchesOfficeTitle(latin: String, english: String?, query: String, language: LiturgicalSearchLanguage): Boolean =
        when (language) {
            LiturgicalSearchLanguage.Latin -> matches(listOf(latin), query, latin = true)
            LiturgicalSearchLanguage.English -> matches(listOfNotNull(english), query, latin = false)
            LiturgicalSearchLanguage.All ->
                matches(listOf(latin), query, latin = true) || matches(listOfNotNull(english), query, latin = false)
        }

    /**
     * The language a result is shown in: the one asked for, or, where both are, the Latin if its words hold the query.
     * The Missal's search asks it too.
     */
    fun searchMatchedLanguage(
        title: String,
        rubric: String?,
        latin: String,
        incipits: String,
        query: String,
        requested: LiturgicalSearchLanguage,
    ): LiturgicalSearchLanguage {
        if (requested != LiturgicalSearchLanguage.All) return requested
        // The index reads a Latin query in the chant incipits as well, and a resource may hold its words there alone,
        // printing only "V/".
        if (matches(listOfNotNull(incipits, title, rubric, latin), query, latin = true)) return LiturgicalSearchLanguage.Latin
        return LiturgicalSearchLanguage.English
    }

    /**
     * How nearly a text answers the query as a phrase: 0 where its title or an incipit is the query, 1 where one begins
     * with it, 2 where one holds it, 3 where the text does, and 4 where its words are found apart. Results are ranked by
     * it before all else, and the Missal's are merged with the Office's by it.
     */
    fun searchPhraseRank(
        title: String,
        titleEnglish: String?,
        latin: String,
        english: String?,
        incipits: String,
        query: String,
        language: LiturgicalSearchLanguage,
    ): Int {
        val isLatin = language != LiturgicalSearchLanguage.English
        val needle = SearchStrings.trimmed(searchNormalized(query, isLatin))
        val shownTitle = searchNormalized(if (language == LiturgicalSearchLanguage.English) titleEnglish ?: "" else title, isLatin)
        val incipit = if (isLatin) searchNormalized(incipits, latin = true) else ""
        val body = searchNormalized(if (language == LiturgicalSearchLanguage.English) english ?: "" else latin, isLatin)
        if (shownTitle == needle || SearchStrings.splitOmittingEmpty(incipit, '\n').any { it == needle }) return 0
        if (shownTitle.startsWith(needle) || incipit.startsWith(needle)) return 1
        if (shownTitle.contains(needle) || incipit.contains(needle)) return 2
        if (body.contains(needle)) return 3
        return 4
    }

    /**
     * The paragraph of a text, or the line of its incipits, that best answers the query, as a result shows it. The
     * Missal's search asks it too.
     */
    fun searchSnippet(
        latin: String,
        english: String?,
        incipits: String,
        query: String,
        language: LiturgicalSearchLanguage,
    ): String {
        val isLatin = language != LiturgicalSearchLanguage.English
        val body = if (language == LiturgicalSearchLanguage.English) english ?: latin else latin
        val candidates = body.split("\n\n").filter { it.isNotEmpty() }.toMutableList()
        if (isLatin && !matches(listOf(body), query, latin = true)) {
            // A resource may print only "V/" where its words are sung, and hold them in its chant's incipit. Where the
            // body lacks a word of the query, the incipit lines are read after its paragraphs; of equal scores the
            // first is kept, so a line is shown only when it answers the query better than all the body. A body that
            // holds every word is shown by its own paragraphs.
            candidates += SearchStrings.splitOmittingEmpty(incipits, '\n')
        }
        val needle = SearchStrings.trimmed(searchNormalized(query, isLatin))
        val tokens = SearchStrings.words(query).map { searchNormalized(it, isLatin) }
        fun score(value: String): Int {
            val normalized = searchNormalized(value, isLatin)
            return (if (normalized.contains(needle)) 100 else 0) + tokens.count { normalized.contains(it) }
        }
        // Swift's `max(by:)` keeps the first of equal scores.
        var selected: String? = null
        var best = Int.MIN_VALUE
        for (candidate in candidates) {
            val value = score(candidate)
            if (selected == null || value > best) {
                selected = candidate
                best = value
            }
        }
        // A short responsory's first respond is marked as the reader marks it.
        val collapsed = SearchStrings.collapsingWhitespace(OfficeSection.withoutBreveMarks(selected ?: body))
        if (SearchStrings.characterCount(collapsed) <= 240) return collapsed
        return SearchStrings.characterPrefix(collapsed, 239) + "…"
    }

    /** Whether the fields, joined, hold every word of the query. */
    internal fun matches(fields: List<String>, query: String, latin: Boolean): Boolean {
        val haystack = searchNormalized(fields.joinToString(" "), latin)
        return SearchStrings.words(query).all { haystack.contains(searchNormalized(it, latin)) }
    }

    /** The index's query: each word of the query as the beginning of a word, in the columns of the language asked. */
    internal fun ftsQuery(query: String, language: LiturgicalSearchLanguage): String {
        val rawTokens = SearchStrings.words(query)
        if (rawTokens.isEmpty()) return ""
        fun expression(columns: String, tokens: List<String>) = tokens.joinToString(" AND ") { token ->
            "{$columns} : \"${token.replace("\"", "\"\"")}\"*"
        }
        val latin = expression("incipits_latin title_latin rubric_latin latin", rawTokens.map { searchNormalized(it, latin = true) })
        val english = expression("title_english rubric_english english", rawTokens.map { searchNormalized(it, latin = false) })
        return when (language) {
            LiturgicalSearchLanguage.Latin -> latin
            LiturgicalSearchLanguage.English -> english
            LiturgicalSearchLanguage.All -> "($latin) OR ($english)"
        }
    }

    /** A verse reference ("73:4", "73:5a") or a mark of the chant's pointing, the classes ICU's `\b` and `\d` read. */
    private val passageMarks = Regex(
        "(?<!${SearchStrings.WORD_CHARACTER})\\p{Nd}{1,3}:\\p{Nd}{1,3}[a-z]?(?!${SearchStrings.WORD_CHARACTER})|[*†‡✠]",
    )

    internal fun deduplicatedSearchHits(hits: List<LiturgicalSearchHit>, limit: Int): List<LiturgicalSearchHit> {
        val resultIndexByPassage = HashMap<String, Int>()
        val results = ArrayList<LiturgicalSearchHit>(minOf(hits.size, limit))
        for (hit in hits) {
            // The same passage may be printed with the source's line labels in one resource and with verified
            // Scripture references, or chant pointing, in another. Neither makes it a different passage.
            val normalizedSnippet = SearchStrings.collapsingWhitespace(
                searchNormalized(hit.snippet, hit.snippetLanguage != LiturgicalSearchLanguage.English).replace(passageMarks, " "),
            )
            val passageKey = listOf(hit.kind.raw, hit.snippetLanguage.raw, normalizedSnippet).joinToString("\u001f")
            val index = resultIndexByPassage[passageKey]
            if (index != null) {
                // Keep the passage's rank, but prefer a representation with notation.
                if (hit.hasScoredRealizations && !results[index].hasScoredRealizations) results[index] = hit
                continue
            }
            if (results.size >= limit) continue
            resultIndexByPassage[passageKey] = results.size
            results += hit
        }
        return results
    }

    /**
     * Usages grouped as they are shown: an Office is its title, without the marker of the week's Scripture, at an
     * Hour. Within a church year one observance bears it. From one year to another the stored title and identifier of
     * an observance may differ, and it is the same Office, to be found once. The group is named as its first
     * occurrence is, which is the one opened; the groups stand by Hour, then title.
     */
    internal fun groupedUsageContexts(contexts: List<LiturgicalUsageContext>): List<LiturgicalUsageContext> {
        val grouped = HashMap<Pair<OfficeHour, String>, LiturgicalUsageContext>()
        for (context in contexts) {
            val key = context.hour to ObservanceTitle.latin(context.observanceTitleLatin)
            val existing = grouped[key]
            if (existing == null) {
                grouped[key] = context
                continue
            }
            val (first, other) = if (context.firstDate < existing.firstDate) context to existing else existing to context
            grouped[key] = LiturgicalUsageContext(
                observanceID = first.observanceID,
                firstDate = first.firstDate,
                lastDate = maxOf(existing.lastDate, context.lastDate),
                hour = first.hour,
                observanceTitleLatin = first.observanceTitleLatin,
                observanceTitleEnglish = first.observanceTitleEnglish ?: other.observanceTitleEnglish,
                occurrenceCount = existing.occurrenceCount + context.occurrenceCount,
                settingModes = (existing.settingModes + context.settingModes).toSortedSet().toList(),
            )
        }
        return grouped.values.sortedWith { left, right ->
            if (left.hour != right.hour) return@sortedWith left.hour.ordinal.compareTo(right.hour.ordinal)
            val titleOrder = SearchStrings.standardCompare(left.observanceTitleLatin, right.observanceTitleLatin)
            if (titleOrder != 0) return@sortedWith titleOrder
            // Titles that differ may yet compare alike. The identifier decides between them (an absent one first), and
            // then the earlier first date.
            if (left.observanceID != right.observanceID) {
                val leftID = left.observanceID ?: return@sortedWith -1
                val rightID = right.observanceID ?: return@sortedWith 1
                return@sortedWith leftID.compareTo(rightID)
            }
            left.firstDate.compareTo(right.firstDate)
        }
    }

    /**
     * The length of a payload as iOS expands it in SQL, which orders the index's equal ranks: the bytes of its JSON as
     * Foundation's `JSONSerialization` writes it, compact, with its slashes escaped.
     */
    internal fun serializedLength(value: JsonElement): Int = when (value) {
        is JsonNull -> 4
        is JsonPrimitive -> if (value.isString) quotedLength(value.content) else value.content.length
        is JsonArray -> 2 + value.sumOf { serializedLength(it) } + maxOf(0, value.size - 1)
        is JsonObject -> 2 + value.entries.sumOf { (key, item) -> quotedLength(key) + 1 + serializedLength(item) } + maxOf(0, value.size - 1)
    }

    private fun quotedLength(text: String): Int {
        var length = 2
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            length += when {
                codePoint == '"'.code || codePoint == '\\'.code || codePoint == '/'.code -> 2
                codePoint == '\n'.code || codePoint == '\r'.code || codePoint == '\t'.code || codePoint == 0x08 || codePoint == 0x0C -> 2
                codePoint < 0x20 -> 6
                codePoint < 0x80 -> 1
                codePoint < 0x800 -> 2
                codePoint < 0x10000 -> 3
                else -> 4
            }
            index += Character.charCount(codePoint)
        }
        return length
    }
}

/** Throws as a cancelled task does on iOS, where the thread was interrupted (as `runInterruptible` interrupts it). */
internal fun checkInterrupted() {
    if (Thread.interrupted()) throw InterruptedException("The search was cancelled.")
}

/** A stored range of dates to search for usages, with the served year its dates are prayed in. */
private class UsageSegment(
    /** Null where the whole corpus is searched. */
    val stored: ClosedRange<LocalDay>?,
    /** Null where the corpus stores the dates it serves. */
    val servedYear: Int?,
) {
    fun served(stored: LocalDay): LocalDay = servedYear?.let { LocalDay(it, stored.month, stored.day) } ?: stored
}

/**
 * The stored ranges that hold a range of served dates. A corpus that stores what it serves has the range itself. A
 * perennial corpus has one range for each civil year touched; searched whole, it has each stored year, dated as the
 * first year it serves.
 */
private fun SQLiteContentRepository.usageSegments(usageRange: ClosedRange<LocalDay>?): List<UsageSegment> {
    val plan = yearPlan ?: return listOf(UsageSegment(usageRange, null))
    if (usageRange != null) return plan.storedRanges(usageRange).map { UsageSegment(it.stored, it.servedYear) }
    return plan.storedYears.mapNotNull { stored ->
        val served = plan.firstServedYear(stored) ?: return@mapNotNull null
        UsageSegment(LocalDay(stored, 1, 1)..LocalDay(stored, 12, 31), served)
    }.sortedBy { it.servedYear ?: 0 }
}

/**
 * The search of titles reads each recipe's observance as plain columns (`recipe_titles` on iOS): one statement, and no
 * header decoded. A recipe is of one Hour, which its schedule rows bear.
 */
private fun SQLiteContentRepository.officeTitleContexts(
    query: String,
    language: LiturgicalSearchLanguage,
    hour: OfficeHour?,
    segment: UsageSegment,
    into: MutableList<LiturgicalUsageContext>,
) {
    val conditions = ArrayList<String>()
    val bindings = ArrayList<String>()
    if (hour != null) {
        conditions += "s.hour = ?"
        bindings += hour.raw
    }
    segment.stored?.let {
        conditions += "s.date BETWEEN ? AND ?"
        bindings += it.start.toString()
        bindings += it.endInclusive.toString()
    }
    val whereClause = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")
    val sql = "SELECT MIN(s.date), MAX(s.date), COUNT(*), MIN(s.hour), o.observance_id, o.title_latin, o.title_english " +
        "FROM office_schedule s JOIN recipes r ON r.id = s.recipe_id JOIN recipe_observances o ON o.id = r.observance " +
        "$whereClause GROUP BY s.recipe_id ORDER BY MIN(s.date), s.recipe_id"
    prepare(sql).use { statement ->
        bindings.forEachIndexed { index, value -> statement.bindText(index + 1, value) }
        while (statement.step()) {
            checkInterrupted()
            val firstDate = LocalDay.parse(statement.getText(0))
            val lastDate = LocalDay.parse(statement.getText(1))
            val rowHour = OfficeHour.fromRaw(statement.getText(3))
            if (firstDate == null || lastDate == null || rowHour == null || statement.isNull(4) || statement.isNull(5)) {
                throw ContentRepositoryException.InvalidContent("An office title search row is malformed.")
            }
            val titleLatin = statement.getText(5)
            val titleEnglish = if (statement.isNull(6)) null else statement.getText(6)
            if (!ContentSearch.matchesOfficeTitle(titleLatin, titleEnglish, query, language)) continue
            into += LiturgicalUsageContext(
                observanceID = statement.getText(4),
                firstDate = segment.served(firstDate),
                lastDate = segment.served(lastDate),
                hour = rowHour,
                observanceTitleLatin = titleLatin,
                observanceTitleEnglish = titleEnglish,
                occurrenceCount = statement.getLong(2).toInt(),
            )
        }
    }
}

internal class SearchRow(val textID: Long, val databaseRank: Double, val hasScore: Boolean)

private class SearchCandidate(val rank: Int, val databaseRank: Double, val hit: LiturgicalSearchHit)

/** A text resource as a search shows it: its stable key, its chant incipits, and its payload expanded. */
private class SearchResource(val stableKey: String, val incipits: String, val payload: JsonObject)

/** The column weights of the index's rank: incipits, titles, rubrics and words, Latin before English. */
private const val BM25 = "bm25(text_fts, 24.0, 14.0, 14.0, 4.0, 4.0, 1.0, 1.0)"

/**
 * The candidates of a search, ranked: the first `candidateLimit` the index ranks, as iOS reads them, each decoded and
 * ranked as a phrase. Whether the index holds no more is the second value.
 */
private fun SQLiteContentRepository.rankedHits(
    match: String,
    query: String,
    language: LiturgicalSearchLanguage,
    kind: OfficeSectionKind?,
    hour: OfficeHour?,
    requiresScore: Boolean,
    candidateLimit: Int,
): Pair<List<LiturgicalSearchHit>, Boolean> {
    val resources = HashMap<Long, SearchResource>()
    val (kept, exhausted) = searchCandidates(match, kind, hour, requiresScore, candidateLimit) { textID ->
        resources.getOrPut(textID) { searchResource(textID) }.payload
    }
    val candidates = kept.map { row ->
        checkInterrupted()
        val resource = resources.getOrPut(row.textID) { searchResource(row.textID) }
        val stableKey = resource.stableKey
        val incipits = resource.incipits
        // A list of results has no day in view.
        val text = StoredTextResource.of(resource.payload).proclaiming(null)
        val snippetLanguage = ContentSearch.searchMatchedLanguage(text.title, text.rubric, text.latin, incipits, query, language)
        val rank = ContentSearch.searchPhraseRank(
            text.title, text.titleEnglish, text.latin, text.english, incipits, query, snippetLanguage,
        )
        SearchCandidate(
            rank = rank,
            databaseRank = row.databaseRank,
            hit = LiturgicalSearchHit(
                id = stableKey,
                kind = text.kind,
                titleLatin = text.title,
                titleEnglish = text.titleEnglish,
                snippet = ContentSearch.searchSnippet(text.latin, text.english, incipits, query, snippetLanguage),
                snippetLanguage = snippetLanguage,
                hasScoredRealizations = row.hasScore,
                rank = rank,
            ),
        )
    }
    val ranked = candidates.sortedWith(
        compareBy<SearchCandidate> { it.rank }.thenBy { it.databaseRank }.thenBy { it.hit.id },
    ).map { it.hit }
    return ranked to exhausted
}

/**
 * The rows of a search as iOS's query gives them: the first `candidateLimit` the index ranks, of the kind, sung, and
 * said at the Hour where these are asked. iOS orders the index's equal ranks by the length of each payload expanded,
 * in SQL; that expansion is Kotlin's here, so the rows are read by the index's rank alone, past the limit while the rank
 * holds, and those of the rank at the limit are ordered by the length of their payload as iOS expands it ([payload]
 * gives it). Whether the index holds no more is the second value.
 */
internal fun SQLiteContentRepository.searchCandidates(
    match: String,
    kind: OfficeSectionKind?,
    hour: OfficeHour?,
    requiresScore: Boolean,
    candidateLimit: Int,
    payload: (Long) -> JsonObject,
): Pair<List<SearchRow>, Boolean> {
    val scoreExistence = "EXISTS(SELECT 1 FROM text_scores WHERE text_scores.text_id = t.id)"
    val sql = "SELECT t.id, $BM25, $scoreExistence FROM text_fts JOIN text_resources t ON t.id = text_fts.rowid " +
        "WHERE text_fts MATCH ?" +
        (if (kind != null) " AND t.kind = ?" else "") +
        (if (requiresScore) " AND $scoreExistence" else "") +
        " ORDER BY $BM25"
    // The Hour's clause (a text said in a recipe scheduled at the Hour) joins a text's recipes, a packed list.
    val hourRecipes = hour?.let { scheduledRecipes(it) }
    val rows = ArrayList<SearchRow>()
    prepare(sql).use { statement ->
        statement.bindText(1, match)
        if (kind != null) statement.bindText(2, kind.raw)
        while (statement.step()) {
            if (rows.size % 64 == 0) checkInterrupted()
            val databaseRank = statement.getDouble(1)
            if (rows.size >= candidateLimit && databaseRank != rows[candidateLimit - 1].databaseRank) break
            val textID = statement.getLong(0)
            if (hourRecipes != null && textRecipes(textID).none { it in hourRecipes }) continue
            rows += SearchRow(textID, databaseRank, statement.getLong(2) != 0L)
        }
    }
    val exhausted = rows.size < candidateLimit
    if (rows.size <= candidateLimit) return rows to exhausted
    val boundary = rows[candidateLimit - 1].databaseRank
    val tieStart = rows.indexOfFirst { it.databaseRank == boundary }
    val ties = rows.subList(tieStart, rows.size).sortedBy { ContentSearch.serializedLength(payload(it.textID)) }
    return rows.subList(0, tieStart) + ties.take(candidateLimit - tieStart) to exhausted
}

private fun SQLiteContentRepository.searchResource(textID: Long): SearchResource =
    statement("SELECT stable_key, incipits_latin, payload FROM text_resources WHERE id = ?").run {
        bindLong(1, textID)
        if (!step() || isNull(0) || isNull(2)) throw ContentRepositoryException.InvalidContent("A search row is malformed.")
        val payload = expand(getBlob(2)) as? JsonObject
            ?: throw ContentRepositoryException.InvalidContent("A text resource is not an object.")
        SearchResource(getText(0), if (isNull(1)) "" else getText(1), payload)
    }

/** The recipes scheduled at each Hour, by edition, read once: the search by Hour asks them of every candidate. */
private val scheduledRecipesByEdition = WeakHashMap<SQLiteContentRepository, HashMap<OfficeHour, Set<Long>>>()

private fun SQLiteContentRepository.scheduledRecipes(hour: OfficeHour): Set<Long> {
    val byHour = synchronized(scheduledRecipesByEdition) { scheduledRecipesByEdition.getOrPut(this) { HashMap() } }
    // Called with the repository's lock held, which guards its map.
    return byHour.getOrPut(hour) {
        prepare("SELECT DISTINCT recipe_id FROM office_schedule WHERE hour = ?").use {
            it.bindText(1, hour.raw)
            val recipes = HashSet<Long>()
            while (it.step()) recipes += it.getLong(0)
            recipes
        }
    }
}

/** A text's chants, in the order of their identifiers, each once. */
private fun SQLiteContentRepository.textScores(textID: Long): List<ChantScore> {
    val scoreIDs = prepare("SELECT score_id FROM text_scores WHERE text_id = ? ORDER BY score_id").use {
        it.bindLong(1, textID)
        val ids = ArrayList<Long>()
        while (it.step()) ids += it.getLong(0)
        ids
    }
    return scoreIDs.map { score(it) }.distinct()
}

/**
 * Where a text is said within the range, each Office once at its first occurrence there: every section of every
 * scheduled recipe that says it, with the mode of the chant it is sung to there.
 */
private fun SQLiteContentRepository.textContexts(textID: Long, usageRange: ClosedRange<LocalDay>?): List<LiturgicalUsageContext> {
    val recipes = textRecipes(textID)
    // A recipe may say the text more than once, each time with its own chant (or none).
    val occurrences = LinkedHashMap<Long, List<Long?>>()
    for (recipeID in recipes) {
        val scores = recipeSections(recipeID).filter { it.first == textID }.map { it.second }
        if (scores.isNotEmpty()) occurrences[recipeID] = scores
    }
    if (occurrences.isEmpty()) return emptyList()
    val contexts = ArrayList<LiturgicalUsageContext>()
    // A text is commonly set to one chant throughout, so the same score recurs from row to row: its mode is read once.
    val settingModes = HashMap<Long, List<String>>()
    for (segment in usageSegments(usageRange)) {
        val rows = ArrayList<Triple<String, String, Long?>>()
        val sql = "SELECT date, hour FROM office_schedule WHERE recipe_id = ?" +
            if (segment.stored != null) " AND date BETWEEN ? AND ?" else ""
        for ((recipeID, scores) in occurrences) {
            val statement = statement(sql)
            statement.bindLong(1, recipeID)
            segment.stored?.let {
                statement.bindText(2, it.start.toString())
                statement.bindText(3, it.endInclusive.toString())
            }
            while (statement.step()) {
                val date = statement.getText(0)
                val hour = statement.getText(1)
                for (scoreID in scores) rows += Triple(date, hour, scoreID)
            }
        }
        checkInterrupted()
        if (rows.isEmpty()) continue
        // In the order of iOS's query: by date, then Hour (as text), then chant, one without first.
        rows.sortWith(
            compareBy<Triple<String, String, Long?>> { it.first }.thenBy { it.second }.thenBy(nullsFirst<Long>()) { it.third },
        )
        val records = dayRecordIDs(segment.stored)
        for ((dateText, hourText, scoreID) in rows) {
            val date = LocalDay.parse(dateText)
            val hour = OfficeHour.fromRaw(hourText)
            if (date == null || hour == null) throw ContentRepositoryException.InvalidContent("A search context is malformed.")
            // The schedule is joined to the days: a date without a day record has no usage.
            val recordID = records[dateText] ?: continue
            val day = dayRecord(recordID) { dayRecordPayload(recordID) }
            val modes = scoreID?.let { id -> settingModes.getOrPut(id) { scoreMode(id) } } ?: emptyList()
            contexts += LiturgicalUsageContext(
                observanceID = day.observance,
                firstDate = segment.served(date),
                lastDate = segment.served(date),
                hour = hour,
                observanceTitleLatin = day.latinTitle,
                observanceTitleEnglish = day.englishTitle,
                occurrenceCount = 1,
                settingModes = modes,
            )
        }
    }
    return ContentSearch.groupedUsageContexts(contexts)
}

/** The day record of each stored date of a range (of every date, for null). */
private fun SQLiteContentRepository.dayRecordIDs(stored: ClosedRange<LocalDay>?): Map<String, Long> {
    val sql = "SELECT date, record FROM days" + if (stored != null) " WHERE date BETWEEN ? AND ?" else ""
    return prepare(sql).use { statement ->
        stored?.let {
            statement.bindText(1, it.start.toString())
            statement.bindText(2, it.endInclusive.toString())
        }
        val records = HashMap<String, Long>()
        while (statement.step()) records[statement.getText(0)] = statement.getLong(1)
        records
    }
}

private fun SQLiteContentRepository.dayRecordPayload(recordID: Long): ByteArray =
    statement("SELECT payload FROM day_records WHERE id = ?").run {
        bindLong(1, recordID)
        if (!step() || isNull(0)) throw ContentRepositoryException.InvalidContent("A search context is malformed.")
        getBlob(0)
    }

/** The mode of a stored score, read without expanding its notation and timeline. */
private fun SQLiteContentRepository.scoreMode(scoreID: Long): List<String> {
    val payload = statement("SELECT payload FROM scores WHERE id = ?").run {
        bindLong(1, scoreID)
        if (!step() || isNull(0)) throw ContentRepositoryException.InvalidContent("A search context score is malformed.")
        getBlob(0)
    }
    val score = ContentJson.parse(ContentPayloadCodec.decode(payload)) as? JsonObject
        ?: throw ContentRepositoryException.InvalidContent("A search context score is malformed.")
    val stored = score["mode"] ?: return emptyList()
    // Only the mode's value is expanded from the shared catalog.
    return when (val mode = if (stored is JsonObject) expand(stored.toString().toByteArray()) else stored) {
        is JsonNull -> emptyList()
        is JsonPrimitive -> if (mode.isString) listOf(mode.content) else throw ContentRepositoryException.InvalidContent("A score's mode is malformed.")
        else -> throw ContentRepositoryException.InvalidContent("A score's mode is malformed.")
    }
}
