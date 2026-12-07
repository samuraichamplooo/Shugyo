package dev.shugyo.game

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import dev.shugyo.data.Prefs
import java.io.File
import kotlin.math.exp
import kotlin.math.pow
import kotlin.random.Random

/**
 * Chiptune sound effects and battle music, all made in code (square, triangle and noise waves), so the
 * app carries no audio files. The sounds are written once to the cache as WAVs and played with a
 * SoundPool; the music loops with a MediaPlayer while a battle is on screen.
 */
object Sound {
    enum class Fx {
        BLIP_ME, BLIP_FOE, HIT, CRIT, HURT, SPECIAL, KO, VS, WIN, RIGHT, WRONG, COIN, LEVEL, EVOLVE, CHARGE,
        WHOOSH, SMASH, ROAR, LAUGH, POISON, ZAP, SLEEP, DIZZY, BURN, CURE,
    }

    private const val RATE = 22050
    private const val VERSION = 1
    private var pool: SoundPool? = null
    private val ids = IntArray(Fx.entries.size)
    @Volatile
    private var ready = false
    private var music: MediaPlayer? = null
    /** Which track [music] is playing. */
    private var playing = ""
    /** Track files that are ready: id → file ("classic" plus [Music.tracks]). */
    private val musicFiles = java.util.concurrent.ConcurrentHashMap<String, File>()
    /** Which mix the battle on screen wants ("battle", "lesson", "boss", "calm"). */
    private var mixName = "battle"
    /** The track picked for now from the mix. */
    private var current = ""
    private val recent = ArrayDeque<String>()
    private var wraps = 0
    private var lastPos = 0
    private var needLoops = 2
    private var preview: MediaPlayer? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var musicWanted = 0
    private var foreground = true
    private lateinit var app: Context

    fun init(ctx: Context) {
        app = ctx.applicationContext
        Thread {
            try {
                val dir = File(app.cacheDir, "sound$VERSION").apply { mkdirs() }
                val p = SoundPool.Builder()
                    .setMaxStreams(6)
                    .setAudioAttributes(attrs())
                    .build()
                for (f in Fx.entries) {
                    val file = File(dir, f.name.lowercase() + ".wav")
                    if (!file.exists()) file.writeBytes(wav(make(f)))
                    ids[f.ordinal] = p.load(file.path, 1)
                }
                pool = p
                val m = File(dir, "battle.wav")
                if (!m.exists()) m.writeBytes(wav(battleTheme()))
                musicFiles["classic"] = m
                ready = true
                main.post { syncMusic() }
                // The other tracks (made once, then kept): a battle that wanted one switches to it when ready.
                for (t in Music.tracks) {
                    val f = File(dir, "music_${t.id}_v$MUSIC_VERSION.wav")
                    if (!f.exists()) {
                        val tmp = File(dir, f.name + ".tmp")
                        tmp.writeBytes(wav(t.make()))
                        tmp.renameTo(f)
                    }
                    musicFiles[t.id] = f
                    main.post { syncMusic() }
                }
            } catch (e: Throwable) {
                // No sound, then; the app works the same.
            }
        }.start()
    }

    private fun attrs() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** Plays a sound effect (if sound is on). */
    fun play(f: Fx, volume: Float = 1f, rate: Float = 1f) {
        if (!ready || !Prefs.current.soundOn || !foreground) return
        val v = (volume * 0.9f).coerceIn(0f, 1f)
        pool?.play(ids[f.ordinal], v, v, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    private const val MUSIC_VERSION = 1

    /** The battle tracks to choose from: (id, title, what it's for). */
    val tracks: List<Triple<String, String, String>>
        get() = listOf(Triple("classic", "Dojo Classic", "The original battle theme")) + Music.tracks.map { Triple(it.id, it.title, it.about) }

    /** The tracks each kind of battle shuffles through. */
    private val pools = mapOf(
        "battle" to listOf("shrine", "neon", "classic", "ronin", "thunder", "sakura", "oni"),
        "lesson" to listOf("bamboo", "ronin", "sakura", "shrine", "neon", "lantern", "classic"),
        "boss" to listOf("gate", "thunder", "oni", "shrine"),
        "calm" to listOf("pagoda", "bamboo", "lantern", "sakura"),
    )

    /** The mix for a kind of battle. */
    fun poolFor(kind: String, befriends: Boolean): String = when {
        befriends -> "calm"
        kind == "SENSEI" -> "lesson"
        kind == "SHIHAN" -> "boss"
        else -> "battle"
    }

    /** A battle came on screen: the music plays while at least one is showing, a fresh pick from its mix. */
    fun battleStart(mix: String = "battle") {
        mixName = mix
        current = ""
        musicWanted++
        syncMusic()
    }

    /** A track from the mix that wasn't played just now. */
    private fun pick(): String {
        val ready = (pools[mixName] ?: listOf("classic")).filter { musicFiles.containsKey(it) }
        if (ready.isEmpty()) return "classic"
        val fresh = ready.filter { it !in recent && it != playing }
        val id = fresh.ifEmpty { ready.filter { it != playing } }.ifEmpty { ready }.random()
        recent.addLast(id)
        while (recent.size > 3) recent.removeFirst()
        return id
    }

    /** Counts a track's loops; after a minute or so, fades into the next track in the mix. */
    private val watch: Runnable = object : Runnable {
        override fun run() {
            val m = music ?: return
            try {
                if (m.isPlaying && Prefs.current.musicTrack.isEmpty()) {
                    val pos = m.currentPosition
                    if (pos < lastPos - 1000) wraps++
                    lastPos = pos
                    if (wraps >= needLoops) {
                        fadeToNext(m)
                        return
                    }
                }
            } catch (e: Throwable) {
                return
            }
            main.postDelayed(this, 500)
        }
    }

    private fun fadeToNext(m: MediaPlayer) {
        var v = 0.32f
        val step = object : Runnable {
            override fun run() {
                if (music !== m) return
                v -= 0.04f
                if (v > 0f) {
                    try {
                        m.setVolume(v, v)
                    } catch (e: Throwable) {
                        // Released.
                    }
                    main.postDelayed(this, 70)
                    return
                }
                try {
                    m.release()
                } catch (e: Throwable) {
                    // Released.
                }
                music = null
                current = pick()
                syncMusic()
            }
        }
        main.post(step)
    }

    /** Plays a few seconds of a track (from Settings). */
    fun preview(id: String) {
        stopPreview()
        val f = musicFiles[id] ?: return
        try {
            preview = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setDataSource(f.path)
                prepare()
                setVolume(0.4f, 0.4f)
                start()
            }
            main.postDelayed(stopper, 12_000)
        } catch (e: Throwable) {
            stopPreview()
        }
    }

    private val stopper = Runnable { stopPreview() }

    fun stopPreview() {
        main.removeCallbacks(stopper)
        try {
            preview?.release()
        } catch (e: Throwable) {
            // Gone.
        }
        preview = null
    }

    fun battleEnd() {
        musicWanted = (musicWanted - 1).coerceAtLeast(0)
        syncMusic()
    }

    /** The app came to the front or went behind something. */
    fun setForeground(on: Boolean) {
        foreground = on
        syncMusic()
    }

    /** Re-checks the music after the sound settings change. */
    @Synchronized
    fun syncMusic() {
        val want = ready && musicWanted > 0 && foreground && Prefs.current.musicOn
        // Your pick in Settings, else the mix (the classic stands in while the others are first made).
        val pin = Prefs.current.musicTrack.takeIf { it.isNotEmpty() && musicFiles.containsKey(it) }
        val inMix = pools[mixName] ?: emptyList()
        if (want && pin == null && (current.isEmpty() || !musicFiles.containsKey(current) || (current == "classic" && "classic" !in inMix))) {
            current = pick()
        }
        val track = pin ?: current.ifEmpty { "classic" }
        try {
            if (want && music != null && playing != track) {
                music?.release()
                music = null
            }
            if (want) {
                val file = musicFiles[track] ?: return
                val m = music ?: MediaPlayer().also { mp ->
                    mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    mp.setDataSource(file.path)
                    playing = track
                    mp.isLooping = true
                    mp.prepare()
                    mp.setVolume(0.32f, 0.32f)
                    music = mp
                    wraps = 0
                    lastPos = 0
                    val dur = mp.duration.coerceAtLeast(1)
                    needLoops = ((55_000 + dur - 1) / dur).coerceIn(1, 4)
                    main.removeCallbacks(watch)
                    main.postDelayed(watch, 500)
                }
                if (!m.isPlaying) m.start()
            } else {
                music?.let { if (it.isPlaying) it.pause() }
                if (musicWanted == 0) {
                    music?.release()
                    music = null
                }
            }
        } catch (e: Throwable) {
            music = null
        }
    }

    // ---------------------------------------------------------------- the synthesizer

    private const val SQUARE = 0
    private const val TRI = 1
    private const val NOISE = 2
    private const val PULSE = 3 // a thin square (25%), the classic lead

    /** One note: a wave sweeping from [f0] to [f1] Hz over [ms], with a quick attack and a decay. */
    private fun tone(f0: Double, f1: Double, ms: Int, wave: Int, vol: Double, decay: Double = 3.0): FloatArray {
        val n = RATE * ms / 1000
        val out = FloatArray(n)
        var phase = 0.0
        val r = Random(ms * 31 + wave)
        var noise = 0f
        for (i in 0 until n) {
            val k = i.toDouble() / n
            val f = f0 * (f1 / f0).pow(k)
            phase += f / RATE
            val p = phase - phase.toLong()
            val s = when (wave) {
                SQUARE -> if (p < 0.5) 1.0 else -1.0
                PULSE -> if (p < 0.25) 1.0 else -1.0
                TRI -> if (p < 0.5) 4 * p - 1 else 3 - 4 * p
                else -> {
                    if (i % ((RATE / f).toInt().coerceAtLeast(1)) == 0) noise = r.nextFloat() * 2 - 1
                    noise.toDouble()
                }
            }
            val attack = (i / (RATE * 0.004)).coerceAtMost(1.0)
            out[i] = (s * vol * attack * exp(-decay * k)).toFloat()
        }
        return out
    }

    private fun note(semitonesFromA4: Int) = 440.0 * 2.0.pow(semitonesFromA4 / 12.0)

    private fun seq(vararg parts: FloatArray): FloatArray {
        val out = FloatArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) {
            p.copyInto(out, at)
            at += p.size
        }
        return out
    }

    private fun mix(vararg parts: FloatArray): FloatArray {
        val out = FloatArray(parts.maxOf { it.size })
        for (p in parts) for (i in p.indices) out[i] += p[i]
        return out
    }

    private fun arp(semis: List<Int>, ms: Int, wave: Int, vol: Double) = seq(*semis.map { tone(note(it), note(it), ms, wave, vol, 1.2) }.toTypedArray())

    private fun make(f: Fx): FloatArray = when (f) {
        Fx.BLIP_ME -> tone(988.0, 988.0, 24, PULSE, 0.16, 2.0)
        Fx.BLIP_FOE -> tone(587.0, 587.0, 24, SQUARE, 0.12, 2.0)
        Fx.HIT -> mix(tone(1800.0, 300.0, 150, NOISE, 0.42, 4.0), tone(260.0, 70.0, 130, SQUARE, 0.28, 3.5))
        Fx.CRIT -> seq(mix(tone(2400.0, 200.0, 220, NOISE, 0.5, 3.5), tone(520.0, 90.0, 200, SQUARE, 0.3, 3.0)), tone(1319.0, 1760.0, 90, PULSE, 0.18, 2.0))
        Fx.HURT -> mix(tone(420.0, 140.0, 240, PULSE, 0.3, 2.5), tone(900.0, 200.0, 120, NOISE, 0.25, 5.0))
        Fx.SPECIAL -> seq(arp(listOf(3, 7, 10, 15, 19, 22, 27), 55, PULSE, 0.2), tone(300.0, 2400.0, 260, NOISE, 0.3, 1.0))
        Fx.KO -> mix(tone(700.0, 70.0, 720, SQUARE, 0.25, 2.0), tone(350.0, 45.0, 720, TRI, 0.3, 1.5))
        Fx.VS -> mix(tone(3000.0, 120.0, 420, NOISE, 0.4, 3.0), tone(110.0, 40.0, 420, TRI, 0.5, 2.0))
        Fx.WIN -> mix(
            seq(arp(listOf(-2, 3, 7, 10), 95, PULSE, 0.2), tone(note(15), note(15), 380, PULSE, 0.2, 1.5)),
            seq(tone(note(-21), note(-21), 380, TRI, 0.3, 1.0), tone(note(-14), note(-14), 380, TRI, 0.3, 1.0)),
        )
        Fx.RIGHT -> seq(tone(1319.0, 1319.0, 70, PULSE, 0.18, 1.5), tone(1976.0, 1976.0, 150, PULSE, 0.18, 2.5))
        Fx.WRONG -> seq(tone(196.0, 190.0, 110, SQUARE, 0.2, 1.0), tone(147.0, 140.0, 220, SQUARE, 0.2, 2.5))
        Fx.COIN -> seq(tone(988.0, 988.0, 50, SQUARE, 0.15, 0.5), tone(1319.0, 1319.0, 180, SQUARE, 0.15, 3.0))
        Fx.LEVEL -> seq(arp(listOf(3, 7, 10, 15, 19), 70, PULSE, 0.2), tone(note(22), note(22), 300, PULSE, 0.2, 2.0))
        Fx.EVOLVE -> mix(
            seq(*List(4) { r -> arp(listOf(3, 7, 10, 15).map { it + r * 2 }, 60, PULSE, 0.16) }.toTypedArray(), tone(note(27), note(27), 500, PULSE, 0.2, 1.5)),
            tone(55.0, 220.0, 1460, TRI, 0.22, 0.6),
        )
        Fx.CHARGE -> tone(200.0, 1400.0, 300, PULSE, 0.18, 0.5)
        Fx.WHOOSH -> tone(3200.0, 500.0, 190, NOISE, 0.16, 1.6)
        Fx.SMASH -> mix(
            tone(130.0, 34.0, 300, TRI, 0.55, 2.4),
            tone(2600.0, 300.0, 220, NOISE, 0.32, 3.0),
            tone(90.0, 45.0, 260, SQUARE, 0.12, 4.0),
        )
        Fx.ROAR -> mix(
            tone(95.0, 62.0, 720, SQUARE, 0.12, 1.1),
            tone(180.0, 80.0, 720, NOISE, 0.12, 0.9),
            tone(142.0, 70.0, 720, PULSE, 0.07, 1.4),
        )
        Fx.LAUGH -> seq(
            tone(note(7), note(4), 80, SQUARE, 0.11, 1.5), silence(45),
            tone(note(5), note(2), 80, SQUARE, 0.11, 1.5), silence(45),
            tone(note(3), note(-2), 140, SQUARE, 0.11, 1.5),
        )
        Fx.POISON -> seq(
            tone(620.0, 300.0, 90, SQUARE, 0.1, 2.0), tone(520.0, 260.0, 90, SQUARE, 0.1, 2.0),
            tone(440.0, 200.0, 110, SQUARE, 0.1, 2.0), tone(300.0, 140.0, 180, TRI, 0.16, 2.0),
        )
        Fx.ZAP -> mix(tone(2000.0, 900.0, 300, NOISE, 0.13, 1.4), arp(listOf(24, 12, 27, 15, 24, 12), 45, PULSE, 0.08))
        Fx.SLEEP -> arp(listOf(7, 4, 0, -5, -8), 130, TRI, 0.15)
        Fx.DIZZY -> seq(
            tone(700.0, 950.0, 90, TRI, 0.15, 0.5), tone(950.0, 600.0, 90, TRI, 0.15, 0.5),
            tone(600.0, 880.0, 90, TRI, 0.15, 0.5), tone(880.0, 480.0, 140, TRI, 0.15, 1.0),
        )
        Fx.BURN -> mix(tone(5200.0, 1800.0, 420, NOISE, 0.12, 1.8), tone(320.0, 140.0, 320, TRI, 0.14, 2.5))
        Fx.CURE -> arp(listOf(0, 7, 12, 16, 19), 55, PULSE, 0.1)
    }

    private fun silence(ms: Int) = FloatArray(RATE * ms / 1000)

    /**
     * The battle theme: eight bars at 150 bpm on the Japanese "in" scale (A, B♭, D, E, F), a thin-square
     * lead over a bouncing triangle bass and noise drums. It loops.
     */
    private fun battleTheme(): FloatArray {
        val eighth = RATE * 60 / 150 / 2
        val bars = 8
        val out = FloatArray(eighth * 8 * bars)
        fun put(at: Int, s: FloatArray) {
            for (i in s.indices) if (at + i < out.size) out[at + i] += s[i]
        }
        // Lead: one entry per eighth; a number is a note (semitones from A4), "-" holds, "." rests.
        val lead = listOf(
            "0 - 7 - 8 7 5 -", "1 - 0 - -5 - -4 -5",
            "0 - 7 - 8 12 13 12", "8 - 7 - 5 - . .",
            "12 - 8 - 7 - 8 7", "5 - 1 - 0 - . .",
            "-5 -4 0 1 5 7 8 7", "5 1 0 - 0 - . .",
        ).flatMap { it.split(" ") }
        var i = 0
        while (i < lead.size) {
            val t = lead[i]
            if (t == "." || t == "-") {
                i++
                continue
            }
            var len = 1
            while (i + len < lead.size && lead[i + len] == "-") len++
            val ms = len * eighth * 1000 / RATE
            put(i * eighth, tone(note(t.toInt()), note(t.toInt()), ms - 8, PULSE, 0.11, 1.4))
            i += len
        }
        // Bass: roots per half bar, bouncing between the root and its octave every eighth.
        val roots = listOf(-24, -24, -28, -28, -31, -31, -29, -29, -24, -24, -28, -28, -31, -29, -24, -24)
        for (h in roots.indices) for (e in 0 until 4) {
            val semi = roots[h] + if (e % 2 == 1) 12 else 0
            put((h * 4 + e) * eighth, tone(note(semi), note(semi), eighth * 1000 / RATE - 10, TRI, 0.2, 1.0))
        }
        // Drums: kick on 1 and 3, snare on 2 and 4, a hat every eighth.
        for (beat in 0 until bars * 4) {
            val at = beat * 2 * eighth
            if (beat % 2 == 0) put(at, tone(150.0, 40.0, 120, TRI, 0.35, 3.0)) else put(at, tone(4000.0, 1500.0, 110, NOISE, 0.12, 4.0))
            put(at, tone(9000.0, 9000.0, 30, NOISE, 0.035, 5.0))
            put(at + eighth, tone(9000.0, 9000.0, 30, NOISE, 0.03, 5.0))
        }
        // Soften the loop point.
        val fade = RATE / 100
        for (k in 0 until fade) {
            out[k] *= k.toFloat() / fade
            out[out.size - 1 - k] *= k.toFloat() / fade
        }
        return out
    }

    /** 16-bit mono WAV. */
    private fun wav(samples: FloatArray): ByteArray {
        val data = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = (samples[i].coerceIn(-1f, 1f) * 32767).toInt()
            data[i * 2] = (v and 0xFF).toByte()
            data[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        val out = java.io.ByteArrayOutputStream(44 + data.size)
        fun s(x: String) = out.write(x.toByteArray(Charsets.US_ASCII))
        fun i32(x: Int) = out.write(byteArrayOf(x.toByte(), (x shr 8).toByte(), (x shr 16).toByte(), (x shr 24).toByte()))
        fun i16(x: Int) = out.write(byteArrayOf(x.toByte(), (x shr 8).toByte()))
        s("RIFF"); i32(36 + data.size); s("WAVE")
        s("fmt "); i32(16); i16(1); i16(1); i32(RATE); i32(RATE * 2); i16(2); i16(16)
        s("data"); i32(data.size)
        out.write(data)
        return out.toByteArray()
    }
}
