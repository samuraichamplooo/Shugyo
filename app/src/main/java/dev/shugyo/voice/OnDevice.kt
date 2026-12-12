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
    /**
     * Processor cores for the voice models. 2 still makes speech faster than it plays (lines are made a few
     * ahead), at half the load of 4, so a long episode with the screen off doesn't strain the phone.
     */
    const val THREADS = 2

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

/**
 * Lines already spoken, saved as audio (16-bit, 24 kHz) so listening again, jumping back or changing the
 * speed never makes them twice. Up to about 300 MB; the least recently heard go first. In the app's cache,
 * so Android can clear it if space runs short.
 */
object VoiceCache {
    private const val LIMIT = 300L * 1024 * 1024
    private var sinceTrim = 0

    private fun dir(): java.io.File = java.io.File(App.instance.cacheDir, "podvoice").apply { mkdirs() }

    fun key(voice: Voice, text: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-1")
        val h = md.digest((voice.code + "|" + text).toByteArray())
        return h.joinToString("") { "%02x".format(it) }
    }

    fun get(key: String): FloatArray? {
        val f = java.io.File(dir(), "$key.pcm")
        if (!f.exists()) return null
        return try {
            val b = f.readBytes()
            val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val out = FloatArray(bb.remaining())
            for (i in out.indices) out[i] = bb.get(i) / 32768f
            f.setLastModified(System.currentTimeMillis())
            out
        } catch (e: Exception) {
            null
        }
    }

    fun put(key: String, s: FloatArray) {
        try {
            val bb = java.nio.ByteBuffer.allocate(s.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (v in s) bb.putShort((v.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
            val f = java.io.File(dir(), "$key.pcm")
            val tmp = java.io.File(dir(), "$key.tmp")
            tmp.writeBytes(bb.array())
            tmp.renameTo(f)
            if (++sinceTrim >= 25) {
                sinceTrim = 0
                trim()
            }
        } catch (e: Exception) {
            // Not saved; it's made again next time.
        }
    }

    private fun trim() {
        val files = dir().listFiles()?.filter { it.name.endsWith(".pcm") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= LIMIT) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= LIMIT * 8 / 10) break
            total -= f.length()
            f.delete()
        }
    }
}
