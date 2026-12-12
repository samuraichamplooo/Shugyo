package dev.shugyo.game

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import dev.shugyo.App
import dev.shugyo.PodcastService
import dev.shugyo.build.Episode
import dev.shugyo.build.Podcasts
import dev.shugyo.build.StudioAudio
import dev.shugyo.data.Prefs
import dev.shugyo.data.Stats
import dev.shugyo.voice.OnDevice
import dev.shugyo.voice.Voices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * Plays podcast episodes with the on-device voices (Kokoro and Supertonic, the same ones as Yomiage): each
 * line is made a few lines ahead and streamed, and the transcript follows along. Until a voice pack is
 * downloaded, the phone's own voice reads instead. (Older Gemini studio recordings still play if that's
 * switched on.) It keeps playing with the screen off (a small foreground service holds a notification
 * with play/pause), and pauses for calls.
 */
object PodcastPlayer {
    data class State(
        val deckId: String = "",
        val episode: Episode? = null,
        val line: Int = 0,
        val playing: Boolean = false,
        val speed: Float = 1f,
        val error: String = "",
        /** What's playing now is the studio recording (otherwise the phone's voice). */
        val studio: Boolean = false,
        /** What's playing now is the on-device voices (Kokoro / Supertonic). */
        val onDevice: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    val current get() = _state.value

    private val main = Handler(Looper.getMainLooper())
    private val attrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    // The phone's voices.
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingLine = -1
    private var voiceS: Voice? = null
    private var voiceP: Voice? = null

    // The on-device voices.
    private var stream: LineStream? = null
    /** Lines already spoken (by voice, speed and text), so jumping back a little is instant. */
    private val made = LinkedHashMap<String, FloatArray>()

    // Studio audio.
    private var mp: MediaPlayer? = null
    private var part: StudioAudio.Part? = null
    /** Recordings that failed to play this session: read by the phone instead. */
    private val broken = HashSet<String>()

    private fun engine(ctx: Context): TextToSpeech {
        tts?.let { return it }
        val t = TextToSpeech(ctx.applicationContext) { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    pickVoices()
                    val i = pendingLine
                    pendingLine = -1
                    if (i >= 0 && current.playing && !current.studio && current.line == i) speak(i)
                } else {
                    _state.value = current.copy(playing = false, error = "This phone's speech engine didn't start. Check Settings › Text-to-speech.")
                }
            }
        }
        t.setAudioAttributes(attrs)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                main.post { spoke(utteranceId) }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                main.post { spoke(utteranceId) }
            }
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
        t.speak(l.plain, TextToSpeech.QUEUE_FLUSH, Bundle(), "L$i")
    }

    /** The phone finished a line. */
    private fun spoke(id: String?) {
        val s = current
        if (!s.playing || s.studio || s.onDevice || id != "L${s.line}") return
        go(s.line + 1)
    }

    /** Plays from line [i]: the studio recording if that part is recorded, else the phone's voice. */
    private fun go(i: Int) {
        val s = current
        val ep = s.episode ?: return
        if (i >= ep.lines.size) return finish()
        val p = if (Prefs.current.podStudio) StudioAudio.partFor(s.deckId, ep, i)?.takeIf { it.file.path !in broken } else null
        if (p != null && playPart(p, i)) return
        releaseMp()
        if (startStream(i)) return
        _state.value = current.copy(line = i, studio = false, onDevice = false)
        engine(App.instance)
        if (ready) speak(i) else pendingLine = i
    }

    /** Plays from line [i] with the on-device voices; false if they aren't downloaded. */
    private fun startStream(i: Int): Boolean {
        val ep = current.episode ?: return false
        val app = App.instance
        val sv = OnDevice.usable(app, Voices.byId(Prefs.current.podSensei)) ?: return false
        val pv = OnDevice.usable(app, Voices.byId(Prefs.current.podPartner)) ?: return false
        stopStream()
        tts?.stop()
        var st: LineStream? = null
        st = LineStream(
            ep.lines.map { it.plain }, ep.lines.map { if (it.who == 0) sv else pv }, ep.starts.toSet(), i, current.speed, made, attrs,
            onEnd = {
                if (stream === st) {
                    stream = null
                    finish()
                }
            },
            onFail = { at ->
                if (stream === st) {
                    stream = null
                    _state.value = current.copy(onDevice = false, error = "The on-device voice stopped, so the phone's voice is reading for now.")
                    if (current.playing) {
                        _state.value = current.copy(line = at)
                        engine(App.instance)
                        if (ready) speak(at) else pendingLine = at
                    }
                }
            },
        )
        stream = st
        OnDevice.busy = true
        _state.value = current.copy(line = i, studio = false, onDevice = true)
        st.start()
        if (!current.playing) st.pause()
        main.removeCallbacks(follow)
        main.postDelayed(follow, 150)
        return true
    }

    private fun stopStream() {
        main.removeCallbacks(follow)
        stream?.cancel()
        stream = null
    }

    /** While the on-device voices speak, keeps the highlighted line in step with what you hear. */
    private val follow: Runnable = object : Runnable {
        override fun run() {
            val st = stream ?: return
            val s = current
            if (!s.onDevice) return
            val at = st.lineAt()
            if (at != null && at != s.line) {
                val ep = s.episode
                val newPart = ep != null && ep.segmentAt(at) != ep.segmentAt(s.line)
                _state.value = s.copy(line = at)
                if (newPart) PodcastService.update(App.instance)
            }
            main.postDelayed(this, 120)
        }
    }

    private fun playPart(p: StudioAudio.Part, i: Int): Boolean {
        tts?.stop()
        stopStream()
        return try {
            val m = mp?.takeIf { part?.file == p.file } ?: run {
                releaseMp()
                MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(p.file.path)
                    prepare()
                    setOnCompletionListener { main.post { partDone(p) } }
                    setOnErrorListener { _, _, _ ->
                        main.post { partFailed(p) }
                        true
                    }
                }.also {
                    mp = it
                    part = p
                }
            }
            m.seekTo(p.startOf(i).toLong(), MediaPlayer.SEEK_CLOSEST)
            startAtSpeed(m)
            _state.value = current.copy(line = i, studio = true, onDevice = false)
            tick()
            true
        } catch (e: Exception) {
            broken.add(p.file.path)
            releaseMp()
            false
        }
    }

    private fun startAtSpeed(m: MediaPlayer) {
        try {
            m.playbackParams = m.playbackParams.setSpeed(current.speed)
        } catch (e: Exception) {
            // Normal speed, then.
        }
        if (!m.isPlaying) m.start()
    }

    private fun partDone(p: StudioAudio.Part) {
        if (current.playing && part?.file == p.file) go(p.last + 1)
    }

    private fun partFailed(p: StudioAudio.Part) {
        broken.add(p.file.path)
        releaseMp()
        if (current.playing) go(current.line)
    }

    private fun releaseMp() {
        main.removeCallbacks(ticker)
        val m = mp ?: return
        mp = null
        part = null
        try {
            m.release()
        } catch (e: Exception) {
            // Already released.
        }
    }

    /** While a recording plays, keeps the highlighted line in step with it. */
    private val ticker: Runnable = object : Runnable {
        override fun run() {
            val m = mp ?: return
            val p = part ?: return
            val s = current
            if (!s.playing || !s.studio) return
            val pos = try {
                m.currentPosition
            } catch (e: IllegalStateException) {
                return
            }
            val at = p.lineAt(pos)
            if (at != s.line) {
                val ep = s.episode
                val newPart = ep != null && ep.segmentAt(at) != ep.segmentAt(s.line)
                _state.value = s.copy(line = at)
                if (newPart) PodcastService.update(App.instance)
            }
            main.postDelayed(this, 150)
        }
    }

    private fun tick() {
        main.removeCallbacks(ticker)
        main.postDelayed(ticker, 150)
    }

    // ---- Audio focus: pause for calls and other apps, carry on after a short interruption. ----

    private var focus: AudioFocusRequest? = null
    private var pausedForFocus = false

    private fun takeFocus() {
        try {
            val am = App.instance.getSystemService(AudioManager::class.java) ?: return
            val r = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener({ change ->
                    when (change) {
                        AudioManager.AUDIOFOCUS_LOSS -> if (current.playing) pause()
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (current.playing) {
                            pause()
                            pausedForFocus = true
                        }
                        AudioManager.AUDIOFOCUS_GAIN -> if (pausedForFocus) {
                            pausedForFocus = false
                            resume()
                        }
                    }
                }, main)
                .build()
                .also { focus = it }
            am.requestAudioFocus(r)
        } catch (e: Exception) {
            // Plays anyway.
        }
    }

    private fun dropFocus() {
        try {
            focus?.let { App.instance.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) }
        } catch (e: Exception) {
            // Fine.
        }
    }

    private fun finish() {
        val s = current
        val ep = s.episode ?: return
        releaseMp()
        stopStream()
        OnDevice.busy = false
        if (!ep.listened) {
            Podcasts.markListened(s.deckId, ep.id)
            Stats.award(15)
        }
        _state.value = s.copy(line = 0, playing = false, studio = false, onDevice = false, episode = ep.copy(listened = true))
        PodcastService.update(App.instance)
    }

    /** Loads [ep] and plays it from [line] (or carries on where it was if it's already loaded). */
    fun play(deckId: String, ep: Episode, line: Int? = null) {
        val s = current
        val same = s.episode?.id == ep.id && s.deckId == deckId && s.episode?.made == ep.made
        val from = (line ?: if (same) s.line else 0).coerceIn(0, (ep.lines.size - 1).coerceAtLeast(0))
        _state.value = s.copy(deckId = deckId, episode = ep, line = from, playing = true, error = "")
        pausedForFocus = false
        val ctx = App.instance
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, PodcastService::class.java))
        } catch (e: Exception) {
            // Plays without the notification.
        }
        takeFocus()
        // Paused partway with the on-device voices: carry on from the exact spot.
        val st = stream
        if (line == null && same && st != null && current.onDevice) {
            st.resume()
            OnDevice.busy = true
            main.removeCallbacks(follow)
            main.postDelayed(follow, 120)
            PodcastService.update(ctx)
            return
        }
        // Paused in the middle of a recording: carry on from the exact spot.
        val m = mp
        val p = part
        if (line == null && same && m != null && p != null && from in p && Prefs.current.podStudio) {
            try {
                startAtSpeed(m)
                _state.value = current.copy(studio = true)
                tick()
                PodcastService.update(ctx)
                return
            } catch (e: Exception) {
                releaseMp()
            }
        }
        go(from)
        PodcastService.update(ctx)
    }

    fun pause() {
        _state.value = current.copy(playing = false)
        pausedForFocus = false
        main.removeCallbacks(ticker)
        main.removeCallbacks(follow)
        stream?.pause()
        // Paused: the voice model may unload after a while instead of staying in memory.
        OnDevice.busy = false
        try {
            mp?.pause()
        } catch (e: Exception) {
            releaseMp()
        }
        tts?.stop()
        PodcastService.update(App.instance)
    }

    fun resume() {
        val s = current
        val ep = s.episode ?: return
        play(s.deckId, ep)
    }

    fun toggle() = if (current.playing) pause() else resume()

    /** Jumps to a line (keeps playing if it was). */
    fun seek(line: Int) {
        val s = current
        val ep = s.episode ?: return
        val to = line.coerceIn(0, ep.lines.size - 1)
        if (s.playing) {
            go(to)
        } else {
            stopStream()
            _state.value = s.copy(line = to)
            val m = mp
            val p = part
            if (m != null && p != null && to in p) {
                try {
                    m.seekTo(p.startOf(to).toLong(), MediaPlayer.SEEK_CLOSEST)
                } catch (e: Exception) {
                    releaseMp()
                }
            } else {
                releaseMp()
            }
        }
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
        if (current.onDevice) {
            // The audio already made just plays faster or slower: nothing is made again.
            stream?.setSpeed(f)
            return
        }
        if (!current.playing) return
        val m = mp
        if (current.studio && m != null) {
            try {
                m.playbackParams = m.playbackParams.setSpeed(f)
            } catch (e: Exception) {
                // Keeps its speed.
            }
        } else {
            speak(current.line)
        }
    }

    /** Stops and unloads (the notification goes too). */
    fun stop() {
        releaseMp()
        stopStream()
        OnDevice.busy = false
        tts?.stop()
        dropFocus()
        pausedForFocus = false
        _state.value = State(speed = current.speed)
        PodcastService.update(App.instance)
    }
}
