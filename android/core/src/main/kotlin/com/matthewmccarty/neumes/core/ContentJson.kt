package com.matthewmccarty.neumes.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The editions' JSON, read as `JSONDecoder` reads it on iOS: a required key that is missing or of the wrong type is
 * refused, an optional one that is missing or null is null.
 */
internal object ContentJson {
    val json = Json { ignoreUnknownKeys = true }

    fun parse(bytes: ByteArray): JsonElement = json.parseToJsonElement(bytes.decodeToString())

    fun parseObject(bytes: ByteArray, what: String): JsonObject =
        parse(bytes) as? JsonObject ?: throw invalid("$what is not an object.")

    fun invalid(message: String) = ContentRepositoryException.InvalidContent(message)

    fun JsonObject.text(key: String, what: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw invalid("$what lacks $key.")

    fun JsonObject.optionalText(key: String, what: String): String? {
        val value = this[key] ?: return null
        if (value is JsonNull) return null
        return (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw invalid("$what has an invalid $key.")
    }

    fun JsonObject.int(key: String, what: String): Int =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: throw invalid("$what lacks $key.")

    fun JsonObject.optionalInt(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

    fun JsonObject.double(key: String, what: String): Double =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: throw invalid("$what lacks $key.")

    fun JsonObject.bool(key: String, what: String): Boolean =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: throw invalid("$what lacks $key.")

    fun JsonObject.optionalBool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

    fun JsonObject.objectValue(key: String, what: String): JsonObject = this[key] as? JsonObject ?: throw invalid("$what lacks $key.")

    fun JsonObject.optionalObject(key: String): JsonObject? = this[key] as? JsonObject

    fun JsonObject.array(key: String, what: String): JsonArray = this[key] as? JsonArray ?: throw invalid("$what lacks $key.")

    fun <T> JsonObject.optionalCase(key: String, what: String, fromRaw: (String) -> T?): T? {
        val raw = optionalText(key, what) ?: return null
        return fromRaw(raw) ?: throw invalid("$what has an unknown $key.")
    }

    fun <T> JsonObject.case(key: String, what: String, fromRaw: (String) -> T?): T =
        fromRaw(text(key, what)) ?: throw invalid("$what has an unknown $key.")

    fun commemorations(array: JsonArray, what: String): List<Commemoration> = array.map { element ->
        val item = element as? JsonObject ?: throw invalid("$what has an invalid commemoration.")
        Commemoration(
            id = item.text("id", what),
            titleLatin = item.text("titleLatin", what),
            titleEnglish = item.optionalText("titleEnglish", what),
        )
    }

    fun observance(item: JsonObject): OfficeObservance {
        val what = "An observance"
        return OfficeObservance(
            observanceID = item.text("observanceID", what),
            titleLatin = item.text("titleLatin", what),
            titleEnglish = item.optionalText("titleEnglish", what),
            rank = item.optionalCase("rank", what, LiturgicalRank::fromRaw),
            sourceRank = item.optionalText("sourceRank", what),
            color = item.optionalCase("color", what, LiturgicalColor::fromRaw),
            season = item.optionalText("season", what),
            eveningContext = item.optionalCase("eveningContext", what, EveningContext::fromRaw),
            commemorations = (item["commemorations"] as? JsonArray)?.let { commemorations(it, what) } ?: emptyList(),
        )
    }

    fun chantScore(item: JsonObject): ChantScore {
        val what = "A scored realization"
        val timeline = item.objectValue("timeline", what)
        return chantScore(
            item,
            ChantTimeline(timeline.array("events", what).map { chantEvent(it as? JsonObject ?: throw invalid("$what has an invalid event.")) }),
        )
    }

    /** A score from its fields, its timeline decoded already. */
    fun chantScore(item: JsonObject, timeline: ChantTimeline): ChantScore {
        val what = "A scored realization"
        val provenance = item.objectValue("provenance", what)
        return ChantScore(
            id = item.text("id", what),
            incipit = item.text("incipit", what),
            gabc = item.text("gabc", what),
            mode = item.optionalText("mode", what),
            reviewStatus = item.case("reviewStatus", what, ChantReviewStatus::fromRaw),
            provenance = ChantProvenance(
                collection = provenance.text("collection", what),
                sourceBook = provenance.text("sourceBook", what),
                sourceURL = provenance.optionalText("sourceURL", what),
                license = provenance.text("license", what),
                snapshot = provenance.text("snapshot", what),
            ),
            timeline = timeline,
        )
    }

    /** An event, in the verbose keys the compiler once wrote or the compact ones it writes now. */
    fun chantEvent(item: JsonObject): ChantEvent {
        val what = "A chant event"
        val modifiers = { key: String ->
            item.array(key, what).map { element ->
                val raw = (element as? JsonPrimitive)?.content ?: throw invalid("$what has an invalid modifier.")
                ChantNotationModifier.fromRaw(raw) ?: throw invalid("$what has an unknown modifier $raw.")
            }
        }
        if (item.containsKey("id")) {
            return ChantEvent(
                id = item.text("id", what),
                phraseID = item.text("phraseID", what),
                syllableID = item.text("syllableID", what),
                syllable = item.text("syllable", what),
                relativePitch = item.int("relativePitch", what),
                durationWeight = item.double("durationWeight", what),
                modifiers = modifiers("modifiers"),
                clef = item.optionalObject("clef")?.let {
                    ChantClef(it.case("kind", what, ChantClef.Kind::fromRaw), it.int("line", what), it.optionalBool("flattensB") ?: false)
                },
            )
        }
        return ChantEvent(
            id = item.text("i", what),
            phraseID = item.text("p", what),
            syllableID = item.text("y", what),
            syllable = item.text("s", what),
            relativePitch = item.int("n", what),
            durationWeight = item.double("d", what),
            modifiers = modifiers("m"),
            clef = item.optionalObject("c")?.let {
                ChantClef(it.case("k", what, ChantClef.Kind::fromRaw), it.int("l", what), it.bool("b", what))
            },
        )
    }

    fun localDay(item: JsonObject, what: String): LocalDay =
        LocalDay(item.int("year", what), item.int("month", what), item.int("day", what))

    fun manifest(item: JsonObject): ContentManifest {
        val what = "The corpus manifest"
        val coverage = item.objectValue("coverage", what)
        return ContentManifest(
            schemaVersion = item.int("schemaVersion", what),
            corpusVersion = item.text("corpusVersion", what),
            minimumAppVersion = item.text("minimumAppVersion", what),
            rubrics = item.text("rubrics", what),
            sources = (item["sources"] as? JsonArray).orEmpty().mapNotNull { element ->
                val source = element as? JsonObject ?: return@mapNotNull null
                ContentSourcePin(
                    name = source.text("name", what),
                    url = source.text("url", what),
                    revision = source.text("revision", what),
                    license = source.text("license", what),
                    notice = source.optionalText("notice", what),
                    modifications = source.optionalText("modifications", what),
                    correspondingSource = source.optionalText("correspondingSource", what),
                )
            },
            coverage = ContentCoverage(
                startDate = localDay(coverage.objectValue("startDate", what), what),
                endDate = localDay(coverage.objectValue("endDate", what), what),
                storedYears = (coverage["storedYears"] as? JsonArray)?.map {
                    (it as? JsonPrimitive)?.intOrNull ?: throw invalid("$what has an invalid stored year.")
                },
                reviewedCenterYear = coverage.optionalInt("reviewedCenterYear"),
                isSample = coverage.bool("isSample", what),
            ),
            notices = (item["notices"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content },
        )
    }
}

/**
 * A day record as stored. Its civil date is the key of its row, not part of the record: a perennial corpus reads many
 * dates from one record.
 */
internal class StoredLiturgicalDay(item: JsonObject) {
    private val observanceID: String
    private val titleLatin: String
    private val titleEnglish: String?
    private val rank: LiturgicalRank?
    private val sourceRank: String?
    private val color: LiturgicalColor?
    private val season: String
    private val eveningContext: EveningContext?
    private val commemorations: List<Commemoration>
    private val sourceVersion: String

    init {
        with(ContentJson) {
            val what = "A day record"
            observanceID = item.text("observanceID", what)
            titleLatin = item.text("titleLatin", what)
            titleEnglish = item.optionalText("titleEnglish", what)
            rank = item.optionalCase("rank", what, LiturgicalRank::fromRaw)
            sourceRank = item.optionalText("sourceRank", what)
            color = item.optionalCase("color", what, LiturgicalColor::fromRaw)
            season = item.text("season", what)
            eveningContext = item.optionalCase("eveningContext", what, EveningContext::fromRaw)
            commemorations = commemorations(item["commemorations"] as? JsonArray ?: throw invalid("$what lacks its commemorations."), what)
            sourceVersion = item.text("sourceVersion", what)
        }
    }

    fun day(on: LocalDay): LiturgicalDay = LiturgicalDay(
        date = on,
        observanceID = observanceID,
        titleLatin = titleLatin,
        titleEnglish = titleEnglish,
        rank = rank,
        sourceRank = sourceRank,
        color = color,
        season = season,
        eveningContext = eveningContext,
        commemorations = commemorations,
        sourceVersion = sourceVersion,
    )

    val observance: String get() = observanceID
    val latinTitle: String get() = titleLatin
    val englishTitle: String? get() = titleEnglish
}

/** The header of an Office as its recipe stores it. */
internal class StoredRecipeHeader(item: JsonObject) {
    val hour: OfficeHour
    val titleLatin: String
    val titleEnglish: String?
    val contextLabel: String
    val sourceVersion: String
    val format: OfficeDocument.Format?
    val visibleContentDigest: String?
    val observance: OfficeObservance?

    init {
        with(ContentJson) {
            val what = "A recipe header"
            hour = item.case("hour", what, OfficeHour::fromRaw)
            titleLatin = item.text("titleLatin", what)
            titleEnglish = item.optionalText("titleEnglish", what)
            contextLabel = item.text("contextLabel", what)
            sourceVersion = item.text("sourceVersion", what)
            format = item.optionalCase("format", what, OfficeDocument.Format::fromRaw)
            visibleContentDigest = item.optionalText("visibleContentDigest", what)
            observance = item.optionalObject("observance")?.let { observance(it) }
        }
    }
}

/** A text as the edition stores it, shared by every Office that says it. */
internal data class StoredTextResource(
    val kind: OfficeSectionKind,
    val title: String,
    val titleEnglish: String?,
    val rubric: String?,
    val rubricEnglish: String?,
    val latin: String,
    val english: String?,
) {
    /** The text as it is shown outside an Office: naming the Moon and the year of `day`, or leaving them unsaid. */
    fun proclaiming(day: LocalDay?): StoredTextResource {
        if (!RomanMartyrologyCalendar.awaitsProclamation(latin) &&
            english?.let(RomanMartyrologyCalendar::awaitsProclamation) != true
        ) {
            return this
        }
        fun shown(text: String) = day?.let { RomanMartyrologyCalendar.proclaiming(text, it) }
            ?: RomanMartyrologyCalendar.withoutProclamation(text)
        return copy(latin = shown(latin), english = english?.let(::shown))
    }

    companion object {
        fun of(item: JsonObject): StoredTextResource = with(ContentJson) {
            val what = "A text resource"
            StoredTextResource(
                kind = item.case("kind", what, OfficeSectionKind::fromRaw),
                title = item.text("title", what),
                titleEnglish = item.optionalText("titleEnglish", what),
                rubric = item.optionalText("rubric", what),
                rubricEnglish = item.optionalText("rubricEnglish", what),
                latin = item.text("latin", what),
                english = item.optionalText("english", what),
            )
        }
    }
}
