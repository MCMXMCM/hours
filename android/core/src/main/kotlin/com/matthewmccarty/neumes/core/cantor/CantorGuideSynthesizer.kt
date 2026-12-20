package com.matthewmccarty.neumes.core.cantor

import com.matthewmccarty.neumes.core.ChantClef
import com.matthewmccarty.neumes.core.ChantEvent
import com.matthewmccarty.neumes.core.ChantNotationModifier
import com.matthewmccarty.neumes.core.ChantScore
import io.github.mcmxmcm.gabc.parser.GregorianDivision
import io.github.mcmxmcm.gabc.parser.GregorianNeumeForm
import io.github.mcmxmcm.gabc.parser.GregorianNotationElement
import io.github.mcmxmcm.gabc.parser.GregorianNote
import io.github.mcmxmcm.gabc.parser.GregorianNoteShape
import io.github.mcmxmcm.gabc.parser.GregorianScoreParser
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// How the cantor guide sings (ChantPlaybackController.swift): the pace and the pitch, each note's length and the
// silences at the bars, after the Solesmes way, and the voices it sings in, rendered as samples.

enum class ScholaPitch(val displayName: String) {
    G("G"), AFlat("A♭"), A("A"), BFlat("B♭"), B("B"), C("C");

    val semitoneOffset: Int get() = ordinal
}

enum class ChantRegister(val displayName: String, val octaveOffset: Int) {
    Low("Low", -12), High("High", 0),
}

enum class CantorGuideSound(val raw: String, val displayName: String) {
    Harp("harp", "Harp"),
    Organ("organ", "Organ"),
    SimpleTone("simpleTone", "Tone");

    companion object {
        fun fromRaw(raw: String?): CantorGuideSound? = entries.firstOrNull { it.raw == raw }
    }
}

/** A note to sing, with how long it's held and the silence after it, and where it stands in its phrase and syllable. */
class CantorGuidePerformanceEvent(
    val event: ChantEvent,
    val durationWeight: Double,
    val followingSilenceWeight: Double,
    val startsPhrase: Boolean,
    val endsPhrase: Boolean,
    val startsSyllable: Boolean,
    val endsSyllable: Boolean,
)

/** A voice of the guide: each note, as it's wanted, as mono samples at the voice's rate. */
interface CantorGuideRenderer {
    fun render(performanceEvent: CantorGuidePerformanceEvent, tempo: Double, transposition: Int, clef: GABCClef, register: ChantRegister): FloatArray
}

/** The lengths of a note and of the silence after it, in frames. */
internal class NoteFrames(performanceEvent: CantorGuidePerformanceEvent, tempo: Double, sampleRate: Double) {
    val note: Int
    val silence: Int

    init {
        val safeTempo = max(0.1, tempo)
        val noteSeconds = max(0.09, CantorGuideSynthesizer.SECONDS_PER_BEAT * performanceEvent.durationWeight / safeTempo)
        val silenceSeconds = CantorGuideSynthesizer.SECONDS_PER_BEAT * performanceEvent.followingSilenceWeight / safeTempo
        note = max(1, (noteSeconds * sampleRate).toInt())
        silence = max(0, (silenceSeconds * sampleRate).toInt())
    }

    val total: Int get() = max(1, note + silence)
}

internal fun smoothTransition(start: Double, end: Double, progress: Double): Double {
    val clamped = progress.coerceIn(0.0, 1.0)
    val eased = 0.5 - 0.5 * cos(PI * clamped)
    return start + (end - start) * eased
}

/**
 * The modeled organ (`ModeledOrganRenderer`): a principal's harmonics, each note sounding and ceasing with a short
 * swell, as a pipe speaks.
 */
class ModeledOrganRenderer(private val sampleRate: Double) : CantorGuideRenderer {
    override fun render(performanceEvent: CantorGuidePerformanceEvent, tempo: Double, transposition: Int, clef: GABCClef, register: ChantRegister): FloatArray {
        val frames = NoteFrames(performanceEvent, tempo, sampleRate)
        val output = FloatArray(frames.total)
        val frequency = CantorGuideSynthesizer.frequency(performanceEvent.event, transposition, clef)
        val attackFrames = max(1, min(frames.note, (ATTACK_SECONDS * sampleRate).toInt()))
        val releaseFrames = max(1, min(frames.note, (RELEASE_SECONDS * sampleRate).toInt()))
        for (frame in 0 until frames.note) {
            val time = frame / sampleRate
            var tone = 0.0
            for ((index, amplitude) in HARMONIC_AMPLITUDES.withIndex()) {
                val harmonic = index + 1
                val harmonicFrequency = harmonic * frequency
                if (harmonicFrequency >= sampleRate * 0.45) continue
                tone += amplitude * sin(2 * PI * harmonicFrequency * time + harmonic * HARMONIC_PHASE_OFFSET)
            }
            val attack = 0.5 - 0.5 * cos(PI * min(1.0, frame.toDouble() / attackFrames))
            val release = 0.5 - 0.5 * cos(PI * min(1.0, (frames.note - frame - 1).toDouble() / releaseFrames))
            output[frame] = (tone * min(attack, release) * OUTPUT_GAIN).toFloat()
        }
        return output
    }

    companion object {
        private const val ATTACK_SECONDS = 0.022
        private const val RELEASE_SECONDS = 0.085
        private const val HARMONIC_PHASE_OFFSET = 0.417
        private const val OUTPUT_GAIN = 0.575_8

        /** As little room as a cantor's guide needs, so that the organ is heard as a guide and not a performance. */
        const val REVERB_WET_DRY_MIX = 4f
        val HARMONIC_AMPLITUDES = doubleArrayOf(1.0, 0.62, 0.20, 0.077, 0.019, 0.016, 0.024, 0.006, 0.001)
    }
}

/**
 * A plain tone like a pitch pipe's, dry (`PitchPipeRenderer`): a few soft harmonics, gliding between notes, swelling
 * into a phrase and easing out of it, with a slight lift at each syllable.
 */
class PitchPipeRenderer(private val sampleRate: Double) : CantorGuideRenderer {
    private var phase = 0.0
    private var previousFrequency: Double? = null

    override fun render(performanceEvent: CantorGuidePerformanceEvent, tempo: Double, transposition: Int, clef: GABCClef, register: ChantRegister): FloatArray {
        val frames = NoteFrames(performanceEvent, tempo, sampleRate)
        val noteFrames = frames.note
        val output = FloatArray(frames.total)
        if (performanceEvent.startsPhrase) {
            phase = 0.0
            previousFrequency = null
        }
        val targetFrequency = CantorGuideSynthesizer.frequency(performanceEvent.event, transposition, clef)
        val startingFrequency = previousFrequency ?: targetFrequency
        val transitionFrames = if (startingFrequency == targetFrequency) 0 else min(noteFrames, max(1, (TRANSITION_SECONDS * sampleRate).toInt()))
        val shouldRelease = performanceEvent.endsPhrase || frames.silence > 0
        val startLevel = if (performanceEvent.startsPhrase) 0.0 else if (performanceEvent.startsSyllable) 0.88 else 1.0
        val endLevel = if (shouldRelease) 0.0 else if (performanceEvent.endsSyllable) 0.88 else 1.0
        val attackSeconds = if (startLevel == 0.0) PHRASE_ATTACK_SECONDS else SYLLABLE_PULSE_SECONDS
        val releaseSeconds = if (endLevel == 0.0) PHRASE_RELEASE_SECONDS else SYLLABLE_PULSE_SECONDS
        val attackFrames = max(1, min(noteFrames / 3, (attackSeconds * sampleRate).toInt()))
        val releaseFrames = max(1, min(noteFrames / 3, (releaseSeconds * sampleRate).toInt()))

        for (frame in 0 until noteFrames) {
            val transitionProgress = if (transitionFrames == 0) 1.0 else min(1.0, frame.toDouble() / transitionFrames)
            val frequency = smoothTransition(startingFrequency, targetFrequency, transitionProgress)
            phase += 2 * PI * frequency / sampleRate
            if (phase >= 2 * PI) phase %= 2 * PI
            var tone = 0.0
            for ((index, amplitude) in HARMONIC_AMPLITUDES.withIndex()) {
                val harmonic = index + 1
                if (harmonic * frequency >= sampleRate * 0.48) continue
                tone += amplitude * sin(harmonic * phase)
            }
            val attack = smoothTransition(startLevel, 1.0, min(1.0, frame.toDouble() / attackFrames))
            val release = smoothTransition(endLevel, 1.0, min(1.0, (noteFrames - frame - 1).toDouble() / releaseFrames))
            output[frame] = (tone * min(attack, release) * OUTPUT_GAIN).toFloat()
        }
        previousFrequency = if (shouldRelease) null else targetFrequency
        return output
    }

    private companion object {
        const val TRANSITION_SECONDS = 0.018
        const val PHRASE_ATTACK_SECONDS = 0.045
        const val PHRASE_RELEASE_SECONDS = 0.08
        const val SYLLABLE_PULSE_SECONDS = 0.018
        val HARMONIC_AMPLITUDES = doubleArrayOf(1.0, 0.22, 0.10, 0.045, 0.02)
        val OUTPUT_GAIN = 0.62 / HARMONIC_AMPLITUDES.sum()
    }
}

/** How the guide sings a chant: its notes' lengths and the silences at its bars, after the Solesmes way, and their pitches. */
object CantorGuideSynthesizer {
    private const val G4_FREQUENCY = 392.0

    /**
     * The length of a simple note at a tempo of 100%, for every voice. It was first 0.38 of a second, which is quick
     * for chant and let the tempo be raised to a pace no chant is sung at. The pace then had at 70% is now the
     * measure, so that the tempo runs from very slow to about the former 100%.
     */
    const val SECONDS_PER_BEAT = 0.38 / 0.7

    fun seconds(event: ChantEvent, tempo: Double): Double = max(0.09, SECONDS_PER_BEAT * event.durationWeight / max(0.1, tempo))

    fun performance(selectedEvents: List<ChantEvent>, score: ChantScore): List<CantorGuidePerformanceEvent> {
        if (selectedEvents.isEmpty()) return emptyList()
        val semantics = notationSemantics(score)
        fun silenceAfter(event: ChantEvent, next: ChantEvent?): Double =
            semantics.divisionAfterEvent[event.id]?.let(::silenceWeight) ?: fallbackSilenceWeight(event, next)
        // The compiled timeline holds an event for every pitch letter of the score, a custos among them. A custos
        // guides the eye to the pitch that follows and is not sung: the notes on either side of it are performed as
        // neighbours.
        val sungEvents = selectedEvents.filter { semantics.notesByEventId[it.id]?.note?.isCustos != true }
        return sungEvents.flatMapIndexed { index, event ->
            val previous = sungEvents.getOrNull(index - 1)
            val next = sungEvents.getOrNull(index + 1)
            val silenceWeight = silenceAfter(event, next)
            val previousSilence = previous?.let { silenceAfter(it, event) } ?: 0.0
            val performed = CantorGuidePerformanceEvent(
                event = event,
                durationWeight = durationWeight(index, sungEvents, semantics.notesByEventId),
                followingSilenceWeight = silenceWeight,
                startsPhrase = index == 0 || previousSilence > 0,
                endsPhrase = index == sungEvents.lastIndex || silenceWeight > 0,
                startsSyllable = previous?.syllableID != event.syllableID,
                endsSyllable = next?.syllableID != event.syllableID,
            )
            repetitions(performed, semantics.notesByEventId[event.id]?.note?.repetitionCount ?: 1)
        }
    }

    /**
     * A note written twice or thrice (`hvv`, `hsss`) has a single event in the timeline, and is sung as often as it
     * is written: each note but the last an ordinary one, and the last with whatever lengthening, pause, and close of
     * phrase or syllable the written signs give it.
     */
    private fun repetitions(performed: CantorGuidePerformanceEvent, count: Int): List<CantorGuidePerformanceEvent> {
        if (count <= 1) return listOf(performed)
        return (0 until count).map { repetition ->
            val isFirst = repetition == 0
            val isLast = repetition == count - 1
            CantorGuidePerformanceEvent(
                event = performed.event,
                durationWeight = if (isLast) performed.durationWeight else min(1.0, performed.durationWeight),
                followingSilenceWeight = if (isLast) performed.followingSilenceWeight else 0.0,
                startsPhrase = isFirst && performed.startsPhrase,
                endsPhrase = isLast && performed.endsPhrase,
                startsSyllable = isFirst && performed.startsSyllable,
                endsSyllable = isLast && performed.endsSyllable,
            )
        }
    }

    private class NotationSemantics(
        val notesByEventId: Map<String, SemanticNote> = emptyMap(),
        val divisionAfterEvent: Map<String, GregorianDivision> = emptyMap(),
    )

    private class SemanticNote(val note: GregorianNote, val neumeForm: GregorianNeumeForm) {
        val isSalicusPulse: Boolean
            get() = note.hasIctus && (neumeForm == GregorianNeumeForm.Salicus || neumeForm == GregorianNeumeForm.SalicusFlexus)
    }

    private fun notationSemantics(score: ChantScore): NotationSemantics {
        val gabc = if ("%%" in score.gabc) score.gabc else "%%${score.gabc}"
        val notation = runCatching { GregorianScoreParser.parse(gabc, score.timeline) }.getOrNull() ?: return NotationSemantics()
        val notes = HashMap<String, SemanticNote>()
        val divisions = HashMap<String, GregorianDivision>()
        var lastEventId: String? = null
        for (element in notation.elements) {
            when (element) {
                is GregorianNotationElement.Neume -> for (note in element.neume.notes) {
                    notes[note.id] = SemanticNote(note, element.neume.form)
                    // A division written after a custos closes the phrase of the last note sung before it.
                    if (!note.isCustos) lastEventId = note.id
                }
                is GregorianNotationElement.Division -> lastEventId?.let { divisions[it] = element.division }
                else -> Unit
            }
        }
        return NotationSemantics(notes, divisions)
    }

    private fun durationWeight(index: Int, events: List<ChantEvent>, notesByEventId: Map<String, SemanticNote>): Double {
        val event = events[index]
        val semantic = notesByEventId[event.id]
        val hasMora = semantic?.note?.hasMora ?: (ChantNotationModifier.Mora in event.modifiers)
        val hasEpisema = semantic?.note?.hasEpisema ?: (ChantNotationModifier.Episema in event.modifiers)
        fun episema(of: ChantEvent) = notesByEventId[of.id]?.note?.hasEpisema ?: (ChantNotationModifier.Episema in of.modifiers)

        // The compiler's additive timing hints are taken away before the values below are given by context; a
        // deliberately unusual weight is kept.
        var baseline = event.durationWeight
        if (ChantNotationModifier.PhraseBoundary in event.modifiers) baseline -= 0.4
        if (ChantNotationModifier.Mora in event.modifiers) baseline -= 0.5
        if (ChantNotationModifier.Episema in event.modifiers) baseline -= 0.25
        baseline = max(0.01, baseline)

        if (hasMora) return max(baseline, 2.0)
        // In a salicus the marked note is broadened; the rule for the note before belongs to the quilisma.
        if (semantic?.isSalicusPulse == true) return max(baseline, 1.8)
        events.getOrNull(index + 1)?.let { next ->
            val nextSemantic = notesByEventId[next.id]
            val nextHasDoubleMora = (nextSemantic?.note?.moraCount ?: 0) > 1
            val nextIsQuilisma = nextSemantic?.note?.shape == GregorianNoteShape.Quilisma || ChantNotationModifier.Quilisma in next.modifiers
            if (nextHasDoubleMora || nextIsQuilisma) return max(baseline, 1.8)
        }
        if (hasEpisema) {
            var neighboringEpisemata = 1
            events.getOrNull(index - 1)?.let { if (episema(it)) neighboringEpisemata += 1 }
            events.getOrNull(index + 1)?.let { if (episema(it)) neighboringEpisemata += 1 }
            return max(baseline, 1 + 0.9 / neighboringEpisemata)
        }
        return baseline
    }

    private fun silenceWeight(division: GregorianDivision): Double = when (division) {
        GregorianDivision.Minima -> 0.0
        GregorianDivision.Minor -> 1.0
        GregorianDivision.Major, GregorianDivision.Final -> 2.0
    }

    private fun fallbackSilenceWeight(event: ChantEvent, next: ChantEvent?): Double {
        if (ChantNotationModifier.PhraseBoundary !in event.modifiers) return 0.0
        if (next != null && next.phraseID == event.phraseID) return 0.0
        return 1.0
    }

    fun semitoneOffset(event: ChantEvent, clef: GABCClef = GABCClef.C3): Int {
        val eventClef = event.clef?.let(GABCClef::of) ?: clef
        var semitones = eventClef.semitoneOffset(event.relativePitch)
        val flattened = eventClef.appliesDefaultFlat(event.relativePitch)
        when {
            ChantNotationModifier.Flat in event.modifiers && !flattened -> semitones -= 1
            ChantNotationModifier.Natural in event.modifiers && flattened -> semitones += 1
            ChantNotationModifier.Sharp in event.modifiers -> semitones += if (flattened) 2 else 1
        }
        return semitones
    }

    fun frequency(event: ChantEvent, transposition: Int, clef: GABCClef = GABCClef.C3): Double =
        G4_FREQUENCY * 2.0.pow((semitoneOffset(event, clef) + transposition) / 12.0)

    /** The MIDI note of a pitch, as the harp's samples are keyed. */
    fun midiNote(event: ChantEvent, transposition: Int, clef: GABCClef = GABCClef.C3): Int =
        67 + semitoneOffset(event, clef) + transposition
}

/** A clef as the guide reads pitches from it: where its do (or fa) stands, and whether it flattens ti. */
data class GABCClef(val kind: ChantClef.Kind, val line: Int, val flattensB: Boolean = false) {
    fun semitoneOffset(staffStep: Int): Int {
        val offset = diatonicOffsetFromC(staffStep)
        val octave = floor(offset / 7.0).toInt()
        val scaleIndex = offset - octave * 7
        var semitones = octave * 12 + NATURAL_SEMITONES_FROM_C[scaleIndex]
        if (flattensB && scaleIndex == 6) semitones -= 1
        return semitones
    }

    fun appliesDefaultFlat(staffStep: Int): Boolean {
        if (!flattensB) return false
        val offset = diatonicOffsetFromC(staffStep)
        val octave = floor(offset / 7.0).toInt()
        return offset - octave * 7 == 6
    }

    private fun diatonicOffsetFromC(staffStep: Int): Int {
        // GABC's h is Exsurge's staff position 1; the clef lines stand at -3, -1, 1 and 3. An F clef places C three
        // steps lower.
        val noteStaffPosition = staffStep + 1
        val clefStaffPosition = 2 * line - 5
        val cStaffPosition = if (kind == ChantClef.Kind.C) clefStaffPosition else clefStaffPosition - 3
        return noteStaffPosition - cStaffPosition
    }

    companion object {
        val C3 = GABCClef(ChantClef.Kind.C, 3)
        private val NATURAL_SEMITONES_FROM_C = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        private val clefToken = Regex("""\((cb?[1-4]|f[1-4])""")

        fun of(clef: ChantClef) = GABCClef(clef.kind, clef.line, clef.flattensB)

        /** The clef a score opens with, after its header. */
        fun of(gabc: String): GABCClef {
            val body = gabc.split("%%", limit = 2).last()
            val token = clefToken.find(body)?.groupValues?.get(1) ?: return C3
            return GABCClef(
                if (token.first() == 'f') ChantClef.Kind.F else ChantClef.Kind.C,
                token.last().digitToIntOrNull() ?: 3,
                flattensB = token.startsWith("cb"),
            )
        }
    }
}

/**
 * What the cantor guide's bar calls the chant it sings (`CantorGuideTitle`): its incipit, or, where the incipit is a
 * bare versicle or response mark, the words the score sings.
 */
object CantorGuideTitle {
    private val marks = setOf("V/", "V/.", "R/", "R/.", "℣", "℣.", "℟", "℟.")

    fun text(score: ChantScore): String {
        if (score.incipit.trim() !in marks) return score.incipit
        val parsed = runCatching { GregorianScoreParser.parse(score.gabc, score.timeline) }.getOrNull() ?: return score.incipit
        val line = StringBuilder()
        fun append(text: String, startsWord: Boolean) {
            if (text.isEmpty()) return
            if (startsWord && line.isNotEmpty()) line.append(' ')
            line.append(text)
        }
        for (element in parsed.elements) {
            when (element) {
                is GregorianNotationElement.LyricMark -> if (element.mark.text.trim() !in marks) append(element.mark.text, element.mark.startsWord)
                is GregorianNotationElement.Neume -> append(element.neume.lyric, element.neume.startsWord)
                else -> Unit
            }
        }
        return line.ifEmpty { score.incipit }.toString()
    }
}
