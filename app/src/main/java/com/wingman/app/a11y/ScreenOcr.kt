package com.wingman.app.a11y

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Free, on-phone text reading for screenshots (Google ML Kit).
 * Reads Latin script (English, Hinglish, Banglish, Spanish…) and Devanagari (Hindi, Marathi).
 * Other scripts (Bengali, Tamil, Telugu, Arabic…) go to the vision AI instead.
 */
object ScreenOcr {

    private val latin by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val devanagari by lazy { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()) }

    private suspend fun run(bmp: Bitmap, useDevanagari: Boolean): Text? = suspendCancellableCoroutine { cont ->
        val client = if (useDevanagari) devanagari else latin
        client.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { cont.resume(it) }
            .addOnFailureListener { cont.resume(null) }
    }

    /** Returns chat lines read from the screenshot, or an empty list if it couldn't read enough. [end]: where the chat ends
     *  (the message box or the keyboard starts), when known. */
    suspend fun readChat(bmp: Bitmap, preferDevanagari: Boolean, end: Int? = null): List<ChatLine> {
        val a = run(bmp, preferDevanagari)
        // If the first pass finds little, try the other script too and keep the better one.
        val b = if ((a?.text?.length ?: 0) < 40) run(bmp, !preferDevanagari) else null
        val best = listOfNotNull(a, b).maxByOrNull { it.text.length } ?: return emptyList()

        val w = bmp.width
        val h = bmp.height
        val headerBottom = (h * 0.12).toInt()
        val bottomCut = minOf((h * 0.90).toInt(), end ?: h)
        // the assistant's screenshot can live in graphics memory, where its colours can't be read
        val px = if (bmp.config == Bitmap.Config.HARDWARE) runCatching { bmp.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() else bmp
        val seen = best.textBlocks
            .mapNotNull { block ->
                val r: Rect = block.boundingBox ?: return@mapNotNull null
                val t = block.lines.joinToString(" ") { it.text }.trim()
                if (r.top < headerBottom || r.bottom > bottomCut || !ChatExtractor.keepText(t)) null
                else t to r
            }
            .sortedBy { it.second.top }
            .takeLast(40)
        val around = seen.map { (_, r) -> px?.let { bubble(it, r, 10) } }
        val quoted = Sides.quoted(seen.map { (_, r) -> px?.let { bubble(it, r, 2) } })
        val sides = Sides.settle(seen.mapIndexed { i, (_, r) ->
            Triple(around[i]?.let { Sides.of(it.left, it.right, w) } ?: Sides.of(r.left, r.right, w), r.left, r.right)
        }, w)
        if (px != null && px !== bmp) px.recycle()
        return seen.indices.filter { !quoted[it] }.map { ChatLine(sides[it], seen[it].first.take(600), seen[it].second.top) }
    }

    /** How far the bubble around a text reaches: its one colour followed left and right, just above and just below the words.
     *  Null when there is no bubble to see (the colour runs across the screen, or stops inside the words).
     *  [near]: how different a colour may be and still be the same one. */
    private fun bubble(bmp: Bitmap, r: Rect, near: Int): Sides.Patch? = runCatching {
        val gap = maxOf(3, bmp.height / 400)
        listOf(r.top - gap, r.bottom + gap).filter { it in 0 until bmp.height }.mapNotNull { y ->
            val x = r.centerX().coerceIn(0, bmp.width - 1)
            val c = bmp.getPixel(x, y)
            var a = x; while (a > 0 && Sides.sameColour(bmp.getPixel(a - 1, y), c, near)) a--
            var b = x; while (b < bmp.width - 1 && Sides.sameColour(bmp.getPixel(b + 1, y), c, near)) b++
            if (a <= r.left && b >= r.right && b - a < bmp.width * 0.92) Sides.Patch(a, b, c) else null
        }.maxByOrNull { it.right - it.left }
    }.getOrNull()
}
