package com.matthewmccarty.neumes.cantor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.matthewmccarty.neumes.core.ChantEvent
import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.cantor.CantorGuidePerformanceEvent
import com.matthewmccarty.neumes.core.cantor.CantorGuideRenderer
import com.matthewmccarty.neumes.core.cantor.CantorGuideSound
import com.matthewmccarty.neumes.core.cantor.CantorGuideSynthesizer
import com.matthewmccarty.neumes.core.cantor.ChantRegister
import com.matthewmccarty.neumes.core.cantor.GABCClef
import com.matthewmccarty.neumes.core.cantor.ModeledOrganRenderer
import com.matthewmccarty.neumes.core.cantor.PitchPipeRenderer
import com.matthewmccarty.neumes.core.cantor.SampledHarpRenderer
import com.matthewmccarty.neumes.core.cantor.ScholaPitch
import kotlin.math.max

/** The guide the reader sings with, held for as long as the app runs. */
val LocalCantorGuide = staticCompositionLocalOf<ChantPlaybackController> { error("No cantor guide") }

/**
 * The cantor guide (`ChantPlaybackController`): a chant sung note by note, from its first note or a tapped one, at the
 * pace, pitch, register and voice chosen, one phrase over and over if asked, the note being sung followed on the
 * score.
 */
class ChantPlaybackController(private val context: Context) {
    var isPlaying by mutableStateOf(false)
        private set
    var currentEventId by mutableStateOf<String?>(null)
        private set
    var preparedScoreId by mutableStateOf<String?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    var tempo by mutableDoubleStateOf(DEFAULT_TEMPO)
    var loopsPhrase by mutableStateOf(false)

    private val preferences = context.getSharedPreferences("hours", Context.MODE_PRIVATE)
    private var pitch by mutableStateOf(ScholaPitch.entries.getOrNull(preferences.getInt(SCHOLA_PITCH_KEY, -1)) ?: ScholaPitch.A)
    private var register by mutableStateOf(ChantRegister.entries.getOrNull(preferences.getInt(CHANT_REGISTER_KEY, -1)) ?: ChantRegister.Low)
    /** The harp's recordings, which a build without them (one made away from Xcode) lacks. */
    private val harp = HarpBank(context)

    /** The voices the guide offers: the harp where the build carries it, the organ, and the plain tone. */
    val availableSounds: List<CantorGuideSound> by lazy {
        if (harp.isAvailable) CantorGuideSound.entries else listOf(CantorGuideSound.Organ, CantorGuideSound.SimpleTone)
    }

    private var sound by mutableStateOf(CantorGuideSound.fromRaw(preferences.getString(GUIDE_SOUND_KEY, null))?.takeIf { it in availableSounds } ?: CantorGuideSound.Organ)

    var scholaPitch: ScholaPitch
        get() = pitch
        set(value) {
            if (value == pitch) return
            pitch = value
            preferences.edit { putInt(SCHOLA_PITCH_KEY, value.ordinal) }
            restartAfterGuideSelectionChange()
        }

    var chantRegister: ChantRegister
        get() = register
        set(value) {
            if (value == register) return
            register = value
            preferences.edit { putInt(CHANT_REGISTER_KEY, value.ordinal) }
            restartAfterGuideSelectionChange()
        }

    var guideSound: CantorGuideSound
        get() = sound
        set(value) {
            if (value == sound) return
            sound = value
            preferences.edit { putString(GUIDE_SOUND_KEY, value.raw) }
            restartAfterGuideSelectionChange()
        }

    /**
     * Where every chant's do sounds: the Schola pitch, in the register chosen. Each chant is sung as it is written,
     * so that a note sounds the same in every score that writes it.
     */
    val doOffset: Int get() = scholaPitch.semitoneOffset + chantRegister.octaveOffset

    private val main = Handler(Looper.getMainLooper())
    private var activeScore: ChantScore? = null
    private var activeStartEventId: String? = null
    private var playsSingleNote = false
    private var session: CantorSession? = null

    /**
     * The device's sound, held while the guide sings, as the playback session iOS sets holds it: other apps' sound
     * pauses for it, and a call, or another app taking the sound, ends it.
     */
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener({ change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                if (session != null) stop()
            }
        }, main)
        .build()
    private var holdsFocus = false

    /** Unplugged headphones stop the guide, rather than sing on through the speaker. */
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) stop()
        }
    }
    private var listensForNoise = false

    /** Makes a score the guide's, without singing it; a new score forgets where the last was started. */
    fun prepare(score: ChantScore) {
        if (preparedScoreId != score.id) {
            stop()
            activeStartEventId = null
        }
        errorMessage = null
        activeScore = score
        preparedScoreId = score.id
    }

    fun toggle(score: ChantScore) {
        if (isPlaying && preparedScoreId == score.id) stop()
        else play(score, if (preparedScoreId == score.id) activeStartEventId else null)
    }

    fun play(score: ChantScore, fromEventId: String? = null) = play(score, fromEventId, singleNote = false)

    fun playNote(score: ChantScore, eventId: String) = play(score, eventId, singleNote = true)

    private fun play(score: ChantScore, fromEventId: String?, singleNote: Boolean) {
        endSession()
        isPlaying = false
        currentEventId = null
        activeScore = score
        preparedScoreId = score.id
        activeStartEventId = fromEventId
        playsSingleNote = singleNote

        val selected = if (singleNote) score.timeline.events.filter { it.id == fromEventId } else selectedEvents(score, fromEventId)
        val timeline = CantorGuideSynthesizer.performance(selected, score)
        if (timeline.isEmpty()) {
            errorMessage = "This chant has no playable notes."
            return
        }
        if (!holdsFocus) {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                errorMessage = "The cantor guide can’t sing during a call."
                return
            }
            holdsFocus = true
        }
        isPlaying = true
        errorMessage = null
        // The chant as it is written, its do on the Schola pitch.
        val transposition = doOffset
        currentEventId = timeline[0].event.id
        val started = CantorSession(
            timeline,
            loops = loopsPhrase && !singleNote,
            tempo = tempo,
            transposition = transposition,
            clef = GABCClef.of(score.gabc),
            register = chantRegister,
            sound = guideSound,
            attributes = attributes,
            harp = harp,
        )
        session = started
        started.onEvent = { position -> main.post { if (session === started) currentEventId = timeline[position].event.id } }
        started.onEnd = { main.post { if (session === started) stop() } }
        started.onError = { message ->
            main.post {
                if (session === started) {
                    endSession()
                    isPlaying = false
                    currentEventId = null
                    errorMessage = "Couldn’t start audio output. $message"
                }
            }
        }
        if (!listensForNoise) {
            ContextCompat.registerReceiver(context, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
            listensForNoise = true
        }
        started.start()
    }

    fun restartIfPlaying(score: ChantScore) {
        if (!isPlaying || preparedScoreId != score.id) return
        play(score, activeStartEventId, playsSingleNote)
    }

    private fun restartAfterGuideSelectionChange() {
        val score = activeScore ?: return
        if (isPlaying) play(score, activeStartEventId, playsSingleNote)
    }

    fun stop() {
        endSession()
        isPlaying = false
        currentEventId = null
    }

    private fun endSession() {
        session?.cancel()
        session = null
        if (holdsFocus) {
            audio.abandonAudioFocusRequest(focus)
            holdsFocus = false
        }
        if (listensForNoise) {
            runCatching { context.unregisterReceiver(noisy) }
            listensForNoise = false
        }
    }

    private fun selectedEvents(score: ChantScore, fromEventId: String?): List<ChantEvent> {
        val events = score.timeline.events
        val startIndex = fromEventId?.let { id -> events.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: 0
        if (startIndex !in events.indices) return emptyList()
        val remaining = events.drop(startIndex)
        val phraseId = remaining.firstOrNull()?.phraseID
        if (!loopsPhrase || phraseId == null) return remaining
        return remaining.takeWhile { it.phraseID == phraseId }
    }

    companion object {
        const val DEFAULT_TEMPO = 1.0
        private const val SCHOLA_PITCH_KEY = "cantorGuide.scholaPitch"
        private const val CHANT_REGISTER_KEY = "cantorGuide.register"
        private const val GUIDE_SOUND_KEY = "cantorGuide.sound"
    }
}

/**
 * One singing of a chant, on a thread of its own: each note rendered as it's wanted and written to the audio output a
 * little ahead of where it's heard, the note sounding told as it's reached. Stopped, it fades out over a few
 * milliseconds rather than cutting the tone off.
 */
private class CantorSession(
    private val timeline: List<CantorGuidePerformanceEvent>,
    private val loops: Boolean,
    private val tempo: Double,
    private val transposition: Int,
    private val clef: GABCClef,
    private val register: ChantRegister,
    private val sound: CantorGuideSound,
    private val attributes: AudioAttributes,
    private val harp: HarpBank,
) : Thread("cantor-guide") {
    @Volatile private var cancelled = false
    var onEvent: (Int) -> Unit = {}
    var onEnd: () -> Unit = {}
    var onError: (String) -> Unit = {}

    fun cancel() {
        cancelled = true
    }

    private fun event(position: Int): CantorGuidePerformanceEvent? = when {
        position < 0 || timeline.isEmpty() -> null
        loops -> timeline[position % timeline.size]
        else -> timeline.getOrNull(position)
    }

    override fun run() {
        val rate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC).takeIf { it > 0 } ?: 48_000
        val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        // A tenth of a second ahead: enough not to falter, little enough to follow a change at once.
        val bufferBytes = max(minimum, rate / 10 * 4)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(bufferBytes)
                .build()
        } catch (e: Exception) {
            onError(e.message.orEmpty())
            return
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            onError("No audio output is currently available.")
            return
        }
        val renderer: CantorGuideRenderer = when (sound) {
            CantorGuideSound.SimpleTone -> PitchPipeRenderer(rate.toDouble())
            CantorGuideSound.Organ -> ModeledOrganRenderer(rate.toDouble())
            CantorGuideSound.Harp -> {
                // Each key the chant strikes is made ready before the first note sounds, so none falters.
                for (event in timeline.distinctBy { SampledHarpRenderer.midiNote(it, transposition, clef) }) {
                    harp.note(SampledHarpRenderer.midiNote(event, transposition, clef), rate)
                }
                SampledHarpRenderer(rate.toDouble()) { key -> harp.note(key, rate) }
            }
        }
        // Where each note written begins, in frames, until it has been heard.
        val starts = ArrayDeque<Pair<Int, Long>>()
        val silence = FloatArray(rate / 50)
        var written = 0L
        var position = 0
        var reported = -1
        var pending: FloatArray? = null
        var offset = 0
        // Where the music ends, once the last note is written: silence follows, so the output plays to it.
        var musicEnd = -1L
        try {
            track.play()
            while (!cancelled) {
                if (pending == null) {
                    val next = if (musicEnd < 0) event(position) else null
                    if (next != null) {
                        pending = renderer.render(next, tempo, transposition, clef, register)
                        starts.addLast(position to written)
                        position += 1
                    } else {
                        if (musicEnd < 0) musicEnd = written
                        pending = silence
                    }
                    offset = 0
                }
                val chunk = pending
                val count = track.write(chunk, offset, chunk.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                if (count < 0) {
                    onError("The audio output failed ($count).")
                    break
                }
                offset += count
                written += count
                if (offset >= chunk.size) pending = null
                if (count == 0) sleep(6)

                val head = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
                while (starts.size > 1 && starts[1].second <= head) starts.removeFirst()
                val sounding = starts.firstOrNull()?.takeIf { it.second <= head || reported < 0 }?.first
                if (sounding != null && sounding != reported) {
                    reported = sounding
                    onEvent(sounding % timeline.size)
                }
                if (musicEnd >= 0 && head >= musicEnd) {
                    onEnd()
                    break
                }
            }
        } catch (e: Exception) {
            if (!cancelled) onError(e.message.orEmpty())
        } finally {
            // The output's own ramp fades the tone to silence before it's paused, so it isn't cut off with a click.
            runCatching {
                track.setVolume(0f)
                sleep(40)
                track.pause()
                track.flush()
            }
            track.release()
        }
    }
}
