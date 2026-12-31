package com.wingman.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.wingman.app.core.Billing
import com.wingman.app.core.GoogleSignIn
import com.wingman.app.core.Prefs
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.launch

/**
 * Sign in or recharge from the keyboard without leaving the chat. This screen is see-through: over the chat it shows
 * only Google's account sheet (sign in) or a sheet of packs and then Google Play's payment sheet (recharge), and closes
 * when that's done, so the person is back in the chat with the keyboard. Whatever can't be done here (no Google account,
 * the sideloaded app's Razorpay) goes on to the full screen in the app.
 */
class QuickActivity : AppCompatActivity() {

    companion object {
        private const val MODE = "mode"
        fun signIn(ctx: Context) = ctx.startActivity(Intent(ctx, QuickActivity::class.java).putExtra(MODE, "signin").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        /** The keyboard's update pill: Play's update over the chat. */
        fun update(ctx: Context) = ctx.startActivity(Intent(ctx, QuickActivity::class.java).putExtra(MODE, "update").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun recharge(ctx: Context) = ctx.startActivity(Intent(ctx, QuickActivity::class.java).putExtra(MODE, "buy").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        when (intent.getStringExtra(MODE)) {
            "update" -> com.wingman.app.core.Updater.startFromKeyboard(this) { handled ->
                if (!handled) startActivity(Intent(this, HomeActivity::class.java)
                    .putExtra(com.wingman.app.core.Updater.EXTRA_SHOW_UPDATE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            }
            "buy" -> if (!Voxtale.signedIn()) adult { signIn(thenBuy = true) } else adult { packs() }
            else -> adult { signIn(thenBuy = false) }
        }
    }

    /** 18 or older, asked once; closing the question closes this see-through screen too. */
    private fun adult(then: () -> Unit) {
        if (Prefs.ageConfirmedAt > 0) { then(); return }
        var answered = false
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Are you 18 or older?")
            .setMessage("Wingman uses AI to help write personal messages, so it's only for adults.")
            .setPositiveButton("Yes, I'm 18 or older") { _, _ ->
                answered = true
                Prefs.ageConfirmedAt = System.currentTimeMillis()
                lifecycleScope.launch { runCatching { Voxtale.confirmAge() } }
                then()
            }
            .setNegativeButton("No, I'm under 18") { _, _ -> toast("Wingman is for adults. See you when you're 18.") }
            .setOnDismissListener { if (!answered) finish() }
            .show()
    }

    private fun toast(m: String) = Toast.makeText(applicationContext, m, Toast.LENGTH_LONG).show()

    // ------------------------------------------------------------------------------------------------ sign in
    private fun signIn(thenBuy: Boolean) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                val token = GoogleSignIn.idToken(this@QuickActivity)
                Voxtale.signInWithGoogle(token, Prefs.ageConfirmedAt > 0)
                runCatching { Voxtale.refreshPlan() }
                busy = false
                if (thenBuy) { packs(); return@launch }
                toast("You're signed in" + (if (Prefs.planLeft > 0) ": ${Prefs.planLeft} replies. Tap the Wingman icon again." else ". Tap the Wingman icon again."))
                finish()
            } catch (e: GoogleSignIn.Cancelled) {
                finish()
            } catch (e: Exception) {
                // no Google account, or Google refused: the full sign-in screen has email too
                toast(e.message ?: "Google sign-in didn't work here. Use your email instead.")
                startActivity(Intent(this@QuickActivity, SignInActivity::class.java))
                finish()
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ recharge
    private fun packs() {
        // Razorpay (the sideloaded app, or no Play) needs its own screen
        if (!Billing.fromPlay(this)) { startActivity(Intent(this, PlansActivity::class.java)); finish(); return }
        lifecycleScope.launch {
            Billing.load(this@QuickActivity)
            val sheet = BottomSheetDialog(this@QuickActivity)
            val col = LinearLayout(this@QuickActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(20), dp(24), dp(28))
            }
            col.addView(Design.title(this@QuickActivity, "Get more replies", Design.T_TITLE), col.lp())
            col.addView(Design.body(this@QuickActivity, "Lasts a year. Pay with Google Play.", Design.T_SMALL), col.lp(4))
            for (id in Billing.packs().map { it.id }.filterNot { Billing.notOnPlay(it) }) {
                val price = Billing.label(this@QuickActivity, id) ?: continue
                col.addView(LinearLayout(this@QuickActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = Design.pressable(this@QuickActivity, Design.rounded(Design.surface(context), dp(14).toFloat(), Design.outline(context), dp(1)), dp(14).toFloat())
                    setPadding(dp(18), dp(14), dp(18), dp(14))
                    addView(TextView(context).apply {
                        text = "${Billing.replies(id)} replies"; textSize = Design.T_BODY; typeface = Design.font(600); setTextColor(Design.text(context))
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(TextView(context).apply {
                        text = price; textSize = Design.T_BODY; typeface = Design.font(600); setTextColor(Design.pinkText(context))
                    })
                    isClickable = true
                    setOnClickListener { sheet.setOnDismissListener(null); sheet.dismiss(); buy(id) }
                }, col.lp(10))
            }
            sheet.setContentView(androidx.core.widget.NestedScrollView(this@QuickActivity).apply { addView(col) })
            sheet.setOnDismissListener { finish() }
            sheet.show()
        }
    }

    private fun buy(plan: String) {
        Billing.onResult = { ok, msg ->
            runOnUiThread { toast(msg + if (ok) ". Tap the Wingman icon again." else ""); finish() }
        }
        Billing.onCancel = { runOnUiThread { finish() } }
        lifecycleScope.launch {
            if (!Billing.buy(this@QuickActivity, plan)) {
                toast(Billing.cantSell()); finish()
            }
        }
    }

    // Play's full-screen (required) update answers here: whatever it says, this see-through screen is done
    @Deprecated("Play's IMMEDIATE update still answers through onActivityResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        finish()
    }

    override fun onDestroy() {
        // the purchase itself carries on in Billing (and the server) if this closes first
        if (isFinishing) { Billing.onResult = null; Billing.onCancel = null }
        super.onDestroy()
    }
}
