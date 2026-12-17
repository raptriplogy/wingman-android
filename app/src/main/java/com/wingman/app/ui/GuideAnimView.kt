package com.wingman.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min

/**
 * Looping "how-to" animation drawn in a phone frame: shows exactly where to tap
 * for each permission. No video files needed, crisp at any size, light & dark.
 */
class GuideAnimView(ctx: Context, private val scene: Scene) : View(ctx) {

    enum class Scene { CHAT_DEMO, PRIVACY, RESTRICTED, ACCESSIBILITY, BATTERY, AUTOSTART, NOTIF_ACCESS, KEYBOARD_DEMO, NOTE_DEMO, KEYBOARD_ON, KEYBOARD_PICK, ASSISTANT, AGE, WRITE_AS }

    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3600; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val r = RectF()
    private val d = resources.displayMetrics.density

    // phone colours (always a light "screen" so it reads like real Settings)
    private val screen = Color.WHITE
    private val ink = 0xFF1C1C28.toInt()
    private val dim = 0xFF8A8C99.toInt()
    private val line = 0xFFECEBF3.toInt()
    private val accent = Design.VIOLET
    private val green = Design.GREEN
    private val lock = IconDrawable(ctx, Icon.LOCK, Color.WHITE, 24)
    // the reply panel and the bubble, in the colours the real ones use (a11y/OverlayController)
    private val velvet = 0xFF200826.toInt()
    private val replyCard = 0xFF45184F.toInt()
    private val gold = Design.AMBER
    private val pickColor = accent
    // the Wink (never a bare ✦)
    private val bubbleMark = MarkDrawable(ctx, MarkDrawable.Kind.BUBBLE)
    private val appMark = MarkDrawable(ctx, MarkDrawable.Kind.TILE)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    private fun seg(a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
    private fun ease(x: Float) = x * x * (3 - 2 * x)

    // phone geometry
    private var px = 0f; private var py = 0f; private var pw = 0f; private var ph = 0f

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        ph = height * 0.96f
        pw = min(ph * 0.52f, width * 0.8f)
        px = (width - pw) / 2f; py = (height - ph) / 2f

        // soft glow
        // a pink wash
        p.shader = null
        p.color = (Design.VIOLET and 0x00FFFFFF) or 0x1A000000
        c.drawCircle(width / 2f, height / 2f, pw * 0.95f, p)

        // phone body
        p.color = 0xFF22232D.toInt()
        r.set(px, py, px + pw, py + ph); c.drawRoundRect(r, 18 * d, 18 * d, p)
        p.color = screen
        r.set(px + 5 * d, py + 5 * d, px + pw - 5 * d, py + ph - 5 * d); c.drawRoundRect(r, 14 * d, 14 * d, p)

        c.save()
        c.clipRect(px + 5 * d, py + 5 * d, px + pw - 5 * d, py + ph - 5 * d)
        when (scene) {
            Scene.CHAT_DEMO -> chatDemo(c)
            Scene.PRIVACY -> privacy(c)
            Scene.RESTRICTED -> restricted(c)
            Scene.ACCESSIBILITY -> accessibility(c)
            Scene.AUTOSTART -> toggleList(c, "Autostart", listOf("Calculator", "Wingman", "Gallery"), 1, withAllow = false)
            Scene.NOTIF_ACCESS -> toggleList(c, "Notification access", listOf("Android Auto", "Wingman", "Device connect"), 1, withAllow = true)
            Scene.BATTERY -> battery(c)
            Scene.KEYBOARD_DEMO -> keyboardDemo(c)
            Scene.NOTE_DEMO -> noteDemo(c)
            Scene.KEYBOARD_ON -> toggleList(c, "On-screen keyboard", listOf("Gboard", "Wingman", "Google voice typing"), 1, withAllow = true,
                dialog = "This keyboard may collect text you type", okLabel = "OK", cancelLabel = "Cancel")
            Scene.KEYBOARD_PICK -> pickList(c, "Choose input method", listOf("Gboard", "Wingman"), from = 0, to = 1, overChat = true)
            Scene.AGE -> age(c)
            Scene.WRITE_AS -> writeAs(c)
            Scene.ASSISTANT -> pickList(c, "Digital assistant app", listOf("None", "Google", "Wingman"), from = 1, to = 2, overChat = false)
        }
        c.restore()
    }

    // ---------------------------------------------------------------- helpers

    private fun gx(f: Float) = px + pw * f
    private fun gy(f: Float) = py + ph * f
    private fun text(c: Canvas, s: String, xf: Float, yf: Float, sizeDp: Float, color: Int, bold: Boolean = false, center: Boolean = false) {
        tp.color = color; tp.textSize = sizeDp * d
        tp.isFakeBoldText = bold
        // never wider than the little phone's screen: shrink to fit
        val room = pw * (if (center) 0.86f else (0.95f - xf).coerceAtLeast(0.2f))
        val w = tp.measureText(s)
        if (w > room) tp.textSize = tp.textSize * room / w
        tp.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        c.drawText(s, gx(xf), gy(yf), tp)
    }

    private fun header(c: Canvas, title: String) {
        p.color = 0xFFF5F4FA.toInt()
        c.drawRect(gx(0f), gy(0f), gx(1f), gy(0.14f), p)
        text(c, "←", 0.07f, 0.1f, 13f, ink)
        text(c, title, 0.2f, 0.1f, 11.5f, ink, bold = true)
    }

    private fun toggle(c: Canvas, cxF: Float, cyF: Float, on: Float) {
        val w = pw * 0.15f; val h = w * 0.55f
        val cx = gx(cxF); val cy = gy(cyF)
        p.color = blend(0xFFD5D4DE.toInt(), accent, on)
        r.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2); c.drawRoundRect(r, h, h, p)
        p.color = Color.WHITE
        c.drawCircle(cx - w / 2 + h / 2 + (w - h) * on, cy, h * 0.4f, p)
    }

    /** Finger: a translucent dot that moves between points and "presses" (ripple) at tap moments. */
    private fun finger(c: Canvas, fx: Float, fy: Float, press: Float) {
        val cx = gx(fx); val cy = gy(fy)
        if (press > 0f) {
            p.color = (accent and 0x00FFFFFF) or (((1f - press) * 110).toInt() shl 24)
            c.drawCircle(cx, cy, 10 * d + 18 * d * press, p)
        }
        p.color = 0x55000000
        c.drawCircle(cx + 1.5f * d, cy + 2 * d, 11 * d, p)
        p.color = 0xEEFFFFFF.toInt()
        c.drawCircle(cx, cy, 11 * d, p)
        p.color = accent; p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d
        c.drawCircle(cx, cy, 11 * d, p)
        p.style = Paint.Style.FILL
    }

    private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f
    private fun blend(a: Int, b: Int, f: Float): Int {
        fun ch(s: Int) = ((a shr s and 0xFF) + (((b shr s and 0xFF) - (a shr s and 0xFF)) * f)).toInt() shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }

    // ---------------------------------------------------------------- scenes

    private fun toggleList(c: Canvas, title: String, rows: List<String>, target: Int, withAllow: Boolean,
                           dialog: String = "Allow Wingman?", okLabel: String = "Allow", cancelLabel: String = "Deny") {
        header(c, title)
        val on = ease(seg(0.32f, 0.42f))
        rows.forEachIndexed { i, label ->
            val ry = 0.24f + i * 0.13f
            if (i == target) {
                p.color = blend(Color.WHITE, (accent and 0x00FFFFFF) or 0xFF000000.toInt(), 0.08f + 0.06f * on)
                c.drawRect(gx(0f), gy(ry - 0.06f), gx(1f), gy(ry + 0.06f), p)
            }
            text(c, label, 0.08f, ry + 0.012f, 10.5f, if (i == target) ink else dim, bold = i == target)
            toggle(c, 0.84f, ry, if (i == target) on else 0f)
            p.color = line; c.drawRect(gx(0.06f), gy(ry + 0.065f), gx(0.94f), gy(ry + 0.067f), p)
        }
        // Allow dialog
        val dlg = if (withAllow) ease(seg(0.48f, 0.56f)) * (1f - seg(0.86f, 0.92f)) else 0f
        if (dlg > 0f) {
            p.color = ((0x66 * dlg).toInt() shl 24)
            c.drawRect(gx(0f), gy(0f), gx(1f), gy(1f), p)
            p.color = Color.WHITE
            r.set(gx(0.1f), gy(0.5f) + (1 - dlg) * 40 * d, gx(0.9f), gy(0.8f) + (1 - dlg) * 40 * d)
            c.drawRoundRect(r, 12 * d, 12 * d, p)
            text(c, dialog, 0.5f, 0.6f, 11f, ink, bold = true, center = true)
            val allowOn = seg(0.7f, 0.76f)
            p.color = blend(0xFFEDEBFA.toInt(), accent, allowOn)
            r.set(gx(0.55f), gy(0.67f), gx(0.84f), gy(0.75f)); c.drawRoundRect(r, 20 * d, 20 * d, p)
            text(c, okLabel, 0.695f, 0.72f, 10.5f, if (allowOn > 0.5f) Color.WHITE else accent, bold = true, center = true)
            text(c, cancelLabel, 0.33f, 0.72f, 10.5f, dim, center = true)
        }
        // finger path: start low → toggle → Allow
        val toToggle = ease(seg(0.08f, 0.28f))
        val toAllow = if (withAllow) ease(seg(0.58f, 0.68f)) else 0f
        val fx = lerp(lerp(0.5f, 0.84f, toToggle), 0.7f, toAllow)
        val fy = lerp(lerp(0.9f, 0.24f + target * 0.13f, toToggle), 0.71f, toAllow)
        val press = maxOf(pulse(0.3f), if (withAllow) pulse(0.7f) else 0f)
        if (t < 0.94f) finger(c, fx, fy, press)
        doneTick(c, if (withAllow) seg(0.9f, 0.95f) else seg(0.5f, 0.6f))
    }

    /**
     * Turning the bubble on, the way this phone's Settings go (Perms.a11ySection): on Pixel-like phones Wingman is on the
     * Accessibility page itself; elsewhere the first part of the loop taps the brand's own section ("Installed apps" on
     * Samsung, "Downloaded services" on vivo and iQOO, "Downloaded apps" on Xiaomi, Oppo, realme, OnePlus, Infinix), and
     * the rest switches Wingman on inside it.
     */
    private fun accessibility(c: Canvas) {
        val section = Perms.a11ySection()
        if (section == null) {
            toggleList(c, "Accessibility", listOf("TalkBack", "Wingman reply bubble", "Select to Speak"), 1, withAllow = true)
            return
        }
        val real = t
        val split = 0.3f
        if (real < split) {
            t = real / split
            sectionPage(c, Perms.brand, section)
        } else {
            t = (real - split) / (1f - split)
            toggleList(c, section, listOf("Wingman reply bubble"), 0, withAllow = true)
        }
        t = real
    }

    /** The Accessibility page with the brand's rows; the finger taps the section that holds Wingman. */
    private fun sectionPage(c: Canvas, brand: Perms.Brand, section: String) {
        header(c, "Accessibility")
        val rows = when (brand) {
            Perms.Brand.SAMSUNG -> listOf("Vision enhancements", "Interaction and dexterity", section)
            else -> listOf("Vision", "Hearing", section)
        }
        val target = rows.size - 1
        val hl = ease(seg(0.55f, 0.75f))
        rows.forEachIndexed { i, label ->
            val ry = 0.24f + i * 0.13f
            if (i == target) {
                p.color = blend(Color.WHITE, (accent and 0x00FFFFFF) or 0xFF000000.toInt(), 0.06f + 0.1f * hl)
                c.drawRect(gx(0f), gy(ry - 0.06f), gx(1f), gy(ry + 0.06f), p)
            }
            text(c, label, 0.08f, ry + 0.012f, 10.5f, if (i == target) ink else dim, bold = i == target)
            text(c, "›", 0.88f, ry + 0.015f, 13f, dim)
            p.color = line; c.drawRect(gx(0.06f), gy(ry + 0.065f), gx(0.94f), gy(ry + 0.067f), p)
        }
        val go = ease(seg(0.1f, 0.6f))
        finger(c, lerp(0.5f, 0.45f, go), lerp(0.9f, 0.24f + target * 0.13f, go), pulse(0.72f))
    }

    private fun pulse(at: Float): Float {
        val s = seg(at - 0.01f, at + 0.09f)
        return if (s <= 0f || s >= 1f) 0f else s
    }

    private fun doneTick(c: Canvas, f: Float) {
        if (f <= 0f) return
        p.color = (green and 0x00FFFFFF) or ((235 * f).toInt() shl 24)
        c.drawCircle(gx(0.5f), gy(0.9f), 15 * d, p)
        text(c, "✓", 0.5f, 0.915f, 15f, Color.WHITE, bold = true, center = true)
    }

    private fun restricted(c: Canvas) {
        header(c, "App info")
        text(c, "⋮", 0.9f, 0.1f, 15f, ink, bold = true)
        run {
            val rr = pw * 0.1f
            c.save(); val clipP = android.graphics.Path().apply { addCircle(gx(0.5f), gy(0.3f), rr, android.graphics.Path.Direction.CW) }
            c.clipPath(clipP)
            appMark.setBounds((gx(0.5f) - rr).toInt(), (gy(0.3f) - rr).toInt(), (gx(0.5f) + rr).toInt(), (gy(0.3f) + rr).toInt())
            appMark.draw(c); c.restore()
        }
        text(c, "Wingman", 0.5f, 0.43f, 12f, ink, bold = true, center = true)
        listOf("Notifications", "Permissions", "Storage").forEachIndexed { i, s ->
            text(c, s, 0.1f, 0.55f + i * 0.09f, 10f, dim)
        }
        val menu = ease(seg(0.3f, 0.38f)) * (1f - seg(0.72f, 0.78f))
        if (menu > 0f) {
            p.color = 0x22000000; r.set(gx(0.3f) + 2 * d, gy(0.12f) + 3 * d, gx(0.97f) + 2 * d, gy(0.24f) + 3 * d); c.drawRoundRect(r, 8 * d, 8 * d, p)
            p.color = Color.WHITE; r.set(gx(0.3f), gy(0.12f), gx(0.97f), gy(0.24f)); c.drawRoundRect(r, 8 * d, 8 * d, p)
            val hl = seg(0.56f, 0.62f)
            p.color = blend(Color.WHITE, 0xFFEDEBFA.toInt(), hl); r.set(gx(0.31f), gy(0.13f), gx(0.96f), gy(0.23f)); c.drawRoundRect(r, 6 * d, 6 * d, p)
            text(c, "Allow restricted settings", 0.35f, 0.19f, 8.6f, ink, bold = true)
        }
        val toDots = ease(seg(0.06f, 0.24f))
        val toItem = ease(seg(0.42f, 0.54f))
        val fx = lerp(lerp(0.5f, 0.9f, toDots), 0.62f, toItem)
        val fy = lerp(lerp(0.85f, 0.085f, toDots), 0.18f, toItem)
        if (t < 0.8f) finger(c, fx, fy, maxOf(pulse(0.26f), pulse(0.58f)))
        doneTick(c, seg(0.82f, 0.88f))
    }

    private fun battery(c: Canvas) {
        p.color = 0xFFF5F4FA.toInt(); c.drawRect(gx(0f), gy(0f), gx(1f), gy(1f), p)
        p.color = 0x44000000; c.drawRect(gx(0f), gy(0f), gx(1f), gy(1f), p)
        val pop = ease(seg(0.05f, 0.15f))
        p.color = Color.WHITE
        r.set(gx(0.08f), gy(0.3f) + (1 - pop) * 30 * d, gx(0.92f), gy(0.72f) + (1 - pop) * 30 * d)
        c.drawRoundRect(r, 14 * d, 14 * d, p)
        text(c, "Let Wingman always run", 0.5f, 0.4f, 10.5f, ink, bold = true, center = true)
        text(c, "in background?", 0.5f, 0.45f, 10.5f, ink, bold = true, center = true)
        text(c, "Needed for replies with the", 0.5f, 0.52f, 8.5f, dim, center = true)
        text(c, "screen off", 0.5f, 0.56f, 8.5f, dim, center = true)
        val allowOn = seg(0.5f, 0.56f)
        p.color = blend(0xFFEDEBFA.toInt(), accent, allowOn)
        r.set(gx(0.54f), gy(0.61f), gx(0.86f), gy(0.68f)); c.drawRoundRect(r, 20 * d, 20 * d, p)
        text(c, "Allow", 0.7f, 0.655f, 10f, if (allowOn > 0.5f) Color.WHITE else accent, bold = true, center = true)
        text(c, "Deny", 0.32f, 0.655f, 10f, dim, center = true)
        val go = ease(seg(0.2f, 0.45f))
        if (t < 0.75f) finger(c, lerp(0.5f, 0.7f, go), lerp(0.9f, 0.645f, go), pulse(0.5f))
        doneTick(c, seg(0.7f, 0.78f))
    }

    private fun privacy(c: Canvas) {
        // A chat with a shield: Wingman only reads when you tap
        chatBubbles(c, 1f)
        val s = ease(seg(0.1f, 0.3f))
        p.color = (green and 0x00FFFFFF) or ((235 * s).toInt() shl 24)
        c.drawCircle(gx(0.5f), gy(0.5f), pw * 0.17f * (0.8f + 0.2f * s), p)
        val lockSize = (pw * 0.17f * s).toInt()
        if (lockSize > 0) {
            val cx = gx(0.5f).toInt(); val cy = gy(0.5f).toInt()
            lock.setBounds(cx - lockSize / 2, cy - lockSize / 2, cx + lockSize / 2, cy + lockSize / 2)
            lock.draw(c)
        }
        if (s > 0.9f) {
            // two lines, a line's height apart (the phone can be small when the text below it is long)
            text(c, "Only when you", 0.5f, 0.70f, 9.5f, ink, bold = true, center = true)
            val next = 0.70f + (tp.textSize * 1.3f) / ph
            text(c, "tap Wingman", 0.5f, next, 9.5f, ink, bold = true, center = true)
        }
    }

    private fun chatBubbles(c: Canvas, alpha: Float) {
        header(c, "Riya didi")
        fun bubble(left: Boolean, yf: Float, wf: Float, label: String) {
            p.color = if (left) 0xFFF0EFF5.toInt() else 0xFFDCF6E6.toInt()
            val l = if (left) gx(0.06f) else gx(0.94f - wf)
            r.set(l, gy(yf), l + pw * wf, gy(yf + 0.075f)); c.drawRoundRect(r, 10 * d, 10 * d, p)
            tp.color = ink; tp.textSize = 8.5f * d; tp.textAlign = Paint.Align.LEFT; tp.isFakeBoldText = false
            // keep the words inside their bubble when the phone is drawn small
            val room = pw * wf - 14 * d
            val w = tp.measureText(label)
            if (w > room && room > 0) tp.textSize = tp.textSize * room / w
            c.drawText(label, l + 7 * d, gy(yf + 0.048f), tp)
        }
        bubble(true, 0.2f, 0.7f, "Sunday lunch at mine?")
        bubble(false, 0.31f, 0.46f, "who all are coming")
        bubble(true, 0.42f, 0.66f, "everyone. bring dessert")
    }

    private fun chatDemo(c: Canvas) {
        chatBubbles(c, 1f)
        // input bar
        p.color = 0xFFF5F4FA.toInt(); r.set(gx(0.05f), gy(0.88f), gx(0.95f), gy(0.95f)); c.drawRoundRect(r, 20 * d, 20 * d, p)
        val typed = seg(0.82f, 0.86f)
        if (typed > 0f) text(c, "done, gulab jamun pakka", 0.1f, 0.925f, 8.5f, ink)
        else text(c, "Message", 0.1f, 0.925f, 8.5f, dim)
        // ✦ bubble on the right edge
        val bubblePress = pulse(0.25f)
        val br = pw * 0.075f * (1f - 0.12f * bubblePress)
        run {
            bubbleMark.setBounds((gx(0.88f) - br).toInt(), (gy(0.62f) - br).toInt(), (gx(0.88f) + br).toInt(), (gy(0.62f) + br).toInt())
            bubbleMark.draw(c)
        }
        // reply panel slides in from the top
        val panel = ease(seg(0.32f, 0.44f)) * (1f - seg(0.78f, 0.84f))
        if (panel > 0f) {
            val top = gy(0.15f) - (1 - panel) * ph * 0.5f
            p.color = velvet; r.set(gx(0.04f), top, gx(0.96f), top + ph * 0.4f); c.drawRoundRect(r, 12 * d, 12 * d, p)
            tp.color = gold; tp.textSize = 7.5f * d; tp.textAlign = Paint.Align.LEFT; tp.isFakeBoldText = false
            c.drawText("Warm, making a plan", gx(0.09f), top + 14 * d, tp)
            val replies = listOf("done, gulab jamun pakka", "in. what time?", "can't Sunday, Saturday?")
            replies.forEachIndexed { i, s ->
                val ry = top + ph * (0.08f + i * 0.1f)
                val pick = if (i == 0) seg(0.66f, 0.72f) else 0f
                p.color = blend(replyCard, pickColor, pick)
                r.set(gx(0.08f), ry, gx(0.92f), ry + ph * 0.08f); c.drawRoundRect(r, 9 * d, 9 * d, p)
                tp.color = Color.WHITE; tp.textSize = 8.5f * d
                c.drawText(s, gx(0.12f), ry + ph * 0.05f, tp)
            }
        }
        val toBubble = ease(seg(0.08f, 0.22f))
        val toReply = ease(seg(0.52f, 0.64f))
        val fx = lerp(lerp(0.5f, 0.88f, toBubble), 0.4f, toReply)
        val fy = lerp(lerp(0.85f, 0.62f, toBubble), 0.27f, toReply)
        if (t < 0.8f) finger(c, fx, fy, maxOf(bubblePress, pulse(0.68f)))
    }

    /** A list with round choices (Android's "Choose input method" pop-up, or the assistant list); the finger picks [to]. */
    private fun pickList(c: Canvas, title: String, rows: List<String>, from: Int, to: Int, overChat: Boolean) {
        val picked = seg(0.5f, 0.56f)
        val top: Float
        if (overChat) {
            chatBubbles(c, 1f)
            p.color = 0x66000000; c.drawRect(gx(0f), gy(0f), gx(1f), gy(1f), p)
            p.color = Color.WHITE; r.set(gx(0.08f), gy(0.42f), gx(0.92f), gy(0.42f + 0.1f + rows.size * 0.11f)); c.drawRoundRect(r, 14 * d, 14 * d, p)
            text(c, title, 0.14f, 0.49f, 10f, ink, bold = true)
            top = 0.56f
        } else {
            header(c, title)
            top = 0.24f
        }
        rows.forEachIndexed { i, label ->
            val ry = top + i * 0.11f
            val on = if (i == to) picked else if (i == from) 1f - picked else 0f
            p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = blend(0xFFB9B8C6.toInt(), accent, on)
            c.drawCircle(gx(0.2f), gy(ry), 7 * d, p); p.style = Paint.Style.FILL
            if (on > 0f) { p.color = (accent and 0x00FFFFFF) or ((255 * on).toInt() shl 24); c.drawCircle(gx(0.2f), gy(ry), 4 * d, p) }
            text(c, label, 0.3f, ry + 0.012f, 10.5f, if (i == to) ink else dim, bold = i == to)
        }
        val go = ease(seg(0.1f, 0.45f))
        if (t < 0.7f) finger(c, lerp(0.5f, 0.45f, go), lerp(0.95f, top + to * 0.11f, go), pulse(0.5f))
        doneTick(c, seg(0.72f, 0.8f))
    }

    /** The keyboard as it is with the replies closed: the strip (from [strip]) and plain white keys. */
    private fun keys(c: Canvas, kbTop: Float) {
        val rows = listOf(10, 9, 7)
        rows.forEachIndexed { ri, n ->
            val y = kbTop + 0.09f + ri * 0.085f
            val w = 0.92f / 10f
            val x0 = 0.04f + (10 - n) * w / 2
            for (k in 0 until n) {
                p.color = Color.WHITE
                r.set(gx(x0 + k * w + 0.005f), gy(y), gx(x0 + (k + 1) * w - 0.005f), gy(y + 0.07f)); c.drawRoundRect(r, 4 * d, 4 * d, p)
            }
        }
        p.color = Color.WHITE; r.set(gx(0.26f), gy(kbTop + 0.345f), gx(0.74f), gy(kbTop + 0.41f)); c.drawRoundRect(r, 4 * d, 4 * d, p)
    }

    /** The Wingman mark as the strip draws it (keyboard ic_wingman): the Wink in its pink circle. */
    private fun keyMark(c: Canvas, xf: Float, yf: Float, radiusDp: Float) {
        val br = radiusDp * d
        bubbleMark.setBounds((gx(xf) - br).toInt(), (gy(yf) - br).toInt(), (gx(xf) + br).toInt(), (gy(yf) + br).toInt())
        bubbleMark.draw(c)
    }

    /** The strip's right end as it is now: the small Wingman key, then the mic (keyboard SuggestionStripView); [press] lights the key. */
    private fun stripKey(c: Canvas, kbTop: Float, press: Float) {
        val y = kbTop + 0.04f
        p.color = (Design.VIOLET and 0x00FFFFFF) or ((0x55 * press).toInt() shl 24)
        c.drawCircle(gx(0.8f), gy(y), 14 * d, p)
        keyMark(c, 0.8f, y, 10f)
        // the mic: a rounded capsule, its cradle and stand
        p.color = 0xFF4A4458.toInt()
        r.set(gx(0.92f) - 3.2f * d, gy(y) - 7 * d, gx(0.92f) + 3.2f * d, gy(y) + 2 * d); c.drawRoundRect(r, 3.2f * d, 3.2f * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d
        r.set(gx(0.92f) - 5.5f * d, gy(y) - 4 * d, gx(0.92f) + 5.5f * d, gy(y) + 5 * d); c.drawArc(r, 0f, 180f, false, p)
        c.drawLine(gx(0.92f), gy(y) + 5 * d, gx(0.92f), gy(y) + 8 * d, p); p.style = Paint.Style.FILL
    }

    /** The Wingman keyboard in a chat: tap the small Wingman icon above the keys, the replies take the keys' place, tap one, it's typed in. */
    private fun keyboardDemo(c: Canvas) {
        chatBubbles(c, 1f)
        val kbTop = 0.56f
        // message box
        p.color = 0xFFF5F4FA.toInt(); r.set(gx(0.05f), gy(kbTop - 0.085f), gx(0.95f), gy(kbTop - 0.02f)); c.drawRoundRect(r, 20 * d, 20 * d, p)
        val typed = seg(0.7f, 0.74f)
        if (typed > 0f) text(c, "done, gulab jamun pakka", 0.1f, kbTop - 0.042f, 8.5f, ink) else text(c, "Message", 0.1f, kbTop - 0.042f, 8.5f, dim)
        // keyboard area
        p.color = 0xFFE9E7F0.toInt(); c.drawRect(gx(0f), gy(kbTop), gx(1f), gy(1f), p)
        val open = ease(seg(0.26f, 0.34f)) * (1f - seg(0.74f, 0.8f))
        val press = pulse(0.22f)
        if (open < 0.5f) {
            // nothing typed yet: an empty strip, the Wingman icon at the right
            stripKey(c, kbTop, press)
            keys(c, kbTop)
        } else {
            velvetPanel(c, kbTop, listOf("done, gulab jamun pakka 🍮", "haan, dessert meri taraf se", "kitne log hain? utna laungi"),
                seg(0.6f, 0.66f), "warm, making a plan")
        }
        val toKey = ease(seg(0.06f, 0.2f))
        val toCard = ease(seg(0.44f, 0.58f))
        val fx = lerp(lerp(0.5f, 0.8f, toKey), 0.42f, toCard)
        val fy = lerp(lerp(0.95f, kbTop + 0.04f, toKey), kbTop + 0.165f, toCard)
        if (t < 0.72f) finger(c, fx, fy, maxOf(press, pulse(0.62f)))
    }

    /**
     * Type a note instead of the message ("politely say no, next sunday"), tap the Wingman key: Wingman reads it as an
     * instruction and writes the message (the panel says "From your note"); tap one and it replaces the note.
     */
    private fun noteDemo(c: Canvas) {
        chatBubbles(c, 1f)
        val kbTop = 0.56f
        val note = "politely say no, next sunday"
        val reply = "sorry didi, is baar mushkil hai 🙏 next Sunday?"
        p.color = 0xFFF5F4FA.toInt(); r.set(gx(0.05f), gy(kbTop - 0.085f), gx(0.95f), gy(kbTop - 0.02f)); c.drawRoundRect(r, 20 * d, 20 * d, p)
        val typing = seg(0.04f, 0.22f)
        val done = seg(0.7f, 0.74f)
        when {
            done > 0f -> text(c, reply, 0.1f, kbTop - 0.042f, 8f, ink)
            typing > 0f -> text(c, note.take((note.length * typing).toInt().coerceAtLeast(1)), 0.1f, kbTop - 0.042f, 8.5f, ink)
            else -> text(c, "Message", 0.1f, kbTop - 0.042f, 8.5f, dim)
        }
        p.color = 0xFFE9E7F0.toInt(); c.drawRect(gx(0f), gy(kbTop), gx(1f), gy(1f), p)
        val open = ease(seg(0.32f, 0.4f)) * (1f - seg(0.74f, 0.8f))
        val press = pulse(0.29f)
        if (open < 0.5f) {
            // typing: word suggestions, and the Wingman key on its own at the right
            listOf("sunday", "Sunday", "sundays").forEachIndexed { i, w -> text(c, w, 0.06f + i * 0.22f, kbTop + 0.05f, 8.5f, dim) }
            stripKey(c, kbTop, press)
            keys(c, kbTop)
        } else {
            velvetPanel(c, kbTop, listOf(reply, "is Sunday nahi ho payega, sorry", "next Sunday pakka, promise"),
                seg(0.6f, 0.66f), "From your note: a polite no")
        }
        val toKey = ease(seg(0.22f, 0.27f))
        val toCard = ease(seg(0.44f, 0.58f))
        val fx = lerp(lerp(0.55f, 0.8f, toKey), 0.42f, toCard)
        val fy = lerp(lerp(0.95f, kbTop + 0.04f, toKey), kbTop + 0.165f, toCard)
        if (t > 0.2f && t < 0.72f) finger(c, fx, fy, maxOf(press, pulse(0.62f)))
    }

    /**
     * The replies panel as the keyboard draws it (keyboard/.../wingman/WingmanPanel): velvet with a rani-pink ribbon, the
     * mood in marigold, tone pills, and three stacked reply cards with a gold send dot. [pick] lights the first card.
     */
    private fun velvetPanel(c: Canvas, top: Float, replies: List<String>, pick: Float, mood: String,
                            highlight: String? = null) {
        p.shader = LinearGradient(0f, gy(top), 0f, gy(1f), 0xFF34103F.toInt(), velvet, Shader.TileMode.CLAMP)
        c.drawRect(gx(0f), gy(top), gx(1f), gy(1f), p); p.shader = null
        p.color = Design.VIOLET; c.drawRect(gx(0f), gy(top), gx(1f), gy(top) + 2.5f * d, p)
        // the handle that pulls the panel taller
        p.color = 0x66FFFFFF; r.set(gx(0.45f), gy(top) + 6 * d, gx(0.55f), gy(top) + 8.5f * d); c.drawRoundRect(r, 2 * d, 2 * d, p)
        text(c, "✦  $mood", 0.05f, top + 0.04f, 7.5f, gold, bold = true)
        listOf("Best", "Friendly", "Funny").forEachIndexed { i, w ->
            val on = i == 0
            p.color = if (on) Design.VIOLET else replyCard
            r.set(gx(0.05f + i * 0.25f), gy(top + 0.058f), gx(0.27f + i * 0.25f), gy(top + 0.1f)); c.drawRoundRect(r, 12 * d, 12 * d, p)
            text(c, w, 0.16f + i * 0.25f, top + 0.087f, 7.5f, if (on) Color.WHITE else 0xFFD9BBD3.toInt(), bold = on, center = true)
        }
        replies.take(3).forEachIndexed { i, line ->
            val y = top + 0.115f + i * 0.1f
            p.color = if (i == 0) blend(replyCard, Design.VIOLET, 0.55f * pick) else replyCard
            r.set(gx(0.04f), gy(y), gx(0.96f), gy(y + 0.088f)); c.drawRoundRect(r, 10 * d, 10 * d, p)
            val tx = 0.08f; val ty = y + 0.053f
            text(c, line, tx, ty, 8.5f, 0xFFFFF3F8.toInt())
            // one word in marigold (the "About you" scene's rahi / raha)
            if (highlight != null && line.contains(highlight)) {
                val before = line.substring(0, line.indexOf(highlight))
                val x = gx(tx) + tp.measureText(before)
                tp.color = gold; tp.isFakeBoldText = true; c.drawText(highlight, x, gy(ty), tp); tp.isFakeBoldText = false
            }
            p.color = gold; c.drawCircle(gx(0.89f), gy(y + 0.044f), 7 * d, p)
            p.color = velvet; c.drawCircle(gx(0.89f) + 1 * d, gy(y + 0.044f), 2.2f * d, p)
        }
    }

    /** "Are you 18 or older?": a calm 18+ seal over the chat. */
    private fun age(c: Canvas) {
        chatBubbles(c, 1f)
        val s = ease(seg(0.08f, 0.28f))
        p.color = (Design.VIOLET and 0x00FFFFFF) or ((235 * s).toInt() shl 24)
        c.drawCircle(gx(0.5f), gy(0.66f), pw * 0.2f * (0.85f + 0.15f * s), p)
        if (s > 0.6f) text(c, "18+", 0.5f, 0.685f, 22f, Color.WHITE, bold = true, center = true)
        if (s > 0.9f) text(c, "For adults", 0.5f, 0.86f, 9.5f, ink, bold = true, center = true)
    }

    /** "How should replies talk about you?": the same reply in her words, then his: rahi / raha flips in marigold. */
    private fun writeAs(c: Canvas) {
        header(c, "Riya didi")
        p.color = 0xFFF0EFF5.toInt(); r.set(gx(0.06f), gy(0.2f), gx(0.72f), gy(0.275f)); c.drawRoundRect(r, 10 * d, 10 * d, p)
        text(c, "Sunday lunch pe aa rahe ho?", 0.09f, 0.248f, 8.5f, ink)
        val woman = t < 0.5f
        // which one: two pills, the chosen one in pink
        listOf("Woman", "Man").forEachIndexed { i, w ->
            val on = (i == 0) == woman
            p.color = if (on) Design.VIOLET else 0xFFF0EFF5.toInt()
            r.set(gx(0.2f + i * 0.31f), gy(0.34f), gx(0.49f + i * 0.31f), gy(0.4f)); c.drawRoundRect(r, 14 * d, 14 * d, p)
            text(c, w, 0.345f + i * 0.31f, 0.38f, 9f, if (on) Color.WHITE else ink, bold = on, center = true)
        }
        val word = if (woman) "rahi" else "raha"
        val word2 = if (woman) "laungi" else "launga"
        velvetPanel(c, 0.5f, listOf("haan, main aa $word hu!", "pakka, dessert bhi $word2", "aa $word hu, kitne baje?"),
            0f, "warm, making a plan", highlight = word)
    }
}
