package com.matthewmccarty.neumes.core.missal

import com.matthewmccarty.neumes.core.ContentSearch
import com.matthewmccarty.neumes.core.LiturgicalSearchHit
import com.matthewmccarty.neumes.core.LiturgicalSearchLanguage
import com.matthewmccarty.neumes.core.OfficeSectionKind
import com.matthewmccarty.neumes.core.SearchStrings

/**
 * The parts of the Mass as search finds them: every text of an edition's Missal, ordinary and proper, with the chant it
 * is sung to and the Masses that say it. The Missal is searched in memory: an index of its texts in the database would
 * take more room in the bundle than the Missal has left, and the texts are few beside the Office's.
 *
 * A text the Missal keeps under several titles or rubrics is one result. Each part of the Ordinary the Kyriale sets is
 * one result whatever its lines' marks ([OrdinaryPart]), offering every setting of the Kyriale.
 */
object MassPartSearch {
    /** The beginning of the identifier of every part of the Mass a search finds, by which it is told from the Office's. */
    const val ID_PREFIX = LiturgicalSearchHit.MASS_PART_ID_PREFIX

    /** The beginning of the identifier of a part of the Ordinary the Kyriale sets, which offers each of its settings. */
    const val ORDINARY_ID_PREFIX = "missa:ordinary:"
}

/**
 * A part of the Ordinary as the Kyriale sets it, by the words it sings: the Agnus Dei of the Mass for the dead, which
 * asks rest for them, is a part of its own, as are the three ways of dismissing the people.
 */
enum class OrdinaryPart(val raw: String) {
    Kyrie("kyrie"),
    Gloria("gloria"),
    Credo("credo"),
    Sanctus("sanctus"),
    AgnusDei("agnusDei"),
    AgnusDeiDefunctorum("agnusDeiDefunctorum"),
    Ite("ite"),
    Benedicamus("benedicamus"),
    Requiescant("requiescant");

    companion object {
        fun fromRaw(raw: String): OrdinaryPart? = entries.firstOrNull { it.raw == raw }
    }
}

/** The parts of the Mass a search looks among. */
data class MassPartFilter(
    /** The kinds of section; null for every kind. */
    val kinds: Set<OfficeSectionKind>? = null,
    /** Of the Ordinary, or proper to the day; null for either. */
    val ordinary: Boolean? = null,
    /** Only the parts that are sung. */
    val requiresScore: Boolean = false,
) {
    companion object {
        val EveryPart = MassPartFilter()
    }
}

/** A text of the Missal, as the search reads it. */
internal class MissalSearchText(
    val id: Int,
    val kind: OfficeSectionKind,
    val title: String,
    val titleEnglish: String?,
    val rubric: String?,
    val rubricEnglish: String?,
    val latin: String,
    val english: String?,
    val ordinary: Boolean,
) {
    /** The words of its Latin as search compares them ([MassPartIndex.words]). */
    val latinWords: ByteArray = MassPartIndex.words(listOf(latin), latin = true)
}

/** A part of the Mass that search finds: one text, or several that print the same words, or a part of the Ordinary. */
internal class MassPartEntry(
    val id: String,
    val kind: OfficeSectionKind,
    val ordinary: Boolean,
    val part: OrdinaryPart?,
    val title: String,
    val titleEnglish: String?,
    val rubric: String?,
    val rubricEnglish: String?,
    val latin: String,
    val english: String?,
    /** The words a sung part opens with, as the Office's chants have their incipits; empty for a part that is not sung. */
    val incipit: String,
    val textIDs: List<Int>,
    /** The Missal's scores of its texts, by their identifiers in order. */
    val scoreIDs: List<Int>,
    val isSung: Boolean,
    /**
     * The words of each language's fields, each between spaces, as the search compares them ([MassPartIndex.words]):
     * their UTF-8 bytes, held one to a character, so that a word is found by `indexOf` as `memmem` finds it on iOS.
     */
    val latinWords: String,
    val englishWords: String,
    val length: Int,
)

/** A text's section in the Missal: the Mass that says it and the chant it is sung to there. */
internal class MassPartUse(val mass: Int, val score: Int?)

/** Every part of the Mass of an edition's Missal, as search finds them. */
internal class MassPartIndex(
    texts: List<MissalSearchText>,
    /** Each Mass's sections, by the Mass's identifier: each the text and its chant (null for none). */
    sections: Map<Int, List<Pair<Int, Int?>>>,
    /** The parts of the Ordinary the Kyriale has settings for. */
    kyrialeParts: Set<OrdinaryPart>,
) {
    val entries: List<MassPartEntry>
    private val entryIndices: Map<String, Int>

    /** Each text's sections in the Missal: the Mass that says it and the chant it is sung to there. */
    val uses: Map<Int, List<MassPartUse>>

    init {
        val uses = HashMap<Int, MutableList<MassPartUse>>()
        for (mass in sections.keys.sorted()) {
            for ((text, score) in sections[mass].orEmpty()) uses.getOrPut(text) { ArrayList() } += MassPartUse(mass, score)
        }
        val groups = LinkedHashMap<String, MutableList<MissalSearchText>>()
        for (text in texts.sortedBy { it.id }) {
            if (SearchStrings.trimmed(text.latin).isEmpty() && SearchStrings.trimmed(text.english ?: "").isEmpty()) continue
            val key = ordinaryPart(text)?.let { "ordinary:${it.raw}" }
                ?: "${text.kind.raw}:${stableHash(withoutMarks(text.latinWords))}"
            groups.getOrPut(key) { ArrayList() } += text
        }
        val entries = ArrayList<MassPartEntry>(groups.size)
        for ((key, group) in groups) {
            // The text said most often stands for the rest.
            val shown = group.maxWithOrNull(
                compareBy<MissalSearchText> { uses[it.id]?.size ?: 0 }.thenByDescending { it.id },
            ) ?: group[0]
            val part = ordinaryPart(shown)
            val scoreIDs = group.flatMap { text -> uses[text.id].orEmpty().mapNotNull { it.score } }.toSortedSet().toList()
            val (title, titleEnglish) = when (part) {
                OrdinaryPart.Ite -> "Ite, missa est" to "Dismissal"
                OrdinaryPart.Benedicamus -> "Benedicamus Domino" to "Dismissal"
                OrdinaryPart.Requiescant -> "Requiescant in pace" to "Dismissal"
                else -> shown.title to shown.titleEnglish
            }
            val isSung = scoreIDs.isNotEmpty() || (part != null && part in kyrialeParts)
            val incipit = if (part != null) title else if (isSung) opening(shown.latin) else ""
            val english = listOf(titleEnglish, shown.rubricEnglish, shown.english) + (part?.let { ENGLISH_ALIASES[it] }.orEmpty())
            entries += MassPartEntry(
                id = "${MassPartSearch.ID_PREFIX}$key",
                kind = shown.kind,
                ordinary = part != null || shown.ordinary,
                part = part,
                title = title,
                titleEnglish = titleEnglish,
                rubric = shown.rubric,
                rubricEnglish = shown.rubricEnglish,
                latin = shown.latin,
                english = shown.english,
                incipit = incipit,
                textIDs = group.map { it.id },
                scoreIDs = scoreIDs,
                isSung = isSung,
                latinWords = bytesAsText(words(listOf(title, shown.rubric, incipit), latin = true) + shown.latinWords),
                englishWords = bytesAsText(words(english, latin = false)),
                length = SearchStrings.characterCount(shown.latin) + (shown.english?.let(SearchStrings::characterCount) ?: 0),
            )
        }
        this.entries = entries
        val indices = HashMap<String, Int>()
        entries.forEachIndexed { index, entry -> indices.putIfAbsent(entry.id, index) }
        entryIndices = indices
        this.uses = uses
    }

    fun entry(id: String): MassPartEntry? = entryIndices[id]?.let { entries[it] }

    /**
     * The parts whose fields hold every word of the query, each at the beginning of a word of theirs as the Office's
     * index finds it: by how nearly each answers the query as a phrase, then the shorter first.
     */
    fun search(
        query: String,
        language: LiturgicalSearchLanguage,
        filter: MassPartFilter,
        limit: Int,
    ): List<LiturgicalSearchHit> {
        val tokens = SearchStrings.words(query)
        if (tokens.isEmpty()) return emptyList()
        val latinTokens = tokens.map { bytesAsText((" " + ContentSearch.searchNormalized(it, latin = true)).toByteArray()) }
        val englishTokens = tokens.map { bytesAsText((" " + ContentSearch.searchNormalized(it, latin = false)).toByteArray()) }
        class Found(val rank: Int, val entry: MassPartEntry, val hit: LiturgicalSearchHit)
        val found = ArrayList<Found>()
        for (entry in entries) {
            if (filter.kinds != null && entry.kind !in filter.kinds) continue
            if (filter.ordinary != null && filter.ordinary != entry.ordinary) continue
            if (filter.requiresScore && !entry.isSung) continue
            val inLatin = language != LiturgicalSearchLanguage.English && latinTokens.all { entry.latinWords.contains(it) }
            val inEnglish = language != LiturgicalSearchLanguage.Latin && !inLatin &&
                englishTokens.all { entry.englishWords.contains(it) }
            if (!inLatin && !inEnglish) continue
            val shownIn = if (language == LiturgicalSearchLanguage.All) {
                if (inLatin) LiturgicalSearchLanguage.Latin else LiturgicalSearchLanguage.English
            } else {
                language
            }
            val rank = ContentSearch.searchPhraseRank(
                entry.title, entry.titleEnglish, entry.latin, entry.english, entry.incipit, query, shownIn,
            )
            found += Found(
                rank,
                entry,
                LiturgicalSearchHit(
                    id = entry.id,
                    kind = entry.kind,
                    titleLatin = entry.title,
                    titleEnglish = entry.titleEnglish,
                    snippet = ContentSearch.searchSnippet(entry.latin, entry.english, entry.incipit, query, shownIn),
                    snippetLanguage = shownIn,
                    hasScoredRealizations = entry.isSung,
                    rank = rank,
                ),
            )
        }
        return found.sortedWith(compareBy<Found> { it.rank }.thenBy { it.entry.length }.thenBy { it.entry.id })
            .take(limit.coerceIn(1, 50))
            .map { it.hit }
    }

    companion object {
        /** English names a part of the Ordinary is known by that its own fields do not give. */
        private val ENGLISH_ALIASES = mapOf(OrdinaryPart.Credo to listOf("Nicene Creed"))

        private val leadingMark = Regex("^${SearchStrings.SPACE}*(?:[℣℟]\\.?|[SMPVR]\\.)${SearchStrings.SPACE}*")

        /**
         * The part of the Ordinary a text is, by its kind and the words it begins with; null for a text proper to the
         * day, or one of the Ordinary the Kyriale does not set.
         */
        fun ordinaryPart(text: MissalSearchText): OrdinaryPart? = when (text.kind) {
            OfficeSectionKind.Kyrie -> OrdinaryPart.Kyrie
            OfficeSectionKind.Gloria -> OrdinaryPart.Gloria
            OfficeSectionKind.Credo -> OrdinaryPart.Credo
            OfficeSectionKind.Sanctus -> OrdinaryPart.Sanctus
            OfficeSectionKind.AgnusDei ->
                if (bytesAsText(text.latinWords).contains(" requiem ")) OrdinaryPart.AgnusDeiDefunctorum else OrdinaryPart.AgnusDei
            OfficeSectionKind.Dismissal -> {
                val words = bytesAsText(withoutMarks(text.latinWords))
                when {
                    words.startsWith(" ite ") -> OrdinaryPart.Ite
                    words.startsWith(" benedicamus ") -> OrdinaryPart.Benedicamus
                    words.startsWith(" requiescant ") -> OrdinaryPart.Requiescant
                    else -> null
                }
            }
            else -> null
        }

        /**
         * The words of a Latin text as search compares them ([words]), without its lines' marks (℣., ℟., and the
         * server's S., M. and P.), which tell a Mass's lines apart and not its texts.
         */
        fun withoutMarks(words: ByteArray): ByteArray {
            val result = java.io.ByteArrayOutputStream(words.size)
            var index = 0
            while (index < words.size) {
                // A mark is a word of one letter, between spaces.
                if (words[index] == SPACE && index + 2 < words.size && words[index + 2] == SPACE && words[index + 1] in MARK_LETTERS) {
                    index += 2
                    continue
                }
                result.write(words[index].toInt())
                index += 1
            }
            return result.toByteArray()
        }

        private const val SPACE: Byte = 0x20
        private val MARK_LETTERS = byteArrayOf(0x73, 0x6d, 0x70, 0x76, 0x72)

        /** The words a sung part opens with: to the first mark of punctuation, its lines' marks left out. */
        fun opening(latin: String): String {
            val text = latin.replaceFirst(leadingMark, "")
            val end = text.indexOfFirst { it in ",.:;!?\n" }.let { if (it < 0) text.length else it }
            return SearchStrings.trimmed(text.substring(0, end))
        }

        /**
         * The words of the fields, normalized as the Office's search normalizes them ([ContentSearch.searchNormalized]),
         * each between spaces, as UTF-8: a query's word, with a space before it, is found at the beginning of a word.
         */
        fun words(fields: List<String?>, latin: Boolean): ByteArray {
            val normalized = ContentSearch.searchNormalized(fields.filterNotNull().joinToString(" "), latin)
            val bytes = java.io.ByteArrayOutputStream(normalized.length + 2)
            bytes.write(0x20)
            var count = 1
            var pendingSpace = false
            var index = 0
            while (index < normalized.length) {
                val scalar = normalized.codePointAt(index)
                index += Character.charCount(scalar)
                val isOfAWord = if (scalar < 0x80) {
                    // Normalized, a letter is lower case.
                    scalar in 0x61..0x7a || scalar in 0x30..0x39 || scalar in 0x41..0x5a
                } else {
                    Character.isAlphabetic(scalar) || SearchStrings.isNumeric(scalar)
                }
                if (isOfAWord) {
                    if (pendingSpace) {
                        bytes.write(0x20)
                        count += 1
                        pendingSpace = false
                    }
                    val encoded = String(Character.toChars(scalar)).toByteArray(Charsets.UTF_8)
                    bytes.write(encoded)
                    count += encoded.size
                } else if (count > 1) {
                    pendingSpace = true
                }
            }
            bytes.write(0x20)
            return bytes.toByteArray()
        }

        /** FNV-1a over the bytes, in hexadecimal: the same in every launch, as a recent result's identifier must be. */
        fun stableHash(bytes: ByteArray): String {
            var hash = 0xcbf29ce484222325uL.toLong()
            for (byte in bytes) {
                hash = hash xor (byte.toLong() and 0xff)
                hash *= 0x100000001b3L
            }
            return hash.toULong().toString(16).padStart(16, '0')
        }

        /** Bytes held one to a character, so that a search of the text is a search of the bytes. */
        fun bytesAsText(bytes: ByteArray): String = String(bytes, Charsets.ISO_8859_1)
    }
}
