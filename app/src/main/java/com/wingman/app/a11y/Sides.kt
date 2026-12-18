package com.wingman.app.a11y

/**
 * Who wrote a message, from where its bubble sits: at the right edge = the user, at the left edge = the other person.
 * Plain numbers, no Android classes, so it can be tested (SidesTest).
 *
 * The words alone are not enough: WhatsApp writes the time and the ticks beside them inside the bubble, so the user's own
 * one-line message of about 20 to 35 letters has as much room on its left as on its right. Its bubble doesn't.
 */
object Sides {
    /** A box on the screen, in pixels. */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    private val extra = Regex("quote|reaction|context_reply|message_footer", RegexOption.IGNORE_CASE)

    /** Parts of a message that aren't its words, by the view's name: the older message it answers (often the other side's
     *  words; WhatsApp "quoted_text", Instagram "context_reply_..." with its "Replied to you") and reactions. */
    fun notTheMessage(view: String?): Boolean = view != null && extra.containsMatchIn(view)

    /** True = the user's, false = the other person's, null = not clear. */
    fun of(left: Int, right: Int, screenW: Int): Boolean? {
        val rightGap = screenW - right
        return when {
            right - left > screenW * 0.92 -> null
            rightGap < left * 0.6 -> true
            left < rightGap * 0.6 -> false
            else -> null
        }
    }

    /** [around]: the boxes the text sits in, outermost first. The outermost one that is clearly on a side decides (the bubble
     *  or its row); a full-width row and anything as tall as a list say nothing. Else the text's own place. */
    fun of(text: Box, around: List<Box>, screenW: Int, screenH: Int): Boolean? =
        around.firstNotNullOfOrNull { b -> if (b.width <= 0 || b.height > screenH * 0.45) null else of(b.left, b.right, screenW) }
            ?: of(text.left, text.right, screenW)

    /** Second look at the lines still unclear: the other person's messages all start at one left edge, so a line that starts
     *  there is theirs and one that starts well to its right is the user's. A line in the middle (a date, "Missed call")
     *  stays unclear. [lines]: each one's side so far and its text's left and right. */
    fun settle(lines: List<Triple<Boolean?, Int, Int>>, screenW: Int): List<Boolean?> {
        val edge = lines.filter { it.first == false }.minOfOrNull { it.second }
        return lines.map { (side, left, right) ->
            when {
                side != null || edge == null || right - left > screenW * 0.92 -> side
                left - edge < screenW * 0.03 -> false
                kotlin.math.abs(left - (screenW - right)) < screenW * 0.02 -> null
                left - edge > screenW * 0.08 -> true
                else -> null
            }
        }
    }

    /** The stretch of one colour a text sits on in a screenshot. */
    data class Patch(val left: Int, val right: Int, val colour: Int)

    fun sameColour(a: Int, b: Int, near: Int): Boolean =
        listOf(0, 8, 16).all { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) <= near }

    /** Which lines are an older message shown inside its answer: a box of another colour, inside the bubble of a line just
     *  below it. Two bubbles of two people never sit inside each other: each reaches its own edge. [lines]: top to bottom. */
    fun quoted(lines: List<Patch?>): List<Boolean> = lines.mapIndexed { i, p ->
        p != null && lines.drop(i + 1).take(3).any {
            it != null && it.left < p.left && it.right > p.right && !sameColour(it.colour, p.colour, 2)
        }
    }
}
