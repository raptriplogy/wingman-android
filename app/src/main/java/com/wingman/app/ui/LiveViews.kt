package com.wingman.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.TextView
import com.wingman.app.away.AwayLive
import kotlin.math.PI
import kotlin.math.sin

/*
 * Small live pieces for the auto-reply log screens. Their motion is worked out from the clock, not from when the view was
 * made, so the screens can redraw whenever something changes without the dots or the typing jumping back to the start.
 */

/** Three dots that bob one after another: "Wingman is thinking". */
class TypingDots(ctx: Context, private val color: Int, private val dotDp: Int = 7) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@TypingDots.color }
    private val d = dotDp * resources.displayMetrics.density

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((d * 5.4f).toInt(), (d * 2.4f).toInt())

    override fun onDraw(c: Canvas) {
        val t = SystemClock.uptimeMillis() % 1200 / 1200.0
        for (i in 0 until 3) {
            val phase = ((t - i * 0.16) * 2 * PI)
            val lift = (sin(phase).coerceAtLeast(0.0) * d * 0.55).toFloat()
            paint.alpha = (140 + 115 * sin(phase).coerceAtLeast(0.0)).toInt()
            c.drawCircle(d * 0.6f + i * d * 2.1f, height - d * 0.75f - lift, d / 2f, paint)
        }
        postInvalidateOnAnimation()
    }
}

/** Text that types itself out over [AwayLive.Stage.Typing]'s time window, with a blinking caret while it types. */
class TypewriterText(ctx: Context) : TextView(ctx) {
    private var full = ""
    private var startedAt = 0L
    private var duration = 1L
    private var shown = -1
    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val frac = ((now - startedAt).toFloat() / duration).coerceIn(0f, 1f)
            val n = (full.length * frac).toInt()
            val caretOn = frac < 1f && (SystemClock.uptimeMillis() / 400) % 2 == 0L
            val key = n * 2 + if (caretOn) 1 else 0
            if (key != shown) { shown = key; text = full.take(n) + if (frac < 1f) (if (caretOn) "▍" else " ") else "" }
            if (frac < 1f) postOnAnimation(this)
        }
    }

    fun play(s: AwayLive.Stage.Typing) {
        if (s.text == full && s.startedAt == startedAt) return
        full = s.text; startedAt = s.startedAt; duration = s.durationMs.coerceAtLeast(1); shown = -1
        removeCallbacks(tick); post(tick)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (full.isNotEmpty()) post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
}

/** A round pink avatar with the contact's first letter. */
fun Context.avatar(name: String, sizeDp: Int): TextView = TextView(this).apply {
    val first = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    text = first; gravity = Gravity.CENTER; setTextColor(Design.onAccent(this@avatar))
    textSize = sizeDp * 0.42f; typeface = Design.font(600)
    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Design.VIOLET) }
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

/** "4:12 pm" today, "Yesterday", or "12 Nov". */
fun shortWhen(ctx: Context, t: Long): String = when {
    DateUtils.isToday(t) -> DateFormat.getTimeFormat(ctx).format(t)
    DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> DateFormat.format("d MMM", t).toString()
}

/** "Today", "Yesterday", or "Tue, 12 Nov": the day line between messages. */
fun dayLabel(t: Long): String = when {
    DateUtils.isToday(t) -> "Today"
    DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> DateFormat.format("EEE, d MMM", t).toString()
}

/** What the live stage says in a sentence: "Replying in 12s", "Thinking", "Typing". */
fun liveWords(s: AwayLive.Stage): String = when (s) {
    is AwayLive.Stage.Waiting -> {
        val left = ((s.until - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0)
        if (left > 0) "Replying in ${left}s" else "Reading the chat"
    }
    AwayLive.Stage.Thinking -> "Thinking"
    is AwayLive.Stage.Typing -> "Typing"
}
