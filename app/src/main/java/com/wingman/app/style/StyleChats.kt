package com.wingman.app.style

import com.wingman.app.core.Prefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * The chats the user taught Wingman their style from, one entry per person (a WhatsApp "Export chat", or messages they
 * pasted), kept only on this phone. People text different people differently, so each entry keeps the user's own
 * messages to that person: replies to someone with an entry use those first (ReplyEngine.styleBlock), and the screen
 * shows whose style was learned. Prefs.styleSamples stays the union of all of them, for the general style profile.
 */
object StyleChats {
    private const val KEY = "styleChats"
    private const val PER_CHAT = 200

    data class Chat(
        val id: String, val person: String, val app: String, val isGroup: Boolean,
        val count: Int, val addedAt: Long, val samples: List<String>
    )

    fun all(): List<Chat> {
        migrate()
        return read()
    }

    private fun read(): List<Chat> = runCatching {
        val arr = JSONArray(Prefs.raw().getString(KEY, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val s = o.optJSONArray("samples") ?: JSONArray()
            Chat(o.getString("id"), o.getString("person"), o.optString("app", "WhatsApp"), o.optBoolean("group"),
                o.optInt("count"), o.optLong("added"), (0 until s.length()).map { s.getString(it) })
        }
    }.getOrDefault(emptyList())

    private fun write(list: List<Chat>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().put("id", c.id).put("person", c.person).put("app", c.app).put("group", c.isGroup)
                .put("count", c.count).put("added", c.addedAt).put("samples", JSONArray(c.samples)))
        }
        Prefs.raw().edit().putString(KEY, arr.toString()).apply()
        Prefs.styleSamples = list.flatMap { it.samples }.distinct()
    }

    /** Messages saved before chats were kept per person become one "Earlier imports" entry, so nothing is lost. */
    private fun migrate() {
        if (Prefs.raw().contains(KEY)) return
        val old = Prefs.styleSamples
        write(if (old.isEmpty()) emptyList()
            else listOf(Chat("earlier", EARLIER, "", false, old.size, System.currentTimeMillis(), old.takeLast(PER_CHAT))))
    }

    /** Adds (or, for the same person in the same app, replaces) a chat. Returns the saved entry. */
    fun add(person: String, app: String, isGroup: Boolean, mine: List<String>): Chat {
        val list = all()
        val same = list.firstOrNull { norm(it.person) == norm(person) && it.app == app }
        val samples = ((same?.samples ?: emptyList()) + mine).distinct().takeLast(PER_CHAT)
        // an export is the whole chat, so sharing it again doesn't add to the number
        val count = if (app == "WhatsApp") maxOf(same?.count ?: 0, mine.size) else (same?.count ?: 0) + mine.size
        val c = Chat(same?.id ?: "c" + System.currentTimeMillis().toString(36), person, app, isGroup,
            count, System.currentTimeMillis(), samples)
        write(listOf(c) + list.filter { it.id != c.id })
        return c
    }

    fun remove(id: String) = write(all().filter { it.id != id })

    fun clear() = write(emptyList())

    /** The user's messages to [contact] (as the chat's title shows it), from an export of that chat; empty when none. */
    fun samplesFor(contact: String?): List<String> {
        val n = norm(contact ?: return emptyList())
        if (n.isEmpty()) return emptyList()
        return all().firstOrNull { it.id != "earlier" && norm(it.person) == n }?.samples.orEmpty()
    }

    /** The chat's name in an export's file name: "WhatsApp Chat with Mom.txt" (Android), "WhatsApp Chat - Mom.zip" (iPhone). */
    private fun chatName(fileName: String?): String? = fileName?.let { f ->
        Regex("""(?i)whatsapp chat (?:with|-)\s*(.+?)(?:\s*\(\d+\))?(?:\.txt|\.zip)?$""").find(f.trim())?.groupValues?.get(1)?.trim()
    }?.takeIf { it.isNotBlank() }

    /** Which sender is the user, without asking, or null when it can't be told (a group, the first time). WhatsApp names the
     *  file after the other person, so in a chat of two the user is the one it isn't named after. Else [known], the name the
     *  user had in an earlier chat. */
    fun meIn(fileName: String?, senders: List<String>, known: String): String? {
        fun same(a: String, b: String) = a.trim().equals(b.trim(), true) || norm(a).let { it.isNotEmpty() && it == norm(b) }
        if (senders.size == 2) {
            val chat = chatName(fileName)
            // a phone in another language words the file name its own way, but the person's name is still in it
            val whole = norm(fileName.orEmpty())
            val them = if (chat != null) senders.filter { same(it, chat) }
                else senders.filter { val n = norm(it); n.length >= 3 && " $n " in " $whole " }
            if (them.size == 1) return senders.first { it != them[0] }
        }
        return senders.firstOrNull { known.isNotBlank() && same(it, known) }
    }

    /** The other person in an export: from the file name ("WhatsApp Chat with Mom.txt"), else the one other sender, else a
     *  group of the most active ones. */
    fun personOf(fileName: String?, senders: List<Pair<String, Int>>, me: String): Pair<String, Boolean> {
        val others = senders.map { it.first }.filter { !it.equals(me, true) }
        val fromFile = chatName(fileName)
        val group = others.size > 1
        return when {
            fromFile != null -> fromFile to group
            others.size == 1 -> others[0] to false
            others.isEmpty() -> "A chat" to false
            else -> (others.take(2).joinToString(", ") + if (others.size > 2) " +${others.size - 2}" else "") to true
        }
    }

    private val partnerName = Regex("""(?i)(❤|♥|💕|💖|💗|💘|💞|😘|😍|🥰|\b(jaan|jaanu|janu|baby|babe|bae|love|shona|sona|babu|hubby|wifey|wife|husband|darling)\b)""")

    /** The user's messages that may shape the general profile: every chat except ones that look like a partner's
     *  (hearts or a pet name in the contact's name), so nothing romantic ever colours replies to someone new. */
    fun samplesForProfile(): List<String> = all().filter { !partnerName.containsMatchIn(it.person) }.flatMap { it.samples }.distinct()

    /** The people in the shared chats, so a profile that names one of them can be cleaned. */
    fun names(): List<String> = all().map { it.person }.filter { it != EARLIER && it != PASTED }

    fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), "").replace(Regex("\\s+"), " ").trim()

    const val EARLIER = "Earlier imports"
    const val PASTED = "Pasted messages"
}
