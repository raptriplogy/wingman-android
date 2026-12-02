package com.wingman.app.ui

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wingman.app.core.Prefs
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.launch

/**
 * Sign in with one tap on "Continue with Google" (core/GoogleSignIn), or with an email and a 6-digit code, one step on
 * screen at a time: the email, then the code. A new account needs the 18+ answer (onboarding, or asked here once). No password. Closes
 * itself once signed in.
 */
class SignInActivity : AppCompatActivity() {

    private lateinit var stepEmail: LinearLayout
    private lateinit var stepCode: LinearLayout
    private lateinit var emailBox: EditText
    private lateinit var codeBox: EditText
    private lateinit var sentTo: TextView
    private lateinit var emailStatus: TextView
    private lateinit var codeStatus: TextView
    private lateinit var googleStatus: TextView
    private var googleBusy = false
    private var onCode = false
    private val backToEmail = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showEmail()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = column()
        setScrollContent(col, back = true)
        col.h1("Sign in")
        col.body("It's free, and you get more replies every day. One tap with Google, or we email you a code.")

        // ------------------------------------------------------------ 1. Google, or the email
        stepEmail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(stepEmail, col.lp(8))
        stepEmail.addView(googleButton(), stepEmail.lp(16))
        googleStatus = stepEmail.status().apply { visibility = View.GONE }
        stepEmail.addView(orLine(), stepEmail.lp(20))
        emailBox = stepEmail.field("Your email", Prefs.voxtaleEmail, "you@example.com").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_SEND) { sendCode(); true } else false }
        }
        emailStatus = stepEmail.status().apply { visibility = View.GONE }
        stepEmail.addView(Design.tonalButton(this, "Send me a code") { sendCode() }, stepEmail.lp(12))
        stepEmail.textButton("I already have a code") { if (validEmail() != null) showCode() }

        // ------------------------------------------------------------ 2. the code
        stepCode = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(stepCode, col.lp(8))
        sentTo = stepCode.body("")
        codeBox = stepCode.field("6-digit code from the email", "", "123456", number = true).apply {
            filters = arrayOf(InputFilter.LengthFilter(6))
            textSize = 22f; letterSpacing = 0.2f; typeface = Design.font(600)
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { signIn(); true } else false }
        }
        codeStatus = stepCode.status().apply { visibility = View.GONE }
        stepCode.bigButton("Sign in") { signIn() }
        stepCode.textButton("Use a different email") { showEmail() }

        // Back from the code step returns to the email step.
        onBackPressedDispatcher.addCallback(this, backToEmail)
        if (savedInstanceState?.getBoolean("onCode") == true) showCode() else showEmail()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("onCode", onCode)
    }

    private fun showEmail() {
        onCode = false; backToEmail.isEnabled = false
        stepEmail.visibility = View.VISIBLE; stepCode.visibility = View.GONE
    }

    private fun showCode() {
        onCode = true; backToEmail.isEnabled = true
        sentTo.text = "If ${emailBox.text.toString().trim()} can sign in, a code is on its way. Check spam too."
        stepEmail.visibility = View.GONE; stepCode.visibility = View.VISIBLE
        codeBox.requestFocus()
    }

    private fun validEmail(): String? {
        val email = emailBox.text.toString().trim()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) { emailStatus.say("Enter a valid email", bad = true); return null }
        return email
    }

    private fun sendCode() = requireAge { sendCodeNow() }

    private fun sendCodeNow() {
        val email = validEmail() ?: return
        emailStatus.say("Sending…")
        lifecycleScope.launch {
            try {
                Voxtale.requestCode(email, Prefs.ageConfirmedAt > 0)
                Prefs.voxtaleEmail = email
                emailStatus.say("")
                showCode()
            } catch (e: Exception) { emailStatus.say(e.message ?: "Couldn't send the code", bad = true) }
        }
    }

    private fun signIn() {
        val email = emailBox.text.toString().trim()
        val code = codeBox.text.toString().filter { it.isDigit() }
        if (code.length != 6) { codeStatus.say("Enter the 6-digit code", bad = true); return }
        codeStatus.say("Signing in…")
        lifecycleScope.launch {
            try {
                Voxtale.verify(email, code)
                com.wingman.app.core.Analytics.event("login", "method" to "email")
                Voxtale.refreshPlan()
                android.widget.Toast.makeText(this@SignInActivity, "You're signed in", android.widget.Toast.LENGTH_SHORT).show()
                finish()
            } catch (e: Exception) { codeStatus.say(e.message ?: "Couldn't sign in", bad = true) }
        }
    }

    /** "Continue with Google", in Google's own button style: white, the four-colour G, dark text. */
    private fun googleButton() = com.google.android.material.button.MaterialButton(this).apply {
        text = "Continue with Google"; isAllCaps = false; textSize = Design.T_BODY; typeface = Design.font(600); letterSpacing = 0f
        cornerRadius = dp(Design.shapes().button); minHeight = dp(Design.shapes().buttonH); minimumHeight = dp(Design.shapes().buttonH); insetTop = 0; insetBottom = 0
        stateListAnimator = null; elevation = 0f
        backgroundTintList = android.content.res.ColorStateList.valueOf(if (Design.isDark(context)) 0xFF131314.toInt() else 0xFFFFFFFF.toInt())
        setTextColor(if (Design.isDark(context)) 0xFFE3E3E3.toInt() else 0xFF1F1F1F.toInt())
        strokeColor = android.content.res.ColorStateList.valueOf(if (Design.isDark(context)) 0xFF8E918F.toInt() else 0xFF747775.toInt())
        strokeWidth = dp(1)
        icon = androidx.core.content.ContextCompat.getDrawable(context, com.wingman.app.R.drawable.ic_google)
        iconTint = null; iconSize = dp(20); iconPadding = dp(12)
        iconGravity = com.google.android.material.button.MaterialButton.ICON_GRAVITY_TEXT_START
        setOnClickListener { google() }
    }

    /** A hairline with "or use your email" in the middle. */
    private fun orLine() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
        fun line() = View(context).apply { setBackgroundColor(Design.outline(context)) }
        addView(line(), LinearLayout.LayoutParams(0, dp(1), 1f))
        addView(Design.body(context, "or use your email", Design.T_SMALL), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12); marginEnd = dp(12) })
        addView(line(), LinearLayout.LayoutParams(0, dp(1), 1f))
    }

    private fun google() = requireAge { googleNow() }

    private fun googleNow() {
        if (googleBusy) return
        googleBusy = true
        googleStatus.say("Opening Google…")
        lifecycleScope.launch {
            try {
                val token = com.wingman.app.core.GoogleSignIn.idToken(this@SignInActivity)
                googleStatus.say("Signing in…")
                Voxtale.signInWithGoogle(token, Prefs.ageConfirmedAt > 0)
                com.wingman.app.core.Analytics.event("login", "method" to "google")
                android.widget.Toast.makeText(this@SignInActivity, "You're signed in", android.widget.Toast.LENGTH_SHORT).show()
                finish()
            } catch (e: com.wingman.app.core.GoogleSignIn.Cancelled) {
                googleStatus.say("")
            } catch (e: Exception) {
                val m = e.message.orEmpty()
                googleStatus.say(when {
                    "18 or older" in m -> "Wingman is for adults. Confirm you're 18 or older, then try again."
                    "different Google account" in m -> "That email is already linked to another Google account. Use your email below instead."
                    else -> m.ifBlank { "Couldn't sign in with Google. Use your email below instead." }
                }, bad = true)
            } finally { googleBusy = false }
        }
    }

    private fun TextView.say(m: String, bad: Boolean = false) {
        text = m
        setTextColor(if (bad) Design.dangerText(context) else Design.textDim(context))
        visibility = if (m.isEmpty()) View.GONE else View.VISIBLE
    }
}
