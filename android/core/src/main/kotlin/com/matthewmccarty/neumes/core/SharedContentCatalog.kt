package com.matthewmccarty.neumes.core

import androidx.sqlite.SQLiteConnection
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Bundle-only schema 5 keeps exact strings and score timelines in one sibling catalog, and stores each edition's
 * relations compactly: ordered sections in pages of like recipes, the recipes of each text as one list, recipe headers
 * without their repeated keys, and one copy of the day records that are alike.
 *
 * On iOS, SQLite functions registered on the connection expand these into temporary views named for the standalone
 * tables (`SharedContentDatabase.swift`), so that its queries run unchanged. Android's SQLite drivers register no
 * functions, so the repository here reads the packed tables and expands what it reads with this resolver, which does
 * what those functions do, value for value.
 */
internal object SharedContentDatabase {
    const val CATALOG_NAME = "office-resources.sqlite"
    const val STORAGE_SCHEMA = 5

    /** A section as one integer, the text above the score. */
    const val SCORE_RADIX: Long = 16_777_216
}

/** A bounded cache, its least recently used entries let go first. Not thread-safe; the repository's lock guards it. */
internal class LruCache<K, V>(private val capacity: Int) {
    private val map = object : LinkedHashMap<K, V>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > capacity
    }

    operator fun get(key: K): V? = map[key]

    operator fun set(key: K, value: V) {
        map[key] = value
    }

    inline fun getOrPut(key: K, make: () -> V): V = get(key) ?: make().also { set(key, it) }
}

/** The sections of every recipe of a page in turn, each one integer, and where each recipe's begin. */
internal class SharedSectionPage(val sections: LongArray, val starts: IntArray)

/** Called with the repository's lock held; it holds the catalog's connection. */
internal class SharedContentResolver(
    private val catalog: SQLiteConnection,
    private val shapes: Map<Long, List<String>>,
) : AutoCloseable {
    private val values = LruCache<Long, JsonElement>(32_768)
    // A page holds sixty-four recipes. Reading an Hour reads one page; asking where a common text is used reads every
    // page of the edition (some six hundred), and a cache that cannot hold them decodes each again and again.
    private val pages = LruCache<Long, SharedSectionPage>(4_096)
    // Shared timelines, decoded once into events under their identities' suffixes. A psalm tone's serves hundreds of
    // scores; an edition has a few thousand.
    private val timelines = LruCache<Long, List<ChantEvent>>(2_048)
    private val lookup = catalog.prepare("SELECT payload FROM resources WHERE id=?")

    override fun close() {
        lookup.close()
        catalog.close()
    }

    /** A stored payload, decoded and with every shared value restored. */
    fun expand(payload: ByteArray): JsonElement = expand(ContentJson.parse(ContentPayloadCodec.decode(payload)), 0)

    /**
     * A stored score. Its timeline is shared with every score whose events differ from it only in their identities'
     * prefix (a psalm tone sung throughout an edition), so the shared timeline is decoded into events once, and each
     * score names them with its own prefix: what `{"$timeline": [prefix, …]}` restores, without building a JSON tree
     * of every event for every score.
     */
    fun score(payload: ByteArray): ChantScore {
        val item = ContentJson.parse(ContentPayloadCodec.decode(payload)) as? JsonObject
            ?: throw invalid("A score is not an object.")
        val timeline = item["timeline"] as? JsonObject
        val shared = timeline?.get("\$timeline") as? JsonArray
        val prefix = (shared?.getOrNull(0) as? JsonPrimitive)?.takeIf { it.isString }?.content
        val reference = (shared?.getOrNull(1) as? JsonObject)?.takeIf { it.size == 1 }?.get("\$r") as? JsonPrimitive
        val id = reference?.takeIf { !it.isString }?.longOrNull
        if (timeline?.size != 1 || shared?.size != 2 || prefix == null || id == null || id < 1) {
            return ContentJson.chantScore(expand(item, 0) as? JsonObject ?: throw invalid("A score is not an object."))
        }
        val relative = timelines.getOrPut(id) { relativeTimeline(id) }
        val events = relative.map { it.copy(id = prefix + it.id, phraseID = prefix + it.phraseID, syllableID = prefix + it.syllableID) }
        val rest = expand(JsonObject(item.filterKeys { it != "timeline" }), 0) as JsonObject
        return ContentJson.chantScore(rest, ChantTimeline(events))
    }

    /** A shared timeline's events, under the suffixes of their identities. */
    private fun relativeTimeline(id: Long): List<ChantEvent> {
        val body = fetch(id) as? JsonObject ?: throw invalid("Invalid shared timeline.")
        validateTerminal(body, 0)
        val events = body["events"] as? JsonArray ?: throw invalid("Invalid shared timeline.")
        return events.map { ContentJson.chantEvent(it as? JsonObject ?: throw invalid("Invalid shared event identity.")) }
    }

    /** A recipe header from the values of its shape's keys and its visible-content digest, as the standalone schema stores it. */
    fun recipeHeader(shape: Long, digest: ByteArray?, payload: ByteArray): JsonObject {
        val paths = shapes[shape] ?: throw invalid("Missing recipe header shape $shape.")
        val list = expand(payload) as? JsonArray ?: throw invalid("Invalid recipe header.")
        val header = LinkedHashMap<String, JsonElement>()
        var observance: LinkedHashMap<String, JsonElement>? = null
        var next = 0
        for (path in paths) {
            when {
                path == "visibleContentDigest" ->
                    header[path] = digest?.let { bytes -> JsonPrimitive(bytes.joinToString("") { "%02x".format(it) }) } ?: JsonNull
                path.startsWith("observance{") -> observance = LinkedHashMap()
                else -> {
                    if (next >= list.size) throw invalid("A recipe header does not fit its shape.")
                    if (path.startsWith("observance.")) {
                        val target = observance ?: throw invalid("Invalid recipe header shape.")
                        target[path.removePrefix("observance.")] = list[next]
                    } else {
                        header[path] = list[next]
                    }
                    next += 1
                }
            }
        }
        if (next != list.size) throw invalid("A recipe header does not fit its shape.")
        observance?.let { header["observance"] = JsonObject(it) }
        return JsonObject(header)
    }

    /** One recipe of a page, as its packed sections. */
    fun recipeSections(page: Long, payload: ByteArray, slot: Int): LongArray {
        val decoded = pages.getOrPut(page) { sectionPage(page, payload) }
        if (slot < 0 || slot + 1 >= decoded.starts.size) throw invalid("Missing recipe $slot of section page $page.")
        return decoded.sections.copyOfRange(decoded.starts[slot], decoded.starts[slot + 1])
    }

    private fun sectionPage(page: Long, payload: ByteArray): SharedSectionPage {
        val recipes = integerArrays(ContentPayloadCodec.decode(payload), nested = true)
        val sections = ArrayList<Long>()
        val starts = IntArray(recipes.size + 1)
        for ((index, flat) in recipes.withIndex()) {
            if (flat.size % 2 != 0) throw invalid("Invalid recipe in section page $page.")
            for (i in flat.indices step 2) {
                val textID = flat[i]
                val scoreID = flat[i + 1]
                if (textID < 1 || scoreID < 0 || scoreID >= SharedContentDatabase.SCORE_RADIX) {
                    throw invalid("Invalid section in page $page.")
                }
                sections += textID * SharedContentDatabase.SCORE_RADIX + scoreID
            }
            starts[index + 1] = sections.size
        }
        return SharedSectionPage(sections.toLongArray(), starts)
    }

    private fun resource(reference: JsonElement): JsonElement {
        val primitive = reference as? JsonPrimitive
        val id = primitive?.takeIf { !it.isString }?.longOrNull
        if (id == null || id < 1) throw invalid("Invalid shared resource identifier.")
        values[id]?.let { return it }
        val value = fetch(id)
        validateTerminal(value, 0)
        values[id] = value
        return value
    }

    /** A value of the catalog, read and decoded. */
    private fun fetch(id: Long): JsonElement {
        lookup.reset()
        lookup.clearBindings()
        try {
            lookup.bindLong(1, id)
            if (!lookup.step() || lookup.isNull(0)) throw invalid("Missing shared resource $id.")
            return ContentJson.parse(ContentPayloadCodec.decode(lookup.getBlob(0)))
        } finally {
            // Leaves no read transaction open between lookups.
            lookup.reset()
        }
    }

    private fun validateTerminal(value: JsonElement, depth: Int) {
        if (depth > 64) throw invalid("Shared content nesting is too deep.")
        when (value) {
            is JsonObject -> {
                if (value.keys.any { it == "\$r" || it == "\$join" || it == "\$timeline" }) {
                    throw invalid("Shared catalog values must not contain references.")
                }
                for (child in value.values) validateTerminal(child, depth + 1)
            }
            is JsonArray -> for (child in value) validateTerminal(child, depth + 1)
            else -> Unit
        }
    }

    private fun expand(value: JsonElement, depth: Int): JsonElement {
        if (depth > 64) throw invalid("Shared content nesting is too deep.")
        if (value is JsonArray) return JsonArray(value.map { expand(it, depth + 1) })
        val item = value as? JsonObject ?: return value
        item["\$r"]?.let { reference ->
            if (item.size != 1) throw invalid("Invalid shared reference.")
            return resource(reference)
        }
        item["\$join"]?.let { joined ->
            val parts = joined as? JsonArray
            if (item.size != 1 || parts == null) throw invalid("Invalid shared string.")
            val text = StringBuilder()
            for (part in parts) {
                val fragment = expand(part, depth + 1) as? JsonPrimitive
                if (fragment == null || !fragment.isString) throw invalid("Non-string shared fragment.")
                text.append(fragment.content)
            }
            return JsonPrimitive(text.toString())
        }
        item["\$timeline"]?.let { timeline ->
            val parts = timeline as? JsonArray
            val prefix = (parts?.getOrNull(0) as? JsonPrimitive)?.takeIf { it.isString }?.content
            val body = parts?.getOrNull(1)?.let { expand(it, depth + 1) } as? JsonObject
            val events = body?.get("events") as? JsonArray
            if (item.size != 1 || parts?.size != 2 || prefix == null || body == null || events == null) {
                throw invalid("Invalid shared timeline.")
            }
            val prefixed = events.map { element ->
                val event = element as? JsonObject ?: throw invalid("Invalid shared event identity.")
                val fields = LinkedHashMap(event)
                for (key in listOf("i", "p", "y")) {
                    val suffix = (event[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                        ?: throw invalid("Invalid shared event identity.")
                    fields[key] = JsonPrimitive(prefix + suffix)
                }
                JsonObject(fields)
            }
            return JsonObject(LinkedHashMap(body).apply { put("events", JsonArray(prefixed)) })
        }
        return JsonObject(item.mapValues { expand(it.value, depth + 1) })
    }

    companion object {
        private fun invalid(message: String) = ContentRepositoryException.InvalidContent(message)

        /** Ascending identifiers, stored as the gaps between them. */
        fun identifierList(payload: ByteArray): LongArray {
            val gaps = integerArrays(ContentPayloadCodec.decode(payload), nested = false).firstOrNull() ?: LongArray(0)
            var previous = 0L
            return LongArray(gaps.size) { index ->
                val gap = gaps[index]
                if (gap < 1) throw invalid("Invalid identifier list.")
                previous += gap
                previous
            }
        }

        /**
         * Reads a JSON array of arrays of non-negative integers (or, unnested, one such array) without building JSON
         * values for each number.
         */
        fun integerArrays(data: ByteArray, nested: Boolean): List<LongArray> {
            val result = ArrayList<LongArray>()
            var current = ArrayList<Long>()
            var number = 0L
            var hasDigits = false
            var depth = 0
            val innerDepth = if (nested) 2 else 1
            fun finishNumber() {
                if (!hasDigits) return
                if (depth != innerDepth) throw invalid("Invalid integer array.")
                current.add(number)
                number = 0
                hasDigits = false
            }
            for (byte in data) {
                when (val c = byte.toInt().toChar()) {
                    '[' -> {
                        depth += 1
                        if (depth > innerDepth) throw invalid("Invalid integer array.")
                        if (depth == innerDepth) current = ArrayList()
                    }
                    ']' -> {
                        finishNumber()
                        if (depth == innerDepth) result.add(current.toLongArray())
                        depth -= 1
                        if (depth < 0) throw invalid("Invalid integer array.")
                    }
                    ',' -> finishNumber()
                    in '0'..'9' -> {
                        if (number > (Long.MAX_VALUE - 9) / 10) throw invalid("Invalid integer array.")
                        number = number * 10 + (c - '0')
                        hasDigits = true
                    }
                    ' ', '\n', '\t', '\r' -> finishNumber()
                    else -> throw invalid("Invalid integer array.")
                }
            }
            if (depth != 0 || hasDigits) throw invalid("Invalid integer array.")
            return result
        }
    }
}
