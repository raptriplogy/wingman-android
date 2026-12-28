package com.wingman.app.core

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.sqrt

/** Screenshots for Ask Wingman: a picked picture made small enough to send, and small copies to show. Off the main thread. */
object CoachPicture {
    private const val PIXELS = 1_150_000.0      // 730 x 1580 of a phone's screenshot: its small text is still readable
    private const val LONGEST = 3000.0          // a long scrolling one keeps more of its width
    private const val BYTES = 360_000           // three of them fit in one request (ai.MAX_IMAGE_B64 on the server)

    /** How much to shrink a [w] x [h] picture; never enlarges. */
    fun scale(w: Int, h: Int): Double = minOf(1.0, sqrt(PIXELS / (w.toDouble() * h)), LONGEST / maxOf(w, h))

    /** The picture at [uri] as a JPEG to send. Always drawn anew, so nothing hidden in the file (place, camera) goes along. Null: not a picture. */
    fun jpeg(from: ContentResolver, uri: Uri): ByteArray? = runCatching {
        var bmp = if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(from, uri)) { d, info, _ ->
            val s = scale(info.size.width, info.size.height)
            d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            from.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
            val s = scale(o.outWidth, o.outHeight)
            val w = (o.outWidth * s).toInt().coerceAtLeast(1); val h = (o.outHeight * s).toInt().coerceAtLeast(1)
            var n = 1; while (o.outWidth / (n * 2) >= w) n *= 2
            val full = from.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = n }) }!!
            Bitmap.createScaledBitmap(full, w, h, true)
        }
        var out = ByteArray(0)
        for (q in intArrayOf(80, 65, 50, 35, 35, 35)) {
            out = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()
            if (out.size <= BYTES) break
            if (q == 35) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * 0.75).toInt().coerceAtLeast(1), (bmp.height * 0.75).toInt().coerceAtLeast(1), true)
        }
        out.takeIf { it.size in 1..BYTES }
    }.getOrNull()

    /** A small copy at least [width] pixels wide, to show. */
    fun thumb(file: File, width: Int): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        var n = 1; while (o.outWidth / (n * 2) >= width) n *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = n })
    }.getOrNull()
}
