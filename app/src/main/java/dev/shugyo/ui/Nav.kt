package dev.shugyo.ui

import androidx.compose.runtime.mutableStateListOf

/** The screens, as a simple back stack. */
sealed interface Route {
    data object Home : Route
    data object Browser : Route
    data object Build : Route
    data object Settings : Route
    data class DeckHome(val deckId: String) : Route
    data class Learn(val deckId: String) : Route
    data class Lesson(val deckId: String, val index: Int) : Route
    /** The step-by-step lesson for one objective. */
    data class Player(val deckId: String, val index: Int) : Route
    data class Cards(val deckId: String, val all: Boolean = false, val starred: Boolean = false) : Route
    data class Quiz(val deckId: String, val objectiveId: String = "", val missedOnly: Boolean = false) : Route
    data class Notes(val deckId: String, val tab: Int = 0) : Route
    data class Battle(val deckId: String, val objectiveId: String = "") : Route
    data class Codex(val deckId: String) : Route
    /** What the deep check found and fixed, and how well each objective is covered. */
    data class Report(val deckId: String) : Route
    data object Partner : Route
    /** Today's quests, coins and the shop. */
    data object Shop : Route
    /** A set's podcast episodes, and the player for one. */
    data class Podcast(val deckId: String) : Route
    data class Episode(val deckId: String, val episodeId: String) : Route
    /** The exam hall: pick sets, length and pace. */
    data class ExamSetup(val deckId: String) : Route
    /** Every learning outcome answered step by step, across sets ("" = pick the sets). */
    data class Outcomes(val deckId: String = "") : Route
    /** Speed Read: the scanned book, section by section, made fast ("" = the newest set with pages). */
    data class Reader(val deckId: String = "") : Route
    /** Cram: fast recall cards across chapters ("" = the latest subject's sets). */
    data class Cram(val deckId: String = "") : Route
    /** A set's Next-Gen NCLEX case studies ("" for the list, else one case). */
    data class Cases(val deckId: String, val caseId: String = "") : Route
    /** A set's drug cards ("drugs") or condition cards ("conditions"). */
    data class Nursing(val deckId: String, val kind: String) : Route
    /** Med Math Dojo: "" the hub, a topic id, "test", "cheat" or "method". */
    data class MedMath(val page: String = "") : Route
    /** Taking the exam in progress ([dev.shugyo.data.Exam.current]). */
    data object Exam : Route
    data object ExamResults : Route
    /** The Section Trial at the end of a book section in the Dojo Journey. */
    data class Trial(val deckId: String, val section: String) : Route
}

object Nav {
    val stack = mutableStateListOf<Route>(Route.Home)

    val current: Route get() = stack.last()

    fun go(r: Route) {
        if (stack.last() != r) stack.add(r)
    }

    /** Swaps the current screen for another (no stop on the way back). */
    fun replace(r: Route) {
        if (stack.size > 1) stack.removeAt(stack.size - 1)
        stack.add(r)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.size - 1)
        return true
    }

    fun home() {
        while (stack.size > 1) stack.removeAt(stack.size - 1)
    }
}
