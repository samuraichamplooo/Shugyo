package dev.shugyo.game

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import dev.shugyo.App
import dev.shugyo.voice.OnDevice
import dev.shugyo.voice.Voice

/**
 * Speaks an episode's lines with the on-device voices, from line [from] on. One thread makes each line's
 * audio a few lines ahead (reusing [cache]); another streams it out with natural pauses between
 * speakers. [lineAt] says which line is being heard right now, for the transcript.
 */
internal class LineStream(
    private val texts: List<String>,
    private val voices: List<Voice>,
    /** Lines that start a new part of the episode (a longer pause before them). */
    private val partStarts: Set<Int>,
    private val from: Int,
    private val speed: Float,
    private val cache: MutableMap<String, FloatArray>,
    private val attrs: AudioAttributes,
    private val onEnd: () -> Unit,
    private val onFail: (line: Int) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val lock = Object()
    private val ready = HashMap<Int, FloatArray>()
    /** Where each line starts in the stream (in frames), and which line. */
    private val marks = ArrayList<Pair<Long, Int>>()
    @Volatile private var cancelled = false
    @Volatile private var writing = from
    @Volatile private var track: AudioTrack? = null
    @Volatile private var paused = false
    /** Still making the first line (nothing to hear yet). */
    @Volatile var warming = true
        private set

    private fun key(i: Int) = "${voices[i].code}|$speed|${texts[i]}"

    fun start() {
        Thread({ make() }, "podcast-voice").apply { priority = Thread.MAX_PRIORITY }.start()
        Thread({ play() }, "podcast-play").start()
    }

    fun pause() {
        paused = true
        try {
            track?.pause()
        } catch (e: Exception) {
            // Gone.
        }
    }

    fun resume() {
        paused = false
        try {
            track?.play()
        } catch (e: Exception) {
            // Gone.
        }
    }

    fun cancel() {
        cancelled = true
        synchronized(lock) { lock.notifyAll() }
        try {
            track?.pause()
            track?.flush()
        } catch (e: Exception) {
            // Released already.
        }
    }

    /** The line being heard now (null before the first one starts). */
    fun lineAt(): Int? {
        val t = track ?: return null
        val head = try {
            t.playbackHeadPosition.toLong() and 0xffffffffL
        } catch (e: Exception) {
            return null
        }
        synchronized(lock) {
            var at: Int? = null
            for ((frame, line) in marks) if (frame <= head) at = line else break
            return at
        }
    }

    /** Makes the lines' audio, staying a few lines ahead of what's playing. */
    private fun make() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val app = App.instance
        var i = from
        while (i < texts.size && !cancelled) {
            synchronized(lock) {
                while (!cancelled && i > writing + 3) lock.wait(200)
            }
            if (cancelled) break
            val k = key(i)
            val audio = synchronized(cache) { cache[k] } ?: OnDevice.synth(app, texts[i], voices[i], speed)?.also {
                synchronized(cache) {
                    cache[k] = it
                    // Keep the cache small: the oldest lines go first.
                    while (cache.size > 40) cache.remove(cache.keys.first())
                }
            }
            if (audio == null) {
                if (!cancelled) {
                    val failed = i
                    main.post { onFail(failed) }
                }
                cancelled = true
                synchronized(lock) { lock.notifyAll() }
                return
            }
            synchronized(lock) {
                ready[i] = audio
                lock.notifyAll()
            }
            i++
        }
    }

    /** Streams each line out as it's ready. */
    private fun play() {
        val rate = OnDevice.SAMPLE_RATE
        val t = try {
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(min, rate * 4 / 2))
                .build()
        } catch (e: Exception) {
            Log.e("LineStream", "no audio track", e)
            main.post { onFail(from) }
            return
        }
        track = t
        var written = 0L
        try {
            for (i in from until texts.size) {
                val audio = synchronized(lock) {
                    while (!cancelled && i !in ready) lock.wait(200)
                    if (cancelled) null else ready.remove(i)
                } ?: break
                writing = i
                synchronized(lock) { lock.notifyAll() }
                // A breath between speakers, a longer one before a new part.
                val gap = if (i == from) 0 else if (i in partStarts) (rate * 0.7f).toInt() else (rate * 0.22f).toInt()
                if (gap > 0 && !write(t, FloatArray(gap))) break
                written += gap
                synchronized(lock) { marks.add(written to i) }
                if (warming) {
                    warming = false
                    if (!paused) t.play()
                }
                if (!write(t, audio)) break
                written += audio.size
            }
            // Let the last line finish, then say we're done.
            if (!cancelled) {
                while (!cancelled) {
                    val head = t.playbackHeadPosition.toLong() and 0xffffffffL
                    if (head >= written) break
                    Thread.sleep(60)
                }
                if (!cancelled) main.post { onEnd() }
            }
        } catch (e: Exception) {
            Log.w("LineStream", "playback stopped", e)
        } finally {
            track = null
            try {
                t.release()
            } catch (e: Exception) {
                // Fine.
            }
        }
    }

    /** Writes in small pieces so a cancel takes effect quickly; false once cancelled. */
    private fun write(t: AudioTrack, s: FloatArray): Boolean {
        var off = 0
        while (off < s.size) {
            if (cancelled) return false
            val n = minOf(2400, s.size - off)
            val w = t.write(s, off, n, AudioTrack.WRITE_BLOCKING)
            if (w < 0) return false
            off += w
        }
        return !cancelled
    }
}
