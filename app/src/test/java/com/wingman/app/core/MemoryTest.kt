package com.wingman.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MemoryTest {

    private fun inject(obj: Any, prefs: MemPrefs) {
        val f = obj::class.java.getDeclaredField("sp"); f.isAccessible = true; f.set(obj, prefs)
    }

    @Before fun fresh() {
        inject(Prefs, MemPrefs())
        inject(Memory, MemPrefs())
        inject(ChatHistory, MemPrefs())
        Prefs.deviceId = "not-in-holdout-0"
        // pick a device id outside the 10% holdout, so the prompt uses what was learned
        var n = 0
        while (Memory.holdout()) Prefs.deviceId = "phone-" + n++
    }

    @Test fun numbers_links_and_account_words_are_never_kept() {
        assertNull(Memory.scrub("my otp is coming"))
        assertNull(Memory.scrub("call me on 98765 43210"))
        assertNull(Memory.scrub("see https://x.co/abc"))
        assertNull(Memory.scrub("mail me at a@b.com"))
        assertNull(Memory.scrub("send the upi id"))
        assertEquals("haan yaar kal milte", Memory.scrub("  haan   yaar kal milte "))
    }

    @Test fun a_reply_typed_in_is_judged_at_the_next_tap() {
        val chat = Memory.chatKey("WhatsApp", "Riya")
        Memory.picked(chat, "Playful", "kedarkantha at -5?? okay you're tougher than you look", "insert")
        assertEquals("as_is", Memory.reconcile(chat, listOf("hi", "kedarkantha at -5?? okay you're tougher than you look")))
        Memory.picked(chat, "Warm", "rest up, the view must have been worth it", "insert")
        assertEquals("edited", Memory.reconcile(chat, listOf("rest up yaar, the view must have been so worth it")))
        Memory.picked(chat, "Short", "lol same", "insert")
        assertEquals("dropped", Memory.reconcile(chat, listOf("totally different thing i wrote")))
        assertNull(Memory.reconcile(chat, listOf("nothing pending now")))
        // what the user really sent is kept (the edited version, not Wingman's)
        val kept = Memory.sent().map { it.text }
        assertTrue(kept.contains("rest up yaar, the view must have been so worth it"))
        assertTrue(kept.none { it == "rest up, the view must have been worth it" })
    }

    @Test fun examples_are_this_chat_first_then_the_same_alphabet() {
        val riya = Memory.chatKey("WhatsApp", "Riya"); val kabir = Memory.chatKey("WhatsApp", "Kabir")
        Memory.keepSent(kabir, "chal kal pakka")
        Memory.keepSent(kabir, "आज नहीं यार")
        Memory.keepSent(riya, "haha okay fine you win")
        val ex = Memory.examples(riya, "latin")
        assertEquals("haha okay fine you win", ex.first())
        assertEquals("chal kal pakka", ex[1])
        assertEquals("devanagari", Memory.scriptOf("आज नहीं यार"))
    }

    @Test fun the_preference_line_comes_after_twenty_picks_and_not_when_learning_is_off() {
        val chat = Memory.chatKey("Tinder", "Isha")
        repeat(19) { Memory.picked(chat, "Playful", "haha sure thing", "send") }
        assertNull(Memory.preferenceLine())
        Memory.picked(chat, "Playful", "haha sure thing", "send")
        val line = Memory.preferenceLine()!!
        assertTrue(line, line.contains("short") && line.contains("playful") && line.contains("not ending in a question"))
        Prefs.learnOn = false
        assertNull(Memory.preferenceLine())
        assertTrue(Memory.examples(chat, "latin").isEmpty())
    }

    @Test fun nothing_is_kept_while_learning_is_off_and_erase_clears_it_all() {
        val chat = Memory.chatKey("WhatsApp", "Riya")
        Memory.keepSent(chat, "first one")
        Prefs.learnOn = false
        Memory.keepSent(chat, "second one")
        assertEquals(listOf("first one"), Memory.sent().map { it.text })
        Memory.eraseAll()
        assertTrue(Memory.sent().isEmpty())
        assertEquals(0, Memory.count("picks"))
    }
}

class ReadRepliesTest {
    @Test fun proper_json_is_read() {
        val r = ReplyEngine.readReplies("""{"mood":"chill 😎","replies":[{"tone":"Playful","text":"haha ok"},{"tone":"Warm","text":"aw nice"}]}""", "Mix", false)!!
        assertEquals("chill 😎", r.mood); assertEquals(listOf("haha ok", "aw nice"), r.replies.map { it.text })
    }

    @Test fun whole_pairs_are_saved_from_broken_json() {
        val broken = """{"mood":"tired 🏔️","replies":[{"tone":"Playful","text":"rip to your legs lol"},{","tone":"Warm","text":"rest up, \"worth it\" though"},{"tone":"Conf"""
        val r = ReplyEngine.readReplies(broken, "Mix", false)!!
        assertEquals("tired 🏔️", r.mood)
        assertEquals(listOf("rip to your legs lol", "rest up, \"worth it\" though"), r.replies.map { it.text })
    }

    @Test fun polish_says_whether_it_polished_or_wrote_from_a_note() {
        val wrote = ReplyEngine.readReplies("""{"mode":"write","mood":"a polite no","replies":[{"tone":"Warm","text":"can't make it, sunday?"}]}""", "Fixed", false)!!
        assertEquals("write", wrote.mode)
        val broken = ReplyEngine.readReplies("""{"mode": "polish", "mood":"fixed","replies":[{"tone":"Fixed","text":"main aa raha hu"},{"tone":"Smo""", "Fixed", false)!!
        assertEquals("polish", broken.mode)
        assertEquals("", ReplyEngine.readReplies("""{"mood":"x","replies":[{"tone":"Warm","text":"hi"}]}""", "Mix", false)!!.mode)
    }

    @Test fun nothing_readable_is_null() {
        assertNull(ReplyEngine.readReplies("""{"mood":"x","replies":[{"tone":"Playful",""", "Mix", false))
    }
}

class ButtonTextTest {
    private val x = com.wingman.app.a11y.ChatExtractor
    @Test fun short_text_on_a_tap_only_box_is_a_button() {
        assertTrue(x.isButtonText("Add contact", parentTap = true))
        assertTrue(x.isButtonText("Report spam", parentTap = true))
    }
    @Test fun messages_are_kept() {
        assertTrue(!x.isButtonText("Add contact", parentTap = false))     // its box can be long-pressed: a real bubble
        assertTrue(!x.isButtonText("haan mummy, Sunday pakka. kuch laana hai bata dena", parentTap = true))
    }
    @Test fun ui_words_are_never_kept() {
        assertTrue(!x.keepText("Add contact")); assertTrue(!x.keepText("Report spam")); assertTrue(x.keepText("ok done"))
    }
}

class LabelsNotLearnedTest {
    @Before fun fresh() {
        listOf(Prefs, Memory, ChatHistory).forEach { o ->
            val f = o::class.java.getDeclaredField("sp"); f.isAccessible = true; f.set(o, MemPrefs())
        }
    }
    @Test fun add_contact_is_never_kept_as_the_users_line() {
        val chat = Memory.chatKey("Messages", "555-7788")
        Memory.reconcile(chat, listOf("Add contact", "haan aa raha hoon"))
        assertEquals(listOf("haan aa raha hoon"), Memory.sent().map { it.text })
    }
}
