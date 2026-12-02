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

    /** Returns chat lines read from the screenshot, or an empty list if it couldn't read enough. */
    suspend fun readChat(bmp: Bitmap, preferDevanagari: Boolean): List<ChatLine> {
        val a = run(bmp, preferDevanagari)
        // If the first pass finds little, try the other script too and keep the better one.
        val b = if ((a?.text?.length ?: 0) < 40) run(bmp, !preferDevanagari) else null
        val best = listOfNotNull(a, b).maxByOrNull { it.text.length } ?: return emptyList()

        val w = bmp.width
        val h = bmp.height
        val headerBottom = (h * 0.12).toInt()
        val bottomCut = (h * 0.90).toInt()
        return best.textBlocks
            .mapNotNull { block ->
                val r: Rect = block.boundingBox ?: return@mapNotNull null
                val t = block.lines.joinToString(" ") { it.text }.trim()
                if (r.top < headerBottom || r.bottom > bottomCut || !ChatExtractor.keepText(t)) null
                else ChatLine(ChatExtractor.side(r, w), t.take(600), r.top)
            }
            .sortedBy { it.top }
            .takeLast(40)
    }
}
