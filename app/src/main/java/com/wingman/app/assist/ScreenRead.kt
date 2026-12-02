package com.wingman.app.assist

import android.app.assist.AssistStructure
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Base64
import android.view.View
import com.wingman.app.a11y.ChatExtractor
import com.wingman.app.a11y.ChatLine
import com.wingman.app.a11y.ChatSnapshot
import com.wingman.app.a11y.ScreenOcr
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

    suspend fun read(ctx: Context, s: AssistStructure?, shot: Bitmap?): Result {
        val dm = ctx.resources.displayMetrics
        val pkg = s?.activityComponent?.packageName
        val fromText = s?.let { withContext(Dispatchers.Default) { linesOf(it, dm.widthPixels, dm.heightPixels) } }.orEmpty()
        var lines = fromText
        var via = "text"
        var b64: String? = null
        if (lines.count { it.fromMe != null } < 2 && shot != null) {
            val ocr = runCatching { ScreenOcr.readChat(shot, false) }.getOrDefault(emptyList())
            if (ocr.count { it.fromMe != null } >= 2 || ocr.size >= 3) { lines = ocr; via = "screenshot (read on the phone)" }
            else { b64 = withContext(Dispatchers.Default) { jpeg(shot) }; via = "screenshot (AI)" }
        }
        return Result(pkg, s?.let { titleOf(it, dm.widthPixels, dm.heightPixels) }, lines, fromText.size, b64, via,
            shot?.let { "${it.width}x${it.height}" })
    }

    /** Every piece of text with its place on screen (sides from where it sits), minus the header and the message box. */
    private fun linesOf(s: AssistStructure, w: Int, h: Int): List<ChatLine> =
        all(s, w).filter { it.top > h * 0.12 && it.top < h * 0.92 }
            .sortedBy { it.top }.distinctBy { it.text + it.top / 8 }.takeLast(40)

    private fun all(s: AssistStructure, w: Int): List<ChatLine> {
        val out = ArrayList<ChatLine>()
        for (i in 0 until s.windowNodeCount) { val win = s.getWindowNodeAt(i); walk(win.rootViewNode, win.left, win.top, w, out) }
        return out
    }

    private fun walk(n: AssistStructure.ViewNode, x0: Int, y0: Int, w: Int, out: MutableList<ChatLine>) {
        val x = x0 + n.left - n.scrollX
        val y = y0 + n.top - n.scrollY
        val t = n.text?.toString()?.trim()
        val box = n.className?.contains("EditText") == true          // the message being typed is not part of the chat
        if (!box && !t.isNullOrEmpty() && n.visibility == View.VISIBLE && ChatExtractor.keepText(t) && n.width > 0 && n.height > 0) {
            out.add(ChatLine(ChatExtractor.side(Rect(x, y, x + n.width, y + n.height), w), t.take(600), y))
        }
        for (i in 0 until n.childCount) walk(n.getChildAt(i), x, y, w, out)
    }

    /** The chat's name: the first short text near the top of the screen. */
    private fun titleOf(s: AssistStructure, w: Int, h: Int): String? =
        all(s, w).filter { it.top in 1 until (h * 0.12).toInt() && it.text.length in 2..40 }.minByOrNull { it.top }?.text

    private fun jpeg(src: Bitmap): String {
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

    /** Asks for the screen of the app in front. False when Wingman isn't the phone's assistant. */
    fun request(onResult: (ScreenRead.Result?) -> Unit): Boolean {
        waiting = onResult
        val ok = WingmanAssistService.trigger(silent = true)
        if (!ok) waiting = null
        return ok
    }

    fun deliver(r: ScreenRead.Result?) { val w = waiting; waiting = null; w?.invoke(r) }
}
