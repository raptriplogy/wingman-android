package com.wingman.app.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Ask Wingman's chats on the phone (core/Coach): what is kept, sent, charged once, remembered and deleted. */
class CoachTest {
    private val root: File = Files.createTempDirectory("coach").toFile().resolve("coach")
    private var email = "a@example.com"
    private var clock = 1_800_000_000_000L
    private val sent = mutableListOf<JSONObject>()
    private var reply: suspend (JSONObject) -> JSONObject = { JSONObject().put("answer", "Sure.").put("title", "Riya") }

    /** A store as after the app starts: nothing in memory, only the files. */
    private fun start() = CoachStore(root, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { email },
        { sent += JSONObject(it.toString()); reply(it) }, { JSONObject().put("language", "auto") }, { clock }).also { runBlocking { it.load() } }

    @After fun clean() { root.parentFile!!.deleteRecursively() }

    private fun JSONObject.ns() = getJSONArray("history").let { a -> (0 until a.length()).map { a.getJSONObject(it).getInt("n") } }

    @Test fun a_chat_is_kept_and_read_again() {
        reply = { JSONObject().put("answer", "Busy, probably.").put("title", "Riya's hmm").put("drafts", JSONArray(listOf("all good?"))) }
        val s = start(); val c = s.create()!!
        s.send(c, " she said hmm ")
        val r = start().chats()!!.single()
        assertEquals("Riya's hmm", r.title)
        assertEquals(listOf("she said hmm", "Busy, probably."), r.lines.map { it.text })
        assertEquals(listOf(1, 2), r.lines.map { it.n })
        assertEquals(listOf("all good?"), r.lines[1].drafts)
        assertNull(r.pending)
    }

    @Test fun a_message_is_on_the_phone_before_it_is_sent() {
        var onDisk = ""
        reply = { onDisk = root.walk().filter { it.extension == "json" }.single().readText(); throw NetworkError("no internet") }
        val s = start(); s.send(s.create()!!, "hello")
        assertEquals(sent[0].getString("id"), JSONObject(onDisk).getJSONObject("pending").getString("id"))
    }

    @Test fun trying_again_keeps_the_id_even_after_a_restart() {
        reply = { throw NetworkError("no internet") }
        val s = start(); val c = s.create()!!; s.send(c, "hello")
        assertEquals("no internet", c.pending!!.error); assertFalse(c.writing)
        s.retry(c)
        reply = { JSONObject().put("answer", "hi") }
        val s2 = start(); val c2 = s2.chats()!!.single()
        assertEquals("hello", c2.pending!!.text); assertNotNull(c2.pending!!.error)
        s2.retry(c2)
        assertEquals(1, sent.map { it.getString("id") }.toSet().size)
        assertEquals("hi", c2.lines.last().text)
    }

    @Test fun an_id_the_server_wont_take_again_is_replaced_once() {
        reply = { if (sent.size == 1) throw NewIdNeeded() else JSONObject().put("answer", "ok") }
        val s = start(); val c = s.create()!!; s.send(c, "hello")
        assertEquals(2, sent.size); assertNotEquals(sent[0].getString("id"), sent[1].getString("id"))
        assertEquals("ok", c.lines.last().text)
        reply = { throw NewIdNeeded() }
        s.send(c, "more")
        assertEquals(4, sent.size); assertNotNull(c.pending!!.error)
    }

    @Test fun out_of_replies_keeps_the_message_and_asks_to_recharge() {
        reply = { throw LimitHit("You're out of replies.") }
        val s = start(); val c = s.create()!!; s.send(c, "hello")
        assertEquals("recharge", c.pending!!.need)
        assertEquals("recharge", start().chats()!!.single().pending!!.need)
        reply = { throw NeedSignIn("x") }; s.retry(c); assertEquals("signin", c.pending!!.need)
    }

    @Test fun a_new_message_takes_the_failed_one_along() {
        reply = { throw NetworkError("x") }
        val s = start(); val c = s.create()!!; s.send(c, "one")
        reply = { JSONObject().put("answer", "ok") }
        s.send(c, "two")
        assertEquals("one\ntwo", c.lines.first().text)
        assertNotEquals(sent[0].getString("id"), sent[1].getString("id"))
        assertEquals(listOf(sent[0].getString("id")), sent[1].replaces())        // the server may have charged the first already
        s.send(c, "three"); assertTrue(sent[2].replaces().isEmpty())
    }

    private fun JSONObject.replaces() = getJSONArray("replaces").let { a -> (0 until a.length()).map { a.getString(it) } }

    @Test fun what_was_paid_for_a_message_goes_on_to_the_one_that_replaces_it() {
        reply = { throw NetworkError("x") }
        val s = start(); val c = s.create()!!; s.send(c, "one")
        s.takeBack(c)                                                           // the chat's only message: the chat goes with it
        val c2 = s.create()!!; s.send(c2, "one, changed")
        val ids = sent.map { it.getString("id") }
        assertEquals(ids, sent[1].replaces() + ids[1])
        reply = { JSONObject().put("answer", "ok") }
        val s2 = start(); s2.retry(s2.chats()!!.single())                       // closed in between
        assertEquals(sent[1].replaces(), sent[2].replaces())
        reply = { throw NetworkError("x") }
        val c3 = s2.chats()!!.single(); s2.send(c3, "two"); s2.takeBack(c3)
        reply = { JSONObject().put("answer", "ok") }
        val s3 = start(); s3.send(s3.chats()!!.single(), "two, changed")
        assertEquals(listOf(sent[3].getString("id")), sent[4].replaces())
        s3.send(s3.create()!!, "another"); assertTrue(sent[5].replaces().isEmpty())
    }

    @Test fun an_open_chat_is_never_sent_as_somebody_elses() {
        reply = { throw NeedSignIn("x") }
        val s = start(); val c = s.create()!!; s.send(c, "one")
        email = "b@example.com"
        assertNull(s.retry(c)); assertNull(s.send(c, "two"))                    // not read yet
        runBlocking { s.load() }
        assertNull(s.retry(c)); assertNull(s.send(c, "two")); assertEquals(1, sent.size)
        email = "a@example.com"; assertNotNull(s.retry(c))
    }

    @Test fun editing_a_failed_first_message_leaves_no_empty_chat() {
        reply = { throw NetworkError("x") }
        val s = start(); val c = s.create()!!; s.send(c, "one")
        assertEquals("one", s.takeBack(c)!!.text)
        assertTrue(s.chats()!!.isEmpty()); assertTrue(start().chats()!!.isEmpty())
    }

    @Test fun one_message_at_a_time_and_a_deleted_chat_stays_deleted() {
        val gate = CompletableDeferred<JSONObject>()
        reply = { gate.await() }
        val s = start(); val c = s.create()!!; s.send(c, "one")
        assertTrue(c.writing); assertNull(s.send(c, "two")); assertNull(s.retry(c)); assertNull(s.takeBack(c))
        s.delete(c)
        gate.complete(JSONObject().put("answer", "late"))
        assertTrue(s.chats()!!.isEmpty()); assertTrue(start().chats()!!.isEmpty())
        assertEquals(0, root.walk().count { it.isFile })
    }

    private fun mem(v: Int, upto: Int) = JSONObject().put("answer", "ok").put("mem_v", v).put("folded_upto", upto)
        .put("memory", JSONObject().put("recap", "so far").put("facts", JSONArray().put(JSONObject().put("t", "Riya is a friend").put("d", "2026-12-28"))))

    @Test fun folded_lines_are_not_sent_again() {
        val s = start(); val c = s.create()!!
        repeat(5) { s.send(c, "m$it") }
        reply = { mem(0, 6) }; s.send(c, "fold")
        reply = { JSONObject().put("answer", "ok") }; s.send(c, "next")
        assertEquals((1..10).toList(), sent[5].ns())
        assertEquals((7..12).toList(), sent[6].ns())
        assertEquals("Riya is a friend", sent[6].getJSONObject("memory").getJSONArray("facts").getJSONObject(0).getString("t"))
        assertEquals(1, sent[6].getInt("mem_v")); assertEquals(14, c.lines.size)
        assertEquals("so far", start().chats()!!.single().recap)
    }

    @Test fun a_memory_made_before_the_person_changed_it_is_dropped() {
        val s = start(); val c = s.create()!!
        reply = { mem(0, 1) }; s.send(c, "a"); s.send(c, "b")
        val gate = CompletableDeferred<JSONObject>()
        reply = { gate.await() }; s.send(c, "c")
        s.forget(c, c.facts.single())
        gate.complete(mem(1, 3))
        assertTrue(c.facts.isEmpty()); assertEquals("ok", c.lines.last().text)
        reply = { JSONObject().put("answer", "ok") }; s.send(c, "d")
        assertEquals("Riya is a friend", sent.last().getJSONArray("forget").getString(0))
    }

    @Test fun starting_fresh_sends_nothing_said_before() {
        val s = start(); val c = s.create()!!
        reply = { mem(0, 1) }; s.send(c, "a"); s.send(c, "b")
        s.forgetAll(c)
        assertFalse(c.remembers); assertEquals(4, c.lines.size)
        reply = { JSONObject().put("answer", "ok") }; s.send(c, "c")
        assertTrue(sent.last().ns().isEmpty()); assertEquals(0, sent.last().getJSONObject("memory").getJSONArray("facts").length())
    }

    @Test fun days_since_the_last_message() {
        val s = start(); val c = s.create()!!; s.send(c, "a")
        clock += 3 * 24 * 3600 * 1000L + 5000; s.send(c, "b")
        assertEquals(listOf(0, 3), sent.map { it.getInt("days") })
    }

    @Test fun accounts_never_see_each_others_chats() {
        val s = start(); s.send(s.create()!!, "mine")
        email = "B@example.com"; assertNull(s.chats()); runBlocking { s.load() }
        assertTrue(s.chats()!!.isEmpty()); s.send(s.create()!!, "theirs")
        email = "b@example.com "; assertEquals("theirs", s.chats()!!.single().lines[0].text)
        email = ""; assertNull(s.chats()); assertNull(s.create())
        s.deleteAccount("b@example.com")
        email = "b@example.com"; assertTrue(start().chats()!!.isEmpty())
        email = "a@example.com"; assertEquals(1, start().chats()!!.size)
        s.eraseAll()
        assertTrue(s.chats()!!.isEmpty()); assertTrue(start().chats()!!.isEmpty())
    }

    @Test fun a_broken_file_does_not_hide_the_others() {
        val s = start(); s.send(s.create()!!, "a")
        val dir = root.listFiles()!!.single(); File(dir, "broken.json").writeText("{")
        assertEquals(1, start().chats()!!.size)
    }

    // ---------------------------------------------------------------- screenshots
    private fun CoachStore.pic(b: String) = runBlocking { keep(b.toByteArray()) }!!
    private fun files() = root.walk().filter { it.extension == "jpg" }.map { it.name }.toSet()

    @Test fun a_screenshot_is_sent_once_and_then_only_in_words() {
        reply = { JSONObject().put("answer", "Nice.").put("seen", "Meera, 24, likes trekking").put("score", 6).put("fixes", JSONArray(listOf("Shorter bio"))) }
        val s = start(); val c = s.create()!!
        s.send(c, "Review my profile", listOf(s.pic("one"), s.pic("two")), mine = true)
        assertEquals(listOf("b25l", "dHdv"), sent[0].getJSONArray("images").let { a -> (0 until a.length()).map(a::getString) })
        assertTrue(sent[0].getBoolean("mine"))
        val s2 = start(); val c2 = s2.chats()!!.single()
        assertEquals(2, c2.lines[0].pics.size); assertTrue(c2.lines[0].mine); assertEquals(6, c2.lines[1].score); assertEquals(listOf("Shorter bio"), c2.lines[1].fixes)
        s2.send(c2, "and now?")
        assertFalse(sent[1].has("images"))
        val h = sent[1].getJSONArray("history")
        assertEquals("[Screenshot of my own profile: Meera, 24, likes trekking]\nReview my profile", h.getJSONObject(0).getString("text"))
        assertEquals("Nice.\nScore: 6/10\nTo change: Shorter bio", h.getJSONObject(1).getString("text"))
    }

    @Test fun trying_again_after_a_restart_sends_the_same_screenshot() {
        reply = { throw NetworkError("x") }
        val s = start(); s.send(s.create()!!, "hi", listOf(s.pic("one")), mine = true)
        val s2 = start(); s2.retry(s2.chats()!!.single())
        assertEquals(sent[0].toString(), sent[1].toString())
    }

    @Test fun a_message_taken_back_keeps_its_screenshots_even_when_its_chat_is_gone() {
        reply = { throw NetworkError("x") }
        val s = start(); val c = s.create()!!; val p = s.pic("one")
        s.send(c, "hi", listOf(p), mine = true)
        val t = s.takeBack(c)!!
        assertEquals("hi", t.text); assertEquals(listOf(p), t.pics); assertTrue(t.mine); assertTrue(c.gone); assertEquals(setOf(p), files())
        s.drop(p); assertTrue(files().isEmpty())
    }

    @Test fun a_new_message_takes_the_waiting_screenshots_along_up_to_three() {
        reply = { throw NetworkError("x") }
        val s = start(); val c = s.create()!!
        s.send(c, "one", listOf(s.pic("1"), s.pic("2")), mine = true)
        assertNull(s.send(c, "too many", listOf(s.pic("3"), s.pic("4"))))
        s.send(c, "two")
        assertEquals(2, c.pending!!.pics.size); assertTrue(c.pending!!.mine)
    }

    @Test fun a_lost_screenshot_is_said_and_nothing_is_sent() {
        val s = start(); val c = s.create()!!
        s.send(c, "hi", listOf("gone.jpg"))
        assertTrue(sent.isEmpty()); assertTrue(c.pending!!.error!!.contains("screenshot")); assertFalse(c.writing)
    }

    @Test fun deleting_a_chat_deletes_its_screenshots_and_only_those() {
        val s = start(); val a = s.create()!!; val b = s.create()!!; val keep = s.pic("b")
        s.send(a, "x", listOf(s.pic("a"))); s.send(b, "y", listOf(keep))
        s.delete(a); assertEquals(setOf(keep), files())
        s.eraseAll(); assertTrue(files().isEmpty())
    }

    @Test fun a_screenshot_never_sent_goes_after_a_day() {
        val s = start(); val c = s.create()!!; val used = s.pic("used"); val fresh = s.pic("fresh"); val old = s.pic("old")
        s.send(c, "x", listOf(used))
        root.walk().filter { it.extension == "jpg" }.forEach { it.setLastModified(if (it.name == fresh) clock else clock - 2 * 24 * 3600 * 1000L) }
        start()
        assertEquals(setOf(used, fresh), files()); assertFalse(old in files())
    }

    @Test fun pictures_are_made_small_but_stay_readable() {
        assertEquals(1.0, CoachPicture.scale(500, 900), 0.0)
        assertEquals(728.5, 1080 * CoachPicture.scale(1080, 2340), 1.0)
        assertTrue(6000 * CoachPicture.scale(1080, 6000) in 2400.0..3000.0)
    }
}
