package dev.shugyo.game

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import dev.shugyo.App
import dev.shugyo.PodcastService
import dev.shugyo.build.Episode
import dev.shugyo.build.Podcasts
import dev.shugyo.data.Stats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * Plays podcast episodes with the phone's own speech voices, one line at a time: Sensei and your partner
 * each get their own voice (or the same voice at a different pitch). It keeps playing with the screen off
 * (a small foreground service holds a notification with play/pause).
 */
object PodcastPlayer {
    data class State(
        val deckId: String = "",
        val episode: Episode? = null,
        val line: Int = 0,
        val playing: Boolean = false,
        val speed: Float = 1f,
        val error: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    val current get() = _state.value

    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingPlay = false
    private var voiceS: Voice? = null
    private var voiceP: Voice? = null

    private fun engine(ctx: Context): TextToSpeech {
        tts?.let { return it }
        val t = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                pickVoices()
                if (pendingPlay) {
                    pendingPlay = false
                    speak(current.line)
                }
            } else {
                _state.value = current.copy(playing = false, error = "This phone's speech engine didn't start. Check Settings › Text-to-speech.")
            }
        }
        t.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = advance(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = advance(utteranceId)
        })
        tts = t
        return t
    }

    /** Two different installed English voices if there are, preferring offline, high-quality ones. */
    private fun pickVoices() {
        val t = tts ?: return
        val all = try {
            t.voices.orEmpty().filter {
                it.locale.language == "en" && !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }.sortedWith(compareByDescending<Voice> { it.locale.country == "US" }.thenByDescending { it.quality })
        } catch (e: Exception) {
            emptyList()
        }
        // Google's voice names hint at who's speaking; fall back to any two different voices.
        val lower = listOf("iom", "iol", "tpd", "iob", "sfm")
        val higher = listOf("tpf", "sfg", "tpc", "iog")
        voiceS = all.firstOrNull { v -> lower.any { v.name.contains(it) } } ?: all.firstOrNull()
        voiceP = all.firstOrNull { v -> v != voiceS && higher.any { v.name.contains(it) } } ?: all.firstOrNull { it != voiceS } ?: voiceS
        if (all.isEmpty()) t.language = Locale.US
    }

    private fun speak(i: Int) {
        val t = tts ?: return
        val ep = current.episode ?: return
        val l = ep.lines.getOrNull(i) ?: return finish()
        val sameVoice = voiceS == voiceP
        try {
            (if (l.who == 0) voiceS else voiceP)?.let { t.voice = it }
            t.setPitch(if (l.who == 0) (if (sameVoice) 0.88f else 1f) else (if (sameVoice) 1.18f else 1.05f))
            t.setSpeechRate(current.speed)
        } catch (e: Exception) {
            // Keep the default voice.
        }
        t.speak(l.text, TextToSpeech.QUEUE_FLUSH, Bundle(), "L$i")
    }

    private fun advance(id: String?) {
        val s = current
        if (!s.playing || id != "L${s.line}") return
        val next = s.line + 1
        if (next >= (s.episode?.lines?.size ?: 0)) return finish()
        _state.value = s.copy(line = next)
        speak(next)
    }

    private fun finish() {
        val s = current
        val ep = s.episode ?: return
        if (!ep.listened) {
            Podcasts.markListened(s.deckId, ep.id)
            Stats.award(15)
        }
        _state.value = s.copy(line = 0, playing = false, episode = ep.copy(listened = true))
        PodcastService.update(App.instance)
    }

    /** Loads [ep] and plays it from [line] (or carries on if it's already loaded). */
    fun play(deckId: String, ep: Episode, line: Int? = null) {
        val same = current.episode?.id == ep.id && current.deckId == deckId
        val from = (line ?: if (same) current.line else 0).coerceIn(0, (ep.lines.size - 1).coerceAtLeast(0))
        _state.value = current.copy(deckId = deckId, episode = ep, line = from, playing = true, error = "")
        val ctx = App.instance
        engine(ctx)
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, PodcastService::class.java))
        } catch (e: Exception) {
            // Plays without the notification.
        }
        if (ready) speak(from) else pendingPlay = true
        PodcastService.update(ctx)
    }

    fun pause() {
        _state.value = current.copy(playing = false)
        tts?.stop()
        PodcastService.update(App.instance)
    }

    fun resume() {
        val s = current
        val ep = s.episode ?: return
        play(s.deckId, ep, s.line)
    }

    fun toggle() = if (current.playing) pause() else resume()

    /** Jumps to a line (keeps playing if it was). */
    fun seek(line: Int) {
        val s = current
        val ep = s.episode ?: return
        val to = line.coerceIn(0, ep.lines.size - 1)
        _state.value = s.copy(line = to)
        if (s.playing) speak(to)
        PodcastService.update(App.instance)
    }

    fun nextSegment() {
        val ep = current.episode ?: return
        val k = ep.segmentAt(current.line)
        ep.starts.getOrNull(k + 1)?.let { seek(it) }
    }

    fun prevSegment() {
        val ep = current.episode ?: return
        val k = ep.segmentAt(current.line)
        val start = ep.starts.getOrElse(k) { 0 }
        // Like a music player: back to this part's start, or the part before if you're already there.
        seek(if (current.line - start > 1 || k == 0) start else ep.starts[k - 1])
    }

    fun setSpeed(f: Float) {
        _state.value = current.copy(speed = f)
        if (current.playing) speak(current.line)
    }

    /** Stops and unloads (the notification goes too). */
    fun stop() {
        tts?.stop()
        _state.value = State(speed = current.speed)
        PodcastService.update(App.instance)
    }
}
