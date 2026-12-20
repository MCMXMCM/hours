package com.matthewmccarty.neumes.core.cantor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The harp's sound bank and how it is struck (`HarpSoundBank`). */
object HarpSoundBank {
    /** The samplers' global tuning, in cents. */
    const val TUNING_CORRECTION = 7f

    /** The reverb's wet/dry mix while the harp sounds, as a percentage. */
    const val REVERB_WET_DRY_MIX = 10f

    /** The velocity with which every note is struck. */
    const val NOTE_VELOCITY = 58

    /** The keys recorded, which every pitch and register of the guide can ask for. */
    val keys = 33..96
}

/**
 * The sampled harp (`SampledHarpRenderer`). On iOS two sampler voices play the sound bank, each note struck on the
 * voice the last left free, and the engine is rendered offline into the note's buffer. Android has no sampler, so the
 * bank is recorded ahead of time, by the same sampler at the same velocity and tuning, one recording for each key
 * struck and left to ring; a voice here is a place in such a recording, and everything done to the rendered frames
 * (the crossfade between voices, the articulation, the limiting) is the native arithmetic.
 *
 * [recording] gives a key's recording at this renderer's sample rate, or null when it is not to be had.
 */
class SampledHarpRenderer(
    private val sampleRate: Double,
    private val recording: (midiNote: Int) -> FloatArray?,
) : CantorGuideRenderer {
    /** A sounding voice: a recording, and how far into it the voice is. */
    private class Voice(val recording: FloatArray, var position: Int)

    private var currentVoice: Voice? = null

    override fun render(performanceEvent: CantorGuidePerformanceEvent, tempo: Double, transposition: Int, clef: GABCClef, register: ChantRegister): FloatArray {
        val frames = NoteFrames(performanceEvent, tempo, sampleRate)
        val noteFrames = frames.note
        val output = FloatArray(frames.total)
        if (performanceEvent.startsPhrase) currentVoice = null

        val midiNote = midiNote(performanceEvent, transposition, clef)
        val struck = recording(midiNote) ?: throw IllegalStateException("The harp has no recording of key $midiNote.")
        var writeOffset = 0
        val oldVoice = currentVoice
        val newVoice = Voice(struck, 0)
        currentVoice = newVoice

        if (oldVoice != null) {
            val transitionFrames = min(noteFrames, max(1, (TRANSITION_SECONDS * sampleRate).toInt()))
            renderCrossfade(
                transitionFrames,
                frames(oldVoice.recording, oldVoice.position, transitionFrames),
                frames(struck, 0, transitionFrames),
                output,
            )
            writeOffset = transitionFrames
        }
        if (writeOffset < struck.size) {
            struck.copyInto(output, writeOffset, writeOffset, min(struck.size, noteFrames))
        }
        newVoice.position = noteFrames

        // A released voice is silent, so the frames after the note stay empty.
        val shouldRelease = performanceEvent.endsPhrase || frames.silence > 0
        if (shouldRelease) currentVoice = null
        applyArticulationEnvelope(output, noteFrames, performanceEvent, shouldRelease)
        return output
    }

    /**
     * The volumes of the two voices across the crossfade: an equal-power curve held in steps of a millisecond, each at
     * the value of its midpoint, as the voices' mixers are set step by step on iOS.
     */
    private fun renderCrossfade(requestedFrames: Int, oldVoice: FloatArray, newVoice: FloatArray, output: FloatArray) {
        if (requestedFrames <= 0) return
        val stepFrames = max(1, min(requestedFrames, (sampleRate * 0.001).toInt()))
        var offset = 0
        while (offset < requestedFrames) {
            val count = min(stepFrames, requestedFrames - offset)
            val progress = min(1.0, (offset + count * 0.5) / requestedFrames)
            val oldVolume = cos(progress * PI * 0.5).toFloat()
            val newVolume = sin(progress * PI * 0.5).toFloat()
            for (frame in offset until offset + count) output[frame] = oldVoice[frame] * oldVolume + newVoice[frame] * newVolume
            offset += count
        }
    }

    /**
     * Shapes a rendered note: the attack and release of a phrase, the lighter pulse of a syllable, silence after the
     * note, the output gain, and then the peak's limit.
     */
    private fun applyArticulationEnvelope(output: FloatArray, noteFrames: Int, performanceEvent: CantorGuidePerformanceEvent, shouldRelease: Boolean) {
        val startLevel = if (performanceEvent.startsPhrase) 0.0 else if (performanceEvent.startsSyllable) 0.88 else 1.0
        val endLevel = if (shouldRelease) 0.0 else if (performanceEvent.endsSyllable) 0.88 else 1.0
        val attackSeconds = if (startLevel == 0.0) PHRASE_ATTACK_SECONDS else SYLLABLE_PULSE_SECONDS
        val releaseSeconds = if (endLevel == 0.0) PHRASE_RELEASE_SECONDS else SYLLABLE_PULSE_SECONDS
        val attackFrames = max(1, min(noteFrames / 3, (attackSeconds * sampleRate).toInt()))
        val releaseFrames = max(1, min(noteFrames / 3, (releaseSeconds * sampleRate).toInt()))
        var peak = 0f
        for (frame in output.indices) {
            val envelope = if (frame < noteFrames) {
                val attack = smoothTransition(startLevel, 1.0, min(1.0, frame.toDouble() / attackFrames))
                val release = smoothTransition(endLevel, 1.0, min(1.0, (noteFrames - frame - 1).toDouble() / releaseFrames))
                min(attack, release)
            } else {
                0.0
            }
            output[frame] *= (envelope * OUTPUT_GAIN).toFloat()
            peak = max(peak, abs(output[frame]))
        }
        if (peak > PEAK_LIMIT) {
            val gain = PEAK_LIMIT / peak
            for (frame in output.indices) output[frame] *= gain
        }
    }

    companion object {
        /** How long one voice takes to give way to the next. */
        private const val TRANSITION_SECONDS = 0.018
        private const val PHRASE_ATTACK_SECONDS = 0.006
        private const val PHRASE_RELEASE_SECONDS = 0.08
        private const val SYLLABLE_PULSE_SECONDS = 0.006
        private const val OUTPUT_GAIN = 2.4
        private const val PEAK_LIMIT = 0.9f

        /** The key struck for a note: G4, 67, at no offset. */
        fun midiNote(performanceEvent: CantorGuidePerformanceEvent, transposition: Int, clef: GABCClef): Int =
            (67 + CantorGuideSynthesizer.semitoneOffset(performanceEvent.event, clef) + transposition).coerceIn(0, 127)

        /** Frames of a recording, which is silent beyond its end. */
        private fun frames(recording: FloatArray, start: Int, count: Int): FloatArray {
            val copied = FloatArray(count)
            if (start < recording.size) recording.copyInto(copied, 0, start, min(recording.size, start + count))
            return copied
        }

        /** A recording made at one rate, read at another: each frame taken between the two it falls between. */
        fun resampled(samples: FloatArray, fromRate: Double, toRate: Double): FloatArray {
            if (fromRate == toRate) return samples
            val ratio = fromRate / toRate
            return FloatArray((samples.size / ratio).toInt()) { frame ->
                val position = frame * ratio
                val index = position.toInt()
                val fraction = (position - index).toFloat()
                val next = if (index + 1 < samples.size) samples[index + 1] else 0f
                samples[index] + (next - samples[index]) * fraction
            }
        }
    }
}
