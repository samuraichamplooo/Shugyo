package dev.shugyo.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import dev.shugyo.App
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The podcast's voices, the same ones Yomiage reads with: Kokoro (54 voices) and Supertonic (10), both
 * running on the phone through sherpa-onnx. Free, offline, no daily limits. Each pack is downloaded once.
 */
object OnDevice {
    private const val TAG = "OnDevice"
    const val SAMPLE_RATE = 24000
    /** Processor cores for the voice models: 4 keeps speech well ahead of playback. */
    const val THREADS = 4

    /** A podcast is playing (the models stay loaded). */
    @Volatile var busy = false

    /** The voice library couldn't load (a phone it wasn't built for): the phone's own voice reads instead. */
    @Volatile var broken = false
        private set

    fun refresh(context: Context) {
        KokoroPack.refresh(context)
        SupertonicPack.refresh(context)
    }

    private fun packOf(v: Voice): ModelPack = if (v.engine == VoiceEngine.SUPERTONIC) SupertonicPack else KokoroPack

    /** [v] if its pack is installed; Kokoro's Heart if only Kokoro is; null if neither (or the library won't load). */
    fun usable(context: Context, v: Voice): Voice? = when {
        broken -> null
        packOf(v).isReady(context) -> v
        KokoroPack.isReady(context) -> Voices.fallback
        else -> null
    }

    /** Audio for [text] in [voice] at 24 kHz, samples in [-1, 1]; null if it can't be made. */
    fun synth(context: Context, text: String, voice: Voice, speed: Float): FloatArray? {
        if (broken) return null
        return try {
            when (voice.engine) {
                VoiceEngine.KOKORO -> KokoroEngine.synth(context, text, voice, speed)
                VoiceEngine.SUPERTONIC -> SupertonicEngine.synth(context, text, voice.remote.toIntOrNull() ?: 0, speed)
                    ?.let { (s, rate) -> Resample.to(s, rate, SAMPLE_RATE) }
            }
        } catch (e: Throwable) {
            if (e is UnsatisfiedLinkError || e is ExceptionInInitializerError || e is NoClassDefFoundError) broken = true
            Log.e(TAG, "synth failed", e)
            null
        }
    }

    /** Loads a voice's model in the background, so the first line starts sooner. */
    fun preload(context: Context, v: Voice) {
        val use = usable(context, v) ?: return
        if (use.engine != VoiceEngine.KOKORO) return
        try {
            KokoroEngine.preload(context, use)
        } catch (e: Throwable) {
            Log.w(TAG, "preload failed", e)
        }
    }

    // ---------------------------------------------------------------- hearing a voice

    private val _sample = MutableStateFlow("")
    /** The voice code being sampled now ("" when none). */
    val sample: StateFlow<String> = _sample
    @Volatile private var sampleTrack: AudioTrack? = null

    /** Says a line in [v] so you can hear it. */
    fun hear(v: Voice, line: String) {
        if (_sample.value.isNotEmpty()) return
        _sample.value = v.code
        Thread({
            try {
                val app = App.instance
                val use = usable(app, v)
                val s = if (use != null) synth(app, line, use, 1f) else null
                if (s != null) play(s)
            } finally {
                _sample.value = ""
            }
        }, "voice-sample").start()
    }

    private fun play(s: FloatArray) {
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(s.size * 4)
                .build()
        } catch (e: Exception) {
            return
        }
        try {
            sampleTrack = t
            t.write(s, 0, s.size, AudioTrack.WRITE_BLOCKING)
            t.play()
            Thread.sleep(s.size * 1000L / SAMPLE_RATE + 150)
        } catch (e: Exception) {
            // Done either way.
        } finally {
            sampleTrack = null
            try {
                t.release()
            } catch (e: Exception) {
                // Fine.
            }
        }
    }
}
