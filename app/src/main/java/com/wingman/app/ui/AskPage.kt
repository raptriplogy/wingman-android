package com.wingman.app.ui

import android.content.Intent
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.wingman.app.core.Coach
import com.wingman.app.core.CoachStore
import com.wingman.app.core.Prefs
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.launch

/**
 * The Ask tab: one box to start a new chat with Wingman, then the chats so far (or, before the first one, three questions
 * to start from). Signed out: Google's button. The chats themselves are core/Coach, one chat's screen is [CoachActivity].
 */
class AskPage(private val a: HomeActivity) {

    val content: LinearLayout = a.column()
    private val signedOut: LinearLayout
    private val signedIn: LinearLayout
    private val price: TextView
    private val listLabel: TextView
    private val list: LinearLayout
    private val shots: LinearLayout         // starting from a screenshot, and what that costs; only where the server can look at them
    private var drawn = ""          // what the list shows now, so a refresh that changes nothing leaves it alone

    init {
        val c = content
        c.h1("Ask Wingman")
        c.body("Stuck on a chat? Say what happened. Wingman tells you what it thinks and writes what to send.")

        signedOut = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        c.addView(signedOut, c.lp(12))
        signedOut.addView(a.googleButton { a.startActivity(Intent(a, SignInActivity::class.java).putExtra(SignInActivity.EXTRA_GOOGLE, true)) }, signedOut.lp(12))
        signedOut.note("Sign in first: each answer uses 1 of your replies.")

        signedIn = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        c.addView(signedIn, c.lp(12))
        // looks like the box it opens: the chat screen starts with its own, keyboard up
        signedIn.addView(TextView(a).apply {
            text = "What's going on?"; textSize = Design.T_BODY; typeface = Design.font(400)
            setTextColor(Design.textDim(a)); gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14)); minHeight = a.dp(56)
            val r = a.dp(Design.shapes().input).toFloat()
            background = Design.pressable(a, Design.rounded(Design.surface(a), r, Design.outlineStrong(a), a.dp(1)), r)
            contentDescription = "Ask Wingman something new"
            isClickable = true; isFocusable = true
            setOnClickListener { CoachActivity.open(a) }
        }, signedIn.lp(8))
        shots = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        signedIn.addView(shots, signedIn.lp())
        val rows = shots.group()
        rows.row("What do I say to this profile or post?", "Add a screenshot, get a first message or comment") { CoachActivity.open(a, pick = true) }
        rows.row("Review my profile", "Get a score and what to change") { CoachActivity.open(a, pick = true, mine = true) }
        price = shots.note("")
        listLabel = signedIn.groupLabel("")
        list = signedIn.group()
        c.note("Stored only on this phone. Sent to the AI to answer.").apply { (layoutParams as LinearLayout.LayoutParams).topMargin = a.dp(20) }

        val redraw = { refresh() }
        Coach.store.watch(redraw)
        a.lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) = Coach.store.unwatch(redraw)
        })
    }

    fun refresh() {
        val inside = Voxtale.signedIn()
        signedOut.visibility = if (inside) View.GONE else View.VISIBLE
        signedIn.visibility = if (inside) View.VISIBLE else View.GONE
        if (!inside) { drawn = ""; return }
        price.text = if (Prefs.chatPictureCost > 1) "An answer about screenshots uses ${Prefs.chatPictureCost} replies, any other 1." else "Each answer uses 1 reply, with screenshots too."
        shots.visibility = if (Prefs.chatPicturesOn) View.VISIBLE else View.GONE
        val chats = Coach.store.chats()
        if (chats == null) {
            a.lifecycleScope.launch { Coach.store.load() }          // redraws when read
            listLabel.visibility = View.INVISIBLE; list.visibility = View.INVISIBLE
            return
        }
        val rows = chats.map { Triple(it, it.title.ifBlank { it.pending?.text?.let(::oneLine) ?: "New chat" }, last(it)) }
        val now = if (rows.isEmpty()) "examples" else rows.joinToString("\n") { (c, t, s) -> "${c.id}|$t|$s|${time(c.at)}" }
        listLabel.visibility = View.VISIBLE; list.visibility = View.VISIBLE
        if (now == drawn) return
        drawn = now
        list.removeAllViews()
        listLabel.text = if (rows.isEmpty()) "Try one of these" else "Your chats"
        if (rows.isEmpty()) EXAMPLES.forEach { q -> list.row(q) { CoachActivity.open(a, text = q) } }
        else rows.forEach { (c, title, last) -> list.row(title, last, time(c.at), chevron = false) { CoachActivity.open(a, chat = c.id) }.oneLine() }
    }

    private fun last(c: CoachStore.Chat): String = when {
        c.writing -> "Wingman is writing"
        c.pending != null -> "Not sent: " + oneLine(c.pending!!.text)
        else -> oneLine(c.lines.lastOrNull()?.text.orEmpty())
    }

    private fun oneLine(s: String) = s.replace(Regex("\\s+"), " ").trim().take(200)

    private fun time(t: Long): String = when {
        DateUtils.isToday(t) -> DateUtils.formatDateTime(a, t, DateUtils.FORMAT_SHOW_TIME)
        DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
        else -> DateUtils.formatDateTime(a, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    }

    private companion object {
        val EXAMPLES = listOf("They just replied “hmm”. What does it mean?", "How do I ask my boss for leave?", "I want to say sorry without a long message")
    }
}
