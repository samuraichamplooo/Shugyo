package dev.shugyo.ai

import android.util.Log
import dev.shugyo.data.Prefs
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

/**
 * Voice directions inside podcast lines: short tags in square brackets such as [laughs] or [excited].
 * Gemini 3.1's speech model performs them, newer models get them as style notes, and everything else
 * (the transcript, the phone's own voices) leaves them out.
 */
object AudioTags {
    val allowed = setOf(
        "excited", "curious", "surprised", "thoughtful", "warmly", "playful", "emphatic",
        "laughs", "chuckles", "sighs", "short pause", "whispers", "happy", "amazed",
    )
    val re = Regex("\\[([^\\]\\n]{1,40})]")

    /** The line without any tags, for reading and for the phone's voices. */
    fun strip(s: String): String = tidy(s.replace(re, " "))

    /** Keeps known tags (one in a row), drops anything else in brackets. */
    fun clean(s: String): String {
        val kept = s.replace(re) { m ->
            val t = m.groupValues[1].trim().lowercase()
            if (t in allowed) " [$t] " else " "
        }
        return tidy(kept.replace(Regex("(\\[[a-z ]+])\\s*(\\[[a-z ]+])"), "$1"))
    }

    internal fun tidy(s: String) = s.replace(Regex("\\s+"), " ").replace(Regex(" ([,.!?;:…])"), "$1").trim()
}

/**
 * Google's Gemini speech models with your own key: turns a two-host script into natural, expressive
 * audio (24 kHz, 16-bit mono PCM). Tries the newest model first and falls back to older free ones,
 * waits out per-minute limits, and stops cleanly when the free daily limit is used up.
 */
object GeminiVoice {
    private const val TAG = "GeminiVoice"
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models/"

    /** Newest first: 3.8 takes per-turn style notes, 3.1 performs [audio tags], 2.5 reads plain text. */
    val models = listOf("gemini-3.8-flash-tts", "gemini-3.1-flash-tts-preview", "gemini-2.5-flash-preview-tts")

    /** One line of the script: who says it (0 or 1) and the words (may hold [audio tags]). */
    class Turn(val speaker: Int, val text: String)

    /** The two speakers: labels used in the request, Gemini voice names and how each should sound. */
    class Cast(val names: List<String>, val voices: List<String>, val styles: List<String>)

    class Audio(val pcm: ByteArray, val rate: Int) {
        val ms: Int get() = (pcm.size / 2 * 1000L / rate.coerceAtLeast(1)).toInt()
    }

    class DailyLimit(message: String) : AiException(message)

    private sealed interface R {
        class Ok(val audio: Audio) : R
        /** This model can't do it (not available, no free tier, request not understood): try the next. */
        class Next(val detail: String, val rest: Boolean) : R
        class Wait(val ms: Long, val detail: String) : R
        class Daily(val detail: String) : R
        class Busy(val detail: String) : R
        class Offline(val detail: String) : R
    }

    /** Models that are out of free requests today (Google resets them at midnight Pacific). */
    private val resting = ConcurrentHashMap<String, Long>()

    private fun today() = LocalDate.now(ZoneId.of("America/Los_Angeles")).toEpochDay()

    /** Blocking: call from a background thread. [onStatus] hears waits and retries. */
    fun speak(
        key: String,
        turns: List<Turn>,
        cast: Cast,
        cancelled: () -> Boolean = { false },
        onStatus: (String) -> Unit = {},
    ): Audio {
        if (key.isBlank()) throw GeminiException("Add your free Gemini API key in Settings to record studio voices.")
        if (turns.isEmpty()) throw GeminiException("Nothing to say.")
        val day = today()
        val saved = Prefs.current.ttsModel
        val order = (listOf(saved) + models).filter { it in models }.distinct().filter { resting[it] != day }
        if (order.isEmpty()) throw DailyLimit(DAILY)
        val chars = turns.sumOf { AudioTags.strip(it.text).length }
        val expectMs = chars * 1000L / 15
        var lastDetail = ""
        var daily = false
        for (model in order) {
            val body = body(model, turns, cast)
            var waits = 0
            var busy = 0
            var offline = 0
            loop@ while (true) {
                if (cancelled()) throw CancellationException("stopped")
                when (val r = attempt(key.trim(), model, body)) {
                    is R.Ok -> {
                        val ms = r.audio.ms
                        // A cut-off or runaway recording would throw the transcript out of step: ask again.
                        val off = when {
                            chars >= 200 && ms < expectMs * 0.4 -> "the audio was cut short"
                            ms > expectMs * 3 + 15_000 -> "the audio ran long"
                            else -> null
                        }
                        if (off == null) {
                            if (model != saved) Prefs.update { it.copy(ttsModel = model) }
                            return r.audio
                        }
                        lastDetail = off
                        busy++
                        if (busy >= 2) break@loop
                        onStatus("($off, trying again)")
                    }
                    is R.Next -> {
                        lastDetail = r.detail
                        if (r.rest) resting[model] = day
                        break@loop
                    }
                    is R.Daily -> {
                        resting[model] = day
                        daily = true
                        lastDetail = r.detail
                        break@loop
                    }
                    is R.Wait -> {
                        waits++
                        lastDetail = r.detail
                        if (waits > 6) break@loop
                        var left = r.ms
                        while (left > 0) {
                            if (cancelled()) throw CancellationException("stopped")
                            onStatus("(waiting for Gemini's per-minute limit, ${(left + 999) / 1000}s)")
                            Thread.sleep(minOf(1000L, left))
                            left -= 1000
                        }
                    }
                    is R.Busy -> {
                        busy++
                        lastDetail = r.detail
                        if (busy >= 3) break@loop
                        onStatus("(Gemini is busy, trying again)")
                        Thread.sleep(3000L * busy)
                    }
                    is R.Offline -> {
                        offline++
                        lastDetail = r.detail
                        if (offline > 4) throw GeminiException("Your phone lost its internet connection while recording.")
                        onStatus("(waiting for internet)")
                        if (!Net.waitOnline(120_000, cancelled)) throw GeminiException("Your phone lost its internet connection while recording.")
                    }
                }
            }
        }
        if (daily) throw DailyLimit(DAILY)
        val why = if (lastDetail.isNotBlank()) " ($lastDetail)" else ""
        throw GeminiException("Gemini couldn't record this part.$why")
    }

    private const val DAILY =
        "Today's free studio-voice limit is used up (it resets overnight). What's recorded is saved; the rest plays with your phone's voices until you record it."

    // ---- The request ----

    private fun voice(name: String) = JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", name))

    private fun body(model: String, turns: List<Turn>, cast: Cast): String {
        val who = turns.map { it.speaker.coerceIn(0, 1) }.distinct()
        val single = who.size == 1
        val speech = JSONObject()
        if (single) {
            speech.put("voiceConfig", voice(cast.voices[who[0]]))
        } else {
            speech.put(
                "multiSpeakerVoiceConfig",
                JSONObject().put("speakerVoiceConfigs", JSONArray().apply {
                    for (k in 0..1) put(JSONObject().put("speaker", cast.names[k]).put("voiceConfig", voice(cast.voices[k])))
                }),
            )
        }
        val parts = JSONArray()
        if (model.startsWith("gemini-3.8")) {
            // Newer models read the text word for word; delivery goes in per-turn style notes.
            for (t in turns) {
                val k = t.speaker.coerceIn(0, 1)
                val (text, moods) = newStyle(t.text)
                if (text.isBlank()) continue
                val meta = JSONObject().put("style", (listOf(cast.styles[k]) + moods.map { "sounding $it here" }).joinToString(", "))
                if (!single) meta.put("speaker", cast.names[k])
                parts.put(JSONObject().put("text", text).put("speech_metadata", meta))
            }
        } else {
            val tags = model.startsWith("gemini-3.1")
            fun line(s: String) = if (tags) AudioTags.clean(s) else AudioTags.strip(s)
            val sb = StringBuilder()
            if (single) {
                sb.append("Read this aloud as ").append(cast.styles[who[0]]).append(":\n\n")
                turns.joinTo(sb, "\n") { line(it.text) }
            } else {
                sb.append("Perform this study podcast as a lively, natural conversation between two hosts who enjoy the topic, like a favorite educational podcast. ")
                sb.append(cast.names[0]).append(" is ").append(cast.styles[0]).append(". ")
                sb.append(cast.names[1]).append(" is ").append(cast.styles[1]).append(". ")
                sb.append("Real energy and warmth, natural pacing with brief pauses between turns, and key terms said clearly.")
                if (tags) sb.append(" Follow the audio tags in square brackets.")
                sb.append("\n\nTTS the following conversation between ").append(cast.names[0]).append(" and ").append(cast.names[1]).append(":\n")
                turns.joinTo(sb, "\n") { "${cast.names[it.speaker.coerceIn(0, 1)]}: ${line(it.text)}" }
            }
            parts.put(JSONObject().put("text", sb.toString()))
        }
        return JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject().put("responseModalities", JSONArray().put("AUDIO")).put("speechConfig", speech),
            )
            .toString()
    }

    /** For 3.8: sounds like laughs stay inline (in angle brackets); moods become style notes. */
    private fun newStyle(s: String): Pair<String, List<String>> {
        val moods = ArrayList<String>()
        val text = AudioTags.clean(s).replace(AudioTags.re) { m ->
            when (val t = m.groupValues[1]) {
                "laughs", "chuckles" -> " <laugh> "
                "sighs" -> " <sigh> "
                "short pause" -> " <short pause> "
                else -> {
                    if (t !in moods) moods.add(t)
                    " "
                }
            }
        }
        return AudioTags.tidy(text) to moods
    }

    // ---- The call ----

    private fun attempt(key: String, model: String, body: String): R {
        try {
            val c = URL("$BASE$model:generateContent").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 20_000
            c.readTimeout = 240_000
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("x-goog-api-key", key)
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            if (code != 200) {
                val err = try {
                    c.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                } catch (e: Exception) {
                    ""
                }
                Log.w(TAG, "HTTP $code from $model: ${err.take(600)}")
                val msg = try {
                    JSONObject(err).optJSONObject("error")?.optString("message") ?: ""
                } catch (e: Exception) {
                    ""
                }
                val detail = "$code: ${msg.take(160)}".trimEnd(' ', ':')
                return when {
                    code == 400 && msg.contains("API key", true) ->
                        throw GeminiException("Your Gemini API key didn't work. Copy it again from Google AI Studio. ($detail)")
                    code == 401 ->
                        throw GeminiException("Your Gemini API key was rejected. Copy it again from Google AI Studio. ($detail)")
                    code == 429 -> {
                        val zero = Regex("limit: 0\\b").containsMatchIn(err) || Regex("\"quotaValue\"\\s*:\\s*\"0\"").containsMatchIn(err)
                        val perDay = err.contains("PerDay", true) || err.contains("per day", true)
                        val delay = Regex("\"retryDelay\"\\s*:\\s*\"(\\d+)").find(err)?.groupValues?.get(1)?.toLongOrNull()
                        when {
                            zero -> R.Next("$model isn't on your key's free tier", rest = true)
                            perDay -> R.Daily(detail)
                            else -> R.Wait(((delay ?: 20L) + 1).coerceIn(5, 70) * 1000L, detail)
                        }
                    }
                    code >= 500 -> R.Busy(detail)
                    // 400 (this model doesn't take this request), 403 (not allowed), 404 (no such model).
                    else -> R.Next(detail, rest = code == 404 || code == 403)
                }
            }
            val scan = AudioScan()
            c.inputStream.use { scan.read(it) }
            if (scan.size == 0) {
                val reason = Regex("\"finishReason\"\\s*:\\s*\"([A-Z_]+)\"").find(scan.head)?.groupValues?.get(1)
                return R.Busy("no audio came back" + (reason?.let { " ($it)" } ?: ""))
            }
            return R.Ok(Audio(scan.bytes(), scan.rate))
        } catch (e: GeminiException) {
            throw e
        } catch (e: UnknownHostException) {
            return R.Offline("no internet")
        } catch (e: ConnectException) {
            return R.Offline("can't connect")
        } catch (e: NoRouteToHostException) {
            return R.Offline("no route")
        } catch (e: SocketTimeoutException) {
            return R.Busy("timed out")
        } catch (e: SSLException) {
            return R.Offline("secure connection failed")
        } catch (e: IOException) {
            Log.w(TAG, "connection problem with $model", e)
            return if (Net.online()) R.Busy(e.javaClass.simpleName) else R.Offline(e.javaClass.simpleName)
        } catch (e: OutOfMemoryError) {
            return R.Next("the recording was too big for memory", rest = false)
        }
    }
}

/**
 * Pulls the audio out of Gemini's reply as it streams in, without building the (huge) JSON: finds each
 * "data": "…" (base64 audio) and "mimeType" (sample rate), decodes on the fly, and drops WAV headers.
 */
internal class AudioScan {
    private var buf = ByteArray(1 shl 20)
    var size = 0
        private set
    var rate = 24000
        private set
    /** The start of the reply's text (not the audio), for error messages. */
    val head = StringBuilder()

    private val keyData = "\"data\"".toByteArray()
    private val keyMime = "\"mimeType\"".toByteArray()
    private var mData = 0
    private var mMime = 0
    private var state = 0
    private val quad = IntArray(4)
    private var qn = 0
    private var partStart = 0
    private val mime = StringBuilder()

    fun read(input: InputStream) {
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            for (i in 0 until n) step(chunk[i].toInt() and 0xFF)
        }
    }

    fun bytes(): ByteArray = buf.copyOf(size)

    private fun ws(c: Int) = c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code

    private fun match(m: Int, key: ByteArray, c: Int): Int = when {
        c == key[m].toInt() -> m + 1
        c == key[0].toInt() -> 1
        else -> 0
    }

    private fun step(c: Int) {
        when (state) {
            0 -> {
                if (head.length < 2000) head.append(c.toChar())
                mData = match(mData, keyData, c)
                mMime = match(mMime, keyMime, c)
                if (mData == keyData.size) {
                    mData = 0; mMime = 0; state = 1
                } else if (mMime == keyMime.size) {
                    mData = 0; mMime = 0; state = 4
                }
            }
            1 -> state = if (c == ':'.code) 2 else if (ws(c)) 1 else 0
            2 -> if (c == '"'.code) {
                state = 3; qn = 0; partStart = size
            } else if (!ws(c)) state = 0
            3 -> when (c) {
                '"'.code -> {
                    flush()
                    endPart()
                    state = 0
                }
                '\\'.code -> state = 7
                else -> b64(c)
            }
            // JSON escapes inside the audio: "\/" or "\u003d" ("=").
            7 -> if (c == 'u'.code) {
                state = 8; hex = 0; hexN = 0
            } else {
                state = 3; b64(c)
            }
            8 -> {
                val d = Character.digit(c, 16)
                hex = hex * 16 + (if (d < 0) 0 else d)
                if (++hexN == 4) {
                    state = 3
                    if (hex < 128) b64(hex)
                }
            }
            4 -> state = if (c == ':'.code) 5 else if (ws(c)) 4 else 0
            5 -> if (c == '"'.code) {
                state = 6; mime.setLength(0)
            } else if (!ws(c)) state = 0
            6 -> if (c == '"'.code) {
                Regex("rate(?:=|\\\\u003[dD])(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull()?.let { if (it in 8000..96000) rate = it }
                state = 0
            } else if (mime.length < 200) mime.append(c.toChar())
        }
    }

    private var hex = 0
    private var hexN = 0

    /** One base64 character ('=' padding and anything else is skipped). */
    private fun b64(c: Int) {
        if (c >= 128 || DEC[c] < 0) return
        quad[qn++] = DEC[c]
        if (qn == 4) {
            put((quad[0] shl 2) or (quad[1] shr 4))
            put(((quad[1] and 15) shl 4) or (quad[2] shr 2))
            put(((quad[2] and 3) shl 6) or quad[3])
            qn = 0
        }
    }

    private fun flush() {
        if (qn >= 2) put((quad[0] shl 2) or (quad[1] shr 4))
        if (qn >= 3) put(((quad[1] and 15) shl 4) or (quad[2] shr 2))
        qn = 0
    }

    private fun put(b: Int) {
        if (size == buf.size) buf = buf.copyOf(buf.size * 2)
        buf[size++] = b.toByte()
    }

    /** If this piece was a WAV file, keep only its samples (and take its sample rate). */
    private fun endPart() {
        val p = partStart
        if (size - p < 44) return
        if (!(buf[p] == 'R'.code.toByte() && buf[p + 1] == 'I'.code.toByte() && buf[p + 2] == 'F'.code.toByte() && buf[p + 3] == 'F'.code.toByte())) return
        fun le32(at: Int) = (buf[at].toInt() and 0xFF) or ((buf[at + 1].toInt() and 0xFF) shl 8) or
            ((buf[at + 2].toInt() and 0xFF) shl 16) or ((buf[at + 3].toInt() and 0xFF) shl 24)
        var at = p + 12
        var dataAt = -1
        while (at + 8 <= size) {
            val id = String(buf, at, 4, Charsets.US_ASCII)
            val len = le32(at + 4)
            if (id == "fmt " && at + 16 <= size) {
                val r = le32(at + 12)
                if (r in 8000..96000) rate = r
            }
            if (id == "data") {
                dataAt = at + 8
                break
            }
            if (len < 0 || len > size) break
            at += 8 + len + (len and 1)
        }
        if (dataAt < 0 || dataAt > size) return
        val n = size - dataAt
        System.arraycopy(buf, dataAt, buf, p, n)
        size = p + n
    }

    companion object {
        private val DEC = IntArray(128) { -1 }.also { t ->
            val a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            a.forEachIndexed { i, ch -> t[ch.code] = i }
            t['-'.code] = 62
            t['_'.code] = 63
        }
    }
}
