package com.wingman.app.ui

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.wingman.app.away.AwayLive
import com.wingman.app.away.AwayLog
import com.wingman.app.core.ReplyEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * One person's auto-reply history as a chat: what they wrote on the left, what Wingman sent for you on the right, and
 * small notes in the middle when it chose not to reply. While Wingman is working on their chat, the new message shows at
 * once and Wingman's side thinks (bouncing dots) and then types the reply out, live. Opened from [LogActivity].
 */
class ChatLogActivity : AppCompatActivity() {

    private lateinit var app: String
    private lateinit var contact: String
    private lateinit var scroll: ScrollView
    private lateinit var thread: LinearLayout
    private lateinit var liveBox: LinearLayout
    private lateinit var status: TextView
    private var lastCount = -1
    private var typer: TypewriterText? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = intent.getStringExtra("app").orEmpty()
        contact = intent.getStringExtra("contact").orEmpty()

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Design.bg(context)) }
        root.addView(header(), LinearLayout.LayoutParams(-1, dp(64)))
        root.addView(View(this).apply { setBackgroundColor(Design.outline(context)) }, LinearLayout.LayoutParams(-1, 1))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(24)) }
        thread = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        liveBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(thread); body.addView(liveBox)
        scroll = ScrollView(this).apply { addView(body); isVerticalScrollBarEnabled = false; clipToPadding = false }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }

        val seconds = flow { while (true) { emit(System.currentTimeMillis() / 1000); delay(1000) } }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(AwayLog.changes, AwayLive.state, seconds) { v, live, _ -> v to live[AwayLive.key(app, contact)] }
                    .collect { (v, live) -> render(v, live) }
            }
        }
    }

    private fun header(): View {
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, dp(16), 0) }
        bar.addView(ImageView(this).apply {
            setImageDrawable(IconDrawable(context, Icon.BACK, Design.text(context)))
            scaleType = ImageView.ScaleType.CENTER; contentDescription = "Back"
            background = Design.pressable(context, null, dp(24).toFloat())
            isClickable = true; isFocusable = true
            setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        bar.addView(avatar(contact, 40), LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4); marginEnd = dp(12) })
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        names.addView(TextView(this).apply {
            text = contact; textSize = 17f; typeface = Design.font(600); setTextColor(Design.text(context))
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        status = TextView(this).apply { textSize = 13f; setTextColor(Design.textDim(context)); maxLines = 1 }
        names.addView(status)
        bar.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        return bar
    }

    private fun render(version: Int, live: AwayLive.Live?) {
        // Header line: WhatsApp-style "Wingman is typing…" while it works
        status.text = if (live == null) "$app · auto-reply" else when (live.stage) {
            AwayLive.Stage.Thinking -> "Wingman is thinking…"
            is AwayLive.Stage.Typing -> "Wingman is typing…"
            is AwayLive.Stage.Waiting -> liveWords(live.stage) + "…"
        }
        status.setTextColor(if (live == null) Design.textDim(this) else Design.pinkText(this))

        val atBottom = !scroll.canScrollVertically(1)
        val entries = AwayLog.all().filter { it.app == app && it.contact == contact }.reversed() // oldest first
        if (entries.size != lastCount) {
            lastCount = entries.size
            thread.removeAllViews()
            if (entries.isEmpty() && live == null) note(thread, "Nothing here yet.")
            var lastDay = ""
            entries.forEach { e ->
                val day = dayLabel(e.time)
                if (day != lastDay) { lastDay = day; dayLine(thread, day) }
                bubble(thread, e.incoming, mine = false, caption = null)
                when {
                    e.status.startsWith("sent") || e.status.startsWith("urgent") -> {
                        val parts = ReplyEngine.messages(e.reply).ifEmpty { listOf(e.reply) }
                        parts.forEachIndexed { i, p ->
                            bubble(thread, p, mine = true, caption = if (i == parts.lastIndex) "Sent by Wingman · ${shortWhen(this, e.time)}" else null)
                        }
                        if (e.status.startsWith("urgent")) note(thread, "Flagged as urgent, so you got an alert")
                    }
                    e.status.startsWith("test") -> bubble(thread, e.reply, mine = true, caption = "Practice mode: not sent", practice = true)
                    e.status.startsWith("skipped") -> note(thread, "Didn't reply" + (e.reply.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
                    e.status.startsWith("limited") -> note(thread, "Paused: reply limit reached")
                    else -> note(thread, "Couldn't send" + (e.reply.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""), bad = true)
                }
            }
        }
        renderLive(live)
        if (atBottom || live != null) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private var liveKey: Any? = null

    private fun renderLive(live: AwayLive.Live?) {
        val key = live?.let { Triple(it.token, it.stage::class, (it.stage as? AwayLive.Stage.Typing)?.startedAt) }
        if (live != null && key == liveKey) {
            // Same stage: only the countdown text changes
            (liveBox.findViewWithTag<TextView>("count"))?.text = liveWords(live.stage)
            return
        }
        liveKey = key
        liveBox.removeAllViews(); typer = null
        if (live == null) return
        // The message being answered, shown at once (it reaches the saved log only when Wingman is done)
        if (dayLabel(live.since) != (lastDayInThread() ?: "")) dayLine(liveBox, dayLabel(live.since))
        bubble(liveBox, live.incoming, mine = false, caption = null)
        when (val s = live.stage) {
            is AwayLive.Stage.Waiting -> note(liveBox, liveWords(s), tag = "count")
            AwayLive.Stage.Thinking -> {
                val b = bubbleShell(liveBox, mine = true)
                b.addView(TypingDots(this, Design.onAccent(this)), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4); bottomMargin = dp(4) })
                caption(liveBox, "Wingman is thinking…", mine = true)
            }
            is AwayLive.Stage.Typing -> {
                s.sent.forEach { bubble(liveBox, it, mine = true, caption = null) }
                val b = bubbleShell(liveBox, mine = true)
                typer = TypewriterText(this).apply { textSize = 16f; setTextColor(Design.onAccent(this@ChatLogActivity)); setLineSpacing(0f, 1.2f); play(s) }
                b.addView(typer)
                caption(liveBox, "Wingman is typing…", mine = true)
            }
        }
    }

    private fun lastDayInThread(): String? {
        val e = AwayLog.all().firstOrNull { it.app == app && it.contact == contact } ?: return null
        return dayLabel(e.time)
    }

    // ---------------------------------------------------------------------------------------------- pieces

    private fun bubbleShell(into: LinearLayout, mine: Boolean, practice: Boolean = false): LinearLayout {
        val r = dp(20).toFloat(); val s = dp(6).toFloat()
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadii = if (mine) floatArrayOf(r, r, r, r, s, s, r, r) else floatArrayOf(r, r, r, r, r, r, s, s)
                when {
                    practice -> { setColor(Design.tint(context)); setStroke(dp(1), Design.pinkText(context), dp(5).toFloat(), dp(4).toFloat()) }
                    mine -> colors = intArrayOf(Design.VIOLET, 0xFFE8338A.toInt()).also { orientation = GradientDrawable.Orientation.TL_BR }
                    else -> { setColor(Design.surface(context)); setStroke(dp(1), Design.outline(context)) }
                }
            }
        }
        into.addView(shell, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (mine) Gravity.END else Gravity.START
            topMargin = dp(6)
            if (mine) marginStart = dp(56) else marginEnd = dp(56)
        })
        return shell
    }

    private fun bubble(into: LinearLayout, text: String, mine: Boolean, caption: String?, practice: Boolean = false) {
        val b = bubbleShell(into, mine, practice)
        b.addView(TextView(this).apply {
            this.text = text; textSize = 16f; setLineSpacing(0f, 1.2f)
            setTextColor(if (mine && !practice) Design.onAccent(context) else Design.text(context))
        })
        if (caption != null) caption(into, caption, mine)
    }

    private fun caption(into: LinearLayout, text: String, mine: Boolean) {
        into.addView(TextView(this).apply { this.text = text; textSize = 12f; setTextColor(Design.textDim(context)) },
            LinearLayout.LayoutParams(-2, -2).apply { gravity = if (mine) Gravity.END else Gravity.START; topMargin = dp(4); marginEnd = dp(4) })
    }

    private fun note(into: LinearLayout, text: String, bad: Boolean = false, tag: String? = null) {
        into.addView(TextView(this).apply {
            this.text = text; textSize = 13f; gravity = Gravity.CENTER
            setTextColor(if (bad) Design.dangerText(context) else Design.textDim(context))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = Design.rounded(Design.tint(context), dp(Design.radius(14)).toFloat())
            this.tag = tag
        }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(10); bottomMargin = dp(2) })
    }

    private fun dayLine(into: LinearLayout, text: String) {
        into.addView(TextView(this).apply {
            this.text = text; textSize = 12f; typeface = Design.font(600); setTextColor(Design.textDim(context)); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(4) })
    }
}
