package com.wingman.app.core

import org.json.JSONObject

data class Suggestion(val tone: String, val text: String)

/** The replies plus the mood the AI read from the chat (shown to the user). */
data class ReplySet(val mood: String, val replies: List<Suggestion>, val genId: String? = null,
    /** Polish only: "polish" (their draft, three ways) or "write" (what they typed was a note: "politely say no") */
    val mode: String = "")

data class AwayDecision(
    val reply: String,
    val skip: Boolean,
    val urgent: Boolean,
    val reason: String,
    /** The other person sincerely asked if they're talking to a bot, hand the chat back to the user. */
    val handoff: Boolean = false,
    /** The server's id for this answer: tells it which one was used, and charges an auto-reply once it's sent (Voxtale.used). */
    val genId: String? = null
)

/** Builds the prompts and turns the AI's answers into suggestions. */
object ReplyEngine {

    /** Wingman's AI on the Voxtale server (a guest pass or a signed-in account). */
    /** Tests set this to capture prompts without calling the server. */
    @Volatile internal var clientOverride: AiClient? = null
    private fun client(): AiClient = clientOverride ?: Voxtale.client

    /** Strips the marks that give AI text away, whatever the model sent: dashes, smart quotes, wrapping quotes.
     *  [written] (an email, a review reply) keeps its paragraphs; a text keeps at most 3 lines (3 messages). */
    fun humanize(text: String, written: Boolean = false): String {
        var t = text.trim()
        if (t.length > 2 && ((t.first() == '"' && t.last() == '"') || (t.first() == '“' && t.last() == '”'))) t = t.substring(1, t.length - 1).trim()
        t = t.replace(Regex("""\s*[—–]\s*(?=$)"""), "")                 // a dash at the very end: drop it
            .replace(Regex("""(\d)\s*[—–]\s*(\d)"""), "$1-$2")         // 5–7 pm -> 5-7 pm
            .replace(Regex("""\s*[—–]+\s*"""), ", ")                      // any other dash becomes a comma
            .replace(Regex(""",\s*([,.!?])"""), "$1")                      // ", ." left behind -> "."
            .replace('“', '"').replace('”', '"').replace('‘', '\'').replace('’', '\'')
            .replace("…", "...")
            .replace(Regex("""[ \t]{2,}"""), " ")
        if (written)       // paragraphs stay, with one blank line between them at most
            return t.split('\n').map { it.trim() }.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
        // separate messages are separate lines: tidy them, at most 3
        return t.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString("\n")
    }

    /** A reply's separate messages (one per line), each sent on its own. */
    fun messages(text: String): List<String> = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * The user's style for one chat, sent with the request (the server's prompts.style_block decides how to use it). What
     * Wingman learned from a chat goes only with that person: [chat] is its Memory key ("app|contact"), or null for an
     * email, a post or a review (then only the general typing habits). [here]: up to 6 of the user's own messages to this
     * person, from what they sent on this phone and the chats they shared (StyleChats).
     */
    private fun styleFacts(chat: String?): JSONObject {
        val contact = chat?.substringAfter('|')
        val here = if (chat != null) (Memory.examplesHere(chat) +
            (if (Prefs.styleEnabled) com.wingman.app.style.StyleChats.samplesFor(contact).shuffled().take(6) else emptyList()))
            .distinct().take(6) else emptyList()
        return JSONObject().put("enabled", Prefs.styleEnabled).put("habits", Prefs.styleProfile)
            .put("here", org.json.JSONArray(here))
    }

    /** The user's grammatical gender for the prompt: "f", "m", "x", or null when not known. */
    private fun genderFact(g: String?): Any = g ?: JSONObject.NULL

    suspend fun suggest(
        transcript: String?,
        contact: String?,
        appLabel: String?,
        tone: String,
        instruction: String,
        language: String,
        screenshotJpegB64: String?,
        kind: String = "chat"
    ): ReplySet {
        val gender = runCatching { Gender.current() }.getOrNull()
        val written = kind == "email" || kind == "other"
        // what this phone learned about how the user texts (core/Memory): this chat's key
        val memChat = Memory.chatKey(appLabel, contact)
        // The prompt is built on the server from these facts
        val facts = JSONObject()
            .put("kind", kind).put("app", appLabel ?: JSONObject.NULL).put("contact", contact ?: JSONObject.NULL)
            .put("transcript", (if (kind == "chat") transcript else transcript?.take(9000)) ?: JSONObject.NULL)
            .put("tone", tone).put("instruction", instruction).put("language", language)
            .put("count", Prefs.replyCount).put("gender", genderFact(gender)).put("boldness", Prefs.boldness)
            .put("my_name", Prefs.myName).put("about_me", Prefs.aboutMe)
            .put("has_image", screenshotJpegB64 != null)
            .put("style", styleFacts(if (kind == "chat") memChat else null))
            .put("preference_line", if (tone == "Mix" && instruction.isBlank()) Memory.preferenceLine().orEmpty() else "")

        // The model now and then sends broken JSON (a cut-off or doubled quote, ~1 in 20): take whatever replies can be
        // read from it, and only when none can, ask once more.
        val first = readReplies(client().write("reply", facts, screenshotJpegB64), tone, written)
        val set = first ?: readReplies(client().write("reply", facts, screenshotJpegB64), tone, written)
            ?: throw AiException("Couldn't read the answer, try again.")
        return set.copy(replies = set.replies.map { it.copy(text = Gender.fix(it.text, gender)) }, genId = Voxtale.lastGenId)
    }

    /**
     * The keyboard's Polish: what the user typed, three ways (fixed, smoother, shorter or formal), in their own language.
     * Nothing is read from the screen, so it works in any app. Charged like replies: once per set written.
     */
    suspend fun polish(text: String, appLabel: String?, kind: String, contact: String? = null, transcript: String? = null): ReplySet {
        val gender = runCatching { Gender.current() }.getOrNull()
        val written = kind == "email" || kind == "other"
        val facts = JSONObject().put("text", text.take(2000)).put("app", appLabel ?: JSONObject.NULL).put("kind", kind)
            .put("contact", contact ?: JSONObject.NULL).put("gender", genderFact(gender))
            .put("transcript", transcript?.takeLast(3000) ?: JSONObject.NULL)     // the chat, so a note ("say no") fits it
        val set = readReplies(client().write("polish", facts), "Fixed", written)
            ?: readReplies(client().write("polish", facts), "Fixed", written)
            ?: throw AiException("Couldn't read the answer, try again.")
        return set.copy(replies = set.replies.map { it.copy(text = Gender.fix(it.text, gender)) }, genId = Voxtale.lastGenId)
    }

    /** The replies in an answer, or null when none can be read. Proper JSON first; then each {"tone":…,"text":…} pair that
     *  is still whole in a broken answer. */
    internal fun readReplies(raw: String, tone: String, written: Boolean): ReplySet? {
        val out = mutableListOf<Suggestion>()
        var mood = ""
        val json = runCatching { extractJson(raw) }.getOrNull()
        val arr = json?.optJSONArray("replies")
        if (arr != null) {
            mood = json.optString("mood").trim()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text2 = humanize(o.optString("text").trim(), written)
                if (text2.isNotEmpty()) out += Suggestion(o.optString("tone", tone).ifBlank { tone }, text2)
            }
        } else {
            mood = Regex(""""mood"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(raw)?.groupValues?.get(1).orEmpty()
            val pair = Regex(""""tone"\s*:\s*"((?:[^"\\]|\\.)*)"\s*,\s*"text"\s*:\s*"((?:[^"\\]|\\.)*)"""")
            for (m in pair.findAll(raw)) {
                val text = runCatching { org.json.JSONObject("{\"t\":\"${m.groupValues[2]}\"}").getString("t") }.getOrDefault(m.groupValues[2])
                val text2 = humanize(text.trim(), written)
                if (text2.isNotEmpty()) out += Suggestion(m.groupValues[1].ifBlank { tone }, text2)
            }
        }
        val mode = json?.optString("mode")?.trim()?.lowercase()
            ?: Regex(""""mode"\s*:\s*"(\w+)"""").find(raw)?.groupValues?.get(1)?.lowercase().orEmpty()
        return if (out.isEmpty()) null else ReplySet(mood, out, mode = mode)
    }

    suspend fun awayReply(
        transcript: String,
        contact: String,
        appLabel: String,
        isGroup: Boolean
    ): AwayDecision {
        val gender = runCatching { Gender.current() }.getOrNull()
        val awayChat = Memory.chatKey(appLabel, contact)        // how the user texts this person
        val facts = JSONObject()
            .put("mode", if (Prefs.awayMode == "chat") "chat" else "status").put("notes", Prefs.awayContext)
            .put("transcript", transcript).put("contact", contact).put("app", appLabel).put("is_group", isGroup)
            .put("language", Prefs.language).put("gender", genderFact(gender)).put("boldness", Prefs.boldness)
            .put("about_me", Prefs.aboutMe).put("style", styleFacts(awayChat))
        val json = extractJson(client().write("away", facts))
        val genId = Voxtale.lastGenId
        return AwayDecision(
            genId = genId,
            reply = Gender.fix(humanize(json.optString("reply")), gender),
            skip = json.optBoolean("skip", false),
            urgent = json.optBoolean("urgent", false),
            reason = json.optString("reason"),
            handoff = json.optBoolean("handoff", false)
        )
    }

    /**
     * The general style profile: typing habits only (script and language mix, spelling and short forms, capitals,
     * punctuation, length, emoji frequency, feminine or masculine verbs). It is used with people Wingman doesn't know yet,
     * so it must never carry words, tone, names, nicknames, endearments or topics from any one chat. A bullet that still
     * names a person, uses a pet name or quotes a phrase is dropped ([cleanProfile]).
     */
    suspend fun buildStyleProfile(samples: List<String>, names: List<String> = emptyList()): String {
        val facts = JSONObject().put("samples", org.json.JSONArray(samples.takeLast(150).map { it.take(250) }))
        val raw = client().write("style", facts).trim()
        return cleanProfile(raw, names)
    }

    private val endearments = Regex("""(?i)\b(baby|babe|bae|jaan|jaanu|janu|shona|sona|babu|darling|love|sweetheart|hubby|wifey|bro|bhai|didi|dada|mummy|mom|papa|sir|madam|ma'am)\b""")

    /** Drops any bullet that names one of [names], uses a pet name, or quotes a phrase of more than three words. */
    internal fun cleanProfile(profile: String, names: List<String>): String {
        val ns = names.map { com.wingman.app.style.StyleChats.norm(it) }.filter { it.length >= 3 }
        val longQuote = Regex("""["\u201c\u2018']([^"\u201d\u2019']+)["\u201d\u2019']""")
        return profile.lines().filter { line ->
            val n = com.wingman.app.style.StyleChats.norm(line)
            line.isNotBlank() && ns.none { Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(n) } &&
                !endearments.containsMatchIn(line) &&
                longQuote.findAll(line).none { it.groupValues[1].trim().split(Regex("\\s+")).size > 3 }
        }.joinToString("\n").trim()
    }

    suspend fun ping(): String = client().complete("Reply with just: OK", "ping", null, maxTokens = 200, wantJson = false)

    internal fun extractJson(raw: String): JSONObject {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) throw AiException("Couldn't read the answer, try again.")
        return runCatching { JSONObject(raw.substring(start, end + 1)) }
            .getOrElse { throw AiException("Couldn't read the answer, try again.") }
    }
}
