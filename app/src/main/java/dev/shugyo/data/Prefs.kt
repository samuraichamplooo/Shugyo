package dev.shugyo.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Settings(
    val geminiKey: String = "",        // free key from Google AI Studio
    val geminiModel: String = "",      // last model that worked
    val claudeKey: String = "",        // optional Claude API key (Claude Console)
    val claudeModel: String = "claude-sonnet-5-5",
    val preferClaude: Boolean = false, // build study sets with Claude first when both keys are set
    val audience: String = "a nursing student who wants hard ideas made simple and a little fun",
    val questionsPerObjective: Int = 4,
    /** Nursing chapters also get drug cards and condition (disease) cards when they're built. */
    val nursingCards: Boolean = true,
    val newCardsPerDay: Int = 25,
    val learnSteps: Int = 0,                 // flashcard learning steps: see Srs.stepChoices
    val lastUrl: String = "",                // the in-app browser opens where you left off
    val bookmarks: String = "[]",            // JSON: [{"t": title, "u": url}]
    val recent: String = "[]",               // recently visited sites, same shape
    val desktopSite: Boolean = false,        // old: desktop layout everywhere (now per site, below)
    val desktopHosts: String = "",           // sites shown with their desktop layout, comma-separated
    val readPopups: Boolean = true,          // Scan page also taps linked terms to read their pop-up definitions
    val partner: Int = -1,                   // which starter you picked (-1: not yet)
    val partnerName: String = "",            // a nickname for your partner, if you gave one
    val trialStyle: Int = 0,                 // Section Trial key terms: 0 mixed, 1 multiple choice only, 2 type everything
    val trialLength: Int = 2,                // Section Trial length: 0 quick, 1 half, 2 full
    val calm: Boolean = false,
    val examBattle: Boolean = true,
    val soundOn: Boolean = true,             // battle sound effects
    val musicOn: Boolean = true,             // battle music          // mock exams as a boss battle (false: real test, answers at the end)
    val musicTrack: String = "",
    val pressure: Boolean = false,           // trials and boss exams: every question timed             // battle music: "" each mode its own track, else a track id (Sound.tracks)
    val teachStyle: Int = 0,                 // lesson "Teach your partner": 0 explain in your own words (AI-graded), 1 fill in the blanks
    val podStudio: Boolean = false,          // podcast: older Gemini studio recordings (replaced by the on-device voices)
    val podSensei: Int = 16,                 // podcast: Sensei's on-device voice (Kokoro am_michael; ids as in Yomiage)
    val podPartner: Int = 3,                 // podcast: your partner's on-device voice (Kokoro af_heart)
    val voiceSensei: String = "Charon",      // Gemini voice for Sensei
    val voicePartner: String = "Zephyr",     // Gemini voice for your partner
    val ttsModel: String = "",               // last Gemini speech model that worked
    val cardKinds: String = "tlocf",         // flashcard kinds shown: t terms, l concepts, o outcomes, c facts, f diagrams               // Calm motion: no drifting backgrounds or bursts; creatures hold still
    // Progress across every study set.
    val xp: Int = 0,
    val streak: Int = 0,
    val bestStreak: Int = 0,
    val lastStudyDay: Long = -1,
    val xpToday: Int = 0,
    val dailyGoal: Int = 150,
)

object Prefs {
    private lateinit var sp: SharedPreferences
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings
    val current: Settings get() = _settings.value

    fun init(context: Context) {
        sp = context.getSharedPreferences("shugyo", Context.MODE_PRIVATE)
        val d = Settings()
        _settings.value = Settings(
            geminiKey = sp.getString("geminiKey", d.geminiKey) ?: "",
            geminiModel = sp.getString("geminiModel", d.geminiModel) ?: "",
            claudeKey = sp.getString("claudeKey", d.claudeKey) ?: "",
            claudeModel = sp.getString("claudeModel", d.claudeModel) ?: d.claudeModel,
            preferClaude = sp.getBoolean("preferClaude", d.preferClaude),
            audience = sp.getString("audience", d.audience) ?: d.audience,
            questionsPerObjective = sp.getInt("questionsPerObjective", d.questionsPerObjective),
            nursingCards = sp.getBoolean("nursingCards", d.nursingCards),
            newCardsPerDay = sp.getInt("newCardsPerDay", d.newCardsPerDay),
            learnSteps = sp.getInt("learnSteps", d.learnSteps),
            lastUrl = (sp.getString("lastUrl", d.lastUrl) ?: d.lastUrl)
                // Early builds started on McGraw Hill Connect; that's no longer the default.
                .let { if (it.trimEnd('/') == "https://connect.mheducation.com") "" else it },
            bookmarks = sp.getString("bookmarks", d.bookmarks) ?: d.bookmarks,
            recent = sp.getString("recent", d.recent) ?: d.recent,
            desktopSite = false,
            desktopHosts = sp.getString("desktopHosts", d.desktopHosts) ?: "",
            readPopups = sp.getBoolean("readPopups", d.readPopups),
            trialStyle = sp.getInt("trialStyle", d.trialStyle),
            trialLength = sp.getInt("trialLength", d.trialLength),
            calm = sp.getBoolean("calm", d.calm),
            examBattle = sp.getBoolean("examBattle", d.examBattle),
            soundOn = sp.getBoolean("soundOn", d.soundOn),
            musicOn = sp.getBoolean("musicOn", d.musicOn),
            cardKinds = sp.getString("cardKinds", d.cardKinds) ?: d.cardKinds,
            // A new key: the Gemini studio voices are off for everyone now (the on-device voices replace them).
            podStudio = sp.getBoolean("podStudio2", d.podStudio),
            podSensei = sp.getInt("podSensei", d.podSensei),
            podPartner = sp.getInt("podPartner", d.podPartner),
            teachStyle = sp.getInt("teachStyle", d.teachStyle),
            musicTrack = sp.getString("musicTrack", d.musicTrack) ?: "",
            pressure = sp.getBoolean("pressure", d.pressure),
            voiceSensei = sp.getString("voiceSensei", d.voiceSensei) ?: d.voiceSensei,
            voicePartner = sp.getString("voicePartner", d.voicePartner) ?: d.voicePartner,
            ttsModel = sp.getString("ttsModel", d.ttsModel) ?: "",
            partner = sp.getInt("partner", d.partner),
            partnerName = sp.getString("partnerName", d.partnerName) ?: "",
            xp = sp.getInt("xp", d.xp),
            streak = sp.getInt("streak", d.streak),
            bestStreak = sp.getInt("bestStreak", d.bestStreak),
            lastStudyDay = sp.getLong("lastStudyDay", d.lastStudyDay),
            xpToday = sp.getInt("xpToday", d.xpToday),
            dailyGoal = sp.getInt("dailyGoal", d.dailyGoal),
        )
    }

    @Synchronized
    fun update(change: (Settings) -> Settings) {
        val s = change(_settings.value)
        _settings.value = s
        sp.edit()
            .putString("geminiKey", s.geminiKey)
            .putString("geminiModel", s.geminiModel)
            .putString("claudeKey", s.claudeKey)
            .putString("claudeModel", s.claudeModel)
            .putBoolean("preferClaude", s.preferClaude)
            .putString("audience", s.audience)
            .putInt("questionsPerObjective", s.questionsPerObjective)
            .putBoolean("nursingCards", s.nursingCards)
            .putInt("newCardsPerDay", s.newCardsPerDay)
            .putInt("learnSteps", s.learnSteps)
            .putString("lastUrl", s.lastUrl)
            .putString("bookmarks", s.bookmarks)
            .putString("recent", s.recent)
            .putBoolean("desktopSite", s.desktopSite)
            .putString("desktopHosts", s.desktopHosts)
            .putBoolean("readPopups", s.readPopups)
            .putInt("trialStyle", s.trialStyle)
            .putInt("trialLength", s.trialLength)
            .putBoolean("calm", s.calm)
            .putBoolean("examBattle", s.examBattle)
            .putBoolean("soundOn", s.soundOn)
            .putBoolean("musicOn", s.musicOn)
            .putString("cardKinds", s.cardKinds)
            .putBoolean("podStudio2", s.podStudio)
            .putInt("podSensei", s.podSensei)
            .putInt("podPartner", s.podPartner)
            .putInt("teachStyle", s.teachStyle)
            .putString("musicTrack", s.musicTrack)
            .putBoolean("pressure", s.pressure)
            .putString("voiceSensei", s.voiceSensei)
            .putString("voicePartner", s.voicePartner)
            .putString("ttsModel", s.ttsModel)
            .putInt("partner", s.partner)
            .putString("partnerName", s.partnerName)
            .putInt("xp", s.xp)
            .putInt("streak", s.streak)
            .putInt("bestStreak", s.bestStreak)
            .putLong("lastStudyDay", s.lastStudyDay)
            .putInt("xpToday", s.xpToday)
            .putInt("dailyGoal", s.dailyGoal)
            .apply()
    }
}

/** A saved web page: bookmarks and recently visited sites for the in-app browser. */
data class Link(val title: String, val url: String) {
    val host: String get() = try {
        android.net.Uri.parse(url).host.orEmpty().removePrefix("www.")
    } catch (e: Exception) {
        url
    }
}

object Links {
    private fun read(json: String): List<Link> = try {
        val a = org.json.JSONArray(json)
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { Link(it.optString("t"), it.optString("u")) }?.takeIf { it.url.isNotBlank() }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun write(list: List<Link>): String =
        org.json.JSONArray(list.map { org.json.JSONObject().put("t", it.title).put("u", it.url) }).toString()

    fun bookmarks(s: Settings = Prefs.current) = read(s.bookmarks)
    fun recent(s: Settings = Prefs.current) = read(s.recent)

    fun isBookmarked(url: String) = bookmarks().any { it.url == url }

    fun toggleBookmark(title: String, url: String) {
        if (url.isBlank()) return
        Prefs.update { s ->
            val list = read(s.bookmarks)
            val next = if (list.any { it.url == url }) list.filter { it.url != url }
            else list + Link(title.ifBlank { url }, url)
            s.copy(bookmarks = write(next))
        }
    }

    fun removeBookmark(url: String) = Prefs.update { s -> s.copy(bookmarks = write(read(s.bookmarks).filter { it.url != url })) }

    /** Remembers the last page of each site (newest first, six sites). */
    fun visited(title: String, url: String) {
        if (!url.startsWith("http")) return
        val link = Link(title.ifBlank { url }, url)
        Prefs.update { s ->
            val list = listOf(link) + read(s.recent).filter { it.host != link.host }
            s.copy(recent = write(list.take(6)), lastUrl = url)
        }
    }
}
