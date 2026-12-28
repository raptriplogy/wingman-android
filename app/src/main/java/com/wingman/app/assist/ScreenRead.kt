package com.wingman.app.assist

import android.app.assist.AssistStructure
import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.view.View
import com.wingman.app.a11y.ChatExtractor
import com.wingman.app.a11y.ChatLine
import com.wingman.app.a11y.ChatSnapshot
import com.wingman.app.a11y.ScreenOcr
import com.wingman.app.a11y.Sides
import com.wingman.app.core.KnownApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Turns what the assistant role hands over (the app's view tree and a screenshot) into a chat Wingman can answer: the text
 * when the app shares it, else the screenshot read on the phone (ScreenOcr), else the screenshot itself for the vision AI.
 * Used by the assistant panel and by the reply keyboard.
 */
object ScreenRead {
    data class Result(
        val pkg: String?, val title: String?, val lines: List<ChatLine>, val textLines: Int,
        val shotB64: String?, val via: String, val shotSize: String?
    ) {
        val kind: String get() = KnownApps.kindOf(pkg)
        val snapshot: ChatSnapshot get() = ChatSnapshot(pkg.orEmpty(), title, lines, null)
        val transcript: String get() = if (kind == "chat") snapshot.transcript() else snapshot.screenText()
        val empty: Boolean get() = lines.isEmpty() && shotB64 == null
    }

    /** [keyboardTop]: where the keyboard (or Wingman's panel on it) starts, in pixels from the top; nothing below is chat. */
    suspend fun read(ctx: Context, s: AssistStructure?, shot: Bitmap?, keyboardTop: Int? = null): Result {
        val dm = ctx.resources.displayMetrics
        val pkg = s?.activityComponent?.packageName
        val (fromText, oneSided) = s?.let { withContext(Dispatchers.Default) { linesOf(it, dm.widthPixels, dm.heightPixels) } } ?: (emptyList<ChatLine>() to false)
        // The screenshot shows the message box and the keyboard too: without this cut, the panel's own words ("Reading the
        // chat", "Short") were read as the newest messages
        val end = listOfNotNull(keyboardTop, s?.let { boxTop(it, dm.heightPixels) }).filter { it > dm.heightPixels * 0.25 }.minOrNull()
        var lines = fromText
        var via = "text"
        var b64: String? = null
        // where everybody writes at the left (Slack, Discord), a picture tells no more about who wrote than the text did
        if (lines.count { it.fromMe != null } < 2 && shot != null && !oneSided) {
            val ocr = runCatching { ScreenOcr.readChat(shot, false, end) }.getOrDefault(emptyList())
            if (ocr.count { it.fromMe != null } >= 2 || ocr.size >= 3) { lines = ocr; via = "screenshot (read on the phone)" }
            else { b64 = withContext(Dispatchers.Default) { jpeg(shot, end) }; via = "screenshot (AI)" }
        }
        return Result(pkg, s?.let { titleOf(it, dm.heightPixels) }, lines, fromText.size, b64, via,
            shot?.let { "${it.width}x${it.height}" })
    }

    /** Every piece of text with its place on screen (sides from where it sits), minus the header and the message box; and
     *  whether the app puts everybody's messages at the left. */
    private fun linesOf(s: AssistStructure, w: Int, h: Int): Pair<List<ChatLine>, Boolean> {
        val blank = ArrayList<Sides.Box>()
        val seen = all(s, blank).filter { it.box.top > h * 0.12 && it.box.top < h * 0.92 }
            .sortedBy { it.box.top }.distinctBy { it.text + it.box.top / 8 }.takeLast(40)
        val photos = blank.filter { Sides.isPhoto(it, w) }
        val placed = seen.map { t -> Sides.Line(t.box, t.around, t.text.length,
            photos.any { it.right <= t.box.left && it.top < t.box.bottom && it.bottom > t.box.top }) }
        return seen.zip(Sides.place(placed, w, h)) { t, side -> ChatLine(side, t.text.take(600), t.box.top) } to Sides.oneSided(placed, w)
    }

    /** A piece of text, its place, and the boxes it sits in (outermost first): its bubble is one of them. */
    private class Seen(val text: String, val box: Sides.Box, val around: List<Sides.Frame>)

    /** [blank]: gets the places of what shows no text (photos are among them). */
    private fun all(s: AssistStructure, blank: MutableList<Sides.Box>? = null): List<Seen> {
        val out = ArrayList<Seen>()
        for (i in 0 until s.windowNodeCount) { val win = s.getWindowNodeAt(i); walk(win.rootViewNode, win.left, win.top, emptyList(), out, blank) }
        return out
    }

    /** [part]: inside something that isn't the message's words (a quote): it only counts for how wide the bubble is filled. */
    private fun walk(n: AssistStructure.ViewNode, x0: Int, y0: Int, around: List<Sides.Frame>, out: MutableList<Seen>,
                     blank: MutableList<Sides.Box>?, part: Boolean = false) {
        val aside = part || Sides.notTheMessage(n.idEntry)
        val x = x0 + n.left - n.scrollX
        val y = y0 + n.top - n.scrollY
        val t = n.text?.toString()?.trim()
        val box = n.className?.contains("EditText") == true          // the message being typed is not part of the chat
        val place = Sides.Box(x, y, x + n.width, y + n.height)
        if (!box && !t.isNullOrEmpty() && n.visibility == View.VISIBLE && n.width > 0 && n.height > 0) {
            around.forEach { it.holds(place) }
            if (!aside && ChatExtractor.keepText(t)) out.add(Seen(t, place, around))
        }
        if (n.childCount == 0) { if (t.isNullOrEmpty() && n.visibility == View.VISIBLE) blank?.add(place); return }
        val inside = around + Sides.Frame(place)
        for (i in 0 until n.childCount) walk(n.getChildAt(i), x, y, inside, out, blank, aside)
    }

    /** The top of the message box: the lowest text box on the screen. */
    private fun boxTop(s: AssistStructure, h: Int): Int? {
        var top: Int? = null
        fun look(n: AssistStructure.ViewNode, y0: Int) {
            val y = y0 + n.top - n.scrollY
            if (n.className?.contains("EditText") == true && n.visibility == View.VISIBLE && n.height > 0 && y > h * 0.25) top = maxOf(top ?: 0, y)
            for (i in 0 until n.childCount) look(n.getChildAt(i), y)
        }
        for (i in 0 until s.windowNodeCount) { val win = s.getWindowNodeAt(i); look(win.rootViewNode, win.top) }
        return top
    }

    /** The chat's name: the first short text near the top of the screen. */
    private fun titleOf(s: AssistStructure, h: Int): String? =
        all(s).filter { it.box.top in 1 until (h * 0.12).toInt() && it.text.length in 2..40 }.minByOrNull { it.box.top }?.text

    private fun jpeg(full: Bitmap, end: Int?): String {
        val src = if (end != null && end < full.height) Bitmap.createBitmap(full, 0, 0, full.width, end) else full
        val long = maxOf(src.width, src.height)
        val scale = if (long > 1568) 1568f / long else 1f
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
        if (bmp !== src) bmp.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}

/** The reply keyboard asks for the screen through the assistant without opening its panel; the answer comes back here. */
object AssistBus {
    @Volatile private var waiting: ((ScreenRead.Result?) -> Unit)? = null
    /** Where the keyboard that asked starts on the screen (ScreenRead.read). */
    @Volatile var keyboardTop: Int? = null; private set

    /** Asks for the screen of the app in front. False when Wingman isn't the phone's assistant. */
    fun request(top: Int? = null, onResult: (ScreenRead.Result?) -> Unit): Boolean {
        waiting = onResult
        keyboardTop = top
        val ok = WingmanAssistService.trigger(silent = true)
        if (!ok) waiting = null
        return ok
    }

    fun deliver(r: ScreenRead.Result?) { val w = waiting; waiting = null; w?.invoke(r) }
}
