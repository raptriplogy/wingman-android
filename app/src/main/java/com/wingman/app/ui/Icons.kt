package com.wingman.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.animation.DecelerateInterpolator

/** Wingman's icons: drawn in code on a 24-unit grid, one stroke weight, so they stay crisp and take any colour. */
enum class Icon { HOME, REPLY, SLIDERS, CHEVRON, BACK, CHECK, WARN, SPARK, LOCK, DOWN, SEND, CLOSE, REFRESH, CAMERA, FLAG, PEN, ASK, COPY, MORE, PHOTO }

/** The brand's four-point ✦, centred on ([cx], [cy]) with tips [r] away. */
fun sparkPath(cx: Float, cy: Float, r: Float): Path {
    val k = r / 14f
    fun x(v: Float) = cx + v * k
    fun y(v: Float) = cy + v * k
    return Path().apply {
        moveTo(x(0f), y(-14f))
        cubicTo(x(1.8f), y(-4.8f), x(4.8f), y(-1.8f), x(14f), y(0f))
        cubicTo(x(4.8f), y(1.8f), x(1.8f), y(4.8f), x(0f), y(14f))
        cubicTo(x(-1.8f), y(4.8f), x(-4.8f), y(1.8f), x(-14f), y(0f))
        cubicTo(x(-4.8f), y(-1.8f), x(-1.8f), y(-4.8f), x(0f), y(-14f))
        close()
    }
}

class IconDrawable(ctx: Context, private val icon: Icon, private var color: Int, sizeDp: Int = 24) : Drawable() {
    private val size = ctx.dp(sizeDp)
    private var tint: ColorStateList? = null
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.9f
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val r = RectF()

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) { stroke.alpha = alpha; fill.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { stroke.colorFilter = cf; fill.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    // The bottom bar colours its icons with a state list (selected or not).
    override fun setTintList(t: ColorStateList?) { tint = t; pick(state); invalidateSelf() }
    override fun isStateful() = tint?.isStateful == true
    override fun onStateChange(state: IntArray): Boolean = pick(state)
    private fun pick(state: IntArray): Boolean {
        val t = tint ?: return false
        val c = t.getColorForState(state, t.defaultColor)
        if (c == color) return false
        color = c; invalidateSelf(); return true
    }

    override fun draw(c: Canvas) {
        stroke.color = color; fill.color = color
        val s = bounds.width() / 24f
        c.save(); c.translate(bounds.left.toFloat(), bounds.top.toFloat()); c.scale(s, s)
        path.reset()
        when (icon) {
            Icon.HOME -> {
                path.moveTo(4f, 10.6f); path.lineTo(12f, 4f); path.lineTo(20f, 10.6f)
                path.lineTo(20f, 19.6f); path.lineTo(4f, 19.6f); path.close()
                path.moveTo(9.8f, 19.6f); path.lineTo(9.8f, 14.2f); path.lineTo(14.2f, 14.2f); path.lineTo(14.2f, 19.6f)
                c.drawPath(path, stroke)
            }
            Icon.REPLY -> {
                path.moveTo(7.5f, 4f); path.lineTo(16.5f, 4f)
                r.set(12.5f, 4f, 20.5f, 12f); path.arcTo(r, -90f, 90f)
                path.lineTo(20.5f, 12.5f)
                r.set(12.5f, 8.5f, 20.5f, 16.5f); path.arcTo(r, 0f, 90f)
                path.lineTo(12f, 16.5f); path.lineTo(7.4f, 20.6f); path.lineTo(7.5f, 16.5f)
                r.set(3.5f, 8.5f, 11.5f, 16.5f); path.arcTo(r, 90f, 90f)
                path.lineTo(3.5f, 8f)
                r.set(3.5f, 4f, 11.5f, 12f); path.arcTo(r, 180f, 90f)
                path.close()
                c.drawPath(path, stroke)
                // the bubble has the ✦ in it
                c.drawPath(sparkPath(12f, 10.3f, 3.7f), fill)
            }
            Icon.SLIDERS -> {
                c.drawLine(4f, 8f, 20f, 8f, stroke); c.drawLine(4f, 16f, 20f, 16f, stroke)
                c.drawCircle(9f, 8f, 2.7f, fill); c.drawCircle(15f, 16f, 2.7f, fill)
            }
            Icon.CHEVRON -> { path.moveTo(9.5f, 6.5f); path.lineTo(15f, 12f); path.lineTo(9.5f, 17.5f); c.drawPath(path, stroke) }
            Icon.BACK -> {
                path.moveTo(19f, 12f); path.lineTo(5f, 12f)
                path.moveTo(11f, 6f); path.lineTo(5f, 12f); path.lineTo(11f, 18f); c.drawPath(path, stroke)
            }
            Icon.CHECK -> { path.moveTo(5f, 12.5f); path.lineTo(10f, 17.5f); path.lineTo(19f, 7f); c.drawPath(path, stroke) }
            Icon.WARN -> {
                path.moveTo(12f, 4f); path.lineTo(21f, 19.5f); path.lineTo(3f, 19.5f); path.close()
                path.moveTo(12f, 10f); path.lineTo(12f, 14.3f)
                c.drawPath(path, stroke); c.drawCircle(12f, 16.9f, 1.05f, fill)
            }
            Icon.SPARK -> c.drawPath(sparkPath(12f, 12f, 10f), fill)
            Icon.LOCK -> {
                r.set(5.5f, 10.5f, 18.5f, 20f); path.addRoundRect(r, 2.6f, 2.6f, Path.Direction.CW)
                path.moveTo(8.5f, 10.5f); path.lineTo(8.5f, 8f)
                r.set(8.5f, 4.5f, 15.5f, 11.5f); path.arcTo(r, 180f, 180f)
                path.lineTo(15.5f, 10.5f)
                c.drawPath(path, stroke)
            }
            Icon.SEND -> {
                // a paper plane, filled: it sits on the marigold Send button
                path.moveTo(4.2f, 11.2f); path.lineTo(20.2f, 4.2f); path.lineTo(14.2f, 20.2f)
                path.lineTo(11.4f, 13.4f); path.close()
                c.drawPath(path, fill); c.drawPath(path, stroke)
            }
            Icon.CLOSE -> { c.drawLine(6.5f, 6.5f, 17.5f, 17.5f, stroke); c.drawLine(17.5f, 6.5f, 6.5f, 17.5f, stroke) }
            Icon.REFRESH -> {
                r.set(5f, 5f, 19f, 19f); path.addArc(r, -50f, 290f)
                path.moveTo(16.2f, 3.6f); path.lineTo(16.9f, 7.4f); path.lineTo(13.1f, 8.1f)
                c.drawPath(path, stroke)
            }
            Icon.CAMERA -> {
                r.set(3.5f, 7.5f, 20.5f, 19.5f); path.addRoundRect(r, 2.6f, 2.6f, Path.Direction.CW)
                path.moveTo(8.5f, 7.5f); path.lineTo(10f, 4.8f); path.lineTo(14f, 4.8f); path.lineTo(15.5f, 7.5f)
                c.drawPath(path, stroke); c.drawCircle(12f, 13.4f, 3.3f, stroke)
            }
            Icon.PHOTO -> {
                r.set(4f, 4.5f, 20f, 19.5f); path.addRoundRect(r, 3f, 3f, Path.Direction.CW)
                path.moveTo(4.4f, 16.4f); path.lineTo(9f, 11.8f); path.lineTo(13f, 15.8f); path.lineTo(15.4f, 13.6f); path.lineTo(19.6f, 17.4f)
                c.drawPath(path, stroke); c.drawCircle(15.2f, 9f, 1.4f, fill)
            }
            Icon.FLAG -> {
                path.moveTo(6f, 20.5f); path.lineTo(6f, 4.5f)
                path.moveTo(6f, 5f); path.lineTo(18.5f, 5f); path.lineTo(15.5f, 9.2f); path.lineTo(18.5f, 13.4f); path.lineTo(6f, 13.4f)
                c.drawPath(path, stroke)
            }
            Icon.PEN -> {
                path.moveTo(5f, 19f); path.lineTo(5.8f, 15.2f); path.lineTo(15.8f, 5.2f); path.lineTo(18.8f, 8.2f)
                path.lineTo(8.8f, 18.2f); path.close()
                path.moveTo(13.6f, 7.4f); path.lineTo(16.6f, 10.4f)
                c.drawPath(path, stroke)
            }
            Icon.ASK -> {
                // the bubble again, with a question in it
                path.moveTo(7.5f, 4f); path.lineTo(16.5f, 4f)
                r.set(12.5f, 4f, 20.5f, 12f); path.arcTo(r, -90f, 90f)
                path.lineTo(20.5f, 13f)
                r.set(12.5f, 9f, 20.5f, 17f); path.arcTo(r, 0f, 90f)
                path.lineTo(12f, 17f); path.lineTo(7.4f, 21f); path.lineTo(7.5f, 17f)
                r.set(3.5f, 9f, 11.5f, 17f); path.arcTo(r, 90f, 90f)
                path.lineTo(3.5f, 8f)
                r.set(3.5f, 4f, 11.5f, 12f); path.arcTo(r, 180f, 90f)
                path.close()
                path.moveTo(9.9f, 8.7f)
                path.cubicTo(9.9f, 6.3f, 14.1f, 6.3f, 14.1f, 8.8f)
                path.cubicTo(14.1f, 10.3f, 12f, 10.3f, 12f, 11.7f)
                c.drawPath(path, stroke); c.drawCircle(12f, 14.2f, 1.05f, fill)
            }
            Icon.COPY -> {
                r.set(8.5f, 8.5f, 19.5f, 19.5f); path.addRoundRect(r, 2.4f, 2.4f, Path.Direction.CW)
                path.moveTo(5.6f, 15f)
                r.set(4.5f, 4.5f, 9.3f, 9.3f)
                path.lineTo(4.5f, 13.4f); path.lineTo(4.5f, 6.9f); path.arcTo(r, 180f, 90f)
                path.lineTo(13.4f, 4.5f); path.lineTo(15f, 5.6f)
                c.drawPath(path, stroke)
            }
            Icon.MORE -> { c.drawCircle(12f, 5.5f, 1.7f, fill); c.drawCircle(12f, 12f, 1.7f, fill); c.drawCircle(12f, 18.5f, 1.7f, fill) }
            Icon.DOWN -> {
                path.moveTo(12f, 4f); path.lineTo(12f, 14.8f)
                path.moveTo(7.2f, 10.2f); path.lineTo(12f, 15f); path.lineTo(16.8f, 10.2f)
                path.moveTo(5f, 19.6f); path.lineTo(19f, 19.6f)
                c.drawPath(path, stroke)
            }
        }
        c.restore()
    }
}

/**
 * The status card's backdrop: a rounded panel with a marigold shape coming in from the top-right corner (as in the
 * store art) and, on it, the round ✦ bubble people look for in their chats. [live] lights it up and lets one soft
 * ring breathe out from the bubble twice; otherwise the same picture sits there switched off.
 */
class HeroBackdrop(private val ctx: Context) : Drawable() {
    var panel = Color.WHITE
    var blob = Color.LTGRAY
    var bubble = Color.WHITE
    var spark = 0xFFDB0A70.toInt()
    var ring = Color.WHITE
    var stroke: Int? = null
    private var pulse = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val markClip = Path()
    private val rect = RectF()
    // the Wink
    private val mark = androidx.core.content.ContextCompat.getDrawable(ctx, com.wingman.app.R.drawable.ic_mark)?.mutate()
    private val grey = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        // Two rings each time the card comes on screen, then it rests (nothing keeps redrawing).
        duration = 2200; repeatCount = 1; interpolator = DecelerateInterpolator(1.6f)
        addUpdateListener { pulse = it.animatedValue as Float; invalidateSelf() }
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) { pulse = 0f; invalidateSelf() }
        })
    }

    var live = false
        set(v) {
            if (field == v) return
            field = v
            if (v) anim.start() else { anim.cancel(); pulse = 0f }
            invalidateSelf()
        }

    /** The ring plays when the card comes on screen, and stops if it leaves. */
    private var shown = false
    fun pause() { shown = false; anim.cancel() }
    fun resume() { if (!shown) { shown = true; if (live) anim.start() } }

    override fun draw(c: Canvas) {
        val d = ctx.resources.displayMetrics.density
        val radius = 28 * d
        rect.set(bounds)
        clip.reset(); clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        c.save(); c.clipPath(clip)
        p.style = Paint.Style.FILL; p.color = panel
        c.drawRect(rect, p)
        // the marigold shape
        p.color = blob
        c.drawCircle(rect.right - 24 * d, rect.top + 24 * d, 86 * d, p)
        // the bubble, with its ring
        val bx = rect.right - 50 * d; val by = rect.top + 52 * d; val br = 27 * d
        if (live && pulse > 0f) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = ring
            p.alpha = ((1f - pulse) * 150).toInt()
            c.drawCircle(bx, by, br + pulse * 15 * d, p)
            p.style = Paint.Style.FILL; p.alpha = 255
        }
        p.color = bubble
        c.drawCircle(bx, by, br, p)
        // the bubble people see in their chats: the Wink mark, in colour when Wingman is on, faded grey when it isn't
        mark?.let { m ->
            val r = (br * 0.86f).toInt()
            m.setBounds((bx - r).toInt(), (by - r).toInt(), (bx + r).toInt(), (by + r).toInt())
            m.colorFilter = if (live) null else grey
            m.alpha = if (live) 255 else 150
            markClip.reset(); markClip.addCircle(bx, by, r.toFloat(), Path.Direction.CW)
            c.save(); c.clipPath(markClip); m.draw(c); c.restore()
        } ?: run {
            p.color = spark
            c.drawPath(sparkPath(bx, by, br * 0.56f), p)
        }
        c.restore()
        stroke?.let {
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = it
            rect.inset(d / 2, d / 2); c.drawRoundRect(rect, radius, radius, p)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
