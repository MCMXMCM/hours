package com.matthewmccarty.neumes.reader

import android.content.Context
import com.matthewmccarty.neumes.core.ChantScore
import io.github.mcmxmcm.gabc.compose.GregorianPreparedScore
import io.github.mcmxmcm.gabc.compose.lyricScale
import io.github.mcmxmcm.gabc.layout.GregorianEngravingLayoutEngine
import io.github.mcmxmcm.gabc.layout.GregorianLayoutMetrics
import io.github.mcmxmcm.gabc.parser.GregorianScore
import io.github.mcmxmcm.gabc.parser.GregorianScoreParser

/**
 * The score's sizes for the reader's notation scale and the system's font scale, on a screen of [displayScale] pixels
 * to the point: the words at the text size, and the notes as large as the reader set them, or larger where the words
 * would outgrow them. EB Garamond's small letters are 0.4 em high, 0.67 of a staff space at the words' 21 points; the
 * books set them no higher than about 0.8, and past that the whole score grows with the words
 * (`GregorianScoreView.metrics`).
 */
fun readerScoreMetrics(notationScale: Double, fontScale: Float, displayScale: Float): GregorianLayoutMetrics {
    val textScale = GregorianLayoutMetrics.lyricScale(fontScale)
    val notation = GregorianLayoutMetrics.clampedNotationScale(notationScale * maxOf(1.0, textScale * 0.672 / 0.8))
    return GregorianLayoutMetrics(
        notationScale = notation,
        lyricScale = textScale * notationScale / notation,
        displayScale = displayScale.toDouble(),
    )
}

/** A score made ready to draw at a width, or the reason it could not be (`GregorianScorePreparation`). */
sealed interface ScorePreparation {
    class Ready(val score: GregorianPreparedScore) : ScorePreparation
    class Failed(val message: String) : ScorePreparation
}

/**
 * Scores parsed against their compiled timelines and laid out, kept for the widths and scales they were last laid
 * out at, so that a page turned back to, or an Office opened again, draws at once. Thread-safe; call it off the main
 * thread.
 */
object ScorePreparer {
    private data class Key(
        val scoreId: String,
        val gabcHash: Int,
        val events: Int,
        val width: Int,
        val notationScale: Int,
        val lyricScale: Int,
        val displayScale: Int,
        val opensPiece: Boolean,
    )

    private val parsed = object : LinkedHashMap<String, GregorianScore>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GregorianScore>?) = size > 256
    }
    private val prepared = object : LinkedHashMap<Key, GregorianPreparedScore>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, GregorianPreparedScore>?) = size > 160
    }

    /** A score's notation, its notes named by its timeline's events as playback and highlighting name them. */
    fun parse(score: ChantScore): GregorianScore {
        val key = "${score.id}:${score.gabc.hashCode()}:${score.timeline.events.size}"
        synchronized(this) { parsed[key]?.let { return it } }
        val notation = GregorianScoreParser.parse(score.gabc, score.timeline)
        synchronized(this) { parsed[key] = notation }
        return notation
    }

    /**
     * @param opensPiece Whether the score is a piece the books open with an initial ([OfficeSectionKind.opensPiece]);
     *   it takes one only where it has a mode to head it.
     */
    fun prepare(context: Context, score: ChantScore, width: Float, metrics: GregorianLayoutMetrics, opensPiece: Boolean = false): ScorePreparation {
        val label = GregorianEngravingLayoutEngine.openingLabel(score.mode, opensPiece)
        val piece = opensPiece && label != null
        val key = Key(
            score.id, score.gabc.hashCode(), score.timeline.events.size, Math.round(width),
            Math.round(metrics.notationScale * 100).toInt(), Math.round(metrics.lyricScale * 100).toInt(),
            Math.round((metrics.displayScale ?: 0.0) * 100).toInt(), piece,
        )
        synchronized(this) { prepared[key]?.let { return ScorePreparation.Ready(it) } }
        return try {
            val result = GregorianPreparedScore.prepare(context, parse(score), width, metrics, mode = label, opensPiece = piece)
            synchronized(this) { prepared[key] = result }
            ScorePreparation.Ready(result)
        } catch (error: Exception) {
            ScorePreparation.Failed(error.message ?: "The chant could not be engraved.")
        }
    }
}
