package com.matthewmccarty.neumes.core

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

enum class LiturgicalDayDirection { Previous, Next }

/**
 * An edition of the Office, read from its bundled SQLite database and the shared catalog beside it
 * (`SQLiteContentRepository` on iOS).
 *
 * Its methods block, and may be called from any thread: one connection serves them in turn. Call them away from the
 * main thread.
 */
class SQLiteContentRepository(
    databaseFile: File,
    expectedTradition: OfficeTradition? = null,
) : AutoCloseable {
    private val lock = Any()
    private val connection: SQLiteConnection
    private val resolver: SharedContentResolver
    private val statements = HashMap<String, SQLiteStatement>()

    val tradition: OfficeTradition
    val manifest: ContentManifest
    val schemaVersion: Int get() = manifest.schemaVersion

    /** The plan of a perennial corpus, which stores one civil year of each year type and reads every other year from it. */
    val yearPlan: PerennialYearPlan?
    val coverage: ClosedRange<LocalDay>

    /** The stored days, kept once read: a perennial corpus expands them into the days of every served year. */
    private var readStoredDays: List<LiturgicalDay>? = null
    private val dayRecords = LruCache<Long, StoredLiturgicalDay>(8_192)
    private val recipeHeaders = LruCache<Long, StoredRecipeHeader>(4_096)
    // Texts and scores are shared by many Offices: a day's Hours, and the days of a season, read many of them again.
    private val texts = LruCache<Long, StoredTextResource>(4_096)
    private val scores = LruCache<Long, ChantScore>(1_024)

    init {
        val driver = BundledSQLiteDriver()
        if (!databaseFile.isFile) throw ContentRepositoryException.DatabaseUnavailable("The bundled corpus is missing.")
        connection = try {
            driver.open(databaseFile.path, SQLITE_OPEN_READONLY)
        } catch (error: Exception) {
            throw ContentRepositoryException.DatabaseUnavailable(error.message ?: "SQLite could not open ${databaseFile.name}.")
        }
        try {
            val manifestText = metadata(connection, "manifest") ?: throw ContentRepositoryException.InvalidContent("The corpus manifest is missing.")
            manifest = ContentJson.manifest(ContentJson.parseObject(manifestText.toByteArray(), "The corpus manifest"))
            if (manifest.schemaVersion != SharedContentDatabase.STORAGE_SCHEMA) {
                throw ContentRepositoryException.InvalidContent("Schema ${manifest.schemaVersion} is not the bundled form this app reads.")
            }
            val identity = metadata(connection, "shared_catalog")
            if (identity == null || identity.length != 64) throw ContentRepositoryException.InvalidContent("Missing shared catalog identity.")
            val catalogFile = File(databaseFile.parentFile, SharedContentDatabase.CATALOG_NAME)
            if (!catalogFile.isFile) throw ContentRepositoryException.InvalidContent("The shared office catalog is missing or cannot be opened.")
            val catalog = driver.open(catalogFile.path, SQLITE_OPEN_READONLY)
            if (metadata(catalog, "identity") != identity) {
                catalog.close()
                throw ContentRepositoryException.InvalidContent("The office corpus and shared catalog belong to different generations.")
            }
            resolver = SharedContentResolver(catalog, recipeShapes(connection))
            val resolved = OfficeTradition.fromRubrics(manifest.rubrics)
            if (resolved == null || (expectedTradition != null && expectedTradition != resolved)) {
                resolver.close()
                throw ContentRepositoryException.InvalidContent("The corpus has incorrect office rubrics.")
            }
            tradition = resolved
            val plan = manifest.coverage.yearPlan()
            yearPlan = plan
            coverage = plan?.coverage ?: readCoverageRange()
        } catch (error: Exception) {
            connection.close()
            throw error
        }
    }

    override fun close() = synchronized(lock) {
        statements.values.forEach { it.close() }
        statements.clear()
        resolver.close()
        connection.close()
    }

    /**
     * The days the corpus stores, under their stored civil dates. For a perennial corpus these are the days of its
     * stored years only; with its plan they give the day of any date served.
     */
    fun storedDays(): List<LiturgicalDay> = synchronized(lock) {
        readStoredDays?.let { return it }
        val days = storedDays("SELECT d.date, d.record, r.payload FROM days d JOIN day_records r ON r.id = d.record ORDER BY d.date ASC")
        if (yearPlan != null) readStoredDays = days
        days
    }

    /** The days of a range of served dates, under the dates they are prayed. */
    fun days(range: ClosedRange<LocalDay>): List<LiturgicalDay> = synchronized(lock) {
        val sql = "SELECT d.date, d.record, r.payload FROM days d JOIN day_records r ON r.id = d.record " +
            "WHERE d.date BETWEEN ? AND ? ORDER BY d.date ASC"
        val plan = yearPlan ?: return storedDays(sql, range.start.toString(), range.endInclusive.toString())
        plan.storedRanges(range).flatMap { segment ->
            storedDays(sql, segment.stored.start.toString(), segment.stored.endInclusive.toString()).map {
                it.on(LocalDay(segment.servedYear, it.date.month, it.date.day))
            }
        }
    }

    fun day(on: LocalDay): LiturgicalDay = synchronized(lock) {
        val stored = storedDay(on)
        if (on !in coverage || stored == null) throw ContentRepositoryException.DateOutOfCoverage(on, coverage)
        val days = storedDays(
            "SELECT d.date, d.record, r.payload FROM days d JOIN day_records r ON r.id = d.record WHERE d.date = ? LIMIT 1",
            stored.toString(),
        )
        days.firstOrNull()?.on(on) ?: throw ContentRepositoryException.ContentUnavailable(on, null)
    }

    fun adjacentDay(to: LocalDay, direction: LiturgicalDayDirection): LiturgicalDay {
        if (yearPlan != null) {
            // A perennial corpus serves every civil date of its coverage, so the neighbour is the nearest date of the
            // coverage on that side.
            val neighbour = to.plusDays(if (direction == LiturgicalDayDirection.Previous) -1 else 1)
            val nearest = if (direction == LiturgicalDayDirection.Previous) minOf(neighbour, coverage.endInclusive) else maxOf(neighbour, coverage.start)
            if (nearest !in coverage) throw ContentRepositoryException.ContentUnavailable(to, null)
            return day(nearest)
        }
        return synchronized(lock) {
            val comparison = if (direction == LiturgicalDayDirection.Previous) "<" else ">"
            val order = if (direction == LiturgicalDayDirection.Previous) "DESC" else "ASC"
            storedDays(
                "SELECT d.date, d.record, r.payload FROM days d JOIN day_records r ON r.id = d.record " +
                    "WHERE d.date $comparison ? ORDER BY d.date $order LIMIT 1",
                to.toString(),
            ).firstOrNull() ?: throw ContentRepositoryException.ContentUnavailable(to, null)
        }
    }

    /**
     * The Office of a date, read from the stored date that holds it. All that is shown takes the date prayed: the
     * document and section identities, and the Martyrology's Moon and year.
     */
    fun office(on: LocalDay, hour: OfficeHour): OfficeDocument = synchronized(lock) {
        val stored = storedDay(on)
        if (on !in coverage || stored == null) throw ContentRepositoryException.DateOutOfCoverage(on, coverage)
        val recipeID = statement(
            "SELECT recipe_id FROM office_schedule WHERE date = ? AND hour = ? LIMIT 1",
        ).run {
            bindText(1, stored.toString())
            bindText(2, hour.raw)
            if (step()) getLong(0) else null
        } ?: throw ContentRepositoryException.ContentUnavailable(on, hour)
        val header = recipeHeader(recipeID)
        if (header.hour != hour) {
            throw ContentRepositoryException.InvalidContent("Office schedule points to ${header.hour.raw} for $on:${hour.raw}.")
        }
        val sections = recipeSections(recipeID).mapIndexed { position, (textID, scoreID) ->
            val text = textResource(textID)
            val chant = scoreID?.let(::score)
            OfficeSection(
                id = "$on-${hour.raw}-section-$position",
                kind = text.kind,
                title = text.title,
                titleEnglish = text.titleEnglish,
                rubric = text.rubric,
                rubricEnglish = text.rubricEnglish,
                latin = text.latin,
                english = text.english,
                chant = chant,
            )
        }
        val office = OfficeDocument(
            id = "${if (tradition == OfficeTradition.Roman1960) "" else tradition.raw + ":"}$on-${hour.raw}",
            date = on,
            hour = header.hour,
            titleLatin = header.titleLatin,
            titleEnglish = header.titleEnglish,
            contextLabel = header.contextLabel,
            sourceVersion = header.sourceVersion,
            format = header.format,
            visibleContentDigest = header.visibleContentDigest,
            observance = header.observance,
            sections = sections,
        )
        VisibleContentDigest.validate(office)
        RomanMartyrologyCalendar.materialize(office)
    }

    // MARK: Reading the packed edition, for this file and the search's. Each is called with the lock held.

    /** Runs [block] with the connection to itself; the search's queries go through it. */
    internal fun <T> read(block: SQLiteContentRepository.() -> T): T = synchronized(lock) { block() }

    /** A prepared statement, kept for the connection's life and reset for each use. */
    internal fun statement(sql: String): SQLiteStatement {
        val statement = statements.getOrPut(sql) { connection.prepare(sql) }
        statement.reset()
        statement.clearBindings()
        return statement
    }

    /** A statement prepared for one use; close it after. */
    internal fun prepare(sql: String): SQLiteStatement = connection.prepare(sql)

    internal fun expand(payload: ByteArray) = resolver.expand(payload)

    /** The stored civil date from which a served date is read. */
    internal fun storedDay(day: LocalDay): LocalDay? = yearPlan?.storedDay(day) ?: if (yearPlan == null) day else null

    internal fun recipeHeader(recipeID: Long): StoredRecipeHeader = recipeHeaders.getOrPut(recipeID) {
        statement("SELECT shape, digest, payload FROM recipes WHERE id = ?").run {
            bindLong(1, recipeID)
            if (!step()) throw ContentRepositoryException.InvalidContent("Missing recipe $recipeID.")
            StoredRecipeHeader(resolver.recipeHeader(getLong(0), if (isNull(1)) null else getBlob(1), getBlob(2)))
        }
    }

    /** A recipe's sections in order, each its text and its score (null for a section without chant). */
    internal fun recipeSections(recipeID: Long): List<Pair<Long, Long?>> {
        val packed = statement(
            "SELECT r.page, r.slot, p.payload FROM recipes r JOIN recipe_section_pages p ON p.page = r.page WHERE r.id = ?",
        ).run {
            bindLong(1, recipeID)
            if (!step()) throw ContentRepositoryException.InvalidContent("Missing sections of recipe $recipeID.")
            resolver.recipeSections(getLong(0), getBlob(2), getLong(1).toInt())
        }
        return packed.map { section ->
            val scoreID = section % SharedContentDatabase.SCORE_RADIX
            section / SharedContentDatabase.SCORE_RADIX to scoreID.takeIf { it != 0L }
        }
    }

    internal fun textResource(textID: Long): StoredTextResource =
        texts.getOrPut(textID) { StoredTextResource.of(textPayload(textID)) }

    internal fun textPayload(textID: Long): JsonObject = statement("SELECT payload FROM text_resources WHERE id = ?").run {
        bindLong(1, textID)
        if (!step()) throw ContentRepositoryException.InvalidContent("A normalized recipe section is malformed.")
        resolver.expand(getBlob(0)) as? JsonObject ?: throw ContentRepositoryException.InvalidContent("A text resource is not an object.")
    }

    internal fun score(scoreID: Long): ChantScore = scores.getOrPut(scoreID) {
        statement("SELECT payload FROM scores WHERE id = ?").run {
            bindLong(1, scoreID)
            if (!step()) throw ContentRepositoryException.InvalidContent("A scored realization payload is malformed.")
            resolver.score(getBlob(0))
        }
    }

    /** The recipes that say a text, in ascending order. */
    internal fun textRecipes(textID: Long): LongArray = statement("SELECT payload FROM text_recipe_lists WHERE text_id = ?").run {
        bindLong(1, textID)
        if (step()) SharedContentResolver.identifierList(getBlob(0)) else LongArray(0)
    }

    /** A day record, read once for every date it serves. */
    internal fun dayRecord(recordID: Long, payload: () -> ByteArray): StoredLiturgicalDay = dayRecords.getOrPut(recordID) {
        StoredLiturgicalDay(ContentJson.parseObject(ContentPayloadCodec.decode(payload()), "A day record"))
    }

    /**
     * Day records under the civil dates of their rows: a perennial corpus reads many dates from one record, and its
     * packed form keeps one copy of the records that are alike. Queries select the date, the record and its payload.
     */
    private fun storedDays(sql: String, vararg bindings: String): List<LiturgicalDay> = prepare(sql).use { statement ->
        bindings.forEachIndexed { index, value -> statement.bindText(index + 1, value) }
        val days = ArrayList<LiturgicalDay>()
        while (statement.step()) {
            val date = LocalDay.parse(statement.getText(0))
                ?: throw ContentRepositoryException.InvalidContent("Day row ${days.size + 1} is malformed.")
            val record = dayRecord(statement.getLong(1)) { statement.getBlob(2) }
            days += record.day(date)
        }
        days
    }

    private fun readCoverageRange(): ClosedRange<LocalDay> = prepare("SELECT MIN(date), MAX(date) FROM days").use {
        if (!it.step() || it.isNull(0) || it.isNull(1)) throw ContentRepositoryException.InvalidContent("Corpus coverage bounds are missing.")
        val first = LocalDay.parse(it.getText(0))
        val last = LocalDay.parse(it.getText(1))
        if (first == null || last == null) throw ContentRepositoryException.InvalidContent("Corpus coverage bounds are missing.")
        first..last
    }

    private companion object {
        fun metadata(connection: SQLiteConnection, key: String): String? =
            connection.prepare("SELECT value FROM meta WHERE key = ?").use {
                it.bindText(1, key)
                if (it.step()) it.getText(0) else null
            }

        /** The key paths of each recipe header shape, in the order of its values. */
        fun recipeShapes(connection: SQLiteConnection): Map<Long, List<String>> =
            connection.prepare("SELECT id, paths FROM recipe_shapes").use {
                val shapes = HashMap<Long, List<String>>()
                while (it.step()) {
                    val paths = ContentJson.parse(it.getText(1).toByteArray()) as? JsonArray
                        ?: throw ContentRepositoryException.InvalidContent("Invalid recipe header shape.")
                    shapes[it.getLong(0)] = paths.map { path ->
                        (path as? JsonPrimitive)?.content ?: throw ContentRepositoryException.InvalidContent("Invalid recipe header shape.")
                    }
                }
                shapes
            }
    }
}
