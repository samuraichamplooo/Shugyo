package dev.shugyo.data

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** Med math progress per topic, and the program's rounding choices. */
object MedMathStats {
    data class T(val tries: Int = 0, val right: Int = 0, val streak: Int = 0, val best: Int = 0, val seen: Boolean = false) {
        /** ★ for a solo problem right, ★★ for 3 in a row, ★★★ for 5 in a row. */
        val stars get() = when {
            best >= 5 -> 3
            best >= 3 -> 2
            best >= 1 -> 1
            else -> 0
        }
        val accuracy get() = if (tries == 0) -1 else right * 100 / tries
    }

    private val _state = MutableStateFlow<Map<String, T>>(emptyMap())
    val state: StateFlow<Map<String, T>> = _state
    private var loaded = false

    private fun file() = Store.appFile("medmath.json")

    @Synchronized
    fun load() {
        if (loaded) return
        loaded = true
        try {
            val f = file()
            if (!f.exists()) return
            val o = JSONObject(f.readText())
            val ts = o.optJSONObject("topics") ?: JSONObject()
            _state.value = ts.keys().asSequence().associateWith { k ->
                val t = ts.getJSONObject(k)
                T(t.optInt("tries"), t.optInt("right"), t.optInt("streak"), t.optInt("best"), t.optBoolean("seen"))
            }
            o.optJSONObject("rules")?.let {
                MedMath.Rules.pumpTenths = it.optBoolean("pumpTenths", false)
                MedMath.Rules.roundKgFirst = it.optBoolean("roundKgFirst", true)
            }
        } catch (e: Exception) {
            Log.w("MedMathStats", "couldn't read progress", e)
        }
    }

    @Synchronized
    private fun save() {
        try {
            val ts = JSONObject()
            _state.value.forEach { (k, t) ->
                ts.put(k, JSONObject().put("tries", t.tries).put("right", t.right).put("streak", t.streak).put("best", t.best).put("seen", t.seen))
            }
            val rules = JSONObject().put("pumpTenths", MedMath.Rules.pumpTenths).put("roundKgFirst", MedMath.Rules.roundKgFirst)
            file().writeText(JSONObject().put("topics", ts).put("rules", rules).toString())
        } catch (e: Exception) {
            Log.w("MedMathStats", "couldn't save progress", e)
        }
    }

    fun of(t: MedMath.Topic) = _state.value[t.id] ?: T()

    /** A problem done: [right] all of it on the first try. Solo problems build the streak (and the stars). */
    fun record(t: MedMath.Topic, right: Boolean, solo: Boolean) {
        val c = of(t)
        val streak = if (!solo) c.streak else if (right) c.streak + 1 else 0
        _state.value = _state.value + (t.id to c.copy(
            tries = c.tries + 1, right = c.right + if (right) 1 else 0,
            streak = streak, best = maxOf(c.best, streak), seen = true,
        ))
        save()
    }

    fun watched(t: MedMath.Topic) {
        val c = of(t)
        if (c.seen) return
        _state.value = _state.value + (t.id to c.copy(seen = true))
        save()
    }

    fun saveRules() = save()

    /** What to practise next: the first topic not started, else the weakest one. */
    fun next(): MedMath.Topic {
        val s = _state.value
        return MedMath.Topic.entries.firstOrNull { (s[it.id]?.stars ?: 0) == 0 }
            ?: MedMath.Topic.entries.minByOrNull { s[it.id]?.accuracy ?: 0 } ?: MedMath.Topic.CONVERT
    }
}
