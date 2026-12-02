package com.wingman.app.away

import com.wingman.app.core.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Last 150 away-mode events so you can always see exactly what was sent on your behalf. */
object AwayLog {
    data class Entry(
        val time: Long,
        val app: String,
        val contact: String,
        val incoming: String,
        val reply: String,
        val status: String // sent | skipped | urgent | failed | limited
    )

    private const val KEY = "awayLog"
    private const val MAX = 150
    private val _changes = MutableStateFlow(0)
    /** Bumps on every add or clear, so the log screens redraw at once. */
    val changes: StateFlow<Int> = _changes

    @Synchronized
    fun add(e: Entry) {
        val arr = JSONArray(Prefs.raw().getString(KEY, "[]"))
        arr.put(
            JSONObject().put("t", e.time).put("a", e.app).put("c", e.contact)
                .put("i", e.incoming).put("r", e.reply).put("s", e.status)
        )
        val trimmed = JSONArray()
        val start = maxOf(0, arr.length() - MAX)
        for (i in start until arr.length()) trimmed.put(arr.get(i))
        Prefs.raw().edit().putString(KEY, trimmed.toString()).apply()
        _changes.value++
    }

    fun all(): List<Entry> {
        val arr = JSONArray(Prefs.raw().getString(KEY, "[]"))
        return List(arr.length()) {
            val o = arr.getJSONObject(it)
            Entry(o.optLong("t"), o.optString("a"), o.optString("c"), o.optString("i"), o.optString("r"), o.optString("s"))
        }.reversed()
    }

    @Synchronized
    fun clear() { Prefs.raw().edit().remove(KEY).apply(); _changes.value++ }
}
