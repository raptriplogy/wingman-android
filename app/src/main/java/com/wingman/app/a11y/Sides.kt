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
            // from the photo at the left all the way to the screen's edge: the room beside a photo, not a bubble (they keep a margin)
            rightGap < screenW * 0.005 && left < screenW * 0.25 -> null
            rightGap < left * 0.6 -> true
            left < rightGap * 0.6 -> false
            else -> null
        }
    }

    /** A box that texts sit in, and how far the texts inside it (the time and a quoted message too) really reach. */
    class Frame(val box: Box) {
        var left = Int.MAX_VALUE; private set
        var right = Int.MIN_VALUE; private set
        fun holds(b: Box): Frame { left = minOf(left, b.left); right = maxOf(right, b.right); return this }
    }

    /** A message: the place of its words, the boxes around them (outermost first), how many letters it has, and whether a small
     *  photo stands beside it at the left edge ([photo]). */
    class Line(val text: Box, val around: List<Frame>, val letters: Int = 0, val photo: Boolean = false)

    /** Is [b] (no words in it) somebody's photo at the left of a message? */
    fun isPhoto(b: Box, screenW: Int): Boolean = b.width > screenW * 0.04 && b.width < screenW * 0.15 && b.left >= 0 && b.left < screenW * 0.06 &&
        b.height > b.width * 0.75 && b.height < b.width * 1.33

    /** Places of words in a box as wide as its column (Slack, Discord): a short message leaves most of it empty, and short or
     *  long it is always the same width. Such an app puts everybody at the left, so no place says who wrote. */
    private fun filled(lines: List<Line>, screenW: Int): Set<Pair<Int, Int>> =
        lines.filter { it.text.width > screenW * 0.4 }.groupBy { it.text.left to it.text.right }.filterValues { same ->
            same.size > 1 && same.maxOf { it.letters } > same.minOf { it.letters } * 1.5 &&
                same.any { it.letters * it.text.height * 0.4 < it.text.width * 0.5 }        // a letter is about 0.4 of its line's height
        }.keys
    fun oneSided(lines: List<Line>, screenW: Int): Boolean = filled(lines, screenW).isNotEmpty()

    /** Who wrote each line. The outermost box that is clearly on a side decides (the bubble or its row); a full-width row and
     *  anything as tall as a list say nothing. Else the words' own place, then [settle].
     *
     *  A box is only believed when it is wrapped around its message. With the other person's photo beside their messages, those sit
     *  in a column from the photo to the right edge, which looks like the user's side however short the message is. Such a
     *  column gives itself away: its words sit at its other end, messages of different widths all have the very same box, or a
     *  photo stands beside it. */
    fun place(lines: List<Line>, screenW: Int, screenH: Int): List<Boolean?> {
        fun side(b: Box) = if (b.width <= 0 || b.height > screenH * 0.45) null else of(b.left, b.right, screenW)
        fun at(b: Box) = b.left to b.right
        val all = lines.flatMap { it.around }.filter { side(it.box) != null }
        val columns = all.groupBy { at(it.box) }.filterValues { same ->
            same.any { f -> of(f.left, f.right, screenW) == side(f.box)?.not() } ||
                same.maxOf { it.right - it.left } - same.minOf { it.right - it.left } > screenW * 0.1
        }.keys
        val filled = filled(lines, screenW)
        /** It starts where a photo's column does, and its words end well short of it: not wrapped around them. */
        fun loose(f: Frame) = side(f.box) == true && f.box.left < screenW * 0.15 &&
            f.box.right - f.right > f.left - f.box.left + screenW * 0.05
        return settle(lines.map { l ->
            val own = if (at(l.text) in filled) null else of(l.text.left, l.text.right, screenW)
            val side = l.around.firstNotNullOfOrNull { f -> if (at(f.box) in columns || at(f.box) in filled || loose(f)) null else side(f.box) } ?: own
            // a photo at the left: not the user's, unless the words fill the width as they do where everybody has a photo
            Triple(if (!l.photo || at(l.text) in filled || side == false) side else if (own == true) null else false, l.text.left, l.text.right)
        }, screenW, filled.isNotEmpty())
    }

    /** Second look at the lines still unclear: the other person's messages all start at one left edge, so a line that starts
     *  there is theirs and one that starts well to its right is the user's. A line in the middle (a date, "Missed call")
     *  stays unclear. [lines]: each one's side so far and its text's left and right. [oneSided]: the app puts everybody's
     *  messages at the same edge, so it says nothing. */
    fun settle(lines: List<Triple<Boolean?, Int, Int>>, screenW: Int, oneSided: Boolean = false): List<Boolean?> {
        if (oneSided) return lines.map { it.first }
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
