package com.wingman.app.a11y

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/** [label]: the words came from a view's description (a button's or icon's name, like "Show attach media screen"), not
 *  from text on screen: never a message the user wrote, so Wingman doesn't learn from it. */
data class ChatLine(val fromMe: Boolean?, val text: String, val top: Int, val label: Boolean = false)

data class ChatSnapshot(
    val packageName: String,
    val title: String?,
    val lines: List<ChatLine>,
    val draft: String?
) {
    fun transcript(): String = lines.joinToString("\n") {
        when (it.fromMe) {
            true -> "Me: ${it.text}"
            false -> "Them: ${it.text}"
            null -> "?: ${it.text}"
        }
    }
    /** Lines we're fairly sure are chat messages (sender side known). */
    fun messageCount(): Int = lines.count { it.fromMe != null }
    /** Everything readable on screen, top to bottom, without guessing who wrote it: for screens that aren't a chat
     *  (an email, a store review, a post), where left and right mean nothing. The text being typed comes last. */
    fun screenText(): String = buildString {
        lines.forEach { append(it.text).append('\n') }
        if (!draft.isNullOrBlank()) append("\n[Already typed in the reply box]: ").append(draft)
    }.trim()
}

/**
 * Generic chat reader: walks the accessibility tree of the chat app's window, keeps visible
 * text, and guesses the sender from bubble position (right-aligned = me, left-aligned = them).
 * Works reasonably on WhatsApp, Messenger, Google Messages, Instagram, Signal, LinkedIn etc.
 * Apps that draw text themselves (e.g. some Telegram versions) or block reading fall back
 * to the screenshot path.
 */
object ChatExtractor {

    private const val MAX_NODES = 4000
    private const val MAX_LINES = 40

    private val timeRe = Regex("""^\d{1,2}[:.]\d{2}(\s?[aApP]\.?[mM]\.?)?$""")
    /** "Seen 5m ago", "Delivered · 10:42", "Seen by Riya": a note under the user's message, not one. */
    private val receiptRe = Regex("""^(seen|delivered|sent|read|opened)\s*(·|•|just now|now|today|yesterday|by |at \d|\d+\s?(s|m|h|d|w|min|hr|sec|day|week)\w*( ago)?$|\d{1,2}[:.]\d{2}).*""",
        RegexOption.IGNORE_CASE)
    /** Instagram's line above an answer: "You replied", "Replied to you", "You replied to Riya". */
    private val repliedRe = Regex("""^(you replied( to .{1,30})?|(.{1,30} )?replied to (you|yourself|themselves))$""", RegexOption.IGNORE_CASE)
    private const val MONTHS = "(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*"
    private val dateRe = Regex(
        """^(today|yesterday|(mon|tue|wed|thu|fri|sat|sun)[a-z]*|\d{1,2}\s$MONTHS(\s\d{4})?|$MONTHS\s\d{1,2},?(\s\d{4})?|\d{1,2}/\d{1,2}/\d{2,4})$""",
        RegexOption.IGNORE_CASE
    )
    private val uiWords = setOf(
        "message", "type a message", "send", "camera", "attach", "emoji", "voice message", "gif", "sticker",
        "online", "typing…", "typing...", "video call", "voice call", "call", "back", "more options", "menu",
        "search", "unread messages", "end-to-end encrypted", "tap for more info", "you", "seen", "delivered",
        "read", "sent", "edited", "reply", "react", "like", "write a message…", "message…", "text message",
        "rcs message", "sms", "chat", "info", "new message", "scroll to bottom",
        "add contact", "save contact", "report spam", "block", "block & report spam", "block and report spam",
        "tap and hold to react", "not spam", "mute", "unblock", "view contact", "add to contacts"
    )

    /** A short text whose box can be tapped but not long-pressed is a button the app drew as plain text (Google
     *  Messages' "Add contact" and "Report spam" banner). Message bubbles can always be long-pressed. */
    fun isButtonText(t: String, parentTap: Boolean): Boolean =
        parentTap && t.trim().length <= 40 && t.trim().split(Regex("\\s+")).size <= 5

    /** [page]: not a chat (an email, a store page, a review form): the top of the screen is kept, since it holds the
     *  app, product or email subject, and nothing is cut at the reply box. */
    fun extract(root: AccessibilityNodeInfo, screenW: Int, screenH: Int, maxLines: Int = MAX_LINES, page: Boolean = false): ChatSnapshot {
        val pkg = root.packageName?.toString().orEmpty()
        val raw = mutableListOf<Pair<Rect, String>>()
        val labels = HashSet<Int>()        // indexes in raw whose words are a view's description, not on-screen text
        var draft: String? = null
        var inputTop = screenH
        var title: String? = null
        var count = 0

        fun visit(n: AccessibilityNodeInfo?, depth: Int, inRow: Boolean = false, parentTap: Boolean = false) {
            if (n == null || count++ > MAX_NODES || depth > 80) return
            if (!n.isVisibleToUser) return
            // In a chat, a sideways-scrolling row (the app's suggested replies, stickers, quick actions) holds no messages
            val row = inRow || (!page && (n.className?.toString().orEmpty().contains("HorizontalScrollView") ||
                n.viewIdResourceName.orEmpty().contains("suggest", ignoreCase = true)))
            val r = Rect().also { n.getBoundsInScreen(it) }

            val id = n.viewIdResourceName.orEmpty()
            if (title == null && (id.endsWith("conversation_contact_name") || id.endsWith("toolbar_title") ||
                    id.endsWith("contact_name") || id.endsWith("action_bar_title") || id.endsWith("title_text"))) {
                n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { title = it }
            }

            if (n.isEditable) {
                val t = n.text?.toString()
                val hint = n.hintText?.toString()
                // an address or search bar (Chrome's URL bar, a store's search) is never the reply box
                val bar = Regex("url|omnibox|search|address", RegexOption.IGNORE_CASE).containsMatchIn(id)
                if (!bar && !t.isNullOrBlank() && t != hint) draft = t
                if (r.top in (screenH / 2)..screenH) inputTop = minOf(inputTop, r.top)
            } else {
                var t = n.text?.toString()
                val fromDesc = t.isNullOrBlank() && n.childCount == 0
                if (fromDesc) t = n.contentDescription?.toString()
                // In a chat, a tappable thing known only by its name is a button ("Show attach media screen", "Voice
                // message"), not a message: left out, or it reads as the user's last message.
                if (fromDesc && !page && (n.isClickable || n.isLongClickable)) t = null
                // ...and so is a button or chip even with text on it: the chat app's own suggested replies ("Sure!",
                // "I think so") sit on the right like the user's messages
                val kind = n.className?.toString().orEmpty()
                if (!page && (kind.endsWith("Button") || kind.contains("Chip"))) t = null
                // A star rating (Play Store, Maps, shops) or a picked option: say what is chosen, so a review can match it
                val cls = kind
                val range = n.rangeInfo
                if (range != null && (cls.contains("Rating", true) || (range.max == 5f && range.min in 0f..1f)))
                    raw += Rect(r) to "[Rating chosen: ${range.current.toInt()} of ${range.max.toInt()}]"
                else if (!t.isNullOrBlank() && t.length < 60 && (n.isSelected || n.isChecked ||
                        (android.os.Build.VERSION.SDK_INT >= 30 && Regex("^(checked|selected|on)$", RegexOption.IGNORE_CASE)
                            .containsMatchIn(n.stateDescription?.toString().orEmpty()))))
                    t = "[Selected] $t"
                if (row) t = null
                // ...and plain text on a tap-only box (a banner's "Add contact"), which would read as the user's line
                if (!page && t != null && !n.isLongClickable && sideOf(r, screenW) == true && isButtonText(t, parentTap)) t = null
                if (!t.isNullOrBlank()) { if (fromDesc) labels += raw.size; raw += Rect(r) to t.trim() }
            }
            val tap = n.isClickable && !n.isLongClickable
            for (i in 0 until n.childCount) visit(n.getChild(i), depth + 1, row, tap)
        }
        visit(root, 0)

        val headerBottom = (screenH * 0.13).toInt()
        // Title fallback: first meaningful text in the header area
        if (title == null) {
            title = raw.firstOrNull { (r, t) -> r.bottom <= headerBottom + 40 && r.left > 40 && keep(t) }?.second
        }

        val lines = raw.withIndex()
            .filter { (_, p) -> val (r, t) = p; (page || (r.top >= headerBottom && r.bottom <= inputTop + 4 && t != title)) && keep(t) }
            .sortedWith(compareBy({ it.value.first.top }, { it.value.first.left }))
            .map { (i, p) -> ChatLine(sideOf(p.first, screenW), clean(p.second), p.first.top, label = i in labels) }
            .fold(mutableListOf<ChatLine>()) { acc, l ->
                if (acc.lastOrNull()?.text != l.text) {
                    acc.add(l)
                }
                acc
            }
            .takeLast(maxLines)

        return ChatSnapshot(pkg, title, lines, draft)
    }

    fun keepText(t: String): Boolean = keep(t)

    private fun sideOf(r: Rect, screenW: Int): Boolean? = Sides.of(r.left, r.right, screenW)

    private fun keep(t: String): Boolean {
        val s = t.trim()
        if (s.length < 1) return false
        val low = s.lowercase()
        if (low in uiWords) return false
        if (timeRe.matches(s) || dateRe.matches(s) || (s.length <= 70 && repliedRe.matches(s)) || (s.length <= 40 && receiptRe.matches(s))) return false
        if (s.all { it.isDigit() || it == ' ' }) return false
        if (low.startsWith("last seen")) return false
        return true
    }

    private fun clean(t: String) = t.replace(Regex("[ \\t]+"), " ").replace(Regex("\\s*\\n\\s*"), " / ").trim().take(1200)
}
