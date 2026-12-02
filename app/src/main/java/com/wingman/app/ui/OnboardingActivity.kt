package com.wingman.app.ui

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.wingman.app.core.Prefs
import com.wingman.app.core.ReplyEngine

/**
 * First-run setup: ONE permission per screen, each with a looping animation that
 * shows exactly what to tap. Screens move on by themselves once Android confirms
 * the permission is on.
 */
class OnboardingActivity : AppCompatActivity() {

    private data class Step(
        val id: String,
        val scene: GuideAnimView.Scene,
        val title: String,
        val body: String,
        val cta: String,
        val action: () -> Unit,
        val isDone: () -> Boolean = { false },
        val secondary: String? = null,
        val onSecondary: (() -> Unit)? = null,
        // several equal answers instead of one button (the "I write as" question)
        val choices: List<Pair<String, () -> Unit>> = emptyList()
    )

    private lateinit var steps: List<Step>
    private var index = 0
    /** Someone who set Wingman up in the bubble days: only what's new, the keyboard and the assistant. */
    private val upgrade by lazy { intent?.getBooleanExtra(EXTRA_UPGRADE, false) == true }
    private lateinit var content: FrameLayout
    private lateinit var dots: LinearLayout
    private var openedSettingsFor: String? = null
    private var afterUnlock = false


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        steps = buildSteps()
        index = (savedInstanceState?.getInt("i") ?: if (upgrade) 0 else Prefs.raw().getInt("obStep", 0)).coerceIn(0, steps.size - 1)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Design.bg(this@OnboardingActivity))
        }
        dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        root.addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply { topMargin = dp(12) })
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, b.top, 0, b.bottom); insets
        }
        show(index, animate = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState); outState.putInt("i", index)
    }

    override fun onResume() {
        super.onResume()
        if (!::steps.isInitialized) return
        if (Perms.keyboardDefault(this)) Perms.setupFinished(this)
        // the old bubble was still on when this opened (its service connects late): off now
        if (upgrade && Perms.bubbleOn(this)) com.wingman.app.a11y.ReplyAccessibilityService.retire()
        if (Perms.justLeftForSettings()) return
        val came = openedSettingsFor
        val cur = steps[index]
        when {
            // Permission now on → move ahead automatically.
            cur.isDone() -> next()
            came == cur.id -> show(index, animate = false)
        }
    }

    private fun rebuild() { steps = buildSteps() }

    // Android's "Choose keyboard" list is a pop-up over this screen: when it closes, see if Wingman was picked
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::steps.isInitialized && steps[index].id == "default" && steps[index].isDone()) next()
    }

    private fun showStep(id: String) {
        val i = steps.indexOfFirst { it.id == id }
        if (i >= 0) show(i, animate = true)
    }

    private fun setGender(g: String) {
        Prefs.myGender = g
        Prefs.raw().edit().putBoolean("genderAsked", true).apply()
        com.wingman.app.core.Analytics.event("gender_set", "g" to g)
        next()
    }

    private fun buildSteps(): List<Step> {
        val all = allSteps()
        if (!upgrade) return all
        val whatsNew = Step(
            "upgrade", GuideAnimView.Scene.KEYBOARD_DEMO,
            "Wingman is now a keyboard",
            "No more floating bubble. Type with the Wingman keyboard and tap “Write with AI” above the keys in any chat for 3 replies. Typed something? Tap Wingman to polish it, or type a note like “say no politely” and it writes the message. " +
                "We've switched off Wingman's accessibility access, so GPay, PhonePe and bank apps work without warnings. It takes a minute to set up.",
            "Set up the keyboard", { next() }
        )
        return listOf(whatsNew) + all.filter { it.id in setOf("keyboard", "default", "assistant", "done") }
    }

    private fun allSteps(): List<Step> = buildList {
        add(Step(
            "welcome", GuideAnimView.Scene.KEYBOARD_DEMO,
            "Never get stuck on a reply",
            "Family, friends, work or a date: type with the Wingman keyboard and tap “Write with AI” above the keys. Wingman reads the mood and gives you 3 replies that sound like you, in English, Hinglish, বাংলা and more.",
            "Get started", { next() }
        ))
        // 18 or older: its own question, two equal answers (it used to be a small tick at sign-in that people missed)
        add(Step(
            "age", GuideAnimView.Scene.AGE,
            "Are you 18 or older?",
            "Wingman uses AI to help write personal messages, so it's only for adults.",
            "Yes, I'm 18 or older", {
                Prefs.ageConfirmedAt = System.currentTimeMillis()
                lifecycleScope.launch { runCatching { com.wingman.app.core.Voxtale.confirmAge() } }
                next()
            },
            isDone = { Prefs.ageConfirmedAt > 0 },
            secondary = "No, I'm under 18",
            onSecondary = {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this@OnboardingActivity)
                    .setTitle("Wingman is for adults")
                    .setMessage("See you when you're 18.")
                    .setCancelable(false)
                    .setPositiveButton("Close") { _, _ -> finishAffinity() }
                    .show()
            }
        ))
        // Hindi and Hinglish verbs change with the speaker ("kar rahi hu" / "kar raha hu"): asked once, so a woman's
        // replies never come out as a man's (core/Gender.fix makes sure of it)
        add(Step(
            "gender", GuideAnimView.Scene.WRITE_AS,
            "How should replies talk about you?",
            "In Hindi and Hinglish, \"main aa rahi hu\" and \"main aa raha hu\" are different. Pick one so your replies sound like you. You can change it in Settings.",
            "", {},
            isDone = { Prefs.myGender != com.wingman.app.core.Gender.AUTO },
            choices = listOf(
                "I'm a woman (\"kar rahi hu\")" to { setGender(com.wingman.app.core.Gender.WOMAN) },
                "I'm a man (\"kar raha hu\")" to { setGender(com.wingman.app.core.Gender.MAN) },
                "Prefer not to say" to { setGender(com.wingman.app.core.Gender.NEUTRAL) }
            )
        ))
        // No look step: Wingman has one look, Classic.
        add(Step(
            "privacy", GuideAnimView.Scene.PRIVACY,
            "Your chats stay yours",
            "What you type on the Wingman keyboard stays on this phone: word suggestions are made on the phone. Only when you tap Wingman above the keys does it look at the chat on screen (as your phone's assistant) and send it to the Voxtale server and its AI provider, just to write replies: not stored, never sold, never used for ads. Password, PIN and payment boxes get plain keys, with nothing read or sent. Auto-reply (off until you turn it on) uses notification access. To sound more like you, Wingman learns from what you send, only on this phone. You can switch everything off anytime.",
            "I understand", {
                Prefs.raw().edit().putBoolean("consentGiven", true).putLong("consentAt", System.currentTimeMillis()).apply()
                next()
            },
            secondary = "Read the privacy policy",
            onSecondary = {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(com.wingman.app.core.Voxtale.PRIVACY_URL))) } catch (_: Exception) {}
            }
        ))
        // The keyboard needs no accessibility, so GPay, PhonePe and bank apps keep working
        add(Step(
            "keyboard", GuideAnimView.Scene.KEYBOARD_ON,
            "Turn on the Wingman keyboard",
            "Find \"Wingman\" in the list and switch it on. Android warns that a keyboard can see what you type: Wingman's typing never leaves your phone, and it needs no accessibility, so payment apps keep working.",
            "Open keyboard settings", { openSettings("keyboard", Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
            isDone = { Perms.keyboardOn(this@OnboardingActivity) }
        ))
        add(Step(
            "default", GuideAnimView.Scene.KEYBOARD_PICK,
            "Make it your keyboard",
            "Pick \"Wingman\" in the list. You'll find “Write with AI” above the keys in every chat.",
            "Choose keyboard", {
                openedSettingsFor = "default"
                getSystemService(android.view.inputmethod.InputMethodManager::class.java).showInputMethodPicker()
            },
            isDone = { Perms.keyboardDefault(this@OnboardingActivity) }
        ))
        add(Step(
            "assistant", GuideAnimView.Scene.ASSISTANT,
            "Let Wingman read the chat",
            "Pick Wingman as your digital assistant. Then Wingman sees the chat on your screen, only when you tap it above the keys. This replaces Google's assistant on a long-press of the home or power button.",
            "Open assistant settings", { openedSettingsFor = "assistant"; com.wingman.app.assist.WingmanAssistService.openSettings(this@OnboardingActivity) },
            isDone = { Perms.assistantOn(this@OnboardingActivity) },
            secondary = "Skip: I'll copy their message instead", onSecondary = { next() }
        ))
        add(Step(
            "done", GuideAnimView.Scene.NOTE_DEMO,
            "You're all set",
            if (com.wingman.app.core.Voxtale.signedIn()) "Tap “Write with AI” above the keys for 3 replies. Or type a note like “politely say no, next Sunday” and tap Wingman: it writes the message. Tap a reply to type it in, then send."
            else "Tap “Write with AI” above the keys for 3 replies. Or type a note like “politely say no, next Sunday” and tap Wingman: it writes the message. Your first 10 replies are free without signing in.",
            "Start using Wingman", { finishOnboarding() }
        ))
    }

    private fun openSettings(id: String, intent: Intent) {
        openedSettingsFor = id
        try { startActivity(intent) } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun askBattery() {
        if (Perms.backgroundOk(this)) { next(); return }
        openedSettingsFor = "battery"
        if (Perms.openBattery(this) == null) openSettings("battery", Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun next() {
        var i = index + 1
        // skip steps that are already done
        while (i < steps.size - 1 && (steps[i].isDone() || steps[i].id == "restricted")) i++
        if (i >= steps.size) { finishOnboarding(); return }
        show(i, animate = true)
    }

    private fun finishOnboarding() {
        Prefs.raw().edit().putBoolean("onboardingDone", true).putBoolean(MOVED, true).putInt("obStep", 0).apply()
        com.wingman.app.core.Analytics.event(if (upgrade) "keyboard_move_done" else "onboarding_done",
            "keyboard" to Perms.keyboardDefault(this).toString(), "assistant" to Perms.assistantOn(this).toString())
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun show(i: Int, animate: Boolean) {
        index = i
        openedSettingsFor = null
        Prefs.raw().edit().putInt("obStep", i).apply()
        renderDots()
        val s = steps[i]
        com.wingman.app.core.Analytics.event("onboarding_step", "step" to s.id)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(8), dp(28), dp(20))
        }
        page.addView(GuideAnimView(this, s.scene), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        page.addView(Design.pill(this, stepLabel(s), Design.VIOLET), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })
        page.addView(Design.title(this, s.title, 28f), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })
        page.addView(Design.body(this, s.body), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        if (s.isDone() && s.choices.isEmpty()) {
            page.addView(Design.pill(this, "Already on", Design.GREEN), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) })
        }

        if (s.choices.isNotEmpty()) {
            // equal answers: the same button each, the first with the room above it
            s.choices.forEachIndexed { i, (label, pick) ->
                page.addView(Design.tonalButton(this, label) { pick() },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = dp(if (i == 0) 20 else 8) })
            }
        } else page.addView(Design.primaryButton(this, if (s.isDone()) "Continue" else s.cta) {
            if (s.isDone()) next() else s.action()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(24) })
        if (s.choices.isNotEmpty()) Unit
        else if (s.secondary != null && !s.isDone()) {
            page.addView(Design.ghostButton(this, s.secondary) { s.onSecondary?.invoke() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        } else {
            page.addView(View(this), LinearLayout.LayoutParams(1, dp(52)))
        }

        content.removeAllViews()
        content.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (animate) {
            // one short fade and slide, easing out
            page.alpha = 0f; page.translationX = dp(12).toFloat()
            page.animate().alpha(1f).translationX(0f).setDuration(280)
                .setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
        }
    }

    private fun stepLabel(s: Step): String = when (s.id) {
        "welcome" -> "Welcome"
        "upgrade" -> "What's new"
        "age" -> "18+"
        "gender" -> "About you"
        "look" -> "Your look"
        "privacy" -> "Privacy"
        "done" -> "Done"
        "autoreply" -> "Optional"
        else -> {
            val perms = steps.filter { it.id !in setOf("welcome", "upgrade", "age", "gender", "look", "privacy", "done", "restricted") }
            val n = perms.indexOfFirst { it.id == (if (s.id == "restricted") "bubble" else s.id) } + 1
            "Step $n of ${perms.size}"
        }
    }

    private fun renderDots() {
        dots.removeAllViews()
        steps.indices.forEach { i ->
            val active = i == index
            dots.addView(View(this).apply {
                background = Design.rounded(
                    if (i <= index) Design.VIOLET else Design.outline(this@OnboardingActivity),
                    dp(4).toFloat()
                )
            }, LinearLayout.LayoutParams(if (active) dp(24) else dp(8), dp(8)).apply { leftMargin = dp(2); rightMargin = dp(2) })
        }
    }

    companion object {
        const val EXTRA_UPGRADE = "upgrade"
        /** Onboarding with the keyboard is done (new people, or people moved over from the bubble). */
        const val MOVED = "keyboardMoveDone"
    }

    @Suppress("unused")
    private fun TextView.center() { gravity = Gravity.CENTER }
}
