// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.min

/**
 * Keyboard background photos, read at the size the screen needs instead of the camera's (Play's "bitmap downsampling"
 * advice, 10 Dec 2026). A 12 MP photo decoded in full takes about 48 MB, held once each for day, night and landscape;
 * halving or quartering it keeps the short side at least as wide as the screen's, so it still fills the keyboard sharply.
 */
object BitmapUtils {
    /** Width and height of the image file, or null if it isn't an image Android can read. Decodes no pixels. */
    fun imageSize(path: String): Pair<Int, Int>? {
        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opt)
        return if (opt.outWidth > 0 && opt.outHeight > 0) opt.outWidth to opt.outHeight else null
    }

    /** The image, shrunk by a power of two while its short side stays at least the screen's short side. */
    fun decodeForScreen(context: Context, path: String): Bitmap? {
        val (w, h) = imageSize(path) ?: return null
        val dm = context.resources.displayMetrics
        val need = min(dm.widthPixels, dm.heightPixels).coerceAtLeast(1)
        var sample = 1
        while (min(w, h) / (sample * 2) >= need) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
