package com.wingman.app.ui

import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch
import com.wingman.app.core.Prefs

/**
 * The Auto-reply tab: one switch (it comes with the paid plans), then, only while it's on, what it is doing right now
 * and how it should reply. The fine-tuning lives one tap away in [AwayOptionsActivity].
 */
class AwayPage(private val a: HomeActivity) {

    val content: LinearLayout = a.column()

    private val switch: MaterialSwitch
    private val switchState: TextView
    private val locked: LinearLayout
    private val details: LinearLayout
    private val liveCard: LinearLayout
    private val liveDot: View
    private val liveTitle: TextView
    private val liveNote: TextView
    private val liveBackground: View
    private val accessCard: LinearLayout
    private val modeTiles = mutableMapOf<String, LinearLayout>()
    private val notes: EditText
    private val practice: MaterialSwitch
    private var binding = false

    init {
        val c = content
        c.h1("Auto-reply")
        c.body("Messages you don't open on WhatsApp, Telegram and SMS get answered for you.")

        // ------------------------------------------------------------ the switch
        val main = c.card(20)
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        words.addView(Design.title(a, "Auto-reply for me", 20f))
        switchState = Design.body(a, "", 15f).also { words.addView(it, words.lp(2)) }
        head.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        switch = MaterialSwitch(a).apply {
            isChecked = Prefs.awayEnabled
            contentDescription = "Auto-reply for me"
            setOnCheckedChangeListener { _, on -> if (!binding) onSwitch(on) }
        }
        head.addView(switch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = a.dp(12) })
        main.addView(head, main.lp())

        // Not on a plan that includes it: say so, with the way to the plans.
        locked = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        main.addView(locked, main.lp(16))
        val lockLine = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Design.rounded(Design.tint(a), a.dp(Design.radius(14)).toFloat())
            setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
        }
        lockLine.addView(ImageView(a).apply { setImageDrawable(IconDrawable(a, Icon.LOCK, Design.pinkText(a), 22)) },
            LinearLayout.LayoutParams(a.dp(22), a.dp(22)).apply { marginEnd = a.dp(10) })
        lockLine.addView(TextView(a).apply {
            text = "Sign in to Wingman to use auto-reply. It's free."
            textSize = 15f; setTextColor(Design.text(a)); setLineSpacing(0f, 1.2f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        locked.addView(lockLine, locked.lp())
        locked.bigButton("Sign in") { a.startActivity(Intent(a, HomeActivity::class.java)) }

        // ------------------------------------------------------------ while it's on
        details = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        c.addView(details, c.lp())

        // what it is doing right now
        val live = details.card()
        liveCard = live
        val liveHead = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        liveDot = View(a)
        liveHead.addView(liveDot, LinearLayout.LayoutParams(a.dp(10), a.dp(10)).apply { marginEnd = a.dp(10) })
        liveTitle = TextView(a).apply { textSize = Design.T_BODY; typeface = Design.font(600); setTextColor(Design.text(a)) }
        liveHead.addView(liveTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        live.addView(liveHead, live.lp())
        liveNote = Design.body(a, "", 15f).also { live.addView(it, live.lp(6)) }
        liveBackground = Design.tonalButton(a, "Allow in background") { a.askBatteryExemption() }.also { live.addView(it, live.lp(14)) }

        // message access still missing
        accessCard = details.notice("One more permission", "Wingman needs to see your message notifications. Tap below → Wingman → Allow.")
        accessCard.addView(Design.primaryButton(a, "Allow message access") { a.openMessageAccess() }, accessCard.lp(16))

        // how should it reply?
        details.groupLabel("How should it reply?")
        val tiles = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        details.addView(tiles, details.lp(10))
        listOf(
            Triple("chat", "Chat as me", "Keeps the chat going, in your style"),
            Triple("busy", "Say I'm busy", "A polite “I'll get back to you”"),
        ).forEachIndexed { i, (id, title, sub) ->
            val tile = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(16))
                minimumHeight = a.dp(96)
                isClickable = true; isFocusable = true
                setOnClickListener { Prefs.awayMode = id; renderMode() }
            }
            tile.addView(TextView(a).apply { text = title; textSize = Design.T_BODY; typeface = Design.font(600); tag = "t" })
            tile.addView(TextView(a).apply { text = sub; textSize = Design.T_SMALL; setLineSpacing(0f, 1.2f); tag = "s" }, tile.lp(4))
            tiles.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) marginStart = a.dp(10) })
            modeTiles[id] = tile
        }

        notes = details.field("Notes for Wingman (optional)", Prefs.awayContext, "e.g. Driving, will call back after 6 pm", multiline = true)
        notes.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { Prefs.awayContext = s?.toString().orEmpty() }
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        })

        val g = details.group(20)
        practice = g.switchRow("Practice mode", "Don't send, just show me", Prefs.awayTestMode) { Prefs.awayTestMode = it }
        g.row("See what it replied") { a.startActivity(Intent(a, LogActivity::class.java)) }

        // ------------------------------------------------------------ always there
        val more = c.group(20)
        more.row("More options", "Which apps, how fast, who to skip") { a.startActivity(Intent(a, AwayOptionsActivity::class.java)) }
    }

    private fun onSwitch(on: Boolean) {
        if (on && !Prefs.awayAllowed()) {
            setChecked(false)
            a.toast("Sign in to Wingman to use auto-reply")
            return
        }
        Prefs.awayEnabled = on
        com.wingman.app.core.Analytics.event("away_toggled", "on" to on)
        // Ask for message access only now, when the user actually wants auto-reply.
        if (on && !a.notifAccessOn()) {
            a.toast("Find Wingman in the list and switch it on")
            a.openMessageAccess()
        } else if (on && !a.batteryExempt()) a.askBatteryExemption() // needed for screen-off replies
        a.refresh()
    }

    private fun setChecked(on: Boolean) { binding = true; switch.isChecked = on; binding = false }

    /** The notes box is also saved as it's typed; this is the belt to that braces, called when the app is left. */
    fun save() { Prefs.awayContext = notes.text.toString() }

    private fun renderMode() {
        modeTiles.forEach { (id, tile) ->
            val sel = id == Prefs.awayMode
            tile.background = Design.pressable(a,
                if (sel) Design.rounded(Design.tint(a), a.dp(Design.radius(18)).toFloat(), Design.VIOLET, a.dp(2))
                else Design.rounded(Design.surface(a), a.dp(Design.radius(18)).toFloat(), Design.outline(a), a.dp(1)),
                a.dp(Design.radius(18)).toFloat())
            tile.isSelected = sel
            tile.findViewWithTag<TextView>("t").setTextColor(if (sel) Design.pinkText(a) else Design.text(a))
            tile.findViewWithTag<TextView>("s").setTextColor(if (sel) Design.text(a) else Design.textDim(a))
        }
    }

    fun refresh() {
        val on = Prefs.awayEnabled
        val allowed = Prefs.awayAllowed()
        if (switch.isChecked != on) setChecked(on)
        switchState.text = if (on) "On" else "Off"
        switchState.setTextColor(if (on) Design.goodText(a) else Design.textDim(a))
        locked.visibility = if (allowed) View.GONE else View.VISIBLE
        details.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) return

        val access = a.notifAccessOn()
        accessCard.visibility = if (access) View.GONE else View.VISIBLE
        liveCard.visibility = if (access) View.VISIBLE else View.GONE      // the notice below says it all until then
        liveBackground.visibility = View.GONE
        val dot: Int
        when {
            !access -> {
                dot = Design.RED
                liveTitle.text = "Can't see your messages yet"
                liveNote.text = "Allow message access below and it starts."
            }
            !a.batteryExempt() -> {
                dot = Design.AMBER
                liveTitle.text = "Won't work with the screen off yet"
                liveNote.text = "Let Wingman run in the background."
                liveBackground.visibility = View.VISIBLE
            }
            Prefs.raw().getLong("listenerConnectedAt", 0L) == 0L -> {
                dot = Design.AMBER
                liveTitle.text = "Waiting for Android to connect Wingman"
                liveNote.text = "If this stays, turn message access OFF and ON again."
            }
            else -> {
                dot = Design.GREEN
                liveTitle.text = "Listening for messages"
                val last = Prefs.raw().getString("awayStatus", null)
                val at = Prefs.raw().getLong("awayStatusAt", 0L)
                liveNote.text = if (last != null) "Last (" + android.text.format.DateFormat.format("h:mm a", at) + "): " + last
                else "No messages seen yet"
            }
        }
        liveDot.background = Design.rounded(dot, a.dp(5).toFloat())
        renderMode()
        if (practice.isChecked != Prefs.awayTestMode) practice.isChecked = Prefs.awayTestMode
    }
}
