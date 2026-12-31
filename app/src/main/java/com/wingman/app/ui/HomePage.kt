package com.wingman.app.ui

import android.content.Intent
import android.graphics.Color
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.wingman.app.R
import com.wingman.app.a11y.BubbleNotice
import com.wingman.app.core.KnownApps
import com.wingman.app.core.Prefs
import com.wingman.app.core.Voxtale
import com.wingman.app.style.StyleActivity

/**
 * The Home tab. Top to bottom: is Wingman working (one card, one button), anything that still needs doing,
 * replies left today, and two shortcuts.
 */
class HomePage(private val a: HomeActivity) {

    val content: LinearLayout = a.column()


    // status card
    private val backdrop = HeroBackdrop(a)
    private val hero: LinearLayout
    private val heroPill: TextView      // "Step 1 of 2" / "1 step left", above the title while something is left
    private val heroTitle: TextView
    private val heroBody: TextView
    private val heroSteps: LinearLayout
    private val heroCaution: TextView
    private val heroFix: Button          // pink, on the white card: turn it on / open the setting
    private val heroOpen: Button         // white, on the pink card: open WhatsApp
    private val heroAssist: Button       // white, on the pink card: make Wingman the assistant (while it isn't)
    private val heroLater: Button        // "Not now" on the read-the-chat step
    private val assistRow: LinearLayout  // after "Not now": a quiet row under the card, one tap back to the step
    private val heroHelp: Button
    private val heroUnhide: Button
    private val accessCard: LinearLayout
    private val shortcutCard: LinearLayout
    private val backgroundCard: LinearLayout
    private val backgroundBody: TextView
    private val backgroundAllow: Button

    // replies
    private val planChip: TextView
    private val repliesLabel: TextView
    private val repliesBig: TextView
    private val meter: LinearLayout
    private val meterFill: View
    private val meterRest: View
    private val repliesNote: TextView
    private val welcomeRow: LinearLayout // a guest's "+N  Get N more replies, free", only while the server gives a bonus
    private val signInMain: Button
    private val signInSoft: Button
    private val retry: Button
    private val moreReplies: Button

    private var styleRow: Row? = null
    private var inviteRow: Row? = null
    private var awayRow: Row? = null

    init {
        val c = content
        // The mark (the Wink, on its pink tile) and the wordmark, as in the store art.
        val brand = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        brand.addView(ImageView(a).apply {
            setImageResource(R.drawable.ic_mark)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, a.dp(10).toFloat())
            }
        }, LinearLayout.LayoutParams(a.dp(36), a.dp(36)).apply { marginEnd = a.dp(10) })
        brand.addView(ImageView(a).apply {
            setImageResource(R.drawable.ic_wordmark)
            setColorFilter(Design.text(a))
            contentDescription = "Wingman"
            adjustViewBounds = true
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.dp(23)))
        c.addView(brand, c.lp(8))

        // ------------------------------------------------------------ 1. is it working? (one card, one button)
        hero = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = backdrop
            setPadding(a.dp(24), a.dp(24), a.dp(24), a.dp(24))
        }
        c.addView(hero, c.lp(16))
        // The words keep clear of the ✦ bubble in the corner.
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = a.dp(84)
            setPadding(0, 0, a.dp(100), 0)
        }
        hero.addView(head, hero.lp())
        heroPill = Design.pill(a, "", Design.AMBER).also {
            head.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = a.dp(10) })
        }
        heroTitle = Design.title(a, "", 26f).also { head.addView(it, head.lp()) }
        heroBody = Design.body(a, "", Design.T_BODY).also { head.addView(it, head.lp(8)) }
        heroSteps = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        hero.addView(heroSteps, hero.lp(16))
        heroCaution = Design.body(a, Perms.bubbleCaution.orEmpty(), Design.T_SMALL).also { hero.addView(it, hero.lp(12)) }
        heroFix = Design.primaryButton(a, "") {}.also { hero.addView(it, hero.lp(20)) }
        heroAssist = Design.onPinkButton(a, "Let Wingman read the chat") {
            a.openAssistantSettings()
        }.also { hero.addView(it, hero.lp(20)) }
        heroLater = Design.ghostButton(a, "Not now") {
            Prefs.assistLaterUntil = System.currentTimeMillis() + 7 * 24 * 3600_000L; refresh()
        }.also { hero.addView(it, hero.lp(4)) }
        heroOpen = Design.onPinkButton(a, "Open WhatsApp") {
            val i = a.packageManager.getLaunchIntentForPackage("com.whatsapp")
                ?: a.packageManager.getLaunchIntentForPackage("com.whatsapp.w4b")
            if (i != null) a.startActivity(i) else a.toast("Open any chat app and look for the Wingman bubble on the side")
        }.also { hero.addView(it, hero.lp(20)) }
        heroHelp = Design.ghostButton(a, "Switch greyed out? Tap here") {
            a.toast("Tap ⋮ (top-right) → “Allow restricted settings”, then come back")
            a.openAppInfo()
        }.also { hero.addView(it, hero.lp(4)) }
        // Hidden in a few apps only: Wingman still works everywhere else, so the card stays "on" with a way back.
        heroUnhide = Design.ghostButton(a, "Show it there again") {
            BubbleNotice.showEverywhere(a); a.toast("The bubble is back"); a.refresh()
        }.also { hero.addView(it, hero.lp(4)) }

        // After "Not now" on the read-the-chat step: one quiet line under the card, so the way back stays in reach.
        assistRow = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Design.pressable(a, Design.rounded(Design.warnBg(a), a.dp(Design.shapes().card).toFloat()), a.dp(Design.shapes().card).toFloat())
            setPadding(a.dp(20), a.dp(14), a.dp(16), a.dp(14))
            isClickable = true
            setOnClickListener { a.openAssistantSettings() }
            addView(Design.body(a, "Copying messages each time? Let Wingman read the chat", Design.T_SMALL).apply { setTextColor(Design.text(a)) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(a).apply { text = "›"; textSize = 22f; setTextColor(Design.textDim(a)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = a.dp(8) })
        }
        c.addView(assistRow, c.lp(10))

        // Wingman set as an accessibility shortcut: one tap on that icon switches it off.
        shortcutCard = c.notice(
            "Remove the small icon next to Back",
            "Tapping that icon switches Wingman off and the Wingman bubble disappears.\n\nTap below → “Wingman reply bubble” → " +
                "switch OFF “Wingman reply bubble shortcut”. Keep the top switch ON."
        )
        shortcutCard.noticeButton("Open the setting") { a.openAccessibility() }

        // ------------------------------------------------------------ 2. background (only while it still needs doing)
        // The words follow what "Allow in background" opens on this phone (Perms.batteryWays): Android's Allow dialog,
        // Wingman's battery page or the battery list. Redrawn in refresh(), so they follow the phone's state too.
        backgroundCard = c.notice(if (Perms.hasAutostart) "Stop ${Perms.brandName} closing Wingman" else "Keep Away replies working", "")
        backgroundBody = backgroundCard.getChildAt(1) as TextView
        backgroundAllow = backgroundCard.noticeButton("Allow in background") { a.askBatteryExemption() }
        if (Perms.isXiaomi) {
            backgroundCard.noticeButton("Open Xiaomi settings for Wingman", quiet = true) {
                Prefs.xiaomiSetupSeen = true; Perms.openXiaomiPermissions(a)
            }
        }
        if (Perms.hasAutostart) {
            backgroundCard.noticeButton("Open Autostart list", quiet = true) {
                Prefs.xiaomiSetupSeen = true; a.openAutostart()
            }
            // Android can't tell Wingman about a brand's Autostart list or battery saver, so the person says when it's done.
            backgroundCard.addView(Design.ghostButton(a, "I've done this") {
                Prefs.backgroundCardDone = true; Prefs.xiaomiSetupSeen = true; refresh()
            }, backgroundCard.lp(4))
        }

        // ------------------------------------------------------------ Away is on, but Android took message access away
        accessCard = c.notice(
            "Away replies can't see your messages",
            "Message access for Wingman is off, so Away replies are paused. Tap below and switch Wingman on again."
        )
        accessCard.noticeButton("Allow message access") { a.openMessageAccess() }

        // ------------------------------------------------------------ 3. replies left (+ the way to more)
        val r = c.card(16)
        repliesLabel = TextView(a).apply {
            textSize = Design.T_SMALL; typeface = Design.font(500)
            setTextColor(Design.textDim(a))
        }
        planChip = Design.pill(a, "", Design.VIOLET).apply { setPadding(a.dp(12), a.dp(4), a.dp(12), a.dp(4)) }
        repliesBig = Design.title(a, "", 40f).apply {
            fontFeatureSettings = "tnum"; includeFontPadding = false
        }
        meter = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Design.rounded(Design.tint(a), a.dp(4).toFloat())
            clipToOutline = true
        }
        meterFill = View(a).apply { background = Design.rounded(Design.VIOLET, a.dp(4).toFloat()) }
        meterRest = View(a)
        meter.addView(meterFill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f))
        meter.addView(meterRest, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        repliesNote = Design.body(a, "", 15f)
        // Sign in with Google first (one tap, the phone's own account); the sign-in screen keeps email as the other way.
        val google = { a.startActivity(Intent(a, SignInActivity::class.java).putExtra(SignInActivity.EXTRA_GOOGLE, true)) }
        signInMain = a.googleButton { google() }
        signInSoft = a.googleButton { google() }
        retry = Design.tonalButton(a, "Try again") { a.refreshPlan(announce = true) }
        moreReplies = Design.tonalButton(a, "Get more replies") { a.openPlans() }
        val buttons = listOf(signInMain, signInSoft, retry, moreReplies)
        val top = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(repliesLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(planChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        r.addView(top, r.lp())
        r.addView(repliesBig, r.lp(8))
        r.addView(meter, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.dp(8)).apply { topMargin = a.dp(16) })
        r.addView(repliesNote, r.lp(12))
        welcomeRow = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, a.dp(16), 0, 0)
            addView(TextView(a).apply {
                tag = "badge"; textSize = Design.T_SMALL; typeface = Design.font(700); gravity = Gravity.CENTER
                setTextColor(Design.VIOLET_DEEP); fontFeatureSettings = "tnum"
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Design.AMBER) }
            }, LinearLayout.LayoutParams(a.dp(44), a.dp(44)).apply { marginEnd = a.dp(14) })
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(a).apply { tag = "title"; textSize = Design.T_BODY; typeface = Design.font(600); setTextColor(Design.text(a)) })
                addView(Design.body(a, "Sign in with Google. Takes a few seconds.", Design.T_SMALL))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        r.addView(welcomeRow, r.lp(0))
        buttons.forEach { r.addView(it, r.lp(16)) }

        // ------------------------------------------------------------ 4. the extras, one tap away
        val g = c.group(16)
        inviteRow = g.row("Invite friends, earn replies", "10 free replies for each friend who uses Wingman") {
            a.startActivity(Intent(a, RewardsActivity::class.java))
        }
        styleRow = g.row("Sound like me") { a.startActivity(Intent(a, StyleActivity::class.java)) }
        awayRow = g.row("Auto-reply for me") { a.openAutoReplyTab() }
    }

    /** A button on a marigold notice: ink on the wash ([quiet] = just an outline). */
    private fun LinearLayout.noticeButton(label: String, quiet: Boolean = false, onClick: () -> Unit): Button {
        val b = Design.tonalButton(a, label, onClick).apply {
            if (quiet) {
                backgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
                strokeColor = android.content.res.ColorStateList.valueOf(Design.text(a)); strokeWidth = a.dp(1)
                setTextColor(Design.text(a))
            } else {
                backgroundTintList = android.content.res.ColorStateList.valueOf(Design.text(a))
                setTextColor(Design.bg(a))
            }
            rippleColor = android.content.res.ColorStateList.valueOf(0x33808080)
        }
        addView(b, lp(if (quiet) 12 else 16))
        return b
    }

    /** The ring around the ✦ only moves while the Home tab is on screen. */
    fun onShown(shown: Boolean) { if (shown) backdrop.resume() else backdrop.pause() }

    fun refresh() {
        renderHero()
        renderReplies()

        renderBackground()
        accessCard.visibility = if (Prefs.awayEnabled && !Perms.messageAccessOn(a)) View.VISIBLE else View.GONE

        val n = Prefs.styleSamples.size
        val styleText = when {
            Prefs.styleProfile.isNotBlank() -> "Your style is learned"
            n > 0 -> "$n of your messages saved. Tap to finish."
            else -> "Teach Wingman how you text, optional"
        }
        val awayText = when {
            Prefs.awayEnabled -> "Answering messages you don't open"
            Prefs.awayAllowed() -> "Answers messages you don't open"
            else -> "Sign in to use it, free"
        }
        inviteRow?.visible = Prefs.rewardsOn && Voxtale.signedIn()
        styleRow?.subtitle = styleText
        awayRow?.value = if (Prefs.awayEnabled) "On" else "Off"
        awayRow?.subtitle = awayText
    }

    /** "Keep Wingman working": the bubble works with the screen on, so on most phones only Away replies (screen off) need
     *  background use, and the card shows only while Away is on and Android still limits Wingman. Xiaomi closes the bubble
     *  too and needs Autostart and its own battery saver, which Android can't report, so there the card goes once
     *  background is allowed and the person has opened Xiaomi's settings (or taps "I've done this"). */
    private fun renderBackground() {
        val exempt = a.batteryExempt()
        // the phone switched the bubble off: the keep-alive steps matter again, even if they were said to be done
        val switchedOff = Perms.hasAutostart && Perms.bubbleSwitchedOffByPhone(a)
        val done = !switchedOff && backgroundCardGone(Perms.hasAutostart, exempt, Prefs.xiaomiSetupSeen, Prefs.backgroundCardDone, Prefs.awayEnabled,
            bubbleOn = Perms.bubbleOn(a))
        backgroundCard.visibility = if (done) View.GONE else View.VISIBLE
        if (done) return
        backgroundAllow.visibility = if (exempt) View.GONE else View.VISIBLE
        val howTo = Perms.batteryHowTo(Perms.batteryWay(a))
        backgroundBody.text = when {
            !Perms.hasAutostart -> "Away replies need Wingman to run with the screen off. $howTo"
            !Perms.isXiaomi -> "${Perms.brandName} phones close Wingman in the background, and the bubble goes with it. " + when {
                exempt -> "Background use is allowed. "
                else -> "First tap “Allow in background”. $howTo "
            } + "Then open the Autostart list. " + Perms.autostartHowTo()
            else -> "Xiaomi phones close Wingman in the background. " + when {
                exempt -> "Background use is allowed. "
                Perms.batteryWay(a) == Perms.BatteryWay.DIALOG -> "First tap “Allow in background” and choose Allow. "
                else -> "First tap “Allow in background”, pick “All apps”, then Wingman → Don't optimise. "
            } + "Then open Xiaomi settings for Wingman and set:\n• Autostart → ON\n• Battery saver → No restrictions\n" +
                "• Other permissions → “Display pop-up windows while running in the background” → Allow"
        }
    }

    /** The top card: working, switched off, stopped by Android, hidden from the bubble, or about to be switched off by the
     *  shortcut icon. */
    private fun renderHero() {
        // Wingman is a keyboard now (no accessibility, so payment apps keep working): unless this person already uses
        // the bubble, the card is about the keyboard
        if (!Perms.bubbleOn(a)) { renderKeyboardHero(); return }
        val on = Perms.bubbleOn(a)
        val stuck = Perms.bubbleStuck(a)
        // Switched off or snoozed hides it everywhere; hidden in a few apps leaves it working in all the others
        val hidden = on && !stuck && (!Prefs.bubbleEnabled || Prefs.bubbleSnoozed())
        val hiddenIn = if (on && !stuck && !hidden) Prefs.bubbleHiddenApps.map { KnownApps.labelOf(a, it) }.sorted() else emptyList()
        val working = on && !stuck && !hidden
        heroHelp.visibility = View.GONE
        heroSteps.visibility = View.GONE
        heroCaution.visibility = View.GONE
        heroUnhide.visibility = if (hiddenIn.isEmpty()) View.GONE else View.VISIBLE
        heroFix.visibility = if (working) View.GONE else View.VISIBLE
        heroOpen.visibility = View.GONE   // never shown: the owner doesn't want an "Open WhatsApp" button
        heroAssist.visibility = View.GONE
        heroPill.visibility = View.GONE; heroLater.visibility = View.GONE; assistRow.visibility = View.GONE
        backdrop.stroke = if (working) null else Design.outline(a)
        backdrop.panel = if (working) Design.VIOLET else Design.surface(a)
        backdrop.bubble = if (working) Color.WHITE else Design.bg(a)
        heroTitle.setTextColor(if (working) Color.WHITE else Design.text(a))
        heroBody.setTextColor(if (working) 0xFFFFE9F2.toInt() else Design.textDim(a))
        when {
            !on -> {
                backdrop.blob = Design.tint(a); backdrop.spark = Design.outlineStrong(a)
                val byPhone = Perms.bubbleSwitchedOffByPhone(a)
                heroTitle.text = if (byPhone) "The bubble got switched off" else "Wingman is off"
                heroBody.text = if (byPhone) "It was on before. Some phones switch it off to save battery. Turn it on again: Wingman comes back here by itself." +
                        (if (Perms.hasAutostart) " Then do the steps below so ${Perms.brandName} leaves it on." else "")
                    else "Turn on the Wingman bubble to get replies in your chats, work apps and email."
                heroFix.text = "Turn on bubble"
                heroFix.setOnClickListener { a.openAccessibility() }
                setSteps(Perms.bubbleSteps("Turn on bubble"))
                heroSteps.visibility = View.VISIBLE
                if (Perms.bubbleCaution != null) heroCaution.visibility = View.VISIBLE
                if (Perms.needsRestrictedSettings(a)) heroHelp.visibility = View.VISIBLE
            }
            stuck -> {
                backdrop.blob = Design.warnBg(a); backdrop.spark = Design.AMBER
                heroTitle.text = "Android stopped Wingman"
                heroBody.text = "It's switched on but not running."
                heroFix.text = "Open the setting"
                heroFix.setOnClickListener { a.openAccessibility() }
                setSteps(listOf("Tap “Open the setting”", "Open “Wingman reply bubble”", "Switch it OFF, then ON again"))
                heroSteps.visibility = View.VISIBLE
            }
            hidden -> {
                // Put away from the bubble itself (dragged onto ✕, or its long-press menu), or switched off in Settings
                backdrop.blob = Design.tint(a); backdrop.spark = Design.outlineStrong(a)
                heroTitle.text = "The Wingman bubble is hidden"
                heroBody.text = when {
                    !Prefs.bubbleEnabled -> "You turned it off. Wingman is ready when you bring it back."
                    Prefs.bubbleSnoozed() -> "It comes back by itself at " +
                        android.text.format.DateFormat.getTimeFormat(a).format(java.util.Date(Prefs.bubbleSnoozeUntil)) + "."
                    else -> "Hidden in " + Prefs.bubbleHiddenApps.map { KnownApps.labelOf(a, it) }.sorted().joinToString(", ") +
                        ". It still shows in your other chats."
                }
                heroFix.text = "Show bubble"
                heroFix.setOnClickListener { BubbleNotice.showEverywhere(a); a.toast("The bubble is back"); a.refresh() }
            }
            else -> {
                backdrop.blob = Design.AMBER; backdrop.spark = Design.VIOLET
                heroTitle.text = "Wingman is on"
                heroBody.text = "Open any chat, work app or email and tap the Wingman bubble on the side. Tap a reply to use it, or its arrow to send it." +
                    (if (hiddenIn.isEmpty()) "" else "\n\nHidden in " + hiddenIn.joinToString(", ") + ".")
            }
        }
        hero.setPadding(a.dp(24), a.dp(24), a.dp(24), a.dp(if (heroHelp.visibility == View.VISIBLE || heroUnhide.visibility == View.VISIBLE) 12 else 24))
        backdrop.live = working
        backdrop.invalidateSelf()
        shortcutCard.visibility = if (on && Perms.shortcutOn(a)) View.VISIBLE else View.GONE
    }

    /** The top card for the keyboard, one step and one button at a time. Pink means all set (and is short, so the replies
     *  card shows without scrolling); marigold means the keyboard still needs setting up; plain with a pink edge means it
     *  works but Wingman can't read the chat yet. No "Open WhatsApp". */
    private fun renderKeyboardHero() {
        val on = Perms.keyboardOn(a)
        val chosen = Perms.keyboardDefault(a)
        val assistant = Perms.assistantOn(a)
        val working = on && chosen
        val later = !assistant && System.currentTimeMillis() < Prefs.assistLaterUntil
        val pink = working && (assistant || later)
        listOf(heroHelp, heroCaution, heroUnhide, heroOpen, heroAssist).forEach { it.visibility = View.GONE }
        heroSteps.visibility = View.GONE
        heroFix.visibility = if (pink) View.GONE else View.VISIBLE
        heroLater.visibility = if (working && !pink) View.VISIBLE else View.GONE
        heroPill.visibility = if (pink) View.GONE else View.VISIBLE
        assistRow.visibility = if (working && later) View.VISIBLE else View.GONE
        heroTitle.setTextColor(if (pink) Color.WHITE else Design.text(a))
        heroBody.setTextColor(if (pink) 0xFFFFE9F2.toInt() else Design.textDim(a))
        when {
            !working -> {
                backdrop.panel = Design.warnBg(a); backdrop.stroke = Design.AMBER; backdrop.bubble = Design.bg(a)
                backdrop.blob = (Design.AMBER and 0x00FFFFFF) or 0x33000000; backdrop.spark = Design.AMBER
                heroPill.text = if (on) "Step 2 of 2" else "Step 1 of 2"
                heroTitle.text = if (on) "Pick Wingman as your keyboard" else "Turn on the Wingman keyboard"
                heroBody.text = if (on) "It's on, but your phone is still using another keyboard."
                                else "Wingman lives in your keyboard. It takes about 30 seconds."
                heroFix.text = if (on) "Choose Wingman" else "Turn on keyboard"
                heroFix.setOnClickListener {
                    if (on) a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showInputMethodPicker()
                    else Perms.openKeyboard(a)
                }
            }
            !pink -> {
                backdrop.panel = Design.surface(a); backdrop.stroke = Design.accent(a); backdrop.bubble = Design.bg(a)
                backdrop.blob = Design.tint(a); backdrop.spark = Design.outlineStrong(a)
                heroPill.text = "1 step left"
                val lost = Perms.assistantLost(a)
                heroTitle.text = if (lost) "Let Wingman read chats again" else "Wingman is on. One step left"
                heroBody.text = if (lost) "Your phone switches this off when it restarts. Until you turn it back on, copy their message, then tap the Wingman icon."
                                else "Right now you copy their message first. Let Wingman read the chat, then just tap the Wingman icon."
                heroFix.text = if (lost) "Turn it back on" else "Let Wingman read the chat"
                heroFix.setOnClickListener { a.openAssistantSettings() }
            }
            else -> {
                backdrop.panel = Design.VIOLET; backdrop.stroke = null; backdrop.bubble = Color.WHITE
                backdrop.blob = Design.AMBER; backdrop.spark = Design.VIOLET
                heroTitle.text = "Wingman is on"
                heroBody.text = "In any chat, tap the Wingman icon above the keys."
            }
        }
        hero.setPadding(a.dp(24), a.dp(24), a.dp(24), a.dp(if (pink) 24 else 16))
        backdrop.live = pink
        backdrop.invalidateSelf()
        shortcutCard.visibility = View.GONE
    }

    private var shownSteps: List<String> = emptyList()
    private fun setSteps(steps: List<String>) {
        if (steps == shownSteps) return
        shownSteps = steps
        heroSteps.removeAllViews()
        steps.forEachIndexed { i, s ->
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(TextView(a).apply {
                text = "${i + 1}"; textSize = Design.T_LABEL; typeface = Design.font(600); gravity = Gravity.CENTER
                fontFeatureSettings = "tnum"
                setTextColor(Design.pinkText(a))
                background = Design.rounded(Design.tint(a), a.dp(14).toFloat())
            }, LinearLayout.LayoutParams(a.dp(28), a.dp(28)).apply { marginEnd = a.dp(12) })
            row.addView(TextView(a).apply {
                text = s; textSize = Design.T_BODY; setTextColor(Design.text(a)); setLineSpacing(0f, 1.2f)
                setPadding(0, a.dp(4), 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            heroSteps.addView(row, heroSteps.lp(if (i == 0) 0 else 12))
        }
    }

    private fun renderReplies() {
        val signedIn = Voxtale.signedIn()
        val plan = Prefs.planName
        val known = plan.isNotEmpty()
        val guest = plan == "guest"
        // a balance can be below zero (free replies taken twice on one phone were taken back): shown as it is
        val left = if (guest) maxOf(Prefs.planLeft, 0) else Prefs.planLeft
        // signed in: one number, the balance plus today's free replies (no "of": there is no daily allowance any more)
        val limit = if (guest) Prefs.planLimit else 0

        repliesLabel.text = if (guest) "Free replies left" else "Replies left"
        planChip.text = a.planLabel()
        planChip.visibility = if (a.planLabel().isEmpty()) View.GONE else View.VISIBLE

        // The number: "12 of 35" on a plan, just "7" for a guest. Nothing invented while the server hasn't answered.
        repliesBig.textSize = if (known) 40f else Design.T_TITLE
        repliesBig.text = when {
            !known && a.planChecking -> "Checking…"
            !known -> "Couldn't reach Wingman"
            limit > 0 && !guest -> SpannableStringBuilder("$left").apply {
                val from = length
                append(" of $limit")
                setSpan(RelativeSizeSpan(0.45f), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(Design.textDim(a)), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            else -> "$left"
        }
        val showMeter = known && limit > 0 && !guest
        meter.visibility = if (showMeter) View.VISIBLE else View.GONE
        if (showMeter) {
            val f = left.coerceAtMost(limit).toFloat()
            (meterFill.layoutParams as LinearLayout.LayoutParams).weight = f
            (meterRest.layoutParams as LinearLayout.LayoutParams).weight = limit - f
            meter.requestLayout()
        }

        renderNoteAndButtons(signedIn, plan, known, guest, left)
    }

    private fun renderNoteAndButtons(signedIn: Boolean, plan: String, known: Boolean, guest: Boolean, left: Int) {
        repliesNote.text = when {
            !known && a.planChecking -> ""
            !known -> "Check your internet, then try again."
            guest && left > 0 -> "Free to try, no account needed."
            guest && Prefs.planLimit == 0 && Prefs.welcomeReplies > 0 -> "Sign in to get ${Prefs.welcomeReplies} free replies."
            guest -> "You've used your free replies." + (if (Prefs.welcomeReplies > 0) " Sign in to get ${Prefs.welcomeReplies} more, free." else " Sign in to recharge and keep going.")
            Prefs.balance > 0 -> "${Prefs.balance} recharged" + (if (Prefs.freeLeft > 0) " + ${Prefs.freeLeft} free today" else "") +
                (if (Prefs.balance <= Prefs.auto().optInt("threshold", 50) && !Prefs.auto().optBoolean("enabled")) ". Running low." else "")
            Prefs.freeLeft > 0 -> "${Prefs.freeLeft} free today. Recharge for more."
            left < 0 -> "Out of replies. ${owed(left)}"
            else -> "Out of replies. Recharge to keep going" + (if (Prefs.freeDaily > 0) ", or ${Prefs.freeDaily} free ones come back at 5:30 am." else ".")
        }
        repliesNote.visibility = if (repliesNote.text.isEmpty()) View.GONE else View.VISIBLE

        // One button: sign in (loud once the free tries are used up), try again when offline, or the way to the plans.
        val outOfTries = guest && left == 0
        welcomeRow.visibility = if (!signedIn && guest && known && left > 0 && Prefs.welcomeReplies > 0) View.VISIBLE else View.GONE
        (welcomeRow.findViewWithTag<TextView>("badge")).text = if (Prefs.welcomeReplies > 0) "+${Prefs.welcomeReplies}" else "+"
        (welcomeRow.findViewWithTag<TextView>("title")).text =
            if (Prefs.welcomeReplies > 0) "Get ${Prefs.welcomeReplies} more replies, free" else "Get more replies, free"
        repliesBig.setTextColor(if (outOfTries || (known && left < 0)) Design.dangerText(a) else Design.text(a))
        signInMain.visibility = if (!signedIn && outOfTries) View.VISIBLE else View.GONE
        signInSoft.visibility = if (!signedIn && known && !outOfTries) View.VISIBLE else View.GONE
        retry.visibility = if (!known && !a.planChecking) View.VISIBLE else View.GONE
        moreReplies.visibility = if (signedIn && known) View.VISIBLE else View.GONE
        moreReplies.text = "Recharge"
    }
}

/** Why a balance is below zero (the only way it gets there) and what that means for the next recharge, said before anyone pays. */
internal fun owed(balance: Int): String = "Free replies are given once per phone. This phone had already had them on another account, so the second set was taken back. " +
    (if (balance == -1) "1 reply" else "${-balance} replies") + " will come off your next recharge."

/** A line of the purchase history. A clawback is a refunded pack, or free replies taken twice on one phone (its ref says so). */
internal fun historyLabel(kind: String, ref: String): String = when (kind) {
    "purchase" -> "Recharge"; "auto" -> "Auto-recharge"; "welcome" -> "Welcome replies"; "grant" -> "Gift"; "referral" -> "Friend reward"
    "clawback" -> if (ref.endsWith("same-phone")) "Taken back: this phone already had its free replies" else "Refunded"
    "usage" -> "Used"; "expire" -> "Lapsed"; else -> kind
}

/** Home's background card is done with: while neither auto-reply nor the bubble is on (the keyboard is kept running by Android
 *  itself, so it needs neither autostart nor battery access); elsewhere once Android lets Wingman run in the background; on
 *  Xiaomi once that is allowed and Xiaomi's own settings were opened, or the person tapped "I've done this". */
internal fun backgroundCardGone(xiaomi: Boolean, exempt: Boolean, xiaomiSetupSeen: Boolean, saidDone: Boolean, awayOn: Boolean,
                                bubbleOn: Boolean = false): Boolean = when {
    !awayOn && !bubbleOn -> true
    xiaomi -> saidDone || (exempt && xiaomiSetupSeen)
    else -> exempt
}
