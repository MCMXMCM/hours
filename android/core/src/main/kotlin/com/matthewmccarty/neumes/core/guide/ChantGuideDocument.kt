package com.matthewmccarty.neumes.core.guide

import com.matthewmccarty.neumes.core.ChantClef
import com.matthewmccarty.neumes.core.ChantEvent
import com.matthewmccarty.neumes.core.ChantNotationModifier
import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.ContentJson
import com.matthewmccarty.neumes.core.cantor.GABCClef
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The Guide to Chant (`ChantGuideDocument`): lessons adapted from the 1961 Liber Usualis, each of prose and of
 * examples sung in versions, with a glossary. It is read from `chant-guide.json`, which the iOS app bundles.
 */
data class ChantGuideDocument(
    val version: Int,
    val title: String,
    val introduction: String,
    val sections: List<ChantGuideSection>,
    val examples: List<ChantGuideExample>,
    val glossary: List<ChantGuideTerm>,
) {
    fun example(id: String): ChantGuideExample? = examples.firstOrNull { it.id == id }

    companion object {
        fun decode(bytes: ByteArray): ChantGuideDocument = with(ContentJson) {
            val what = "The Guide to Chant"
            val root = parseObject(bytes, what)
            ChantGuideDocument(
                version = root.int("version", what),
                title = root.text("title", what),
                introduction = root.text("introduction", what),
                sections = root.array("sections", what).map { element ->
                    val item = element as? JsonObject ?: throw invalid("$what has an invalid lesson.")
                    ChantGuideSection(
                        id = item.text("id", what),
                        title = item.text("title", what),
                        source = item.text("source", what),
                        blocks = item.array("blocks", what).map { block ->
                            val b = block as? JsonObject ?: throw invalid("$what has an invalid block.")
                            ChantGuideBlock(
                                id = b.text("id", what),
                                kind = b.case("kind", what) { raw -> ChantGuideBlock.Kind.entries.firstOrNull { it.raw == raw } },
                                title = b.optionalText("title", what),
                                text = b.optionalText("text", what),
                                detail = b.optionalText("detail", what),
                                exampleID = b.optionalText("exampleID", what),
                            )
                        },
                    )
                },
                examples = root.array("examples", what).map { element ->
                    val item = element as? JsonObject ?: throw invalid("$what has an invalid example.")
                    ChantGuideExample(
                        id = item.text("id", what),
                        title = item.text("title", what),
                        caption = item.text("caption", what),
                        source = item.text("source", what),
                        variants = item.array("variants", what).map { variant ->
                            val v = variant as? JsonObject ?: throw invalid("$what has an invalid version.")
                            ChantGuideVariant(
                                id = v.text("id", what),
                                title = v.text("title", what),
                                explanation = v.text("explanation", what),
                                score = chantScore(v.objectValue("score", what)),
                                annotations = v.array("annotations", what).map { annotation ->
                                    val a = annotation as? JsonObject ?: throw invalid("$what has an invalid annotation.")
                                    ChantGuideAnnotation(
                                        label = a.text("label", what),
                                        explanation = a.text("explanation", what),
                                        eventIDs = a.array("eventIDs", what).map { (it as JsonPrimitive).content },
                                    )
                                },
                                formula = (v["formula"] as? JsonArray)?.map { note ->
                                    val n = note as? JsonObject ?: throw invalid("$what has an invalid formula.")
                                    ChantGuideFormulaNote(
                                        step = (n["step"] as? JsonPrimitive)?.intOrNull ?: throw invalid("$what lacks a step."),
                                        optional = (n["optional"] as? JsonPrimitive)?.booleanOrNull ?: false,
                                        label = n.text("label", what),
                                    )
                                },
                            )
                        },
                    )
                },
                glossary = root.array("glossary", what).map { element ->
                    val item = element as? JsonObject ?: throw invalid("$what has an invalid term.")
                    ChantGuideTerm(item.text("term", what), item.text("definition", what), item.text("sectionID", what))
                },
            )
        }
    }
}

data class ChantGuideSection(val id: String, val title: String, val source: String, val blocks: List<ChantGuideBlock>)

data class ChantGuideBlock(
    val id: String,
    val kind: Kind,
    val title: String?,
    val text: String?,
    val detail: String?,
    val exampleID: String?,
) {
    enum class Kind(val raw: String) { Prose("prose"), Example("example"), Pronunciation("pronunciation") }
}

data class ChantGuideExample(
    val id: String,
    val title: String,
    val caption: String,
    val source: String,
    val variants: List<ChantGuideVariant>,
)

data class ChantGuideVariant(
    val id: String,
    val title: String,
    val explanation: String,
    val score: ChantScore,
    val annotations: List<ChantGuideAnnotation>,
    val formula: List<ChantGuideFormulaNote>?,
)

data class ChantGuideAnnotation(val label: String, val explanation: String, val eventIDs: List<String>) {
    val id: String get() = eventIDs.joinToString(",") + label
}

/** Formula symbols illustrate a rule; they are deliberately not ChantEvents. */
data class ChantGuideFormulaNote(val step: Int, val optional: Boolean, val label: String)

data class ChantGuideTerm(val term: String, val definition: String, val sectionID: String)

/** The name of a note in the scale its clef sets, flattened ti marked (`ChantGuideSolfege`). */
object ChantGuideSolfege {
    private val names = listOf("Do", "Re", "Mi", "Fa", "Sol", "La", "Ti")

    fun name(event: ChantEvent, score: ChantScore): String {
        val clef = event.clef?.let(GABCClef::of) ?: GABCClef.of(score.gabc)
        val step = event.relativePitch + 1 - (2 * clef.line - 5) + if (clef.kind == ChantClef.Kind.F) 3 else 0
        val index = (step % 7 + 7) % 7
        val flat = ChantNotationModifier.Flat in event.modifiers ||
            (clef.flattensB && index == 6 && ChantNotationModifier.Natural !in event.modifiers)
        return names[index] + if (flat) "♭" else ""
    }
}
