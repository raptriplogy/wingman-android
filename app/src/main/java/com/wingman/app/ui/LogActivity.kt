package com.wingman.app.ui

import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.wingman.app.away.AwayLive
import com.wingman.app.away.AwayLiveDemo
import com.wingman.app.away.AwayLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * Auto-reply's log, one row per person, like a chat list: who, which app, the last thing that happened, and live
 * "Thinking…" / "Typing…" / "Replying in 12s" while Wingman works on their chat. Tapping a person opens [ChatLogActivity].
 * Redraws by itself whenever the log or the live state changes.
 */
class LogActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout
    private lateinit var clear: Button

    private data class Person(val app: String, val contact: String, val last: AwayLog.Entry?, val sent: Int, val live: AwayLive.Live?) {
        val time get() = maxOf(last?.time ?: 0L, live?.since ?: 0L)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AwayLiveDemo.maybeStart(this)
        val col = column()
        setScrollContent(col, back = true)
        col.h1("What it replied")
        col.note("Updates live as Wingman reads, thinks and types. Tap a person to see the whole chat.")
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list, col.lp(16))
        clear = col.button("Clear this list") {
            confirm("Clear the list?", "This removes everything auto-reply has logged. It doesn't touch your chats.", "Clear") { AwayLog.clear() }
        }
        (clear.layoutParams as LinearLayout.LayoutParams).topMargin = dp(20)

        // Redraw on every log entry or live change, and once a second while a countdown is showing.
        val seconds = flow { while (true) { emit(System.currentTimeMillis() / 1000); delay(1000) } }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var lastKey: Any? = null
                combine(AwayLog.changes, AwayLive.state, seconds) { v, live, sec ->
                    val counting = live.values.any { it.stage is AwayLive.Stage.Waiting }
                    Triple(v, live, if (counting) sec else 0L)
                }.collect { k -> if (k != lastKey) { lastKey = k; render(k.second) } }
            }
        }
    }

    private fun people(live: Map<String, AwayLive.Live>): List<Person> {
        val entries = AwayLog.all() // newest first
        val byKey = LinkedHashMap<String, MutableList<AwayLog.Entry>>()
        entries.forEach { byKey.getOrPut(AwayLive.key(it.app, it.contact)) { mutableListOf() }.add(it) }
        val out = byKey.map { (k, es) ->
            Person(es[0].app, es[0].contact, es[0], es.count { it.status.startsWith("sent") || it.status.startsWith("urgent") }, live[k])
        }.toMutableList()
        live.forEach { (k, l) -> if (k !in byKey) out.add(Person(l.app, l.contact, null, 0, l)) }
        return out.sortedWith(compareByDescending<Person> { it.live != null }.thenByDescending { it.time })
    }

    private fun render(live: Map<String, AwayLive.Live>) {
        list.removeAllViews()
        val ps = people(live)
        clear.visibility = if (ps.isEmpty()) View.GONE else View.VISIBLE
        if (ps.isEmpty()) {
            val card = list.card(0)
            card.addView(TypingDots(this, Design.outlineStrong(this)), LinearLayout.LayoutParams(-2, -2))
            card.addView(Design.title(this, "Nothing yet", Design.T_TITLE), card.lp(12))
            card.addView(Design.body(this, "When a message comes in and auto-reply is on, you'll see Wingman think and type here, live."), card.lp(4))
            return
        }
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.cardBackground(context)
            clipToOutline = true
        }
        list.addView(group, list.lp(0))
        ps.forEachIndexed { i, p ->
            if (i > 0) group.addView(View(this).apply { setBackgroundColor(Design.outline(context)) },
                LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(80) })
            group.addView(row(p))
        }
    }

    private fun row(p: Person): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14)); minimumHeight = dp(76)
            background = Design.pressable(context, null, 0f)
            isClickable = true; isFocusable = true
            setOnClickListener { startActivity(Intent(context, ChatLogActivity::class.java).putExtra("app", p.app).putExtra("contact", p.contact)) }
        }
        val av = FrameLayoutCompat(this)
        av.addView(avatar(p.contact, 48), android.widget.FrameLayout.LayoutParams(dp(48), dp(48)))
        if (p.live != null) av.addView(View(this).apply {
            background = Design.rounded(Design.GREEN, dp(7).toFloat(), Design.surface(context), dp(2))
        }, android.widget.FrameLayout.LayoutParams(dp(14), dp(14), Gravity.END or Gravity.BOTTOM))
        row.addView(av, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(16) })

        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply {
            text = p.contact; textSize = Design.T_BODY; typeface = Design.font(600); setTextColor(Design.text(context))
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(this).apply {
            text = shortWhen(context, p.time); textSize = 12f
            setTextColor(if (p.live != null) Design.pinkText(context) else Design.textDim(context))
            typeface = Design.font(if (p.live != null) 600 else 400)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        mid.addView(top)

        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val live = p.live
        if (live != null) {
            val words = TextView(this).apply {
                textSize = Design.T_SMALL; typeface = Design.font(600); setTextColor(Design.pinkText(context))
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }
            when (val s = live.stage) {
                is AwayLive.Stage.Typing -> {
                    words.text = "Typing: "
                    line.addView(words, LinearLayout.LayoutParams(-2, -2))
                    line.addView(TypewriterText(this).apply {
                        textSize = Design.T_SMALL; setTextColor(Design.text(context)); maxLines = 1; ellipsize = TextUtils.TruncateAt.START
                        play(s)
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
                else -> {
                    words.text = liveWords(s)
                    line.addView(words, LinearLayout.LayoutParams(-2, -2))
                    if (s is AwayLive.Stage.Thinking) line.addView(TypingDots(this, Design.pinkText(this), 5),
                        LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
                    else line.addView(TextView(this).apply {
                        text = "  ·  “${live.incoming}”"; textSize = Design.T_SMALL; setTextColor(Design.textDim(context))
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
            }
        } else {
            val e = p.last!!
            line.addView(TextView(this).apply {
                text = preview(e); textSize = Design.T_SMALL; setTextColor(Design.textDim(context))
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        mid.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        mid.addView(TextView(this).apply {
            text = p.app + if (p.sent > 0) "  ·  ${p.sent} sent" else ""
            textSize = 12f; setTextColor(Design.textDim(context))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        row.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        row.contentDescription = "${p.contact}, ${p.app}. " + (live?.let { liveWords(it.stage) } ?: p.last?.let { preview(it) }.orEmpty())
        return row
    }

    private fun preview(e: AwayLog.Entry): String = when {
        e.status.startsWith("sent") || e.status.startsWith("urgent") -> "✓ " + e.reply.replace('\n', ' ')
        e.status.startsWith("test") -> "Practice: " + e.reply.replace('\n', ' ')
        e.status.startsWith("skipped") -> "Didn't reply" + (e.reply.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
        e.status.startsWith("limited") -> "Paused: reply limit reached"
        else -> "Couldn't send" + (e.reply.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
    }
}

/** A FrameLayout, named so the row code reads clearly. */
private class FrameLayoutCompat(ctx: android.content.Context) : android.widget.FrameLayout(ctx)
