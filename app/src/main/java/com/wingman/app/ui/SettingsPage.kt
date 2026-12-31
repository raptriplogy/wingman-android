package com.wingman.app.ui

import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wingman.app.BuildConfig
import com.wingman.app.a11y.BubbleNotice
import com.wingman.app.a11y.ReplyAccessibilityService
import com.wingman.app.core.KnownApps
import com.wingman.app.core.ChatHistory
import com.wingman.app.core.Languages
import com.wingman.app.core.Prefs
import com.wingman.app.core.ReplyEngine
import com.wingman.app.core.Tones
import com.wingman.app.core.Updater
import com.wingman.app.core.Voxtale
import com.wingman.app.style.StyleActivity
import kotlinx.coroutines.launch

/** The value of a status row in Settings: green when it's set, marigold when something is left to do. */
private fun statusDot(r: Row, ok: Boolean) {
    val v = r.view.getChildAt(r.view.childCount - 1).takeIf { it is android.widget.TextView } as? android.widget.TextView
        ?: (0 until r.view.childCount).map { r.view.getChildAt(it) }.filterIsInstance<android.widget.TextView>().lastOrNull() ?: return
    v.setTextColor(if (ok) Design.goodText(v.context) else 0xFFB37D00.toInt())
}

/** The Settings tab: plain rows in groups. A row shows its current value and opens a small picker or text box. */
class SettingsPage(private val a: HomeActivity) {

    val content: LinearLayout = a.column()

    private val bold = listOf("Safe", "Confident", "Bold and playful")

    private val account: Row
    private val signIn: Row
    private val plan: Row
    private val language: Row
    private val tone: Row
    private val boldness: Row
    private val aboutMe: Row
    private val writeAs: Row
    private val style: Row
    private val memory: Row
    private val signOut: Row
    private val bubbleSwitch: com.google.android.material.materialswitch.MaterialSwitch
    private val hiddenIn: Row
    private val kbLanguages: Row
    private val kbStatus: Row
    private val chatStatus: Row

    init {
        val c = content
        c.h1("Settings")

        // ------------------------------------------------------------ is it set up? (fix it from here too)
        c.groupLabel("Wingman").let { (it.layoutParams as LinearLayout.LayoutParams).topMargin = a.dp(20) }
        var g = c.group()
        kbStatus = g.row("Keyboard") {
            if (!Perms.keyboardOn(a)) Perms.openKeyboard(a)
            else if (!Perms.keyboardDefault(a)) a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showInputMethodPicker()
            else a.startActivity(Intent(a, KeyboardSetupActivity::class.java))
        }
        chatStatus = g.row("Reads the chat") { a.openAssistantSettings() }

        // ------------------------------------------------------------ account
        c.groupLabel("Account")
        g = c.group()
        account = g.row("")
        signIn = g.row("Sign in with Google (free)", color = Design.pinkText(a)) {
            a.startActivity(Intent(a, SignInActivity::class.java).putExtra(SignInActivity.EXTRA_GOOGLE, true))
        }
        plan = g.row("Recharge") { a.openPlans("settings") }
        g.row("Refresh my account", chevron = false) { a.refreshPlan(announce = true) }

        // ------------------------------------------------------------ the keyboard
        c.groupLabel("Keyboard")
        g = c.group()
        kbLanguages = g.row("Keyboard languages") {
            val all = helium314.keyboard.wingman.WingmanLanguages.ALL
            val on = helium314.keyboard.wingman.WingmanLanguages.chosen(a)
            a.pickMany("English, plus:", all.map { helium314.keyboard.wingman.WingmanLanguages.label(it) },
                BooleanArray(all.size) { all[it] in on }) { picked ->
                helium314.keyboard.wingman.WingmanLanguages.apply(a, all.filterIndexed { i, _ -> picked[i] }.toSet())
                refresh()
            }
        }
        g.row("Keyboard settings", "Theme, height, sounds, emoji, clipboard and more") {
            a.startActivity(Intent(a, helium314.keyboard.settings.SettingsActivity::class.java))
        }

        // ------------------------------------------------------------ replies
        c.groupLabel("Replies")
        g = c.group()
        language = g.row("Reply language") {
            val codes = Languages.ALL.map { it.first }
            a.pickOne("Reply language", Languages.ALL.map { it.second }, codes.indexOf(Prefs.language).coerceAtLeast(0)) {
                Prefs.language = codes[it]; refresh()
            }
        }
        tone = g.row("Starting tone") {
            a.pickOne("Starting tone", Tones.ALL.map(Tones::label), Tones.ALL.indexOf(Prefs.defaultTone).coerceAtLeast(0)) {
                Prefs.defaultTone = Tones.ALL[it]; refresh()
            }
        }
        boldness = g.row("How bold") {
            a.pickOne("How bold should replies be?", bold, Prefs.boldness) { Prefs.boldness = it; refresh() }
        }
        aboutMe = g.row("About me") {
            a.editText(
                "About me", Prefs.aboutMe, "e.g. I run a construction business. Keep work replies short and polite, family ones in Hinglish",
                message = "A line or two about you helps the replies fit.", multiline = true
            ) { Prefs.aboutMe = it.trim(); refresh() }
        }
        writeAs = g.row("I write as") { a.pickWriteAs { refresh() } }
        style = g.row("Teach my style") { a.startActivity(Intent(a, StyleActivity::class.java)) }

        // ------------------------------------------------------------ the bubble
        // Only for people who still have it on: new ones use the keyboard (✦), which needs no accessibility
        c.groupLabel("The Wingman bubble").also { it.visibility = if (Perms.bubbleOn(a)) View.VISIBLE else View.GONE }
        g = c.group().also { it.visibility = if (Perms.bubbleOn(a)) View.VISIBLE else View.GONE }
        // The global on/off. Turning it on also ends a "Hide for 1 hour" from the bubble.
        bubbleSwitch = g.switchRow("Show the Wingman bubble", null, Prefs.bubbleEnabled) {
            if (it == Prefs.bubbleEnabled) return@switchRow
            Prefs.bubbleEnabled = it
            if (it) Prefs.bubbleSnoozeUntil = 0L
            BubbleNotice.shownAgain(a)
            ReplyAccessibilityService.instance?.refreshBubble()
            a.refresh()
        }
        hiddenIn = g.row("Hidden in", chevron = false) {
            a.confirm("Show the bubble in these apps again?", hiddenLabels(), "Show it") {
                Prefs.bubbleHiddenApps = emptySet()
                BubbleNotice.shownAgain(a)
                ReplyAccessibilityService.instance?.refreshBubble()
                a.toast("The bubble is back in every chat app"); a.refresh()
            }
        }
        g.switchRow("Show replies as soon as I tap the bubble", null, Prefs.bubbleAutoRun) { Prefs.bubbleAutoRun = it }
        g.switchRow("Type the reply letter by letter", "Like a person", Prefs.typeLikeHuman) { Prefs.typeLikeHuman = it }
        g.row("Reset bubble position", "Back to the right edge", chevron = false) {
            Prefs.resetBubblePosition()
            ReplyAccessibilityService.instance?.resetBubblePosition()
            a.toast("The bubble is back on the right")
        }

        // ------------------------------------------------------------ chat memory
        c.groupLabel("Memory")
        g = c.group()
        memory = g.row("What Wingman knows", "Learned from your use, only on this phone") {
            a.startActivity(Intent(a, KnowsActivity::class.java))
        }

        // ------------------------------------------------------------ help
        c.groupLabel("Help")
        g = c.group()
        g.row("Test AI", "Checks that Wingman can write replies", chevron = false) { testAi() }
        g.row("Check for updates", "You have Wingman ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", chevron = false) { Updater.check(a, force = true) }
        g.row("Send feedback", "Tell us what to fix or add", chevron = false) { sendFeedback() }
        g.row("Privacy policy") { a.openUrl(Voxtale.PRIVACY_URL) }
        // GPL-3.0 (the keyboard is HeliBoard): where to get the source of this app
        g.row("Source code", "Open source under GPL-3.0") { a.openUrl("https://github.com/raptriplogy/wingman-android") }

        g = c.group(28)
        signOut = g.row("Sign out", chevron = false) { a.lifecycleScope.launch { Voxtale.signOut(); a.refresh() } }
        g.row("Delete my account", color = Design.dangerText(a), chevron = false) { a.askDeleteAccount { a.refresh() } }

        c.note("Wingman ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})").apply {
            gravity = android.view.Gravity.CENTER
            (layoutParams as LinearLayout.LayoutParams).topMargin = a.dp(24)
        }
    }

    fun refresh() {
        val kbOn = Perms.keyboardOn(a); val kbChosen = Perms.keyboardDefault(a); val reads = Perms.assistantOn(a)
        kbStatus.value = when { !kbOn -> "● Off"; !kbChosen -> "● Not chosen"; else -> "● On" }
        kbStatus.subtitle = when { !kbOn -> "Tap to switch it on"; !kbChosen -> "Tap to pick Wingman"; else -> null }
        chatStatus.value = if (reads) "● On" else "● Off"
        chatStatus.subtitle = if (reads) null else if (Perms.assistantLost(a)) "Your phone switched it off when it restarted. Tap to turn it back on"
            else "Tap to fix, so you don't have to copy messages"
        statusDot(kbStatus, kbOn && kbChosen); statusDot(chatStatus, reads)
        kbLanguages.subtitle = "English" + helium314.keyboard.wingman.WingmanLanguages.chosen(a)
            .sortedBy { helium314.keyboard.wingman.WingmanLanguages.ALL.indexOf(it) }
            .joinToString("") { ", " + it.replaceFirstChar(Char::uppercase) } +
            ". Hinglish and Banglish words come up as you type in English; 🌐 switches to Hindi, Bengali or Vietnamese"
        val signedIn = Voxtale.signedIn()
        val left = if (Prefs.planName == "guest") maxOf(Prefs.planLeft, 0) else Prefs.planLeft    // a balance can be below zero
        account.title = if (signedIn) Prefs.voxtaleEmail.ifBlank { "Signed in" } else "Not signed in"
        signIn.visible = !signedIn
        account.subtitle = when {
            a.planChecking && Prefs.planName.isEmpty() -> "Checking…"
            Prefs.planName == "guest" -> "$left free replies left"
            Prefs.planName.isEmpty() -> "Couldn't reach Wingman. Check your internet."
            else -> "$left replies left" + (if (Prefs.freeDaily > 0) ": ${Prefs.balance} recharged + ${Prefs.freeLeft} free today" else "") +
                (if (Prefs.auto().optBoolean("enabled")) "\nAuto-recharge is on" else "")
        }
        plan.title = "Recharge"
        signOut.visible = signedIn

        language.value = Languages.ALL.firstOrNull { it.first == Prefs.language }?.second?.substringBefore(" (") ?: "Auto"
        tone.value = Tones.label(Prefs.defaultTone)
        boldness.value = bold[Prefs.boldness.coerceIn(0, 2)]
        aboutMe.subtitle = Prefs.aboutMe.trim().replace('\n', ' ').let { if (it.length > 70) it.take(70).trimEnd() + "…" else it }
            .ifEmpty { "Not filled in. Helps the replies fit you." }
        writeAs.value = writeAsLabel()
        val n = Prefs.styleSamples.size
        style.subtitle = when {
            Prefs.styleProfile.isNotBlank() -> "Your style is learned"
            n > 0 -> "$n of your messages saved. Tap to finish."
            else -> "Not set up, optional"
        }
        if (bubbleSwitch.isChecked != Prefs.bubbleEnabled) bubbleSwitch.isChecked = Prefs.bubbleEnabled
        hiddenIn.visible = Prefs.bubbleHiddenApps.isNotEmpty()
        hiddenIn.subtitle = hiddenLabels() + "\nTap to show it there again"
        val learned = com.wingman.app.core.Memory.sent().size
        memory.subtitle = if (!Prefs.learnOn) "Learning is off" else "$learned of your messages, ${ChatHistory.chatCount()} saved chats, only on this phone"
    }

    private fun testAi() {
        if (!Voxtale.signedIn()) { a.toast("Sign in first"); return }
        a.toast("Testing…")
        a.lifecycleScope.launch {
            try { ReplyEngine.ping(); a.toast("The AI works") } catch (e: Exception) { a.toast(e.message ?: "Couldn't reach the AI. Try again.") }
            a.refresh()
        }
    }

    private fun hiddenLabels() = Prefs.bubbleHiddenApps.map { KnownApps.labelOf(a, it) }.sorted().joinToString(", ")

    /** "Send feedback": a few lines to Wingman's server (POST /wingman/feedback), with the version and where it came from. */
    private fun sendFeedback() {
        a.editText(
            "Send feedback", "", "What should we fix or add?",
            message = "We read every message. Please don't include anything private.", multiline = true, yes = "Send"
        ) { text ->
            val msg = text.trim()
            if (msg.isEmpty()) return@editText
            a.lifecycleScope.launch {
                try { Voxtale.feedback(msg.take(2000)); a.toast("Thanks. We read every message.") }
                catch (e: Exception) { a.toast(e.message ?: "Couldn't send it. Try again.") }
            }
        }
    }
}

/** "Delete my account" (Settings, and the required-update screen): the Wingman account on our server, after a clear yes. */
fun AppCompatActivity.askDeleteAccount(after: () -> Unit) {
    if (!Voxtale.signedIn()) {
        Toast(this, "Sign in first, or visit ${Voxtale.DELETE_URL}")
        return
    }
    confirm(
        "Delete your account?",
        "This permanently deletes your Wingman account (${Prefs.voxtaleEmail}): your plan, replies left and settings kept " +
            "on our server. It can't be undone. Records of payments are kept for accounting, as the privacy policy says. " +
            "A plan paid through Razorpay stops renewing; a Google Play subscription has to be cancelled in the Play Store. " +
            "Settings and style samples on this phone stay until you uninstall Wingman.",
        "Delete"
    ) {
        lifecycleScope.launch {
            try {
                Voxtale.deleteAccount()
                Toast(this@askDeleteAccount, "Your account is deleted")
                after()
            } catch (e: Exception) {
                Toast(this@askDeleteAccount, e.message ?: "Couldn't delete right now. Try again.")
            }
        }
    }
}

private fun Toast(ctx: android.content.Context, m: String) = android.widget.Toast.makeText(ctx, m, android.widget.Toast.LENGTH_SHORT).show()
