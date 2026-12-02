package com.wingman.app.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Wingman's own memory of each conversation, kept only on this phone.
 * Notifications only show the last few messages, so every message Wingman sees
 * (and every reply it sends) is saved here and handed to the AI as context.
 */
object ChatHistory {
    data class Msg(val time: Long, val fromMe: Boolean, val sender: String?, val text: String)

    private const val MAX_PER_CHAT = 60
    private const val MAX_CHATS = 150
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("wingman_history", Context.MODE_PRIVATE)
    }

    /** Conversation id: app package + contact / group name. */
    fun key(pkg: String, contact: String) = "$pkg|${contact.trim().lowercase()}"

    @Synchronized
    fun add(conv: String, msgs: List<Msg>) {
        if (msgs.isEmpty()) return
        val list = get(conv).toMutableList()
        for (m in msgs) {
            val t = m.text.trim()
            if (t.isEmpty()) continue
            // skip duplicates (notifications re-post the same messages many times)
            if (list.any { it.text == t && it.fromMe == m.fromMe && kotlin.math.abs(it.time - m.time) < 120_000 }) continue
            list += m.copy(text = t.take(600))
        }
        list.sortBy { it.time }
        val trimmed = list.takeLast(MAX_PER_CHAT)
        val arr = JSONArray()
        trimmed.forEach {
            arr.put(JSONObject().put("t", it.time).put("m", it.fromMe).put("s", it.sender ?: "").put("x", it.text))
        }
        sp.edit().putString("c|$conv", arr.toString()).putLong("u|$conv", System.currentTimeMillis()).apply()
        pruneIfNeeded()
    }

    fun get(conv: String): List<Msg> {
        val raw = sp.getString("c|$conv", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) {
                val o = arr.getJSONObject(it)
                Msg(o.optLong("t"), o.optBoolean("m"), o.optString("s").ifBlank { null }, o.optString("x"))
            }
        }.getOrDefault(emptyList())
    }

    /** "Me: …" / "Them: …" lines for the AI, oldest first. */
    fun transcript(conv: String, last: Int = 40, isGroup: Boolean = false): String =
        get(conv).takeLast(last).joinToString("\n") {
            when {
                it.fromMe -> "Me: ${it.text}"
                isGroup && it.sender != null -> "Them (${it.sender}): ${it.text}"
                else -> "Them: ${it.text}"
            }
        }

    /** Find a saved chat for the contact shown at the top of the screen (any app). */
    fun findByContact(pkg: String?, contact: String?): String? {
        if (contact.isNullOrBlank()) return null
        val want = contact.trim().lowercase()
        if (pkg != null) {
            val k = key(pkg, contact)
            if (sp.contains("c|$k")) return k
        }
        return sp.all.keys.filter { it.startsWith("c|") && it.substringAfter('|').substringAfter('|') == want }
            .maxByOrNull { sp.getLong("u|" + it.removePrefix("c|"), 0L) }?.removePrefix("c|")
    }

    fun clearAll() = sp.edit().clear().apply()

    /** Drops messages older than [cutoff] (epoch ms) from every chat, and chats left empty (Memory's 90-day limit). */
    @Synchronized
    fun pruneOlderThan(cutoff: Long) {
        if (!::sp.isInitialized) return
        val e = sp.edit()
        sp.all.keys.filter { it.startsWith("c|") }.forEach { k ->
            val conv = k.removePrefix("c|")
            val keep = get(conv).filter { it.time >= cutoff }
            if (keep.isEmpty()) { e.remove(k); e.remove("u|$conv"); return@forEach }
            val arr = JSONArray()
            keep.forEach { arr.put(JSONObject().put("t", it.time).put("m", it.fromMe).put("s", it.sender ?: "").put("x", it.text)) }
            e.putString(k, arr.toString())
        }
        e.apply()
    }

    fun chatCount(): Int = sp.all.keys.count { it.startsWith("c|") }

    private fun pruneIfNeeded() {
        val chats = sp.all.keys.filter { it.startsWith("c|") }
        if (chats.size <= MAX_CHATS) return
        val oldest = chats.sortedBy { sp.getLong("u|" + it.removePrefix("c|"), 0L) }.take(chats.size - MAX_CHATS)
        val e = sp.edit()
        oldest.forEach { e.remove(it); e.remove("u|" + it.removePrefix("c|")) }
        e.apply()
    }
}
