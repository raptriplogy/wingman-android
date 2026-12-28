package com.wingman.app.core

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Ask Wingman's chats: kept only on this phone, one JSON file each, apart for every account that signed in here
 * (noBackupFilesDir/coach/<hash of the email>/). The server answers and stores nothing (server/wingman_api/chat.py).
 *
 * Each chat has its lines, numbered, and what Wingman remembers of the older ones: dated facts and a recap. The server
 * folds old lines into that memory and says up to which line; from then on only the newer lines are sent.
 *
 * Screenshots lie beside the chats (pics/), from when they are picked until their chat is deleted. Each is sent once, with
 * its message; the answer says what it showed ([Line.seen]), and later messages carry only that.
 *
 * Everything here runs on the main thread, except the files.
 */
class CoachStore(
    private val root: File,
    private val scope: CoroutineScope,
    private val files: CoroutineDispatcher,
    /** The signed-in account's email, "" when nobody is. */
    private val account: () -> String,
    /** Sends one message (Voxtale.chat); throws an [AiException]. */
    private val ask: suspend (JSONObject) -> JSONObject,
    /** What the server is told about the person: about_me, my_name, gender, language. */
    private val person: () -> JSONObject = { JSONObject() },
    private val now: () -> Long = System::currentTimeMillis
) {
    class Line(val n: Int, val me: Boolean, val text: String, val drafts: List<String>, val at: Long, var reported: Boolean = false,
               /** The person's screenshots, as names for [picture]; whether they show their own profile; what they showed, in words. */
               val pics: List<String> = emptyList(), val mine: Boolean = false, val seen: String = "",
               /** Wingman's review of their profile: out of 10 (0: none), and what to change. */
               val score: Int = 0, val fixes: List<String> = emptyList())
    class Fact(val text: String, val day: String)

    /** A message without an answer yet. Its [id] stays the same on every try, so it is charged once. */
    class Pending(var id: String, val text: String, val at: Long, var error: String? = null, var need: String = "",
                  /** Messages without an answer that this one takes the place of: if the server charged one, that pays for this. */
                  var replaces: List<String> = emptyList(),
                  val pics: List<String> = emptyList(), val mine: Boolean = false)

    /** A message taken back to change it. */
    class Taken(val text: String, val pics: List<String>, val mine: Boolean)

    class Chat internal constructor(val id: String, internal val file: File) {
        var title = ""; internal set
        val lines = mutableListOf<Line>()
        val facts = mutableListOf<Fact>()
        var recap = ""; internal set
        var pending: Pending? = null; internal set
        /** Waiting for the answer to [pending] right now. */
        var writing = false; internal set
        var at = 0L; internal set
        internal var folded = 0                 // lines up to this number are in the memory, and no longer sent
        internal var memV = 0                   // goes up with every change to the memory
        internal val forget = mutableListOf<String>()
        internal var replaces = emptyList<String>()         // of a message taken back to change it, for the next one
        /** Deleted: nothing brings it back. */
        var gone = false; internal set
        val remembers get() = facts.isNotEmpty() || recap.isNotBlank()
    }

    private val accounts = HashMap<String, LinkedHashMap<String, Chat>>()
    private val takenBack = HashMap<String, List<String>>()  // the same, when the chat had nothing else and is gone
    private val watchers = LinkedHashSet<() -> Unit>()

    fun watch(f: () -> Unit) { watchers += f }
    fun unwatch(f: () -> Unit) { watchers -= f }
    private fun changed() = watchers.toList().forEach { it() }

    private fun key(email: String) = MessageDigest.getInstance("SHA-256").digest(email.trim().lowercase().toByteArray())
        .joinToString("") { "%02x".format(it) }.take(32)

    /** Reads this account's chats from its files, once. */
    suspend fun load() {
        val k = account().ifBlank { return }.let(::key)
        if (k in accounts) return
        val dir = File(root, k)
        val read = withContext(files) {
            val chats = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            // picked, but never sent: gone after a day. Not while a chat can't be read, whose pictures these may be
            val all = chats.mapNotNull { f -> runCatching { parse(f) }.getOrNull() }
            if (all.size == chats.size) {
                val used = all.flatMap(::picsOf).toSet()
                File(dir, PICS).listFiles().orEmpty().forEach { if (it.name !in used && now() - it.lastModified() > DAY) it.delete() }
            }
            all
        }
        if (k in accounts) return               // read twice at once: the first one counts
        accounts[k] = LinkedHashMap(read.associateBy { it.id })
        changed()
    }

    /** This account's chats, newest first; null while nobody is signed in or they aren't read yet ([load]). */
    fun chats(): List<Chat>? = account().ifBlank { null }?.let { accounts[key(it)] }?.values?.sortedByDescending { it.at }
    fun chat(id: String?): Chat? = account().ifBlank { null }?.let { accounts[key(it)] }?.get(id)

    /** A new chat, on this phone once its first message is sent. Null when nobody is signed in. */
    fun create(): Chat? {
        val k = account().ifBlank { return null }.let(::key)
        val all = accounts[k] ?: return null
        val id = UUID.randomUUID().toString()
        return Chat(id, File(File(root, k), "$id.json")).also { all[id] = it; it.at = now(); it.replaces = takenBack.remove(k).orEmpty() }
    }

    // ---------------------------------------------------------------- screenshots

    private fun picsOf(c: Chat) = c.lines.flatMap { it.pics } + c.pending?.pics.orEmpty()
    private fun pics(k: String) = File(File(root, k), PICS)

    /** Keeps a picked screenshot (a JPEG) on this phone; its name goes with [send]. Null when nobody is signed in or it can't be written. */
    suspend fun keep(jpeg: ByteArray): String? {
        val dir = account().ifBlank { return null }.let { pics(key(it)) }
        val name = UUID.randomUUID().toString() + ".jpg"
        return withContext(files) { runCatching { dir.mkdirs(); File(dir, name).writeBytes(jpeg); name }.getOrNull() }
    }

    fun picture(name: String): File? = account().ifBlank { null }?.let { File(pics(key(it)), name) }

    /** Picked and then taken away again, before it was sent. */
    fun drop(name: String) { val f = picture(name) ?: return; scope.launch(files) { f.delete() } }

    // ---------------------------------------------------------------- asking

    /** Sends [text], with screenshots ([pics], from [keep]) of the person's own profile ([mine]) or somebody else's. A message
     *  that failed before and is still waiting goes along with it, in one. */
    fun send(chat: Chat, text: String, pics: List<String> = emptyList(), mine: Boolean = false): Job? {
        if (chat.writing || chat.gone || text.isBlank() || foreign(chat)) return null
        val waiting = chat.pending
        val all = waiting?.pics.orEmpty() + pics
        if (all.size > MAX_PICTURES) return null
        chat.pending = Pending(UUID.randomUUID().toString(), listOfNotNull(waiting?.text, text.trim()).joinToString("\n"), now(),
            replaces = waiting?.ids() ?: chat.replaces, pics = all, mine = if (pics.isEmpty()) waiting?.mine == true else mine)
        chat.replaces = emptyList()
        return go(chat)
    }

    /** Somebody else is signed in now than when [chat] was opened: it is never sent, or charged, as theirs. */
    private fun foreign(chat: Chat) = account().isNotBlank() && chat(chat.id) !== chat
    private fun Pending.ids() = (replaces + id).takeLast(6)

    /** Tries the message that failed once more. */
    fun retry(chat: Chat): Job? = if (chat.writing || chat.gone || chat.pending == null || foreign(chat)) null else go(chat)

    /** Takes a message that failed back out, to change it. */
    fun takeBack(chat: Chat): Taken? {
        if (chat.writing) return null
        val p = chat.pending ?: return null
        chat.pending = null
        chat.replaces = p.ids()
        if (chat.lines.isEmpty()) {
            accounts.entries.firstOrNull { it.value[chat.id] === chat }?.let { takenBack[it.key] = chat.replaces }
            delete(chat)
        } else { save(chat); changed() }
        return Taken(p.text, p.pics, p.mine)
    }

    private fun go(chat: Chat): Job {
        val p = chat.pending!!
        p.error = null; p.need = ""
        chat.writing = true
        chat.at = now()
        val written = save(chat)
        changed()
        return scope.launch {
            written.join()                      // on the phone before it goes out: killed now, it is still there with its id
            var error = "Something went wrong. Try again."; var need = ""
            val o = try {
                try { ask(request(chat, p)) } catch (e: NewIdNeeded) {
                    p.replaces = p.ids(); p.id = UUID.randomUUID().toString()
                    save(chat).join()
                    ask(request(chat, p))
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                need = when (e) { is LimitHit -> "recharge"; is NeedSignIn -> "signin"; is NeedUpdate -> "update"; else -> "" }
                if (e is AiException) error = e.message.orEmpty().ifBlank { error }
                null
            }
            chat.writing = false
            if (chat.gone) return@launch        // deleted meanwhile: an answer never brings it back
            if (o == null) { p.error = error; p.need = need } else answered(chat, p, o)
            save(chat)
            changed()
        }
    }

    private suspend fun request(chat: Chat, p: Pending): JSONObject {
        val dir = chat.file.parentFile!!.let { File(it, PICS) }
        val images = withContext(files) {
            p.pics.map { n -> runCatching { Base64.getEncoder().encodeToString(File(dir, n).readBytes()) }.getOrNull() ?: throw AiException("A screenshot is missing. Edit the message and add it again.") }
        }
        val history = JSONArray()
        chat.lines.filter { it.n > chat.folded }.takeLast(MAX_LINES).forEach {
            history.put(JSONObject().put("n", it.n).put("me", it.me).put("text", told(it)).put("drafts", JSONArray(it.drafts)))
        }
        return person().put("id", p.id).put("replaces", JSONArray(p.replaces)).put("message", p.text).put("history", history)
            .apply { if (images.isNotEmpty()) put("images", JSONArray(images)).put("mine", p.mine) }
            .put("memory", JSONObject().put("facts", factsJson(chat, "t", "d")).put("recap", chat.recap)).put("mem_v", chat.memV)
            .put("forget", JSONArray(chat.forget)).put("today", day(now()))
            .put("days", chat.lines.lastOrNull()?.let { ((now() - it.at) / DAY).toInt().coerceAtLeast(0) } ?: 0)
    }

    /** A line as Wingman reads it later: its screenshots in words, and its review with the score and changes. */
    private fun told(l: Line): String = buildString {
        if (l.pics.isNotEmpty()) append(if (l.mine) "[Screenshot of my own profile" else "[Screenshot").append(if (l.seen.isBlank()) "]" else ": ${l.seen}]").append('\n')
        append(l.text)
        if (l.score > 0) append("\nScore: ${l.score}/10")
        if (l.fixes.isNotEmpty()) append("\nTo change: ").append(l.fixes.joinToString("; "))
    }

    private fun answered(chat: Chat, p: Pending, o: JSONObject) {
        val n = (chat.lines.lastOrNull()?.n ?: 0) + 1
        chat.lines += Line(n, true, p.text, emptyList(), p.at, pics = p.pics, mine = p.mine, seen = o.optString("seen"))
        chat.lines += Line(n + 1, false, o.optString("answer"), strings(o.optJSONArray("drafts")), now(),
            score = o.optInt("score").coerceIn(0, 10), fixes = strings(o.optJSONArray("fixes")))
        chat.pending = null
        chat.at = now()
        if (chat.title.isBlank()) chat.title = o.optString("title").ifBlank { p.text.lineSequence().first().trim().let { if (it.length > 40) it.take(39).trimEnd() + "…" else it } }
        val m = o.optJSONObject("memory") ?: return
        if (o.optInt("mem_v", -1) != chat.memV) return          // the person changed the memory meanwhile: it is made again next time
        chat.facts.clear(); chat.facts += facts(m, "t", "d")
        chat.recap = m.optString("recap")
        chat.folded = o.optInt("folded_upto", chat.folded).coerceIn(chat.folded, n - 1)
        chat.memV++
    }

    // ---------------------------------------------------------------- what it remembers, and deleting

    fun forget(chat: Chat, fact: Fact) {
        if (!chat.facts.remove(fact)) return
        chat.forget += fact.text
        while (chat.forget.size > 20) chat.forget.removeAt(0)
        chat.memV++; save(chat); changed()
    }

    fun forgetRecap(chat: Chat) { chat.recap = ""; chat.memV++; save(chat); changed() }

    /** Wingman starts over in this chat: no notes, and nothing said so far is sent again. The messages stay on the phone. */
    fun forgetAll(chat: Chat) {
        chat.facts.clear(); chat.recap = ""; chat.forget.clear()
        chat.folded = chat.lines.lastOrNull()?.n ?: 0
        chat.memV++; save(chat); changed()
    }

    fun reported(chat: Chat, line: Line) { line.reported = true; save(chat); changed() }

    fun delete(chat: Chat) {
        chat.gone = true
        accounts.values.forEach { all -> if (all[chat.id] === chat) all.remove(chat.id) }
        val pics = picsOf(chat)
        scope.launch(files) { chat.file.delete(); tmp(chat).delete(); pics.forEach { File(File(chat.file.parentFile, PICS), it).delete() } }
        changed()
    }

    /** The account was deleted: its chats go too. */
    fun deleteAccount(email: String): Job? {
        if (email.isBlank()) return null
        val k = key(email)
        accounts.remove(k)?.values?.forEach { it.gone = true }
        return scope.launch(files) { File(root, k).deleteRecursively() }.also { changed() }
    }

    /** "Erase everything": the chats of every account that signed in on this phone. */
    fun eraseAll(): Job {
        accounts.values.forEach { all -> all.values.forEach { it.gone = true }; all.clear() }
        return scope.launch(files) { root.deleteRecursively() }.also { changed() }
    }

    // ---------------------------------------------------------------- files

    private fun tmp(chat: Chat) = File(chat.file.path + ".new")

    /** Writes [chat] to its file: first beside it, then in its place, so a full disk or a kill never leaves half a chat. */
    private fun save(chat: Chat): Job {
        val text = json(chat).toString()        // as it is now, on this thread
        return scope.launch(files) {
            if (chat.gone) return@launch
            runCatching {
                chat.file.parentFile?.mkdirs()
                val t = tmp(chat)
                t.writeText(text)
                if (!t.renameTo(chat.file)) { chat.file.delete(); t.renameTo(chat.file) }
            }
        }
    }

    private fun factsJson(chat: Chat, t: String, d: String) = JSONArray(chat.facts.map { JSONObject().put(t, it.text).put(d, it.day) })
    private fun facts(o: JSONObject, t: String, d: String) = objects(o.optJSONArray("facts")).map { Fact(it.optString(t), it.optString(d)) }.filter { it.text.isNotBlank() }
    private fun objects(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }
    private fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }.filter { it.isNotBlank() }

    private fun json(c: Chat) = JSONObject().put("v", 1).put("id", c.id).put("title", c.title).put("at", c.at)
        .put("lines", JSONArray(c.lines.map { l ->
            JSONObject().put("n", l.n).put("me", l.me).put("text", l.text).put("at", l.at)
                .apply { if (l.drafts.isNotEmpty()) put("drafts", JSONArray(l.drafts)); if (l.reported) put("reported", true)
                    if (l.pics.isNotEmpty()) put("pics", JSONArray(l.pics)).put("mine", l.mine).put("seen", l.seen)
                    if (l.score > 0) put("score", l.score); if (l.fixes.isNotEmpty()) put("fixes", JSONArray(l.fixes)) }
        }))
        .put("facts", factsJson(c, "t", "d")).put("recap", c.recap).put("folded", c.folded).put("mem_v", c.memV).put("forget", JSONArray(c.forget))
        .put("replaces", JSONArray(c.replaces))
        .apply { c.pending?.let { put("pending", JSONObject().put("id", it.id).put("text", it.text).put("at", it.at).put("need", it.need)
            .put("replaces", JSONArray(it.replaces)).put("pics", JSONArray(it.pics)).put("mine", it.mine)) } }

    private fun parse(f: File): Chat {
        val o = JSONObject(f.readText())
        val c = Chat(f.name.removeSuffix(".json"), f)
        c.title = o.optString("title"); c.at = o.optLong("at"); c.recap = o.optString("recap")
        c.folded = o.optInt("folded"); c.memV = o.optInt("mem_v")
        objects(o.optJSONArray("lines")).forEach {
            c.lines += Line(it.optInt("n"), it.optBoolean("me"), it.optString("text"), strings(it.optJSONArray("drafts")), it.optLong("at"), it.optBoolean("reported"),
                strings(it.optJSONArray("pics")), it.optBoolean("mine"), it.optString("seen"), it.optInt("score"), strings(it.optJSONArray("fixes")))
        }
        c.facts += facts(o, "t", "d"); c.forget += strings(o.optJSONArray("forget")); c.replaces = strings(o.optJSONArray("replaces"))
        // Wingman was closed while this one was on its way, or it had failed: "Try again" sends it with the same id
        o.optJSONObject("pending")?.let { c.pending = Pending(it.optString("id"), it.optString("text"), it.optLong("at"), "Not sent.", it.optString("need"),
            strings(it.optJSONArray("replaces")), strings(it.optJSONArray("pics")), it.optBoolean("mine")) }
        return c
    }

    private fun day(t: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))

    companion object {
        const val MAX_PICTURES = 3              // in one message (chat.py PICTURES)
        private const val PICS = "pics"
        const val MAX_MESSAGE = 4000            // the server's limit for one message (chat.py)
        private const val MAX_LINES = 120
        private const val DAY = 24 * 3600 * 1000L
    }
}

/** The app's one [CoachStore]. A message in flight is finished even when its screen is closed. */
object Coach {
    lateinit var store: CoachStore; private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun init(ctx: Context) {
        store = CoachStore(
            File(ctx.applicationContext.noBackupFilesDir, "coach"),
            scope,
            Dispatchers.IO.limitedParallelism(1),
            account = { if (Voxtale.signedIn()) Prefs.voxtaleEmail else "" },
            ask = Voxtale::chat,
            person = {
                JSONObject().put("about_me", Prefs.aboutMe.take(400)).put("my_name", Prefs.myName.take(60)).put("language", Prefs.language)
                    .put("gender", Gender.current() ?: JSONObject.NULL)
            }
        )
    }

    /** A reported answer, sent even when the screen closes (core/Reports). */
    fun report(why: String, texts: List<String>) { scope.launch { Reports.send(why, texts, "") } }
}
