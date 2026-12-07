package dev.shugyo.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Original 8-bit battle tracks built on Japanese scales: yo, in (miyako-bushi), hirajoshi and ryūkyū.
 * Koto-like plucks, shakuhachi-like flutes with vibrato, shamisen stabs, bells, taiko and lots of echo,
 * all synthesized in code. Each loops seamlessly (notes and echoes that ring past the end wrap to the start).
 */
internal object Music {
    const val RATE = 22050

    class Track(val id: String, val title: String, val about: String, val make: () -> FloatArray)

    val tracks: List<Track> = listOf(
        Track("bamboo", "Bamboo Grove", "Calm koto and flute · lesson spars") { bamboo() },
        Track("shrine", "Shrine Duel", "Driving shamisen · trials") { shrine() },
        Track("neon", "Neon Dojo", "Bright and fast · quizzes") { neon() },
        Track("pagoda", "Moonlit Pagoda", "Dreamy bells · flashcards") { pagoda() },
        Track("gate", "Shihan's Gate", "Thundering taiko · boss exams") { gate() },
        Track("ronin", "Ronin Road", "Adventurous and rolling") { ronin() },
        Track("thunder", "Thunder Kata", "Fast and fierce") { thunder() },
        Track("sakura", "Sakura Rush", "Bright, bouncy, upbeat") { sakura() },
        Track("oni", "Oni Clash", "Dark and heavy") { oni() },
        Track("lantern", "Lantern Night", "Laid-back groove") { lantern() },
    )

    // ---------------------------------------------------------------- the synth

    private enum class W { PULSE, TRI, NOISE }

    /** One note: wave, length, volume, envelope (attack ms, decay), vibrato, a pluck's pitch bend and a sweep. */
    private fun voice(
        hz: Double, ms: Int, w: W, vol: Double,
        duty: Double = 0.5, attack: Double = 4.0, decay: Double = 2.0,
        vibrato: Double = 0.0, bend: Double = 0.0, sweepTo: Double = hz, seed: Int = 7,
    ): FloatArray {
        val n = (RATE.toLong() * ms / 1000).toInt().coerceAtLeast(8)
        val out = FloatArray(n)
        val r = Random(seed)
        var phase = 0.0
        var nz = 0.0
        var nzLeft = 0
        val att = RATE * attack / 1000
        val rel = RATE * 0.008
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val k = i.toDouble() / n
            var f = hz * (sweepTo / hz).pow(k)
            if (bend != 0.0) f *= 2.0.pow(bend * exp(-t / 0.03) / 12)
            if (vibrato > 0 && t > 0.12) f *= 1 + vibrato * sin(2 * PI * 5.5 * t)
            phase += f / RATE
            val p = phase - phase.toLong()
            val s = when (w) {
                W.PULSE -> if (p < duty) 1.0 else -1.0
                W.TRI -> if (p < 0.5) 4 * p - 1 else 3 - 4 * p
                W.NOISE -> {
                    if (--nzLeft <= 0) {
                        nz = r.nextDouble() * 2 - 1
                        nzLeft = (RATE / f).toInt().coerceAtLeast(1)
                    }
                    nz
                }
            }
            val a = if (i < att) i / att else 1.0
            val e = if (i > n - rel) (n - i) / rel else 1.0
            out[i] = (s * vol * a * e * exp(-decay * k)).toFloat()
        }
        return out
    }

    private fun both(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(maxOf(a.size, b.size))
        for (i in a.indices) out[i] += a[i]
        for (i in b.indices) out[i] += b[i]
        return out
    }

    // Drums and friends.
    private fun taiko(vol: Double) = both(
        voice(110.0, 300, W.TRI, vol, attack = 1.0, decay = 3.2, sweepTo = 42.0),
        voice(900.0, 50, W.NOISE, vol * 0.25, attack = 1.0, decay = 6.0),
    )
    private fun shime(vol: Double) = both(
        voice(330.0, 90, W.TRI, vol, attack = 1.0, decay = 5.0, sweepTo = 170.0),
        voice(3000.0, 40, W.NOISE, vol * 0.4, attack = 1.0, decay = 6.0, seed = 3),
    )
    private fun snare(vol: Double) = voice(5200.0, 130, W.NOISE, vol, attack = 1.0, decay = 4.5, sweepTo = 2200.0, seed = 5)
    private fun hat(vol: Double) = voice(9500.0, 28, W.NOISE, vol, attack = 1.0, decay = 5.0, seed = 9)
    private fun block(vol: Double) = voice(1250.0, 50, W.TRI, vol, attack = 1.0, decay = 7.0, sweepTo = 950.0)
    private fun shaker(vol: Double) = voice(7000.0, 70, W.NOISE, vol, attack = 15.0, decay = 2.5, seed = 11)

    /** A song in progress: [root] in semitones from A4; notes are semitones from the root. */
    private class Song(bpm: Int, val bars: Int, val root: Int) {
        val eighth = RATE * 60 / bpm / 2
        val size = eighth * 8 * bars
        val eighthMs = eighth * 1000.0 / RATE
        val mix = FloatArray(size)
        fun hz(semi: Int) = 440.0 * 2.0.pow((root + semi) / 12.0)
        fun at(bar: Int, eighths: Int = 0) = (bar * 8 + eighths) * eighth
        fun ms(eighths: Double) = (eighths * eighthMs).toInt()

        fun put(dst: FloatArray, at: Int, s: FloatArray) {
            for (i in s.indices) {
                val j = (at + i) % size
                dst[j] += s[i]
            }
        }

        fun put(at: Int, s: FloatArray) = put(mix, at, s)

        /** Bars of 8 tokens each: a number starts a note, "-" holds it, "." rests. */
        fun melody(dst: FloatArray, bars: List<String>, note: (semi: Int, ms: Int) -> FloatArray) {
            val t = bars.flatMap { it.trim().split(Regex("\\s+")) }
            var i = 0
            while (i < t.size) {
                val v = t[i].toIntOrNull()
                if (v == null) {
                    i++
                    continue
                }
                var len = 1
                while (i + len < t.size && t[i + len] == "-") len++
                put(dst, i * eighth, note(v, ms(len.toDouble())))
                i += len
            }
        }

        /** Mixes [src] in with echoes [eighths] apart, each [feedback] as loud as the one before. */
        fun echo(src: FloatArray, eighths: Double, feedback: Double, taps: Int) {
            val d = (eighth * eighths).toInt()
            var g = 1.0
            for (k in 0..taps) {
                val off = d * k
                for (i in 0 until size) mix[(i + off) % size] += (src[i] * g).toFloat()
                g *= feedback
            }
        }

        fun done(peak: Double = 0.85): FloatArray {
            var m = 0f
            for (v in mix) m = maxOf(m, abs(v))
            if (m > peak) {
                val g = (peak / m).toFloat()
                for (i in mix.indices) mix[i] *= g
            }
            return mix
        }
    }

    // ---------------------------------------------------------------- the tracks

    /** Yo scale on D (D E G A B). Koto arpeggios, a breathy flute with echo, soft taiko and wood blocks. */
    private fun bamboo(): FloatArray {
        val s = Song(96, 16, -7)
        val lead = FloatArray(s.size)
        s.melody(lead, listOf(
            "7 - - - 9 - 12 -", "14 - - - 12 - 9 -", "7 - - - 5 - 7 -", "2 - - - - - . .",
            "7 - - - 9 - 12 -", "17 - - - 14 - 12 -", "14 - 12 - 9 - 7 -", "9 - - - - - . .",
            "12 - 14 - 17 - - -", "19 - 17 - 14 - - -", "12 - 14 - 12 - 9 -", "7 - - - - - . .",
            "5 - 7 - 9 - 12 -", "14 - - - 12 - 9 -", "7 - 9 - 7 - 5 -", "2 - - - 0 - - -",
        )) { v, ms -> voice(s.hz(v), ms - 12, W.TRI, 0.17, attack = 45.0, decay = 0.5, vibrato = 0.012) }
        s.echo(lead, 3.0, 0.33, 2)

        val chords = listOf("D", "D", "G", "E", "D", "G", "E", "A", "G", "A", "D", "B", "G", "E", "A", "D")
        val arps = mapOf(
            "D" to listOf(-12, -5, 0, 2), "G" to listOf(-7, 0, 5, 7), "E" to listOf(-10, -3, 2, 5),
            "A" to listOf(-5, 2, 7, 9), "B" to listOf(-3, 2, 5, 9),
        )
        val order = listOf(0, 1, 2, 3, 1, 2, 3, 2)
        val koto = FloatArray(s.size)
        for ((b, c) in chords.withIndex()) for (e in 0 until 8) {
            val semi = arps.getValue(c)[order[e]]
            s.put(koto, s.at(b, e), voice(s.hz(semi), 700, W.PULSE, 0.05, duty = 0.125, attack = 2.0, decay = 4.5, bend = 0.5))
        }
        s.echo(koto, 1.5, 0.22, 1)

        val roots = mapOf("D" to -24, "G" to -19, "E" to -22, "A" to -17, "B" to -15)
        for ((b, c) in chords.withIndex()) for (h in 0..1) {
            s.put(s.at(b, h * 4), voice(s.hz(roots.getValue(c)), s.ms(4.0) - 20, W.TRI, 0.2, attack = 6.0, decay = 1.2))
        }
        for (b in 0 until s.bars) {
            s.put(s.at(b), taiko(0.38))
            if (b % 2 == 1) s.put(s.at(b, 5), taiko(0.2))
            s.put(s.at(b, 2), block(0.08))
            s.put(s.at(b, 6), block(0.08))
            for (e in 0 until 8) s.put(s.at(b, e), shaker(if (e % 2 == 0) 0.016 else 0.009))
        }
        return s.done()
    }

    /** In scale on D (D Eb G A Bb). Shamisen-like stabs over a pounding bass, taiko and snare. */
    private fun shrine(): FloatArray {
        val s = Song(132, 16, -7)
        val lead = FloatArray(s.size)
        s.melody(lead, listOf(
            "12 - 8 7 8 - 12 13", "12 - 8 - 7 - 5 -", "7 8 7 5 1 - 0 -", "1 - 5 - 7 - - -",
            "12 - 8 7 8 - 12 13", "17 - 13 - 12 - 8 -", "7 - 8 - 12 8 7 5", "7 - - - . . 0 1",
            "5 - 7 - 8 - 7 5", "1 - 0 - 1 5 7 -", "8 - 7 - 5 - 7 8", "12 - - - . . . .",
            "13 12 8 7 8 7 5 1", "0 - 1 - 5 - 7 -", "8 - 12 - 13 - 17 -", "12 - - - - - . .",
        )) { v, ms ->
            both(
                voice(s.hz(v), minOf(ms, 420), W.PULSE, 0.09, duty = 0.25, attack = 1.5, decay = 4.0, bend = 0.35),
                voice(s.hz(v - 12), minOf(ms, 300), W.TRI, 0.07, attack = 2.0, decay = 3.0),
            )
        }
        s.echo(lead, 0.75, 0.28, 2)

        val roots = listOf(-24, -24, -16, -17, -24, -19, -16, -17, -19, -23, -16, -24, -16, -19, -17, -24)
        val bounce = listOf(0, 0, 12, 0, 0, 12, 0, 12)
        for ((b, r) in roots.withIndex()) for (e in 0 until 8) {
            s.put(s.at(b, e), voice(s.hz(r + bounce[e]), s.ms(1.0) - 15, W.TRI, 0.22, attack = 2.0, decay = 2.0))
        }
        for (b in 0 until s.bars) {
            s.put(s.at(b), taiko(0.42))
            s.put(s.at(b, 3), taiko(0.25))
            s.put(s.at(b, 4), taiko(0.32))
            s.put(s.at(b, 2), snare(0.1))
            s.put(s.at(b, 6), snare(0.1))
            for (e in 0 until 8) s.put(s.at(b, e), hat(if (e % 2 == 1) 0.035 else 0.022))
            if (b % 4 == 3) {
                s.put(s.at(b, 6), shime(0.14))
                s.put(s.at(b, 7), shime(0.16))
            }
        }
        return s.done()
    }

    /** Ryūkyū scale on G (G B C D F#). Bright, bouncy and fast, with a sparkly arpeggio. */
    private fun neon(): FloatArray {
        val s = Song(152, 16, -2)
        val lead = FloatArray(s.size)
        s.melody(lead, listOf(
            "0 - 4 - 7 5 4 -", ". 4 5 7 - 11 12 -", "11 - 7 - 5 4 5 -", "4 - 0 - . . -1 0",
            "0 - 4 - 7 5 4 -", ". 7 11 12 - 16 12 -", "11 - 12 11 7 - 5 -", "7 - - - . . . .",
            "12 - 11 - 7 - 11 12", "16 - 12 - 11 - 7 -", "5 - 7 5 4 - 0 -", "4 - 5 - 7 - . .",
            "12 - 11 - 7 - 11 12", "16 - 19 - 16 - 12 -", "11 - 7 - 5 - 4 -", "0 - - - . . . .",
        )) { v, ms -> voice(s.hz(v), ms - 10, W.PULSE, 0.085, duty = 0.25, attack = 3.0, decay = 1.0, vibrato = 0.006) }
        s.echo(lead, 0.75, 0.3, 2)

        val chords = listOf("G", "G", "C", "D", "G", "G", "C", "D", "C", "C", "D", "D", "C", "D", "G", "G")
        val arps = mapOf(
            "G" to listOf(-12, -8, -5, 0), "C" to listOf(-7, -5, 0, 5),
            "D" to listOf(-5, -1, 4, 7), "B" to listOf(-8, -5, -1, 4),
        )
        val roots = mapOf("G" to -24, "C" to -19, "D" to -17, "B" to -20)
        val arp = FloatArray(s.size)
        for ((b, c) in chords.withIndex()) {
            val tones = arps.getValue(c)
            for (e in 0 until 8) {
                s.put(arp, s.at(b, e), voice(s.hz(tones[e % 4] + 12), s.ms(1.0), W.PULSE, 0.03, duty = 0.125, attack = 1.0, decay = 3.5))
                val bass = roots.getValue(c) + if (e % 2 == 1) 12 else 0
                s.put(s.at(b, e), voice(s.hz(bass), s.ms(1.0) - 12, W.TRI, 0.22, attack = 2.0, decay = 1.4))
            }
        }
        s.echo(arp, 1.0, 0.25, 1)
        for (b in 0 until s.bars) {
            s.put(s.at(b), taiko(0.36))
            s.put(s.at(b, 4), taiko(0.3))
            if (b % 2 == 1) s.put(s.at(b, 3), taiko(0.22))
            s.put(s.at(b, 2), snare(0.11))
            s.put(s.at(b, 6), snare(0.11))
            for (e in 0 until 8) s.put(s.at(b, e), hat(if (e % 2 == 1) 0.04 else 0.02))
        }
        return s.done()
    }

    /** Hirajoshi on E (E F# G B C). Slow bells with long echoes over a warm pad and wind chimes. */
    private fun pagoda(): FloatArray {
        val s = Song(80, 16, -5)
        val bells = FloatArray(s.size)
        s.melody(bells, listOf(
            "12 - 7 - 8 - 3 -", "7 - - - - - . .", "12 - 14 - 15 - 14 -", "12 - - - - - . .",
            "8 - 7 - 3 - 2 -", "0 - - - - - . .", "3 - 7 - 8 - 12 -", "7 - - - - - . .",
            "15 - 14 - 12 - 8 -", "7 - - - - - . .", "8 - 12 - 15 - 19 -", "20 - - - 19 - - -",
            "15 - 14 - 12 - 7 -", "8 - - - 7 - - -", "3 - 2 - 0 - 2 -", "0 - - - - - . .",
        )) { v, _ ->
            both(
                voice(s.hz(v), 1500, W.TRI, 0.15, attack = 2.0, decay = 3.5),
                voice(s.hz(v + 12), 600, W.PULSE, 0.018, duty = 0.5, attack = 1.0, decay = 6.0),
            )
        }
        s.echo(bells, 3.0, 0.42, 3)

        val pads = listOf(listOf(0, 7), listOf(-4, 3), listOf(0, 7), listOf(2, 7))
        val pad = FloatArray(s.size)
        for ((k, chord) in pads.withIndex()) for (semi in chord) {
            val len = s.ms(32.0) + 400
            s.put(pad, s.at(k * 4), voice(s.hz(semi - 12), len, W.TRI, 0.05, attack = 900.0, decay = 0.4))
            s.put(pad, s.at(k * 4), voice(s.hz(semi - 12) * 1.004, len, W.TRI, 0.04, attack = 1100.0, decay = 0.4))
        }
        s.echo(pad, 2.0, 0.2, 1)
        val bassRoots = listOf(-24, -28, -24, -22)
        for (b in 0 until s.bars) {
            val r = bassRoots[b / 4]
            s.put(s.at(b), voice(s.hz(r), s.ms(4.0), W.TRI, 0.14, attack = 10.0, decay = 2.0))
            s.put(s.at(b, 4), voice(s.hz(r + 7), s.ms(4.0), W.TRI, 0.09, attack = 10.0, decay = 2.0))
            if (b % 2 == 0) s.put(s.at(b), taiko(0.26))
            s.put(s.at(b, if (b % 2 == 0) 5 else 3), shaker(0.022))
            if (b % 4 == 3) s.put(s.at(b, 7), block(0.06))
        }
        return s.done(0.8)
    }

    /** In scale on A (A Bb D E F). Fast and fierce: a sharp lead with a flute double, galloping bass, taiko rolls. */
    private fun gate(): FloatArray {
        val s = Song(166, 16, -12)
        val lead = FloatArray(s.size)
        s.melody(lead, listOf(
            "12 - 13 12 8 - 7 -", "8 7 5 - 1 - 0 -", "12 - 13 12 17 - 13 12", "13 - - - . . 7 8",
            "12 - 13 12 8 - 7 -", "5 7 8 - 12 - 13 -", "17 - 19 17 13 - 12 -", "12 - - - . . . .",
            "24 - 20 - 19 - 17 -", "19 - 17 - 13 - 12 -", "13 12 8 7 8 - 12 -", "7 - - - 5 - 7 -",
            "8 - 7 - 5 - 1 -", "0 - 1 - 5 - 7 -", "8 - 12 - 13 - 17 -", "12 - - - . . . .",
        )) { v, ms ->
            both(
                voice(s.hz(v + 12), ms - 10, W.PULSE, 0.08, duty = 0.25, attack = 2.0, decay = 1.3),
                voice(s.hz(v), ms - 10, W.TRI, 0.08, attack = 20.0, decay = 0.8, vibrato = 0.01),
            )
        }
        s.echo(lead, 0.5, 0.25, 2)

        val roots = listOf(-12, -12, -16, -17, -12, -12, -11, -17, -16, -16, -17, -17, -19, -11, -17, -12)
        val gallop = listOf(0, 0, 12, 0, 0, 12, 0, 12)
        for ((b, r) in roots.withIndex()) for (e in 0 until 8) {
            s.put(s.at(b, e), voice(s.hz(r - 12 + gallop[e]), s.ms(1.0) - 12, W.TRI, 0.24, attack = 1.5, decay = 2.2))
        }
        for (b in 0 until s.bars) {
            for (q in 0 until 4) s.put(s.at(b, q * 2), taiko(if (q == 0) 0.45 else 0.3))
            s.put(s.at(b, 2), snare(0.12))
            s.put(s.at(b, 6), snare(0.12))
            for (e in 0 until 8) s.put(s.at(b, e), hat(if (e % 2 == 1) 0.04 else 0.025))
            if (b % 8 == 7) {
                // A shime roll into the next phrase.
                for (k in 0 until 8) s.put(s.at(b, 4) + k * s.eighth / 2, shime(0.08 + k * 0.012))
            }
        }
        return s.done()
    }

    /** Yo scale on E (E F# A B C#). A rolling adventure: pulse lead with echo over koto and a steady groove. */
    private fun ronin(): FloatArray {
        val s = Song(120, 16, -5)
        val lead = FloatArray(s.size)
        s.melody(lead, listOf(
            "0 - 2 - 5 - 7 -", "9 - 7 5 7 - - -", "12 - 9 - 7 - 5 -", "7 - - - . . 5 7",
            "9 - 12 - 14 - 12 -", "9 - 7 - 9 - - -", "5 - 7 - 2 - 0 -", "2 - - - . . . .",
            "12 - - 14 12 - 9 -", "7 - 9 - 12 - - -", "14 - - 12 9 - 7 -", "9 - - - . . 7 9",
            "12 - 14 - 17 - 14 -", "12 - 9 - 7 - 5 -", "7 - 9 - 5 - 2 -", "0 - - - . . . .",
        )) { v, ms -> voice(s.hz(v), ms - 10, W.PULSE, 0.08, duty = 0.25, attack = 4.0, decay = 0.9, vibrato = 0.008) }
        s.echo(lead, 1.5, 0.3, 2)
        val chords = listOf("E", "E", "A", "B", "E", "A", "F#", "B", "A", "B", "E", "C#", "A", "B", "E", "E")
        val arps = mapOf(
            "E" to listOf(-12, -5, 0, 2), "A" to listOf(-7, 0, 2, 5), "B" to listOf(-5, 2, 5, 7),
            "F#" to listOf(-10, -3, 2, 5), "C#" to listOf(-3, 2, 5, 9),
        )
        val roots = mapOf("E" to -24, "A" to -19, "B" to -17, "F#" to -22, "C#" to -15)
        val koto = FloatArray(s.size)
        val order = listOf(0, 2, 1, 3, 0, 2, 3, 1)
        for ((b, c) in chords.withIndex()) {
            for (e in 0 until 8) {
                s.put(koto, s.at(b, e), voice(s.hz(arps.getValue(c)[order[e]]), 600, W.PULSE, 0.04, duty = 0.125, attack = 2.0, decay = 4.5, bend = 0.4))
                val bass = roots.getValue(c) + if (e == 3 || e == 7) 12 else 0
                if (e % 2 == 0 || e == 3 || e == 7) s.put(s.at(b, e), voice(s.hz(bass), s.ms(1.0) - 10, W.TRI, 0.21, attack = 3.0, decay = 1.5))
            }
        }
        s.echo(koto, 1.0, 0.2, 1)
        for (b in 0 until s.bars) {
            s.put(s.at(b), taiko(0.36))
            s.put(s.at(b, 5), taiko(0.24))
            s.put(s.at(b, 2), snare(0.1))
            s.put(s.at(b, 6), snare(0.1))
            for (e in 0 until 8) s.put(s.at(b, e), hat(if (e % 2 == 1) 0.032 else 0.018))
        }
        return s.done()
    }

    /** In scale on E (E F A B C), 176 bpm. Sharp runs, galloping bass, a taiko on every beat. */
    private fun thunder(): FloatArray {
        val s = Song(176, 16, -5)
        val lead = FloatArray(s.size)
        s.melody(lead, listOf(
            "12 13 12 8 7 - 8 7", "5 - 1 - 0 - - -", "12 13 12 8 7 - 12 13", "17 - 13 - 12 - - -",
            "8 7 5 1 0 1 5 7", "8 - 12 - 8 - 7 -", "5 7 8 12 13 - 12 -", "13 - - - . . . .",
            "19 - 17 - 13 - 12 -", "13 12 8 - 7 - 5 -", "7 8 12 - 13 - 17 -", "19 - 20 - 19 - - -",
            "17 13 12 8 7 8 12 13", "12 - 8 - 7 - 5 -", "1 - 5 - 7 - 8 -", "12 - - - . . . .",
        )) { v, ms ->
            both(
                voice(s.hz(v), ms - 8, W.PULSE, 0.075, duty = 0.125, attack = 1.5, decay = 1.6),
                voice(s.hz(v - 12), ms - 8, W.PULSE, 0.035, duty = 0.5, attack = 2.0, decay = 2.0),
            )
        }
        s.echo(lead, 0.5, 0.22, 2)
        val roots = listOf(-24, -24, -16, -17, -24, -24, -19, -17, -16, -16, -17, -17, -19, -16, -17, -24)
        val gallop = listOf(0, 0, 12, 0, 0, 12, 0, 12)
        for ((b, r) in roots.withIndex()) for (e in 0 until 8) {
            s.put(s.at(b, e), voice(s.hz(r + gallop[e]), s.ms(1.0) - 10, W.TRI, 0.23, attack = 1.5, decay = 2.2))
        }
        for (b in 0 until s.bars) {
            for (q in 0 until 4) s.put(s.at(b, q * 2), taiko(if (q % 2 == 0) 0.42 else 0.3))
            s.put(s.at(b, 2), snare(0.12))
            s.put(s.at(b, 6), snare(0.12))
            for (e in 0 until 8) s.put(s.at(b, e), hat(if (e % 2 == 1) 0.04 else 0.024))
            if (b % 4 == 3) for (k in 0 until 4) s.put(s.at(b, 6) + k * s.eighth / 2, shime(0.1 + k * 0.02))
        }
        return s.done()
    }

    /** Ryūkyū scale on C (C E F G B), 144 bpm. Sunny and bouncy, with a sparkling arpeggio. */
    private fun sakura(): FloatArray {
        val s = Song(144, 16, -9)
        val lead = FloatArray(s.size)
        s.melody(lead, listOf(
            "12 - 16 - 19 - 16 17", "19 - - 23 24 - 23 19", "17 - 16 - 12 - 11 12", "16 - - - . . 12 16",
            "19 - 16 - 17 - 19 -", "23 - 24 23 19 - 17 -", "16 - 17 - 16 12 11 -", "12 - - - . . . .",
            "24 - 23 - 19 - 23 24", "28 - 24 - 23 - 19 -", "17 - 19 17 16 - 12 -", "16 - 17 - 19 - . .",
            "24 - 23 - 19 - 17 16", "17 - 19 - 23 - 24 -", "23 - 19 - 17 - 16 -", "12 - - - . . . .",
        )) { v, ms -> voice(s.hz(v), ms - 10, W.PULSE, 0.07, duty = 0.5, attack = 3.0, decay = 1.1, vibrato = 0.006) }
        s.echo(lead, 0.75, 0.28, 2)
        val chords = listOf("C", "C", "F", "G", "C", "C", "F", "G", "F", "F", "G", "G", "F", "G", "C", "C")
        val arps = mapOf("C" to listOf(0, 4, 7, 12), "F" to listOf(-7, 0, 5, 7), "G" to listOf(-5, -1, 4, 7))
        val roots = mapOf("C" to -24, "F" to -19, "G" to -17)
        val arp = FloatArray(s.size)
        for ((b, c) in chords.withIndex()) {
            val tones = arps.getValue(c)
            for (e in 0 until 8) {
                s.put(arp, s.at(b, e), voice(s.hz(tones[(e * 3) % 4] + 12), s.ms(1.0), W.PULSE, 0.028, duty = 0.125, attack = 1.0, decay = 3.5))
                val bass = roots.getValue(c) + if (e % 2 == 1) 12 else 0
                s.put(s.at(b, e), voice(s.hz(bass), s.ms(1.0) - 12, W.TRI, 0.21, attack = 2.0, decay = 1.4))
            }
        }
        s.echo(arp, 1.0, 0.22, 1)
        for (b in 0 until s.bars) {
            s.put(s.at(b), taiko(0.34))
            s.put(s.at(b, 3), taiko(0.22))
            s.put(s.at(b, 4), taiko(0.3))
            s.put(s.at(b, 2), snare(0.1))
            s.put(s.at(b, 6), snare(0.1))
            for (e in 0 until 8) s.put(s.at(b, e), hat(if (e % 2 == 1) 0.04 else 0.02))
        }
        return s.done()
    }

    /** Hirajoshi on A (A B C E F), 140 bpm. Dark and heavy: low square lead, pounding taiko, shime fills. */
    private fun oni(): FloatArray {
        val s = Song(140, 16, -12)
        val lead = FloatArray(s.size)
        s.melody(lead, listOf(
            "12 - - 14 15 - 14 12", "8 - 7 - 3 - 2 -", "0 - 3 - 7 - 8 -", "7 - - - . . . .",
            "12 - - 14 15 - 19 -", "20 - 19 - 15 - 14 -", "15 - 14 12 8 - 7 -", "8 - - - . . . .",
            "19 - 20 - 19 15 14 -", "15 - 14 - 12 - 8 -", "7 - 8 - 12 - 14 -", "15 - - - 14 - - -",
            "12 - 14 - 15 - 19 -", "20 - 24 - 20 - 19 -", "15 - 14 - 12 - 8 -", "12 - - - . . . .",
        )) { v, ms ->
            both(
                voice(s.hz(v), ms - 10, W.PULSE, 0.075, duty = 0.5, attack = 3.0, decay = 1.0),
                voice(s.hz(v + 12), ms - 10, W.TRI, 0.05, attack = 25.0, decay = 0.8, vibrato = 0.012),
            )
        }
        s.echo(lead, 1.5, 0.3, 2)
        val roots = listOf(-12, -12, -16, -17, -12, -12, -16, -17, -9, -9, -10, -17, -12, -16, -17, -12)
        for ((b, r) in roots.withIndex()) for (e in 0 until 8) {
            if (e == 1 || e == 5) continue
            s.put(s.at(b, e), voice(s.hz(r - 12 + if (e == 3 || e == 7) 12 else 0), s.ms(1.0) - 10, W.PULSE, 0.06, duty = 0.5, attack = 2.0, decay = 2.4))
            s.put(s.at(b, e), voice(s.hz(r - 12), s.ms(1.0) - 10, W.TRI, 0.18, attack = 2.0, decay = 1.8))
        }
        for (b in 0 until s.bars) {
            s.put(s.at(b), taiko(0.48))
            s.put(s.at(b, 3), taiko(0.3))
            s.put(s.at(b, 4), taiko(0.4))
            s.put(s.at(b, 7), taiko(0.22))
            s.put(s.at(b, 2), snare(0.11))
            s.put(s.at(b, 6), snare(0.11))
            for (e in 0 until 8) s.put(s.at(b, e), hat(if (e % 2 == 1) 0.03 else 0.018))
            if (b % 4 == 3) for (k in 0 until 6) s.put(s.at(b, 5) + k * s.eighth / 2, shime(0.08 + k * 0.015))
        }
        return s.done()
    }

    /** Yo scale on G (G A C D E), 108 bpm. Laid back: a breathy lead, offbeat koto chords, a lazy beat. */
    private fun lantern(): FloatArray {
        val s = Song(108, 16, -2)
        val lead = FloatArray(s.size)
        s.melody(lead, listOf(
            "7 - - - 9 - 7 5", "2 - - - 0 - - -", "5 - 7 - 9 - 12 -", "9 - - - - - . .",
            "7 - - - 9 - 12 14", "12 - - - 9 - - -", "7 - 5 - 2 - 5 -", "7 - - - - - . .",
            "12 - - - 14 - 12 9", "7 - - - 9 - - -", "5 - 2 - 0 - 2 -", "5 - - - - - . .",
            "7 - 9 - 12 - 9 -", "7 - 5 - 2 - - -", "0 - 2 - 5 - 7 -", "0 - - - - - . .",
        )) { v, ms -> voice(s.hz(v), ms - 12, W.TRI, 0.16, attack = 35.0, decay = 0.6, vibrato = 0.01) }
        s.echo(lead, 1.5, 0.35, 2)
        val chords = listOf("G", "G", "C", "D", "G", "C", "A", "D", "C", "D", "G", "E", "C", "D", "G", "G")
        val stabs = mapOf(
            "G" to listOf(-12, -5, 0), "C" to listOf(-7, 0, 5), "D" to listOf(-5, 2, 7),
            "A" to listOf(-10, -3, 2), "E" to listOf(-3, 2, 7),
        )
        val roots = mapOf("G" to -24, "C" to -19, "D" to -17, "A" to -22, "E" to -15)
        val koto = FloatArray(s.size)
        for ((b, c) in chords.withIndex()) {
            for (e in listOf(1, 3, 5, 7)) for ((i, semi) in stabs.getValue(c).withIndex()) {
                s.put(koto, s.at(b, e) + i * 220, voice(s.hz(semi), 500, W.PULSE, 0.035, duty = 0.125, attack = 2.0, decay = 5.0, bend = 0.3))
            }
            s.put(s.at(b), voice(s.hz(roots.getValue(c)), s.ms(3.0), W.TRI, 0.22, attack = 4.0, decay = 1.3))
            s.put(s.at(b, 3), voice(s.hz(roots.getValue(c) + 7), s.ms(1.0), W.TRI, 0.14, attack = 4.0, decay = 1.8))
            s.put(s.at(b, 4), voice(s.hz(roots.getValue(c) + 12), s.ms(3.0), W.TRI, 0.16, attack = 4.0, decay = 1.6))
        }
        s.echo(koto, 1.0, 0.25, 1)
        for (b in 0 until s.bars) {
            s.put(s.at(b), taiko(0.32))
            s.put(s.at(b, 3), taiko(0.16))
            s.put(s.at(b, 4), snare(0.09))
            for (e in 0 until 8) s.put(s.at(b, e), shaker(if (e % 2 == 1) 0.018 else 0.01))
        }
        return s.done()
    }
}
