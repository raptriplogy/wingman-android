package com.wingman.app.a11y

import com.wingman.app.a11y.Sides.Box
import com.wingman.app.a11y.Sides.Frame
import com.wingman.app.a11y.Sides.Line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SidesTest {
    private val h = 2400

    /** A message in [boxes] (outermost first) that hold nothing but its words and [more] (the time, a quote). */
    private fun line(text: Box, vararg boxes: Box, more: List<Box> = emptyList(), letters: Int = text.width / 20) =
        Line(text, boxes.map { b -> Frame(b).also { f -> (more + text).forEach { f.holds(it) } } }, letters)
    private fun one(text: Box, vararg boxes: Box, w: Int = 1080) = Sides.place(listOf(line(text, *boxes)), w, h).single()

    /** A WhatsApp-like message: the words, then the time inside the bubble, which hugs its side of the screen. */
    private fun whatsapp(w: Int, mine: Boolean, words: Double): Boolean? {
        val pad = (w * .025).toInt(); val edge = (w * .03).toInt(); val time = (w * if (mine) .18 else .14).toInt()
        val wide = (w * words).toInt()
        val bw = wide + time + 2 * pad
        val left = if (mine) w - edge - bw else edge
        val text = Box(left + pad, 1000, left + pad + wide, 1060)
        return one(text, Box(0, 0, w, h), Box(0, 300, w, 1500), Box(0, 990, w, 1070), Box(left, 990, left + bw, 1070), w = w)
    }

    @Test fun everyLengthIsOnItsOwnSide() {
        for (w in listOf(720, 1080, 1440)) for (pct in 3..58) {
            assertEquals("mine, $pct% of $w", true, whatsapp(w, true, pct / 100.0))
            assertEquals("theirs, $pct% of $w", false, whatsapp(w, false, pct / 100.0))
        }
    }

    @Test fun theWordsAloneWereNotEnough() = assertEquals(null, Sides.of(290, 830, 1080))

    @Test fun aListBesideAnotherPaneSaysNothing() =
        assertEquals(false, one(Box(420, 900, 560, 950), Box(400, 100, 2000, 2300), Box(410, 890, 900, 960), w = 2000))

    @Test fun unclearLinesFollowTheirLeftEdge() {
        val w = 1080
        val lines = listOf(Triple(false, 60, 400), Triple(null, 290, 830), Triple(null, 70, 1000), Triple(null, 400, 680), Triple(null, 120, 900))
        // theirs; the user's; theirs (a long one); a date in the middle; too close to say
        assertEquals(listOf(false, true, false, null, null), Sides.settle(lines, w))
        assertEquals("nothing to compare with", listOf(null), Sides.settle(listOf(Triple(null, 290, 830)), w))
    }

    @Test fun receiptsAreNotMessages() {
        for (t in listOf("Seen", "Seen 5m ago", "Seen just now", "Delivered · 10:42", "Seen by Riya", "Read 10:42 PM", "Sent 2h ago"))
            assertFalse(t, ChatExtractor.keepText(t))
        for (t in listOf("seen it already", "sent it yesterday", "read 5 books", "sent you 500", "read 2 chapters", "delivered 2 days late"))
            assertTrue(t, ChatExtractor.keepText(t))
    }

    @Test fun aQuoteInsideItsAnswerIsFound() {
        val white = 0xFFFFFFFF.toInt(); val grey = 0xFFF5F6F6.toInt(); val green = 0xFFD9FDD3.toInt()
        val lines = listOf(Sides.Patch(300, 1050, green), Sides.Patch(55, 780, grey), Sides.Patch(55, 780, grey), Sides.Patch(30, 800, white),
            Sides.Patch(30, 500, white), Sides.Patch(30, 900, white), null, Sides.Patch(700, 1050, green))
        // theirs quoting (a name and the words, then the answer); two of theirs in a row; one with no bubble to see; the user's
        assertEquals(listOf(false, true, true, false, false, false, false, false), Sides.quoted(lines))
    }

    /** Left and right of the words and their bubble, measured on a moto g32 (1080 wide) in WhatsApp and Instagram, Dec 2026. */
    @Test fun realScreens() {
        fun sides(vararg at: IntArray) = Sides.place(at.map { (l, r, a, b) ->
            line(Box(l, 900, r, 1000), Box(0, 245, 1080, 2198), Box(0, 890, 1080, 1010), Box(a, 890, b, 1010))
        }, 1080, h)
        assertEquals("WhatsApp", listOf(true, false, true, false, true), sides(intArrayOf(305, 846, 285, 1038), intArrayOf(73, 270, 40, 423),
            intArrayOf(165, 1017, 146, 1039), intArrayOf(73, 418, 40, 571), intArrayOf(275, 843, 255, 1038)))
        // Instagram: the words and the bubble are one box, and their long messages reach far to the right
        assertEquals("Instagram", listOf(false, false, false, true, true, true, false), sides(intArrayOf(140, 856, 140, 856),
            intArrayOf(140, 728, 140, 728), intArrayOf(140, 876, 140, 876), intArrayOf(353, 1060, 353, 1060), intArrayOf(367, 1060, 367, 1060),
            intArrayOf(491, 1060, 491, 1060), intArrayOf(140, 466, 140, 466)))
    }

    /** Their photo at the left, then a column that holds the bubble and runs to [end]; the user's bubbles hug the right edge. */
    private fun withPhoto(end: Int, bubbles: Boolean, vararg msgs: Pair<Boolean, Int>) = Sides.place(msgs.map { (mine, wide) ->
        val row = Box(0, 890, 1080, 1010)
        if (mine) line(Box(1020 - wide, 900, 1020, 1000), row, Box(1000 - wide, 890, 1040, 1010))
        else Box(150, 900, 150 + wide, 1000).let { t ->
            if (bubbles) line(t, row, Box(130, 890, end, 1010), Box(130, 890, 170 + wide, 1010)) else line(t, row, Box(130, 890, end, 1010))
        }
    }, 1080, h)

    @Test fun messagesBesideAPhotoAreTheirs() {
        for (end in listOf(1080, 1040, 1000)) for (bubbles in listOf(true, false)) {
            val at = "column to $end, bubbles $bubbles"
            for (wide in listOf(60, 200, 410, 520)) assertEquals("$at, alone, $wide", listOf(false), withPhoto(end, bubbles, false to wide))
            assertEquals(at, listOf(false, true, false, true, false, false),
                withPhoto(end, bubbles, false to 300, true to 200, false to 780, true to 700, false to 640, false to 90))
            assertEquals("$at, only long ones", listOf(false, false, true), withPhoto(end, bubbles, false to 760, false to 560, true to 300))
        }
    }

    @Test fun messagesWrappedToTheSameWidthKeepTheirSide() {
        val row = Box(0, 890, 1080, 1030); val theirs = Box(60, 900, 760, 1020); val mine = Box(500, 900, 1020, 1020)
        for (bubble in listOf(true, false)) {
            fun of(t: Box, n: Int) = if (bubble) line(t, row, Box(t.left - 20, 890, t.right + 20, 1030), letters = n) else line(t, row, letters = n)
            assertEquals("bubble $bubble", listOf(false, false, true, true), Sides.place(listOf(of(theirs, 38), of(theirs, 62), of(mine, 30), of(mine, 50)), 1080, h))
        }
    }

    @Test fun aLoneLongMessageBesideAPhotoIsNotTheUsers() {
        for (end in listOf(1080, 1040)) for (bubbles in listOf(true, false)) {
            assertEquals("$end $bubbles", listOf(true, true), withPhoto(end, bubbles, true to 200, true to 300, false to 780).take(2))
            assertFalse("$end $bubbles", withPhoto(end, bubbles, true to 200, true to 300, false to 780).last() == true)
            assertFalse("$end $bubbles alone", withPhoto(end, bubbles, false to 780).single() == true)
        }
    }

    @Test fun aPhotoBesideItSettlesIt() {
        assertTrue(Sides.isPhoto(Box(24, 900, 120, 996), 1080)); assertTrue(Sides.isPhoto(Box(21, 900, 105, 984), 1080))
        for (b in listOf(Box(110, 900, 200, 990), Box(24, 900, 60, 936), Box(24, 900, 400, 1276), Box(0, 900, 1080, 902))) assertFalse(Sides.isPhoto(b, 1080))
        fun beside(t: Box, vararg boxes: Box) = Sides.place(listOf(Line(t, boxes.map { Frame(it).holds(t) }, 60, photo = true)), 1080, h).single()
        assertEquals("long", false, beside(Box(150, 900, 930, 1100), Box(130, 890, 1040, 1110)))
        assertEquals("short", false, beside(Box(150, 900, 300, 950), Box(130, 890, 1040, 960)))
        assertEquals("fills the width, as in Slack", null, beside(Box(150, 900, 1048, 950), Box(0, 890, 1080, 960)))
    }

    @Test fun aShortAnswerUnderAQuoteStaysTheUsers() {
        val bubble = Box(285, 800, 1038, 1010)
        val quoteAndTime = listOf(Box(320, 810, 980, 880), Box(900, 960, 1018, 1000))
        assertEquals(listOf(true), Sides.place(listOf(line(Box(305, 900, 380, 950), Box(0, 790, 1080, 1020), bubble, more = quoteAndTime)), 1080, h))
    }

    @Test fun appsWithEverybodyAtTheLeftAreNotTheUsers() {
        // Slack, Discord: the words fill the width, whoever wrote them
        for (end in listOf(1080, 1038)) assertEquals("to $end", listOf(null, null, null), Sides.place(listOf(4, 30, 12).map {
            line(Box(150, 900, end, 950), Box(0, 890, 1080, 960), letters = it) }, 1080, h))
    }

    @Test fun quotesAndLabelsAreNotMessages() {
        for (v in listOf("quoted_text", "quoted_title", "context_reply_context_message_container", "direct_context_reply_context_info_text_view",
            "message_footer_label")) assertTrue(v, Sides.notTheMessage(v))
        for (v in listOf(null, "message_text", "main_layout", "message_content", "direct_text_message_text_view", "direct_text_message_text_parent", "message_list"))
            assertFalse("$v", Sides.notTheMessage(v))
        for (t in listOf("You replied", "Replied to you", "You replied to yourself", "Riya replied to you", "Tap and hold to react"))
            assertFalse(t, ChatExtractor.keepText(t))
        for (t in listOf("you replied so late yaar", "I replied to you yesterday only")) assertTrue(t, ChatExtractor.keepText(t))
    }
}
