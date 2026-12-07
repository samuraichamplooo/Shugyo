package dev.shugyo.game

import android.speech.tts.TextToSpeech
import android.widget.Toast
import dev.shugyo.App
import java.util.Locale

/**
 * Says the Japanese in a line out loud, slowly, so you can learn how it sounds ("いくぞ！ (Let's go!)" says
 * いくぞ). Uses the phone's own Japanese voice; if there isn't one, says how to add it.
 */
object Speak {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    private fun isJa(c: Char) = c in '぀'..'ヿ' || c in '一'..'鿿' || c in 'ｦ'..'ﾟ'

    /** Whether there's Japanese in [s]. */
    fun hasJapanese(s: String) = s.any { isJa(it) }

    /** Just the Japanese part of a line (drops the English in brackets and any quotes). */
    fun japanesePart(s: String): String {
        val base = s.substringBefore('|').substringBefore(" (").substringBefore("（")
        return base.filter { isJa(it) || it in "ー々〜！？!?。、 " }.trim()
    }

    fun say(line: String) {
        val jp = japanesePart(line)
        if (jp.isEmpty()) return
        val t = tts
        if (t != null && ready) {
            t.speak(jp, TextToSpeech.QUEUE_FLUSH, null, "ja")
            return
        }
        pending = jp
        if (t != null) return
        tts = TextToSpeech(App.instance) { status ->
            val engine = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) {
                hint()
                return@TextToSpeech
            }
            val r = engine.setLanguage(Locale.JAPAN)
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                hint()
                return@TextToSpeech
            }
            engine.setSpeechRate(0.85f)
            ready = true
            pending?.let { engine.speak(it, TextToSpeech.QUEUE_FLUSH, null, "ja") }
            pending = null
        }
    }

    private fun hint() {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            Toast.makeText(
                App.instance,
                "Add a Japanese voice: Settings › Text-to-speech › Speech Services by Google › Install voice data › Japanese.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }
}
