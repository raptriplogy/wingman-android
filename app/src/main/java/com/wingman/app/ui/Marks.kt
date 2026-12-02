package com.wingman.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Wingman's mark (the Wink, R.drawable.ic_mark). [kind]: TILE is the app icon, BUBBLE is the floating bubble (clipped to a
 * circle). [muted] greys it, for "Wingman is off".
 */
class MarkDrawable(ctx: Context, private val kind: Kind = Kind.TILE) : Drawable() {
    enum class Kind { TILE, BUBBLE }

    var muted = false
        set(v) { field = v; invalidateSelf() }

    private val mark = androidx.core.content.ContextCompat.getDrawable(ctx, com.wingman.app.R.drawable.ic_mark)?.mutate()
    private val grey = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty || mark == null) return
        mark.bounds = b
        mark.colorFilter = if (muted) grey else null
        mark.alpha = if (muted) 150 else 255
        if (kind == Kind.BUBBLE) {
            c.save(); val cp = Path().apply { addOval(RectF(b), Path.Direction.CW) }; c.clipPath(cp)
            mark.draw(c); c.restore()
        } else mark.draw(c)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
