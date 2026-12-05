package dev.shugyo.build

import android.media.AudioAttributes
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaPlayer
import dev.shugyo.App
import dev.shugyo.ai.AudioTags
import dev.shugyo.ai.GeminiVoice
import dev.shugyo.data.Prefs
import dev.shugyo.game.PodcastPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Studio voices for the podcast: each episode is recorded once with Google's Gemini speech models
 * (two real-sounding hosts, your choice of voices), in a few parts of a few minutes each, then saved
 * as compressed audio for offline listening. The transcript follows along: each line's start is found
 * from the pauses between turns.
 */
object StudioAudio {
    /** A Gemini voice: its name, how Google describes it, and whether it's on the deeper side. */
    class Voice(val name: String, val about: String, val deep: Boolean)

    val voices = listOf(
        Voice("Charon", "Informative", true), Voice("Sadaltager", "Knowledgeable", true),
        Voice("Rasalgethi", "Informative", true), Voice("Iapetus", "Clear", true),
        Voice("Achird", "Friendly", true), Voice("Algieba", "Smooth", true),
        Voice("Umbriel", "Easy-going", true), Voice("Zubenelgenubi", "Casual", true),
        Voice("Puck", "Upbeat", true), Voice("Fenrir", "Excitable", true),
        Voice("Sadachbia", "Lively", true), Voice("Orus", "Firm", true),
        Voice("Alnilam", "Firm", true), Voice("Schedar", "Even", true),
        Voice("Enceladus", "Breathy", true), Voice("Algenib", "Gravelly", true),
        Voice("Zephyr", "Bright", false), Voice("Leda", "Youthful", false),
        Voice("Laomedeia", "Upbeat", false), Voice("Autonoe", "Bright", false),
        Voice("Aoede", "Breezy", false), Voice("Callirrhoe", "Easy-going", false),
        Voice("Sulafat", "Warm", false), Voice("Achernar", "Soft", false),
        Voice("Vindemiatrix", "Gentle", false), Voice("Kore", "Firm", false),
        Voice("Erinome", "Clear", false), Voice("Despina", "Smooth", false),
        Voice("Pulcherrima", "Forward", false), Voice("Gacrux", "Mature", false),
    )

    fun voice(name: String) = voices.firstOrNull { it.name == name }

    private const val SENSEI_STYLE =
        "a warm, knowledgeable teacher with a smile in their voice: calm, clear and unhurried on key terms, with a gentle sense of humor"
    private const val PARTNER_STYLE =
        "an energetic, curious study buddy who reacts with genuine excitement and surprise and sounds like they're having fun"

    /** A recorded stretch of an episode: lines [first]..[last] in one audio file. */
    class Part(val first: Int, val last: Int, val file: File, private val starts: IntArray, val ms: Int) {
        operator fun contains(line: Int) = line in first..last
        fun startOf(line: Int) = starts.getOrElse(line - first) { 0 }
        fun lineAt(pos: Int): Int {
            var k = 0
            for (i in starts.indices) if (starts[i] <= pos) k = i
            return first + k
        }
    }

    /** About this many characters per recording (a few minutes of talk; well inside the model's limits). */
    private const val MAX_CHARS = 4800

    private class Chunk(val first: Int, val last: Int, val hash: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val one = Mutex()
    private val stopped: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    private val _recording = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Episodes being recorded: "deckId|episodeId" → a progress line (starting with ⚠ if it stopped). */
    val recording: StateFlow<Map<String, String>> = _recording

    private val _version = MutableStateFlow(0)

    /** Goes up whenever audio is added or removed. */
    val version: StateFlow<Int> = _version

    /** Studio voices are on and there's a Gemini key to record with. */
    fun available() = Prefs.current.podStudio && Prefs.current.geminiKey.isNotBlank()

    private fun root() = File(App.instance.filesDir, "podcasts/audio")
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_").take(48) + "-" + Integer.toHexString(s.hashCode())
    private fun dir(deckId: String, epId: String) = File(root(), "${safe(deckId)}/${safe(epId)}")

    private fun voicesKey() = "${Prefs.current.voiceSensei}|${Prefs.current.voicePartner}"

    /** Splits an episode into recordings: whole segments together where they fit, long ones by lines. */
    private fun chunks(ep: Episode): List<Chunk> {
        val lines = ep.lines
        val out = ArrayList<Chunk>()
        val voices = voicesKey()
        var first = 0
        var at = 0
        var chars = 0
        fun close() {
            if (at > first) {
                val md = MessageDigest.getInstance("SHA-1")
                md.update(voices.toByteArray())
                for (i in first until at) md.update("\n${lines[i].who}:${lines[i].text}".toByteArray())
                out.add(Chunk(first, at - 1, md.digest().joinToString("") { "%02x".format(it) }.take(16)))
            }
            first = at
            chars = 0
        }
        for (seg in ep.segments) {
            val segChars = seg.lines.sumOf { it.text.length + 12 }
            if (chars > 0 && chars + segChars > MAX_CHARS) close()
            if (segChars > MAX_CHARS) {
                for (l in seg.lines) {
                    val c = l.text.length + 12
                    if (chars > 0 && chars + c > MAX_CHARS) close()
                    chars += c
                    at++
                }
            } else {
                chars += segChars
                at += seg.lines.size
            }
        }
        close()
        return out
    }

    private fun audioOf(d: File, hash: String): File? =
        File(d, "$hash.m4a").takeIf { it.exists() } ?: File(d, "$hash.wav").takeIf { it.exists() }

    private fun hasPart(d: File, c: Chunk) = File(d, "${c.hash}.json").exists() && audioOf(d, c.hash) != null

    private val cache = HashMap<String, List<Part?>>()

    /** The episode's recordings in order (null where a part isn't recorded with the current voices). */
    fun parts(deckId: String, ep: Episode): List<Part?> {
        val k = "$deckId|${ep.id}|${ep.made}|${voicesKey()}|${_version.value}"
        synchronized(cache) { cache[k]?.let { return it } }
        val d = dir(deckId, ep.id)
        val list = chunks(ep).map { c ->
            val a = audioOf(d, c.hash) ?: return@map null
            val j = try {
                JSONObject(File(d, "${c.hash}.json").readText())
            } catch (e: Exception) {
                return@map null
            }
            val st = j.optJSONArray("starts") ?: return@map null
            val n = c.last - c.first + 1
            if (st.length() != n) return@map null
            Part(c.first, c.last, a, IntArray(n) { st.optInt(it) }, j.optInt("ms"))
        }
        synchronized(cache) {
            if (cache.size > 24) cache.clear()
            cache[k] = list
        }
        return list
    }

    /** The recording that has [line] in it, if there is one. */
    fun partFor(deckId: String, ep: Episode, line: Int): Part? = parts(deckId, ep).firstOrNull { it != null && line in it }

    /** (parts recorded, parts in all). */
    fun progress(deckId: String, ep: Episode): Pair<Int, Int> = parts(deckId, ep).let { ps -> ps.count { it != null } to ps.size }

    fun megabytes(deckId: String, epId: String): Float =
        (dir(deckId, epId).listFiles()?.sumOf { it.length() } ?: 0L) / 1_048_576f

    /** Records whatever parts of the episode don't have studio audio yet, in the background. */
    fun record(deckId: String, epId: String) {
        val key = "$deckId|$epId"
        val now = _recording.value[key]
        if (now != null && !now.startsWith("⚠")) return
        if (!available()) return
        stopped.remove(key)
        set(key, "Waiting its turn…")
        scope.launch {
            try {
                one.withLock {
                    var rounds = 0
                    outer@ while (rounds++ < 4) {
                        val ep = Podcasts.episode(deckId, epId) ?: throw IllegalStateException("The episode is gone.")
                        val cs = chunks(ep)
                        val d = dir(deckId, epId)
                        tidy(d, cs)
                        for ((n, c) in cs.withIndex()) {
                            if (key in stopped) throw CancellationException("stopped")
                            if (hasPart(d, c)) continue
                            // Rewritten meanwhile: start over with the new script.
                            if (Podcasts.episode(deckId, epId)?.made != ep.made) continue@outer
                            val label = if (cs.size == 1) "Recording studio voices…" else "Recording studio voices · part ${n + 1} of ${cs.size}…"
                            set(key, label)
                            val turns = (c.first..c.last).map { GeminiVoice.Turn(ep.lines[it].who, ep.lines[it].text) }
                            val audio = GeminiVoice.speak(Prefs.current.geminiKey, turns, cast(), { key in stopped }) { st -> set(key, "$label $st") }
                            save(d, ep, c, audio)
                            _version.value++
                        }
                        if (Podcasts.episode(deckId, epId)?.made == ep.made) break
                    }
                }
                _recording.value = _recording.value - key
            } catch (e: CancellationException) {
                _recording.value = _recording.value - key
            } catch (e: Exception) {
                set(key, "⚠ " + (e.message ?: "Couldn't record the voices."))
            }
        }
    }

    private fun set(key: String, status: String) {
        _recording.value = _recording.value + (key to status)
    }

    fun clearError(deckId: String, epId: String) {
        val key = "$deckId|$epId"
        if (_recording.value[key]?.startsWith("⚠") == true) _recording.value = _recording.value - key
    }

    /** Removes the episode's audio (and stops recording it). */
    fun delete(deckId: String, epId: String) {
        stopped.add("$deckId|$epId")
        dir(deckId, epId).deleteRecursively()
        _version.value++
    }

    private fun cast() = GeminiVoice.Cast(
        listOf("Mentor", "Buddy"),
        listOf(Prefs.current.voiceSensei, Prefs.current.voicePartner),
        listOf(SENSEI_STYLE, PARTNER_STYLE),
    )

    /** Old recordings (an earlier script or other voices) go. */
    private fun tidy(d: File, cs: List<Chunk>) {
        val keep = cs.map { it.hash }.toSet()
        d.listFiles()?.forEach { f -> if (f.name.substringBefore('.') !in keep) f.delete() }
    }

    private fun save(d: File, ep: Episode, c: Chunk, audio: GeminiVoice.Audio) {
        d.mkdirs()
        val shorts = ShortArray(audio.pcm.size / 2)
        ByteBuffer.wrap(audio.pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        val weights = (c.first..c.last).map { AudioTags.strip(ep.lines[it].text).length + 18 }
        val starts = align(shorts, audio.rate, weights)
        store(audio.pcm, audio.rate, File(d, c.hash))
        // Written last: a part counts once this exists.
        File(d, "${c.hash}.json").writeText(
            JSONObject().put("ms", audio.ms).put("starts", JSONArray().apply { starts.forEach { put(it) } }).toString()
        )
    }

    /** Saves as AAC (about a tenth of the size), or WAV if this phone can't encode. */
    private fun store(pcm: ByteArray, rate: Int, base: File): File {
        val m4a = File(base.path + ".m4a")
        val tmp = File(base.path + ".tmp")
        try {
            if (Aac.encode(pcm, rate, tmp) && tmp.length() > 0 && tmp.renameTo(m4a)) return m4a
        } catch (e: Throwable) {
            // Fall back to WAV.
        }
        tmp.delete()
        val wav = File(base.path + ".wav")
        writeWav(pcm, rate, wav)
        return wav
    }

    private fun writeWav(pcm: ByteArray, rate: Int, f: File) {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        h.put("data".toByteArray()).putInt(pcm.size)
        FileOutputStream(f).use {
            it.write(h.array())
            it.write(pcm)
        }
    }

    // ---- Voice samples ----

    private const val SAMPLE_TEXT = "Hey there! [excited] Ready to make this chapter stick? Let's break it down together, one idea at a time."
    private val _sample = MutableStateFlow("")

    /** The voice whose sample is being recorded, or "⚠ …" if that failed. */
    val sample: StateFlow<String> = _sample
    private var sampler: MediaPlayer? = null

    private fun sampleFile(voice: String): File? {
        val d = File(App.instance.filesDir, "podcasts/samples")
        return audioOf(d, voice)
    }

    /** Plays a short line in [voice] (recording it the first time). */
    fun hear(voice: String, sensei: Boolean) {
        if (_sample.value == voice) return
        scope.launch {
            try {
                val f = sampleFile(voice) ?: run {
                    if (Prefs.current.geminiKey.isBlank()) throw IllegalStateException("Add your Gemini key in Settings first.")
                    _sample.value = voice
                    val style = if (sensei) SENSEI_STYLE else PARTNER_STYLE
                    val audio = GeminiVoice.speak(
                        Prefs.current.geminiKey, listOf(GeminiVoice.Turn(0, SAMPLE_TEXT)),
                        GeminiVoice.Cast(listOf("Host", "Guest"), listOf(voice, voice), listOf(style, style)),
                    )
                    val d = File(App.instance.filesDir, "podcasts/samples").apply { mkdirs() }
                    store(audio.pcm, audio.rate, File(d, voice))
                }
                _sample.value = ""
                withContext(Dispatchers.Main) { playSample(f) }
            } catch (e: Exception) {
                _sample.value = "⚠ " + (e.message ?: "Couldn't play that voice.")
            }
        }
    }

    private fun playSample(f: File) {
        if (PodcastPlayer.current.playing) PodcastPlayer.pause()
        try {
            sampler?.release()
        } catch (e: Exception) {
            // Already gone.
        }
        sampler = try {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                setDataSource(f.path)
                prepare()
                setOnCompletionListener { mp ->
                    mp.release()
                    if (sampler === mp) sampler = null
                }
                start()
            }
        } catch (e: Exception) {
            null
        }
    }

    // ---- Following along ----

    /**
     * Where each line starts (ms): spread the time by each line's length, then snap each change of
     * line to the nearest real pause in the audio (hosts pause between turns).
     */
    internal fun align(pcm: ShortArray, rate: Int, weights: List<Int>): IntArray {
        val n = weights.size
        val starts = IntArray(n)
        if (n <= 1 || rate <= 0) return starts
        val total = (pcm.size * 1000L / rate).toInt()
        val frame = (rate / 50).coerceAtLeast(1)
        val frames = pcm.size / frame
        if (frames < 10) return starts
        val rms = FloatArray(frames) { f ->
            var s = 0.0
            val from = f * frame
            for (i in from until from + frame) {
                val v = pcm[i].toDouble()
                s += v * v
            }
            sqrt(s / frame).toFloat()
        }
        val loud = rms.sortedArray()[(frames * 0.8).toInt().coerceAtMost(frames - 1)]
        val quiet = (loud * 0.06f).coerceIn(120f, 1500f)
        // Pauses of at least 180 ms; a new line starts just before the voice comes back.
        val gapAt = ArrayList<Int>()
        val gapLen = ArrayList<Int>()
        var run = -1
        for (f in 0..frames) {
            val q = f < frames && rms[f] < quiet
            if (q && run < 0) run = f
            if (!q && run >= 0) {
                val len = (f - run) * 20
                if (len >= 180 && run > 0 && f < frames) {
                    gapAt.add((f * 20 - 60).coerceAtLeast(0))
                    gapLen.add(len)
                }
                run = -1
            }
        }
        var prev = 0
        for (k in 1 until n) {
            var rest = 0
            for (i in k - 1 until n) rest += weights[i]
            val est = prev + ((total - prev).toLong() * weights[k - 1] / rest.coerceAtLeast(1)).toInt()
            val window = maxOf(1200, (est - prev) / 2)
            var best = -1
            var bestScore = Int.MAX_VALUE
            for (g in gapAt.indices) {
                val t = gapAt[g]
                if (t <= prev + 250 || abs(t - est) > window) continue
                val score = abs(t - est) - minOf(gapLen[g], 800) / 2
                if (score < bestScore) {
                    bestScore = score
                    best = t
                }
            }
            val t = if (best >= 0) best else est
            starts[k] = t.coerceIn(prev + 1, maxOf(prev + 1, total))
            prev = starts[k]
        }
        return starts
    }

    // ---- AAC ----

    private object Aac {
        /** 16-bit mono PCM → AAC-LC in an MP4 file, using the phone's own encoder. */
        fun encode(pcm: ByteArray, rate: Int, out: File): Boolean {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            var muxer: MediaMuxer? = null
            var started = false
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val info = MediaCodec.BufferInfo()
                var track = -1
                var pos = 0
                var inputDone = false
                val deadline = System.currentTimeMillis() + 120_000
                while (true) {
                    if (System.currentTimeMillis() > deadline) return false
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val b = codec.getInputBuffer(i) ?: return false
                            b.clear()
                            var n = minOf(b.remaining(), pcm.size - pos)
                            n -= n % 2
                            val pts = (pos / 2).toLong() * 1_000_000L / rate
                            if (n <= 0) {
                                codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                b.put(pcm, pos, n)
                                pos += n
                                codec.queueInputBuffer(i, 0, n, pts, 0)
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        started = true
                    } else if (o >= 0) {
                        val ob = codec.getOutputBuffer(o)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (ob != null && info.size > 0 && started) {
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            muxer.writeSampleData(track, ob, info)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
                return started
            } finally {
                try {
                    codec.stop()
                } catch (e: Exception) {
                    // Not started.
                }
                codec.release()
                try {
                    if (started) muxer?.stop()
                } catch (e: Exception) {
                    // Nothing written.
                }
                try {
                    muxer?.release()
                } catch (e: Exception) {
                    // Gone.
                }
            }
        }
    }
}
