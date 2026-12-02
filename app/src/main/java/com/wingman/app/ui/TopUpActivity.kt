package com.wingman.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.razorpay.Checkout
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener
import com.wingman.app.core.Analytics
import com.wingman.app.core.Billing
import com.wingman.app.core.Prefs
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * "You're out of replies": recharge the popular pack in one tap, opened from the bubble's panel when the server says the
 * free replies and the balance are used up. A card over the
 * chat: one tap buys it through Google Play in the Play build (Play may offer Razorpay first, see Billing) or Razorpay in
 * the sideloaded one. It runs in its own task, so when it closes the person is back in their chat; the bubble works again
 * at once. "See plans" opens the monthly plans instead.
 */
class TopUpActivity : AppCompatActivity(), PaymentResultWithDataListener {

    private lateinit var status: TextView
    private lateinit var buy: TextView
    private val fromPlay by lazy { Billing.fromPlay(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The look's theme gives every window its page colour: this one stays see-through, the chat dimmed behind the card
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.45f)
        val pal = Design.palette(this)
        val n = PACK
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.rounded(pal.surface, dp(24).toFloat())
            setPadding(dp(24), dp(24), dp(24), dp(16))
            isClickable = true                    // a tap on the card doesn't close it
        }
        card.addView(Design.title(this, "You're out of replies", 22f))
        card.addView(Design.body(this, "Recharge ${Billing.replies(n)} replies and keep going. They last a year, and your ${Prefs.freeDaily} free replies come back at 5:30 am India time."),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        buy = Design.primaryButton(this, label()) { requireAge { start() } }
        card.addView(buy, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(20) })
        status = TextView(this).apply { textSize = Design.T_SMALL; setTextColor(pal.textDim); gravity = Gravity.CENTER }
        card.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        card.addView(Design.ghostButton(this, "Other packs") {
            startActivity(Intent(this, PlansActivity::class.java).putExtra(PlansActivity.EXTRA_SOURCE, "bubble_limit")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        })
        card.addView(Design.ghostButton(this, "Not now") { finish() })

        val root = FrameLayout(this).apply { setOnClickListener { finish() } }
        root.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(24)) })
        setContentView(root)

        Billing.onResult = { ok, msg -> runOnUiThread { if (ok) done() else status.text = msg } }
        Billing.onAlternative = { plan, token -> runOnUiThread { razorpay(plan, token) } }
        if (fromPlay) lifecycleScope.launch { if (Billing.load(this@TopUpActivity)) buy.text = label() }
        else Checkout.preload(applicationContext)
        Analytics.event("paywall_view", "source" to "bubble_limit_topup")
    }

    /** "Get 50 more · ₹9": Play's own price when it has loaded, else the server's. */
    private fun label() = "Recharge ${Billing.replies(PACK)} replies · ${Billing.price(PACK) ?: "₹${Billing.RUPEES[PACK]}"}"

    private fun start() {
        if (!Voxtale.signedIn()) {
            Toast.makeText(this, "Sign in to Wingman first", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish(); return
        }
        if (!fromPlay) { razorpay(PACK, null); return }
        Analytics.event("begin_checkout", "plan" to PACK, "method" to "play")
        lifecycleScope.launch {
            if (!Billing.buy(this@TopUpActivity, PACK)) {
                status.text = "Google Play isn't available right now, so here's Razorpay (UPI, cards)."
                razorpay(PACK, null)
            }
        }
    }

    private fun razorpay(plan: String, playToken: String?) {
        Analytics.event("begin_checkout", "plan" to plan, "method" to "razorpay")
        status.text = "Opening payment…"
        lifecycleScope.launch {
            try {
                val o = try { Voxtale.billingStart(plan, auto = false, playToken = playToken) }
                    catch (e: com.wingman.app.core.NeedAge) {
                        // the server hasn't had this phone's answer yet: send it (or ask), then once more
                        if (Prefs.ageConfirmedAt == 0L) { status.text = ""; requireAge { razorpay(plan, playToken) }; return@launch }
                        Voxtale.confirmAge(); Voxtale.billingStart(plan, auto = false, playToken = playToken)
                    }
                val options = JSONObject()
                    .put("name", o.optString("name", "Wingman"))
                    .put("description", o.optString("description"))
                    .put("image", o.optString("image"))
                    .put("currency", o.optString("currency", "INR"))
                    .put("amount", o.optInt("amount"))
                    .put("order_id", o.getString("order_id"))
                    .put("theme", JSONObject().put("color", "#DB0A70"))
                    .put("prefill", JSONObject().put("email", o.optString("email")))
                Checkout().apply { setKeyID(o.getString("key_id")) }.open(this@TopUpActivity, options)
                status.text = ""
            } catch (e: Exception) {
                status.text = e.message ?: "Couldn't open the payment"
            }
        }
    }

    override fun onPaymentSuccess(paymentId: String?, data: PaymentData?) {
        val order = data?.orderId?.takeIf { it.isNotBlank() } ?: data?.data?.optString("razorpay_order_id")
        status.text = "Paid. Adding your replies…"
        lifecycleScope.launch {
            try {
                val r = Voxtale.billingVerify(paymentId.orEmpty(), data?.signature.orEmpty(), null, order)
                if (r.optBoolean("pending")) { status.text = "Paid. Your replies arrive in a minute or two."; return@launch }
                Analytics.event("purchase", "item_id" to "wingman_pack_$PACK", "payment" to "razorpay",
                    "value" to (Billing.RUPEES[PACK] ?: 0).toDouble(), "currency" to "INR")
                done()
            } catch (e: Exception) {
                status.text = "Paid. Your replies arrive in a minute or two. (${e.message})"
            }
        }
    }

    override fun onPaymentError(code: Int, description: String?, data: PaymentData?) {
        status.text = if (code == Checkout.PAYMENT_CANCELED) "Payment cancelled. Nothing was charged."
        else "Payment didn't go through. Try again or pick another way to pay."
    }

    /** Bought: back to the chat, where the bubble now has the new replies. */
    private fun done() {
        lifecycleScope.launch {
            Voxtale.refreshPlan()
            Toast.makeText(this@TopUpActivity, "${Billing.replies(PACK)} replies added. Tap the bubble.", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onDestroy() {
        Billing.onResult = null
        Billing.onAlternative = null
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        /** The pack offered here: the popular one (more in "Other packs"). */
        const val PACK = "popular"
    }
}
