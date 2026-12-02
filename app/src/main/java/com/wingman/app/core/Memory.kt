package com.wingman.app.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * What Wingman learns from use, kept ONLY on this phone (its own prefs file, "wingman_memory", left out of backups and
 * device transfer: res/xml/data_extraction_rules.xml). Nothing here is ever sent to Wingman's server or to analytics;
 * the few lines it adds to a prompt travel inside the reply request like the chat itself.
 *
 *  - [sent]: the last [MAX_SENT] messages the user really sent (a reply they kept or edited, or lines they typed
 *    themselves, seen when they next tapped ✦), scrubbed of numbers, links and account words, kept [TTL_MS].
 *    They become the "how I text" examples in the prompt, this person's first.
 *  - counters: which kinds of reply they pick (tone label, length, emoji, question or not), send vs insert, kept as is vs
 *    edited vs dropped, regenerations. After [MIN_PICKS] picks they become one line steering reply 1.
 *  - pending: the reply last typed in for each chat, to tell at the next tap whether it went out as is, edited or not.
 *
 * Switched off by "Learn from my use" (Prefs.learnOn). One phone in ten is a holdout for the first month: it records
 * the same counts but its prompts don't use them, so the pick and edit rates can be compared.
 */
object Memory {
    const val MAX_SENT = 80
    const val MIN_PICKS = 20
    private const val TTL_MS = 90L * 24 * 3600 * 1000
    private const val PENDING_MS = 3L * 3600 * 1000
    private const val HOLDOUT_UNTIL = 1798761600000L          // 1 Jan 2027: after it, every phone uses what it learned
    private lateinit var sp: SharedPreferences

    data class Sent(val time: Long, val text: String, val chat: String, val script: String)

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        sp = ctx.applicationContext.getSharedPreferences("wingman_memory", Context.MODE_PRIVATE)
        prune()
    }

    private fun ready() = ::sp.isInitialized

    /** Learning is on and this phone isn't in the holdout: prompts may use what was learned. */
    fun applies(): Boolean = ready() && Prefs.learnOn && !holdout()

    fun holdout(): Boolean {
        if (System.currentTimeMillis() > HOLDOUT_UNTIL) return false
        val id = Prefs.deviceId.ifBlank { return false }
        val h = MessageDigest.getInstance("SHA-256").digest(("holdout:" + id).toByteArray())
        return (h[0].toInt() and 0xFF) % 10 == 0
    }

    /** "on", "off" (switched off) or "holdout": the mem parameter of the reply_outcome event. */
    fun arm(): String = when { !Prefs.learnOn -> "off"; holdout() -> "holdout"; else -> "on" }

    // ---------------------------------------------------------------- scrubbing

    private val digits = Regex("""\d[\d\s-]{3,}\d""")
    private val link = Regex("""(https?://|www\.)\S+|\S+@\S+\.\S+""", RegexOption.IGNORE_CASE)
    private val secret = Regex("""\b(otp|password|passcode|pass|pin|cvv|upi|ifsc|aadhaar|aadhar|pan card|account no|a/c)\b""", RegexOption.IGNORE_CASE)

    /** Null when a line must never be kept: 4+ digits in a row, a link or email, or account words. */
    fun scrub(text: String): String? {
        val t = text.replace(Regex("\\s+"), " ").trim()
        if (t.length < 2 || t.length > 400) return null
        if (digits.containsMatchIn(t) || link.containsMatchIn(t) || secret.containsMatchIn(t)) return null
        return t
    }

    /** "latin", "devanagari", "bengali", … : the alphabet a line is written in, so examples match the chat. */
    fun scriptOf(text: String): String {
        var latin = 0; var other = 0; var name = "latin"
        for (c in text) {
            val b = Character.UnicodeBlock.of(c) ?: continue
            when {
                b == Character.UnicodeBlock.BASIC_LATIN || b == Character.UnicodeBlock.LATIN_1_SUPPLEMENT -> if (c.isLetter()) latin++
                c.isLetter() -> { other++; name = b.toString().lowercase() }
            }
        }
        return if (other > latin) name else "latin"
    }

    // ---------------------------------------------------------------- sent messages

    @Synchronized
    fun sent(): List<Sent> {
        if (!ready()) return emptyList()
        val arr = JSONArray(sp.getString("sent", "[]"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Sent(o.getLong("t"), o.getString("x"), o.optString("c"), o.optString("s", "latin"))
        }.filter { com.wingman.app.a11y.ChatExtractor.keepText(it.text) }     // drops app labels kept by older builds ("Add contact")
    }

    @Synchronized
    private fun saveSent(list: List<Sent>) {
        val arr = JSONArray()
        list.takeLast(MAX_SENT).forEach { arr.put(JSONObject().put("t", it.time).put("x", it.text).put("c", it.chat).put("s", it.script)) }
        sp.edit().putString("sent", arr.toString()).apply()
    }

    /** Keeps a message the user sent (already known to be theirs). [chat] is app label + contact, lower case. */
    @Synchronized
    fun keepSent(chat: String, text: String) {
        if (!ready() || !Prefs.learnOn) return
        val t = scrub(text) ?: return
        if (!com.wingman.app.a11y.ChatExtractor.keepText(t)) return
        val list = sent().toMutableList()
        if (list.takeLast(MAX_SENT).any { it.text.equals(t, ignoreCase = true) }) return
        list += Sent(System.currentTimeMillis(), t, chat, scriptOf(t))
        saveSent(list)
    }

    @Synchronized
    fun forgetSent(time: Long) = saveSent(sent().filterNot { it.time == time })

    /** Up to [n] of the user's own messages for the prompt: this chat's first, then the same alphabet, newest first. */
    fun examples(chat: String, script: String, n: Int = 6): List<String> {
        if (!applies()) return emptyList()
        val all = sent().asReversed()
        val pick = LinkedHashSet<String>()
        all.filter { it.chat == chat }.forEach { if (pick.size < n) pick += it.text.take(120) }
        all.filter { it.script == script }.forEach { if (pick.size < n) pick += it.text.take(120) }
        all.forEach { if (pick.size < n) pick += it.text.take(120) }
        return pick.toList()
    }

    /** The user's own messages in this one chat, newest first (how they talk to this person). */
    fun examplesHere(chat: String, n: Int = 6): List<String> =
        if (!applies()) emptyList() else sent().asReversed().filter { it.chat == chat }.map { it.text.take(120) }.distinct().take(n)

    /** The text of every message the user sent that this phone kept (for Gender.guess, also in the learning holdout). */
    fun sentTexts(): List<String> = if (!ready()) emptyList() else sent().map { it.text }

    fun chatKey(appLabel: String?, contact: String?) = "${appLabel.orEmpty().trim().lowercase()}|${contact.orEmpty().trim().lowercase()}"

    // ---------------------------------------------------------------- picks and outcomes

    private fun counts(): JSONObject = if (ready()) JSONObject(sp.getString("counts", "{}")) else JSONObject()

    @Synchronized
    private fun bump(vararg keys: String) {
        if (!ready()) return
        val c = counts()
        keys.forEach { c.put(it, c.optInt(it) + 1) }
        sp.edit().putString("counts", c.toString()).apply()
    }

    fun count(key: String) = counts().optInt(key)

    /** A reply was used: [how] is "insert", "send" or "copy"; [label] its tone ("Playful"…). */
    fun picked(chat: String, label: String, text: String, how: String) {
        if (!ready()) return
        val words = text.split(Regex("\\s+")).count { it.isNotBlank() }
        val len = when { words <= 6 -> "short"; words <= 15 -> "medium"; else -> "long" }
        val emoji = text.any { Character.getType(it) == Character.SURROGATE.toInt() || Character.getType(it) == Character.OTHER_SYMBOL.toInt() }
        bump("picks", "label:${label.lowercase()}", "len:$len", if (emoji) "emoji:yes" else "emoji:no",
            if (text.trimEnd().endsWith("?")) "q:yes" else "q:no", "how:$how")
        if (how == "send") ReplyEngine.messages(text).forEach { keepSent(chat, it) }    // each line goes out as its own text
        else if (how == "insert") sp.edit().putString("pending:$chat", JSONObject().put("t", System.currentTimeMillis()).put("x", text).toString()).apply()
    }

    fun regenerated() = bump("regenerate")
    fun ignored() = bump("ignored")

    /**
     * At a tap on ✦ in a chat: the user's own lines on screen now. A reply typed in earlier is checked against them
     * (sent as is, edited, or dropped: their final version is the one kept), and lines they wrote themselves are kept
     * as examples. Returns the outcome of the pending reply ("as_is", "edited", "dropped") or null when there was none.
     */
    @Synchronized
    fun reconcile(chat: String, myLines: List<String>): String? {
        if (!ready()) return null
        myLines.takeLast(5).forEach { keepSent(chat, it) }
        val raw = sp.getString("pending:$chat", null) ?: return null
        sp.edit().remove("pending:$chat").apply()
        val p = JSONObject(raw)
        if (System.currentTimeMillis() - p.optLong("t") > PENDING_MS) return null
        val want = norm(p.optString("x"))
        val recent = myLines.takeLast(6).map { it to norm(it) }
        val outcome = when {
            recent.any { it.second == want } -> "as_is"
            recent.any { similar(it.second, want) } -> "edited"
            else -> "dropped"
        }
        bump("out:$outcome")
        return outcome
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), "").replace(Regex("\\s+"), " ").trim()

    /** Enough words in common to be the same message reworded (Jaccard on words). */
    private fun similar(a: String, b: String): Boolean {
        val x = a.split(' ').filter { it.isNotBlank() }.toSet(); val y = b.split(' ').filter { it.isNotBlank() }.toSet()
        if (x.isEmpty() || y.isEmpty()) return false
        return x.intersect(y).size.toDouble() / x.union(y).size >= 0.4
    }

    /**
     * One line for the prompt once there are [MIN_PICKS] picks: the kind of reply this user tends to choose, for reply 1.
     * Null until then, or when nothing stands out.
     */
    fun preferenceLine(): String? {
        if (!applies()) return null
        val c = counts(); val picks = c.optInt("picks")
        if (picks < MIN_PICKS) return null
        fun share(k: String) = c.optInt(k).toDouble() / picks
        val parts = mutableListOf<String>()
        listOf("short", "medium", "long").maxByOrNull { share("len:$it") }?.takeIf { share("len:$it") >= 0.5 }?.let { parts += it }
        c.keys().asSequence().filter { it.startsWith("label:") }.maxByOrNull { c.optInt(it) }
            ?.takeIf { share(it) >= 0.35 }?.let { parts += it.removePrefix("label:") }
        if (share("emoji:yes") >= 0.5) parts += "with an emoji" else if (share("emoji:no") >= 0.85) parts += "without emoji"
        if (share("q:no") >= 0.75) parts += "not ending in a question" else if (share("q:yes") >= 0.6) parts += "ending in a question"
        if (parts.isEmpty()) return null
        return "This user usually picks ${parts.joinToString(", ")} replies: make reply 1 that kind. Replies 2 and 3 stay different moves."
    }

    /** Plain words for the "What Wingman knows" screen. */
    fun summary(): List<String> {
        val c = counts(); val picks = c.optInt("picks")
        if (picks == 0) return emptyList()
        val out = mutableListOf("$picks ${if (picks == 1) "reply" else "replies"} used (${c.optInt("how:send")} sent straight away, ${c.optInt("how:insert")} typed in to check first)")
        val kept = c.optInt("out:as_is"); val edited = c.optInt("out:edited")
        if (kept + edited > 0) out += "Of the ones typed in: $kept sent as they were, $edited changed a little first"
        preferenceLineRaw(c, picks)?.let { out += it }
        return out
    }

    private fun preferenceLineRaw(c: JSONObject, picks: Int): String? {
        if (picks < MIN_PICKS) return "Wingman starts leaning toward the replies you like after $MIN_PICKS picks (${MIN_PICKS - picks} to go)"
        val top = c.keys().asSequence().filter { it.startsWith("label:") }.maxByOrNull { c.optInt(it) } ?: return null
        return "You pick ${top.removePrefix("label:")} replies most often"
    }

    // ---------------------------------------------------------------- forgetting

    /** Everything this file holds, and the saved chats too (the "Erase everything" button). */
    fun eraseAll() {
        if (ready()) sp.edit().clear().apply()
        ChatHistory.clearAll()
    }

    /** Sent messages older than [TTL_MS] go, and so do saved chats' old messages (at most once a day). */
    private fun prune() {
        val now = System.currentTimeMillis()
        if (now - sp.getLong("prunedAt", 0) < 24 * 3600 * 1000L) return
        saveSent(sent().filter { now - it.time < TTL_MS })
        ChatHistory.pruneOlderThan(now - TTL_MS)
        sp.edit().putLong("prunedAt", now).apply()
    }
}
