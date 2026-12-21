package com.wingman.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.wingman.app.assist.WingmanAssistService

/**
 * Before Android's "Digital assistant app" screen: what to tap there, shown on a moving picture of that screen.
 * Apps can't open the list where Wingman is picked (that needs a system-only permission), so Settings opens one step
 * before it, with Google in the top row, and people didn't know to tap that row. Coming back, the screen says whether it
 * worked: "Done" (and closes), or what to try again.
 */
class AssistantGuideActivity : AppCompatActivity() {

    private lateinit var title: TextView
    private lateinit var result: TextView
    private lateinit var open: Button
    private lateinit var mock: AssistMockView
    private var wentToSettings = false
    // The assistant page itself, or Settings > Default apps (vivo); a try that didn't work offers the other one
    private var viaApps = WingmanAssistService.viaDefaultApps
    private lateinit var intro: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = column()
        setScrollContent(col, back = true)
        title = col.h1(if (Perms.assistantLost(this)) "Let Wingman read chats again" else "Make Wingman your assistant")
        intro = col.body(introText())
        mock = AssistMockView(this)
        col.addView(mock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(300)).apply { topMargin = dp(20) })
        // the drawing shows Google being swapped for Wingman, not the None-first way
        if (Perms.assistantLost(this)) mock.visibility = View.GONE

        val why = col.card(20)
        fun line(mark: String, text: String) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(TextView(context).apply { this.text = mark; textSize = Design.T_BODY; setTextColor(Design.pinkText(context)); typeface = Design.font(700) },
                LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(Design.body(context, text, Design.T_SMALL).apply { setTextColor(Design.text(context)) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        why.addView(line("✓", "Wingman reads the chat only when you tap the Wingman icon"), why.lp())
        why.addView(line("✓", "No more copying their message first"), why.lp(10))
        why.addView(line("↺", "Holding home or power stops opening Google. You can switch back anytime."), why.lp(10))

        result = col.status().apply { visibility = View.GONE; typeface = Design.font(600) }
        open = Design.primaryButton(this, "Open settings") { go() }.also { col.addView(it, col.lp(20)) }
        col.addView(Design.ghostButton(this, "I'll copy messages instead") { finish() }, col.lp(4))
    }

    private fun go() {
        wentToSettings = true
        Perms.openAssistant(this, viaApps)
    }

    override fun onResume() {
        super.onResume()
        mock.start()
        if (Perms.justLeftForSettings()) return
        SetupGuideActivity.close()
        if (!wentToSettings) {
            if (WingmanAssistService.isAssistant(this)) done()
            return
        }
        if (WingmanAssistService.isAssistant(this)) done()
        else {
            // the other way in: some phones' assistant page has a row that does nothing
            wentToSettings = false
            val lost = Perms.assistantLost(this)
            if (!lost) viaApps = !viaApps
            mock.viaApps = viaApps; intro.text = introText()
            mock.visibility = if (lost) View.GONE else View.VISIBLE
            result.text = if (lost) "Not on yet. Choose None first, then choose Wingman." else "Not set yet. “Try again” opens it another way."
            result.setTextColor(Design.dangerText(this)); result.visibility = View.VISIBLE
            open.text = "Try again"
        }
    }

    private fun introText() = if (Perms.assistantLost(this)) "Your phone switches this off when it restarts. To turn it back on, tap the top row, choose None, then choose Wingman and tap OK. Choosing None first matters."
        else if (viaApps) "Your phone opens Default apps. Tap “Digital assistant app”, then choose Wingman. If you see a Google row first, tap that too."
        else "Your phone opens the right page" + (if (SetupGuideActivity.supported(this)) ", with a small guide on top" else "") + ". Tap the top row, “Default digital assistant app” (it says Google), then choose Wingman."

    override fun onPause() { super.onPause(); mock.stop() }

    private fun done() {
        title.text = "Done. Wingman can read the chat"
        result.text = "Now just tap the Wingman icon in any chat."
        result.setTextColor(Design.goodText(this)); result.visibility = View.VISIBLE
        open.visibility = View.GONE
        title.postDelayed({ if (!isFinishing) finish() }, 1800)
    }
}

/**
 * A drawn copy of Android's assistant settings, looping: the "Default digital assistant app / Google" row pulses with a
 * "1", then the list opens with Wingman ringed and a "2". Drawn, not a screenshot, so it follows light and dark.
 */
class AssistMockView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f                       // 0..1 over one loop
    private var anim: ValueAnimator? = null
    var viaApps = WingmanAssistService.viaDefaultApps        // page 1 shows Settings > Default apps instead
    private val dark = Design.isDark(ctx)
    private val screen = if (dark) 0xFF1E1A22.toInt() else 0xFFF6F2F8.toInt()
    private val card = if (dark) 0xFF2A2430.toInt() else 0xFFFFFFFF.toInt()
    private val ink = if (dark) 0xFFECE6F0.toInt() else 0xFF1F1A24.toInt()
    private val dim = if (dark) 0xFFA79FB0.toInt() else 0xFF6E6676.toInt()
    private val rani = 0xFFDB0A70.toInt()

    fun start() {
        if (anim != null) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 6000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }
    fun stop() { anim?.cancel(); anim = null }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false) {
        p.style = Paint.Style.FILL; p.color = color; p.textSize = dp(size)
        p.typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        c.drawText(s, x, y, p)
    }

    private fun badge(c: Canvas, n: String, cx: Float, cy: Float) {
        p.style = Paint.Style.FILL; p.color = rani; c.drawCircle(cx, cy, dp(13f), p)
        p.color = 0xFFFFFFFF.toInt(); p.textSize = dp(14f); p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
        c.drawText(n, cx, cy + dp(5f), p); p.textAlign = Paint.Align.LEFT
    }

    private fun ring(c: Canvas, r: RectF, pulse: Float) {
        p.style = Paint.Style.STROKE; p.color = rani; p.strokeWidth = dp(2.5f)
        c.drawRoundRect(r, dp(14f), dp(14f), p)
        p.alpha = (110 * (1 - pulse)).toInt(); p.strokeWidth = dp(2f)
        val g = dp(8f) * pulse
        c.drawRoundRect(RectF(r.left - g, r.top - g, r.right + g, r.bottom + g), dp(14f) + g, dp(14f) + g, p)
        p.alpha = 255
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val frame = RectF(dp(8f), dp(4f), w - dp(8f), h - dp(4f))
        p.style = Paint.Style.FILL; p.color = screen; c.drawRoundRect(frame, dp(22f), dp(22f), p)
        val x0 = frame.left + dp(20f)
        val pulse = (t * 4f) % 1f
        if (t < 0.5f && viaApps) {
            // page 1 on vivo/iQOO: Settings > Default apps, "Digital assistant app" ringed
            text(c, "Default apps", x0, frame.top + dp(40f), 20f, ink)
            val box = RectF(frame.left + dp(12f), frame.top + dp(58f), frame.right - dp(12f), frame.top + dp(258f))
            p.style = Paint.Style.FILL; p.color = card; c.drawRoundRect(box, dp(14f), dp(14f), p)
            val rows = listOf("Browser app" to "Chrome", "Digital assistant app" to "Google", "Home app" to "System launcher", "Phone app" to "Phone")
            rows.forEachIndexed { i, (label, value) ->
                val r = RectF(box.left, box.top + dp(i * 50f), box.right, box.top + dp(i * 50f + 50f))
                text(c, label, r.left + dp(16f), r.centerY() - dp(2f), 15f, if (i == 1) ink else dim, i == 1)
                text(c, value, r.left + dp(16f), r.centerY() + dp(16f), 12f, dim)
                text(c, "›", r.right - dp(26f), r.centerY() + dp(6f), 18f, dim)
                if (i == 1) { ring(c, r, pulse); badge(c, "1", r.right - dp(4f), r.top) }
            }
            text(c, "Tap Digital assistant app", x0, frame.bottom - dp(20f), 14f, rani, true)
        } else if (t < 0.5f) {
            // page 1: Digital assistant app, drawn like the real screen: the top row (Google) sits in the same card as the
            // switches, with no arrow, so it doesn't look tappable. A finger taps it.
            text(c, "Digital assistant app", x0, frame.top + dp(40f), 20f, ink)
            val box = RectF(frame.left + dp(12f), frame.top + dp(58f), frame.right - dp(12f), frame.top + dp(252f))
            p.style = Paint.Style.FILL; p.color = card; c.drawRoundRect(box, dp(14f), dp(14f), p)
            val row = RectF(box.left, box.top, box.right, box.top + dp(58f))
            p.color = 0xFF4285F4.toInt(); c.drawCircle(row.left + dp(26f), row.centerY(), dp(11f), p)
            text(c, "G", row.left + dp(21f), row.centerY() + dp(5f), 13f, 0xFFFFFFFF.toInt(), true)
            text(c, "Default digital assistant app", row.left + dp(48f), row.centerY() - dp(3f), 15f, ink)
            text(c, "Google", row.left + dp(48f), row.centerY() + dp(16f), 13f, dim)
            listOf("Use text from screen" to true, "Use screenshot" to true, "Flash screen" to false).forEachIndexed { i, (label, on) ->
                val y = row.bottom + dp(i * 45f)
                p.style = Paint.Style.FILL; p.color = dim; p.alpha = 40; c.drawRect(box.left + dp(16f), y, box.right - dp(16f), y + dp(1f), p); p.alpha = 255
                text(c, label, box.left + dp(16f), y + dp(27f), 14f, dim)
                val tr = RectF(box.right - dp(58f), y + dp(14f), box.right - dp(20f), y + dp(32f))
                p.color = if (on) 0xFF8AB4F8.toInt() else dim; p.alpha = if (on) 160 else 70; c.drawRoundRect(tr, dp(9f), dp(9f), p); p.alpha = 255
                p.color = if (on) 0xFF1A73E8.toInt() else card
                c.drawCircle(if (on) tr.right - dp(9f) else tr.left + dp(9f), tr.centerY(), dp(7f), p)
            }
            ring(c, row, pulse)
            badge(c, "1", row.right - dp(4f), row.top)
            // the finger: comes in, taps the row (a ripple), and rests there
            val fin = ((t - 0.06f) / 0.14f).coerceIn(0f, 1f)
            if (fin > 0f) {
                val fx = row.right - dp(44f); val fy = row.centerY() + dp(6f) + dp(70f) * (1f - fin)
                val tap = ((t - 0.22f) / 0.12f).coerceIn(0f, 1f)
                if (tap > 0f && tap < 1f) { p.style = Paint.Style.FILL; p.color = rani; p.alpha = (90 * (1f - tap)).toInt(); c.drawCircle(fx, fy, dp(10f + 26f * tap), p); p.alpha = 255 }
                p.style = Paint.Style.FILL; p.color = 0x55000000; c.drawCircle(fx, fy, dp(15f), p)
                p.style = Paint.Style.STROKE; p.strokeWidth = dp(2f); p.color = 0xFFFFFFFF.toInt(); c.drawCircle(fx, fy, dp(15f), p)
            }
            text(c, "Tap here, even though it looks like a title", x0, frame.bottom - dp(20f), 14f, rani, true)
        } else {
            // page 2: the list
            text(c, "Default digital assistant app", x0, frame.top + dp(40f), 18f, ink)
            val names = listOf("None", "Google", "Wingman")
            names.forEachIndexed { i, name ->
                val top = frame.top + dp(62f + i * 56f)
                val row = RectF(frame.left + dp(12f), top, frame.right - dp(12f), top + dp(48f))
                p.style = Paint.Style.FILL; p.color = card; c.drawRoundRect(row, dp(14f), dp(14f), p)
                val picked = if (t > 0.75f) i == 2 else i == 1
                p.style = Paint.Style.STROKE; p.strokeWidth = dp(2f); p.color = if (picked) rani else dim
                c.drawCircle(row.left + dp(24f), row.centerY(), dp(9f), p)
                if (picked) { p.style = Paint.Style.FILL; c.drawCircle(row.left + dp(24f), row.centerY(), dp(4.5f), p) }
                text(c, name, row.left + dp(48f), row.centerY() + dp(6f), 16f, ink, i == 2)
                if (i == 2) { ring(c, row, pulse); badge(c, "2", row.right - dp(4f), row.top) }
            }
            text(c, "Choose Wingman, then OK", x0, frame.bottom - dp(20f), 14f, rani, true)
        }
    }
}
