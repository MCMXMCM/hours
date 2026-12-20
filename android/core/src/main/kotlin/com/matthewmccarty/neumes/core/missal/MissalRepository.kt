package com.matthewmccarty.neumes.core.missal

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.ContentJson
import com.matthewmccarty.neumes.core.ContentPayloadCodec
import com.matthewmccarty.neumes.core.ContentRepositoryException
import com.matthewmccarty.neumes.core.ContentSearch
import com.matthewmccarty.neumes.core.LiturgicalColor
import com.matthewmccarty.neumes.core.LiturgicalRank
import com.matthewmccarty.neumes.core.LiturgicalSearchHit
import com.matthewmccarty.neumes.core.LiturgicalSearchLanguage
import com.matthewmccarty.neumes.core.LiturgicalSearchResult
import com.matthewmccarty.neumes.core.LiturgicalUsageContext
import com.matthewmccarty.neumes.core.LocalDay
import com.matthewmccarty.neumes.core.MassUsageContext
import com.matthewmccarty.neumes.core.ObservanceTitle
import com.matthewmccarty.neumes.core.OfficeDocument
import com.matthewmccarty.neumes.core.OfficeHour
import com.matthewmccarty.neumes.core.OfficeObservance
import com.matthewmccarty.neumes.core.OfficeSection
import com.matthewmccarty.neumes.core.OfficeSectionKind
import com.matthewmccarty.neumes.core.OfficeTradition
import com.matthewmccarty.neumes.core.PerennialYearPlan
import com.matthewmccarty.neumes.core.SearchStrings
import com.matthewmccarty.neumes.core.VisibleContentDigest
import com.matthewmccarty.neumes.core.checkInterrupted
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.io.File

/**
 * One of the Masses a day has: Christmas and All Souls have three, Maundy Thursday under the 1960 rubrics the Chrism
 * Mass and the Mass of the Lord's Supper; every other day one.
 */
data class MassListing(
    /** The Mass's place among the day's Masses, from zero. */
    val index: Int,
    val titleLatin: String,
    val titleEnglish: String? = null,
    /** The name that tells the day's Masses apart ("Ad Missam in nocte"). */
    val label: String? = null,
    val labelEnglish: String? = null,
) {
    val id: Int get() = index
}

/** What a search of titles finds: an Office at one of its Hours, or a Mass. */
sealed class LiturgicalTitleResult {
    data class Office(val context: LiturgicalUsageContext) : LiturgicalTitleResult()

    data class Mass(val context: MassUsageContext) : LiturgicalTitleResult()

    companion object {
        /** The Hour whose Office names the day a Mass is said on: the Mass of the day is sung after Terce. */
        val massDayHour: OfficeHour = OfficeHour.Terce

        /** The Offices in the order found, which is the order of the Hours, with the Masses set after Terce, as the Mass of the day is sung. */
        fun merged(offices: List<LiturgicalUsageContext>, masses: List<MassUsageContext>): List<LiturgicalTitleResult> {
            val after = massDayHour.ordinal
            val split = offices.indexOfFirst { it.hour.ordinal > after }.let { if (it < 0) offices.size else it }
            return offices.subList(0, split).map(::Office) + masses.map(::Mass) + offices.subList(split, offices.size).map(::Office)
        }
    }
}

/** The Mass of each day of an edition. Its methods block. */
interface MissalProvider {
    val tradition: OfficeTradition

    /** The Masses of a day, in the Missal's order; empty for a day the edition does not serve. */
    fun masses(on: LocalDay): List<MassListing>

    /** A Mass of a day, as the reader shows it. */
    fun mass(on: LocalDay, index: Int): OfficeDocument

    /**
     * Each Mass whose title the query matches, or that is said on one of `officeDays` (the days whose Office the query
     * matches), once, at its first occurrence in the range.
     */
    fun searchMassTitles(
        query: String,
        language: LiturgicalSearchLanguage = LiturgicalSearchLanguage.All,
        usageRange: ClosedRange<LocalDay>?,
        officeDays: Set<LocalDay> = emptySet(),
        limit: Int = 50,
    ): List<MassUsageContext> = emptyList()

    /** The parts of the Mass, ordinary and proper, whose words hold the query's, as the Office's search finds its texts. */
    fun searchMassParts(
        query: String,
        language: LiturgicalSearchLanguage = LiturgicalSearchLanguage.All,
        filter: MassPartFilter = MassPartFilter.EveryPart,
        limit: Int = 50,
    ): List<LiturgicalSearchHit> = emptyList()

    /** A part of the Mass that search found: its words, the settings it is sung to, and the Masses within the range that say it. */
    fun massPartDetail(id: String, usageRange: ClosedRange<LocalDay>?): LiturgicalSearchResult =
        throw ContentRepositoryException.InvalidContent("Search resource $id is missing.")

    /** Reads what a search of the Mass's parts reads, ahead of the first. */
    fun prepareMassPartSearch() {}
}

/** The Missal of the edition: under the 1960 rubrics the Missal of 1962, under the 1954 rubrics the Missal as it stood before the reforms of 1955. */
val OfficeTradition.missalTitle: String
    get() = when (this) {
        OfficeTradition.Roman1954 -> "Roman Missal 1954"
        OfficeTradition.Roman1960 -> "Roman Missal 1962"
    }

/** What [SQLiteMissalRepository.validateEveryMass] read: the stored days, their Masses, the distinct chants, and each fault. */
data class MissalValidation(val days: Int, val masses: Int, val scores: Int, val failures: List<String>)

/**
 * The Missal database of an edition: each stored day's Masses, each Mass kept once, with its texts and chants. Its
 * payloads are the editions' NCP1 JSON, whole: the Missal shares nothing with the Office's catalog.
 *
 * Its methods block, and may be called from any thread: one connection serves them in turn.
 *
 * @param kyriale the Kyriale's settings of the Ordinary, which a search of its parts offers; without it, the settings
 * the Missal sings alone.
 */
class SQLiteMissalRepository(
    databaseFile: File,
    expectedTradition: OfficeTradition? = null,
    /** The settings of the Ordinary that search offers beside the Missal's. */
    private val kyriale: KyrialeCatalog? = null,
) : MissalProvider, AutoCloseable {
    private val lock = Any()
    private val connection: SQLiteConnection
    override val tradition: OfficeTradition
    private val yearPlan: PerennialYearPlan?
    private val headerCache = HashMap<Int, StoredMass>()

    /** The titles of each Mass a search has read; there are a few thousand. */
    private val titleCache = HashMap<Int, StoredMassTitles>()

    /** Every part of the Mass, as search finds them: read on the first search, and kept. */
    private var partIndex: MassPartIndex? = null

    init {
        if (!databaseFile.isFile) throw ContentRepositoryException.DatabaseUnavailable("The bundled Missal is missing.")
        connection = try {
            BundledSQLiteDriver().open(databaseFile.path, SQLITE_OPEN_READONLY)
        } catch (error: Exception) {
            throw ContentRepositoryException.DatabaseUnavailable(error.message ?: "SQLite could not open ${databaseFile.name}.")
        }
        try {
            val manifest = MissalManifest(
                connection.prepare("SELECT value FROM meta WHERE key = 'manifest'").use {
                    if (!it.step() || it.isNull(0)) throw ContentRepositoryException.InvalidContent("The Missal has no manifest.")
                    ContentJson.parseObject(it.getText(0).toByteArray(), "The Missal's manifest")
                },
            )
            if (manifest.schema != SCHEMA) {
                throw ContentRepositoryException.InvalidContent("The Missal has schema ${manifest.schema}; this app reads $SCHEMA.")
            }
            val resolved = OfficeTradition.fromRubrics(manifest.rubrics)
            if (resolved == null || (expectedTradition != null && expectedTradition != resolved)) {
                throw ContentRepositoryException.InvalidContent("The Missal has incorrect rubrics.")
            }
            tradition = resolved
            yearPlan = manifest.storedYears?.let { PerennialYearPlan(manifest.startYear..manifest.endYear, it) }
        } catch (error: Exception) {
            connection.close()
            throw error
        }
    }

    override fun close() = synchronized(lock) { connection.close() }

    override fun masses(on: LocalDay): List<MassListing> = synchronized(lock) {
        storedMasses(on).mapIndexed { index, mass ->
            MassListing(index, mass.titleLatin, mass.titleEnglish, mass.label, mass.labelEnglish)
        }
    }

    override fun mass(on: LocalDay, index: Int): OfficeDocument = synchronized(lock) {
        val masses = storedMasses(on)
        if (index !in masses.indices) throw ContentRepositoryException.ContentUnavailable(on, null)
        document(masses[index], index, on)
    }

    override fun searchMassTitles(
        query: String,
        language: LiturgicalSearchLanguage,
        usageRange: ClosedRange<LocalDay>?,
        officeDays: Set<LocalDay>,
        limit: Int,
    ): List<MassUsageContext> {
        if (!SearchStrings.hasLetterOrNumber(query)) return emptyList()
        checkInterrupted()
        return synchronized(lock) {
            val days = servedDays(usageRange)
            loadTitles(days.flatMap { it.second })
            val titleMatches = HashMap<Int, Boolean>()
            val grouped = HashMap<Pair<String, String>, MassUsageContext>()
            for ((date, ids) in days) {
                checkInterrupted()
                val isOfficeDay = date in officeDays
                ids.forEachIndexed { index, id ->
                    val titles = storedTitles(id)
                    val matched = titleMatches.getOrPut(id) {
                        ContentSearch.matchesOfficeTitle(titles.titleLatin, titles.titleEnglish, query, language)
                    }
                    if (!matched && !isOfficeDay) return@forEachIndexed
                    group(grouped, titles, date, index, emptySet())
                }
            }
            // By the day found, then the Missal's order.
            grouped.values.sortedWith(massOrder).take(limit.coerceIn(1, 50))
        }
    }

    override fun searchMassParts(
        query: String,
        language: LiturgicalSearchLanguage,
        filter: MassPartFilter,
        limit: Int,
    ): List<LiturgicalSearchHit> {
        if (!SearchStrings.hasLetterOrNumber(query)) return emptyList()
        checkInterrupted()
        return synchronized(lock) { loadedPartIndex() }.search(query, language, filter, limit)
    }

    override fun prepareMassPartSearch() {
        synchronized(lock) { loadedPartIndex() }
    }

    override fun massPartDetail(id: String, usageRange: ClosedRange<LocalDay>?): LiturgicalSearchResult {
        checkInterrupted()
        return synchronized(lock) {
            val index = loadedPartIndex()
            val entry = index.entry(id) ?: throw ContentRepositoryException.InvalidContent("Search resource $id is missing.")
            val missalScores = HashMap<Int, ChantScore>()
            for ((scoreID, payload) in payloads("scores", entry.scoreIDs.toSet())) missalScores[scoreID] = chantScore(payload)
            val scores: MutableList<ChantScore>
            val notes = HashMap<String, String>()
            // The name of each setting a Mass sings a part of the Ordinary to.
            val settingNames = HashMap<Int, String>()
            val part = entry.part
            if (part != null && kyriale != null) {
                val settings = kyriale.settings(part)
                val byChant = HashMap<String, ChantScore>()
                for (setting in settings) {
                    setting.note?.let { notes[setting.score.id] = it }
                    setting.score.provenance.sourceURL?.let { byChant[it] = setting.score }
                }
                scores = settings.map { it.score }.toMutableList()
                // A chant the Missal sings that the Kyriale does not give is offered after the book's own.
                for (scoreID in entry.scoreIDs) {
                    val score = missalScores[scoreID] ?: continue
                    val named = score.provenance.sourceURL?.let { byChant[it] }
                    if (named != null) {
                        settingNames[scoreID] = named.incipit
                    } else {
                        settingNames[scoreID] = score.incipit
                        scores += score
                    }
                }
            } else {
                scores = entry.scoreIDs.mapNotNull { missalScores[it] }.toMutableList()
                if (part != null) for ((scoreID, score) in missalScores) settingNames[scoreID] = score.incipit
            }
            checkInterrupted()
            LiturgicalSearchResult(
                id = entry.id,
                kind = entry.kind,
                titleLatin = entry.title,
                titleEnglish = entry.titleEnglish,
                rubricLatin = entry.rubric,
                rubricEnglish = entry.rubricEnglish,
                latin = entry.latin,
                english = entry.english,
                scoredRealizations = scores,
                massContexts = massContexts(entry, index, usageRange, settingNames),
                settingNotes = notes,
            )
        }
    }

    /**
     * Reads every Mass of every stored day as the reader reads it, checking each against its digest, and gives each
     * distinct chant once to `score`: for the notation validator.
     */
    fun validateEveryMass(score: (ChantScore) -> Unit): MissalValidation = synchronized(lock) {
        var days = 0
        var masses = 0
        val validated = HashSet<Int>()
        val scored = HashSet<String>()
        val failures = ArrayList<String>()
        val rows = connection.prepare("SELECT date, masses FROM days ORDER BY date").use { statement ->
            val rows = ArrayList<Pair<LocalDay, List<Int>>>()
            while (statement.step()) {
                val day = LocalDay.parse(statement.getText(0))
                    ?: throw ContentRepositoryException.InvalidContent("A day of the Missal is malformed.")
                rows += day to identifiers(statement.getText(1))
            }
            rows
        }
        for ((day, ids) in rows) {
            days += 1
            if (ids.isEmpty()) throw ContentRepositoryException.InvalidContent("$day has no Mass.")
            ids.forEachIndexed { index, id ->
                masses += 1
                if (!validated.add(id)) return@forEachIndexed
                val document = document(storedMass(id), index, day)
                for (chant in document.sections.mapNotNull { it.chant }) {
                    if (!scored.add(chant.id)) continue
                    try {
                        score(chant)
                    } catch (error: Exception) {
                        failures += "${chant.id} ($day, ${chant.provenance.sourceURL ?: chant.provenance.sourceBook}): ${error.message}"
                    }
                }
            }
        }
        MissalValidation(days, masses, scored.size, failures)
    }

    /**
     * The Masses within the range that say a part, each once, at its first occurrence, in the order of the days; for a
     * part of the Ordinary, with the settings each sings it to.
     */
    private fun massContexts(
        entry: MassPartEntry,
        index: MassPartIndex,
        usageRange: ClosedRange<LocalDay>?,
        settingNames: Map<Int, String>,
    ): List<MassUsageContext> {
        val scoresByMass = HashMap<Int, MutableSet<Int>>()
        for (text in entry.textIDs) {
            for (use in index.uses[text].orEmpty()) {
                val scores = scoresByMass.getOrPut(use.mass) { HashSet() }
                use.score?.let { scores += it }
            }
        }
        if (scoresByMass.isEmpty()) return emptyList()
        val days = servedDays(usageRange)
        loadTitles(days.flatMap { it.second }.filter { it in scoresByMass })
        val grouped = HashMap<Pair<String, String>, MassUsageContext>()
        for ((date, ids) in days) {
            checkInterrupted()
            ids.forEachIndexed { position, id ->
                val used = scoresByMass[id] ?: return@forEachIndexed
                group(grouped, storedTitles(id), date, position, used.mapNotNull { settingNames[it] }.toSet())
            }
        }
        return grouped.values.sortedWith(massOrder)
    }

    /**
     * Counts a Mass said on a day into its group, by its title and its name among the day's Masses. The Mass is named
     * as its first occurrence is, which is the one opened.
     */
    private fun group(
        grouped: HashMap<Pair<String, String>, MassUsageContext>,
        titles: StoredMassTitles,
        date: LocalDay,
        index: Int,
        settings: Set<String>,
    ) {
        val key = ObservanceTitle.latin(titles.titleLatin) to (titles.label ?: "")
        val existing = grouped[key]
        if (existing == null) {
            grouped[key] = MassUsageContext(
                firstDate = date,
                lastDate = date,
                index = index,
                titleLatin = titles.titleLatin,
                titleEnglish = titles.titleEnglish,
                label = titles.label,
                labelEnglish = titles.labelEnglish,
                settings = settings.sortedWith(SearchStrings.standardOrder),
            )
            return
        }
        val first = date < existing.firstDate
        grouped[key] = MassUsageContext(
            firstDate = if (first) date else existing.firstDate,
            lastDate = maxOf(existing.lastDate, date),
            index = if (first) index else existing.index,
            titleLatin = if (first) titles.titleLatin else existing.titleLatin,
            titleEnglish = if (first) titles.titleEnglish else existing.titleEnglish,
            label = if (first) titles.label else existing.label,
            labelEnglish = if (first) titles.labelEnglish else existing.labelEnglish,
            occurrenceCount = existing.occurrenceCount + 1,
            settings = (existing.settings + settings).toSet().sortedWith(SearchStrings.standardOrder),
        )
    }

    /** Every part of the Mass, read from the Missal's texts and Masses on the first search. */
    private fun loadedPartIndex(): MassPartIndex {
        partIndex?.let { return it }
        // Read as JSON objects, leniently, as iOS reads them: some thousands of each are read before the first search.
        val texts = rows("texts").map { (id, payload) ->
            val text = ContentJson.parseObject(payload, "A text of the Missal")
            val kind = text.string("kind")?.let(OfficeSectionKind::fromRaw)
            val title = text.string("title")
            val latin = text.string("latin")
            if (kind == null || title == null || latin == null) {
                throw ContentRepositoryException.InvalidContent("A text of the Missal is malformed.")
            }
            MissalSearchText(
                id = id,
                kind = kind,
                title = title,
                titleEnglish = text.string("titleEnglish"),
                rubric = text.string("rubric"),
                rubricEnglish = text.string("rubricEnglish"),
                latin = latin,
                english = text.string("english"),
                ordinary = (text["ordinary"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: false,
            )
        }
        val sections = HashMap<Int, List<Pair<Int, Int?>>>()
        for ((id, payload) in rows("masses")) {
            val references = ContentJson.parseObject(payload, "A Mass of the Missal")["sections"] as? JsonArray
                ?: throw ContentRepositoryException.InvalidContent("A Mass of the Missal is malformed.")
            sections[id] = references.map { reference ->
                val pair = (reference as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { value -> !value.isString }?.intOrNull }
                val text = pair?.getOrNull(0)
                val score = pair?.getOrNull(1)
                if (pair == null || pair.size != 2 || text == null || score == null) {
                    throw ContentRepositoryException.InvalidContent("A Mass of the Missal is malformed.")
                }
                text to score.takeIf { it != 0 }
            }
        }
        val index = MassPartIndex(texts, sections, kyriale?.parts ?: emptySet())
        partIndex = index
        return index
    }

    /** Every row of a table, by its identifier, its payload decoded. */
    private fun rows(table: String): List<Pair<Int, ByteArray>> =
        connection.prepare("SELECT id, payload FROM $table ORDER BY id").use { statement ->
            val rows = ArrayList<Pair<Int, ByteArray>>()
            while (statement.step()) {
                if (rows.size % 256 == 0) checkInterrupted()
                if (statement.isNull(1)) throw ContentRepositoryException.InvalidContent("A row of $table has no payload.")
                rows += statement.getLong(0).toInt() to ContentPayloadCodec.decode(statement.getBlob(1))
            }
            rows
        }

    /**
     * The stored ranges that hold a range of served days. A Missal that stores what it serves has the range itself. A
     * perennial Missal has one range for each civil year touched; searched whole, it has each stored year, dated as the
     * first year it serves.
     */
    private fun segments(usageRange: ClosedRange<LocalDay>?): List<Pair<ClosedRange<LocalDay>?, Int?>> {
        val plan = yearPlan ?: return listOf(usageRange to null)
        if (usageRange != null) return plan.storedRanges(usageRange).map { it.stored to it.servedYear }
        return plan.storedYears.mapNotNull { stored ->
            val served = plan.firstServedYear(stored) ?: return@mapNotNull null
            (LocalDay(stored, 1, 1)..LocalDay(stored, 12, 31)) to served
        }.sortedBy { it.second }
    }

    /**
     * The days of a range of served days, each with its Masses in the Missal's order, dated as they are served: every
     * stored day read once.
     */
    private fun servedDays(usageRange: ClosedRange<LocalDay>?): List<Pair<LocalDay, List<Int>>> {
        val days = ArrayList<Pair<LocalDay, List<Int>>>()
        for ((stored, servedYear) in segments(usageRange)) {
            val sql = if (stored == null) {
                "SELECT date, masses FROM days ORDER BY date"
            } else {
                "SELECT date, masses FROM days WHERE date BETWEEN ? AND ? ORDER BY date"
            }
            connection.prepare(sql).use { statement ->
                stored?.let {
                    statement.bindText(1, it.start.toString())
                    statement.bindText(2, it.endInclusive.toString())
                }
                while (statement.step()) {
                    checkInterrupted()
                    val date = if (statement.isNull(0)) null else LocalDay.parse(statement.getText(0))
                    if (date == null || statement.isNull(1)) {
                        throw ContentRepositoryException.InvalidContent("A day of the Missal is malformed.")
                    }
                    val served = servedYear?.let { LocalDay(it, date.month, date.day) } ?: date
                    days += served to identifiers(statement.getText(1))
                }
            }
        }
        return days
    }

    /** Reads at once the titles of the Masses not read before, so that a search asks the database once, not once for each Mass. */
    private fun loadTitles(ids: List<Int>) {
        val unread = ids.toSet() - titleCache.keys
        if (unread.isEmpty()) return
        for ((id, payload) in payloads("masses", unread)) titleCache[id] = StoredMassTitles(object_(payload, "A Mass of the Missal"))
    }

    private fun storedTitles(id: Int): StoredMassTitles = titleCache.getOrPut(id) {
        val payload = payloads("masses", setOf(id))[id] ?: throw ContentRepositoryException.InvalidContent("The Missal has no Mass $id.")
        StoredMassTitles(object_(payload, "A Mass of the Missal"))
    }

    private fun document(mass: StoredMass, index: Int, day: LocalDay): OfficeDocument {
        val texts = payloads("texts", mass.sections.map { it.first }.toSet())
        val scores = payloads("scores", mass.sections.mapNotNull { it.second }.toSet())
        val sections = mass.sections.mapIndexed { position, (textID, scoreID) ->
            val textPayload = texts[textID]
                ?: throw ContentRepositoryException.InvalidContent("A section of the Mass of $day has no text.")
            val text = StoredMissalText(object_(textPayload, "A text of the Missal"))
            val chant = scoreID?.let {
                chantScore(scores[it] ?: throw ContentRepositoryException.InvalidContent("A chant of the Mass of $day is missing."))
            }
            OfficeSection(
                id = "$day-missa${index + 1}-section-$position",
                kind = text.kind,
                title = text.title,
                titleEnglish = text.titleEnglish,
                rubric = text.rubric,
                rubricEnglish = text.rubricEnglish,
                latin = text.latin,
                english = text.english,
                chant = chant,
                ordinary = text.ordinary,
            )
        }
        val document = OfficeDocument(
            id = "missa:${tradition.raw}:$day:${index + 1}",
            date = day,
            // A document is of an Hour: the Mass of the day is sung after Terce. Nothing names it for Terce or lights it
            // by Terce (see englishName, and the reader's sky).
            hour = OfficeHour.Terce,
            titleLatin = "Sancta Missa",
            titleEnglish = "Holy Mass",
            contextLabel = mass.label ?: "Missa",
            sourceVersion = mass.sourceVersion,
            format = OfficeDocument.Format.Missal,
            visibleContentDigest = mass.visibleContentDigest,
            observance = OfficeObservance(
                observanceID = "missa:${mass.titleLatin}",
                titleLatin = mass.titleLatin,
                titleEnglish = mass.titleEnglish,
                rank = mass.rank,
                sourceRank = mass.sourceRank,
                color = mass.color,
            ),
            sections = sections,
        )
        VisibleContentDigest.validate(document)
        return document
    }

    /** The Masses stored for the day a served day is read from. */
    private fun storedMasses(day: LocalDay): List<StoredMass> {
        val stored = if (yearPlan != null) yearPlan.storedDay(day) ?: return emptyList() else day
        val ids = massIDs(stored) ?: return emptyList()
        return ids.map(::storedMass)
    }

    private fun massIDs(day: LocalDay): List<Int>? = connection.prepare("SELECT masses FROM days WHERE date = ?").use {
        it.bindText(1, day.toString())
        if (!it.step()) null else if (it.isNull(0)) emptyList() else identifiers(it.getText(0))
    }

    private fun storedMass(id: Int): StoredMass {
        headerCache[id]?.let { return it }
        val payload = payloads("masses", setOf(id))[id] ?: throw ContentRepositoryException.InvalidContent("The Missal has no Mass $id.")
        val mass = StoredMass(object_(payload, "A Mass of the Missal"))
        if (headerCache.size > 256) headerCache.clear()
        headerCache[id] = mass
        return mass
    }

    /** The decoded payloads of rows of a table, by their ids. */
    private fun payloads(table: String, ids: Set<Int>): Map<Int, ByteArray> {
        if (ids.isEmpty()) return emptyMap()
        val result = HashMap<Int, ByteArray>()
        // SQLite binds at most 32,766 values to one statement.
        for (batch in ids.sorted().chunked(500)) {
            val placeholders = batch.joinToString(",") { "?" }
            connection.prepare("SELECT id, payload FROM $table WHERE id IN ($placeholders)").use { statement ->
                batch.forEachIndexed { offset, id -> statement.bindLong(offset + 1, id.toLong()) }
                while (statement.step()) {
                    if (statement.isNull(1)) throw ContentRepositoryException.InvalidContent("A row of $table has no payload.")
                    result[statement.getLong(0).toInt()] = ContentPayloadCodec.decode(statement.getBlob(1))
                }
            }
        }
        return result
    }

    companion object {
        /** The schema this reader knows. */
        const val SCHEMA = 1

        /** By the day found, then the Missal's order, then the title. */
        private val massOrder = Comparator<MassUsageContext> { left, right ->
            if (left.firstDate != right.firstDate) return@Comparator left.firstDate.compareTo(right.firstDate)
            if (left.index != right.index) return@Comparator left.index.compareTo(right.index)
            SearchStrings.standardCompare(left.titleLatin, right.titleLatin)
        }

        private fun identifiers(list: String): List<Int> {
            val array = ContentJson.parse(list.toByteArray()) as? JsonArray
                ?: throw ContentRepositoryException.InvalidContent("A day of the Missal is malformed.")
            return array.map {
                (it as? JsonPrimitive)?.takeIf { value -> !value.isString }?.intOrNull
                    ?: throw ContentRepositoryException.InvalidContent("A day of the Missal is malformed.")
            }
        }

        private fun object_(payload: ByteArray, what: String): JsonObject = ContentJson.parseObject(payload, what)

        private fun chantScore(payload: ByteArray): ChantScore = ContentJson.chantScore(object_(payload, "A chant of the Missal"))

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}

private class MissalManifest(item: JsonObject) {
    val schema: Int
    val rubrics: String
    val startYear: Int
    val endYear: Int
    val storedYears: List<Int>?

    init {
        with(ContentJson) {
            val what = "The Missal's manifest"
            schema = item.int("schema", what)
            rubrics = item.text("rubrics", what)
            val coverage = item.objectValue("coverage", what)
            startYear = coverage.text("startDate", what).take(4).toIntOrNull() ?: 0
            endYear = coverage.text("endDate", what).take(4).toIntOrNull() ?: 0
            storedYears = (coverage["storedYears"] as? JsonArray)?.map {
                (it as? JsonPrimitive)?.intOrNull ?: throw invalid("$what has an invalid stored year.")
            }
        }
    }
}

/** A Mass as the Missal database keeps it: its header, and each section as the text and the chant it is made of. */
private class StoredMass(item: JsonObject) {
    val titleLatin: String
    val titleEnglish: String?
    val label: String?
    val labelEnglish: String?
    val rank: LiturgicalRank?
    val sourceRank: String?
    val color: LiturgicalColor?
    val sourceVersion: String
    val visibleContentDigest: String

    /** Each section's text and chant (null for none). */
    val sections: List<Pair<Int, Int?>>

    init {
        with(ContentJson) {
            val what = "A Mass of the Missal"
            titleLatin = item.text("titleLatin", what)
            titleEnglish = item.optionalText("titleEnglish", what)
            label = item.optionalText("label", what)
            labelEnglish = item.optionalText("labelEnglish", what)
            rank = item.optionalCase("rank", what, LiturgicalRank::fromRaw)
            sourceRank = item.optionalText("sourceRank", what)
            color = item.optionalCase("color", what, LiturgicalColor::fromRaw)
            item.optionalText("kyriale", what)
            sourceVersion = item.text("sourceVersion", what)
            visibleContentDigest = item.text("visibleContentDigest", what)
            sections = item.array("sections", what).map { reference ->
                val pair = reference as? JsonArray
                val text = (pair?.getOrNull(0) as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
                val score = (pair?.getOrNull(1) as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
                if (text == null || score == null) throw invalid("$what has an invalid section.")
                text to score.takeIf { it != 0 }
            }
        }
    }
}

/** What the search of titles reads of a Mass. */
private class StoredMassTitles(item: JsonObject) {
    val titleLatin: String
    val titleEnglish: String?
    val label: String?
    val labelEnglish: String?

    init {
        with(ContentJson) {
            val what = "A Mass of the Missal"
            titleLatin = item.text("titleLatin", what)
            titleEnglish = item.optionalText("titleEnglish", what)
            label = item.optionalText("label", what)
            labelEnglish = item.optionalText("labelEnglish", what)
        }
    }
}

private class StoredMissalText(item: JsonObject) {
    val kind: OfficeSectionKind
    val title: String
    val titleEnglish: String?
    val rubric: String?
    val rubricEnglish: String?
    val latin: String
    val english: String?
    val ordinary: Boolean?

    init {
        with(ContentJson) {
            val what = "A text of the Missal"
            kind = item.case("kind", what, OfficeSectionKind::fromRaw)
            title = item.text("title", what)
            titleEnglish = item.optionalText("titleEnglish", what)
            rubric = item.optionalText("rubric", what)
            rubricEnglish = item.optionalText("rubricEnglish", what)
            latin = item.text("latin", what)
            english = item.optionalText("english", what)
            ordinary = item.optionalBool("ordinary")
        }
    }
}
