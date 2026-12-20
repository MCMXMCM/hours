package com.matthewmccarty.neumes.cantor

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.matthewmccarty.neumes.core.cantor.HarpSoundBank
import com.matthewmccarty.neumes.core.cantor.SampledHarpRenderer
import java.nio.ByteOrder

/**
 * The harp's recordings, one of each key, decoded from the APK's FLAC as they are first wanted and kept at the
 * output's rate (see `renderHarp` in app/build.gradle.kts). Thread-safe.
 */
class HarpBank(private val context: Context) {
    private val decoded = HashMap<Pair<Int, Int>, FloatArray>()

    /** Whether the APK carries the harp, as a build on a Mac with Xcode does. */
    val isAvailable: Boolean by lazy { context.assets.list("harp")?.isNotEmpty() == true }

    /** A key's recording at a sample rate, or null for a key the harp lacks. */
    fun note(midiNote: Int, sampleRate: Int): FloatArray? {
        if (midiNote !in HarpSoundBank.keys) return null
        synchronized(decoded) { decoded[midiNote to sampleRate]?.let { return it } }
        val (samples, rate) = decode("harp/$midiNote.flac") ?: return null
        val shown = SampledHarpRenderer.resampled(samples, rate.toDouble(), sampleRate.toDouble())
        synchronized(decoded) { decoded[midiNote to sampleRate] = shown }
        return shown
    }

    /** A FLAC asset as mono float samples, and its rate. */
    private fun decode(path: String): Pair<FloatArray, Int>? {
        val extractor = MediaExtractor()
        try {
            context.assets.openFd(path).use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            if (extractor.trackCount == 0) return null
            val format = extractor.getTrackFormat(0)
            extractor.selectTrack(0)
            val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: return null)
            codec.configure(format, null, null, 0)
            codec.start()
            val samples = ArrayList<Float>(rate * 2)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            try {
                while (true) {
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            val buffer = codec.getInputBuffer(index) ?: continue
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val index = codec.dequeueOutputBuffer(info, 10_000)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val output = codec.outputFormat
                        if (output.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = output.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    } else if (index >= 0) {
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null && info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val ordered = buffer.order(ByteOrder.nativeOrder())
                            if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                val floats = ordered.asFloatBuffer()
                                while (floats.hasRemaining()) samples.add(floats.get())
                            } else {
                                val shorts = ordered.asShortBuffer()
                                while (shorts.hasRemaining()) samples.add(shorts.get() / 32_768f)
                            }
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            } finally {
                codec.stop()
                codec.release()
            }
            return samples.toFloatArray() to rate
        } catch (_: Exception) {
            return null
        } finally {
            extractor.release()
        }
    }
}
