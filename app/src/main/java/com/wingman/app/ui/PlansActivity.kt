package com.wingman.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.razorpay.Checkout
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener
import com.wingman.app.core.Billing
import com.wingman.app.core.Prefs
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Recharge: packs of replies (Billing.packs), paid once, added to one balance (kept by the server). In the Play build a pack
 * is bought with Google Play (its price, set higher in Play Console, covers Google's cut); in the sideloaded APK with
 * Razorpay, which can also save UPI Autopay or a card so the balance tops itself up when it runs low ("Auto-recharge").
 * Google Play can't charge by itself, so the Play build has no auto-recharge.
 */
class PlansActivity : AppCompatActivity(), PaymentResultWithDataListener {

    /** A pack: [id] is its name ("popular"), its replies from the server (Billing.replies), [rupees] Wingman's own price (what Razorpay charges); [shown] is Play's price
     *  in the Play build. [daily] stays the replies, so the cards below read it unchanged. */
    private data class Plan(val id: String, val name: String, val rupees: Int, val per: String, var daily: Int, val extras: List<String>) {
        val price get() = "₹$rupees"
        var shown: String = "₹$rupees"
        val perks get() = listOf("$daily replies") + extras
    }

    private val plans = Billing.packs().map { p ->
        Plan(p.id, p.name, p.rupees, "one-time", p.replies,
            (if (p.id == "small") emptyList() else listOf("Auto-reply and \u201csounds like you\u201d")) + "Lasts a year")
    }
    private val dailyViews = mutableMapOf<String, TextView>()
    private val priceViews = mutableMapOf<String, TextView>()
    private lateinit var current: LinearLayout
    private lateinit var currentText: TextView
    private lateinit var manageButton: android.widget.Button
    private lateinit var status: TextView
    private var pendingPlan: String? = null
    private val fromPlay by lazy { Billing.fromPlay(this) }
    /** The pack auto-recharge buys. */
    private val picked = "popular"
    private var autoSwitch: com.google.android.material.materialswitch.MaterialSwitch? = null
    private var autoNote: TextView? = null
    /** Turn auto-recharge on with this purchase (sideloaded app, no saved UPI Autopay or card yet). */
    private var autoWithPurchase = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Checkout.preload(applicationContext)
        // The Play build shows Play's price from the first frame (the last one seen), not Wingman's own
        if (fromPlay) plans.forEach { p -> p.shown = Billing.label(this, p.id).orEmpty() }
        val col = column()
        setScrollContent(col, back = true)
        col.h1("Recharge")
        col.body("Pay once, use them whenever. Each time Wingman writes replies it uses 1, even if you don't send any. An auto-reply uses 1 when it's sent. " +
            (if (com.wingman.app.core.Prefs.chatOn) "In Ask Wingman, each answer uses 1" + (if (com.wingman.app.core.Prefs.chatPicturesOn && com.wingman.app.core.Prefs.chatPictureCost > 1) ", or ${com.wingman.app.core.Prefs.chatPictureCost} with screenshots. " else ". ") else "") + "Replies last a year from your last recharge.")
        if (Prefs.rewardsOn && Voxtale.signedIn()) col.group(16).row("Invite friends, earn free replies",
            "10 free replies for each friend who uses Wingman") { startActivity(Intent(this, RewardsActivity::class.java)) }

        current = col.card(20)
        current.background = Design.rounded(Design.tint(this), dp(Design.shapes().card).toFloat())
        currentText = Design.body(this, "", Design.T_BODY).apply { setTextColor(Design.text(this@PlansActivity)) }
            .also { current.addView(it) }
        manageButton = current.bigButton("Purchase history") { history() }
        if (!fromPlay) {
            // Auto-recharge (Razorpay's UPI Autopay or a saved card): the balance tops itself up when it runs low
            val auto = col.card(12)
            autoSwitch = auto.toggle("Auto-recharge when I'm down to a few replies", false) { on -> setAuto(on) }
            autoNote = Design.body(this, "", Design.T_SMALL).also { auto.addView(it, auto.lp(6)) }
        }

        for (p in plans) {
            val card = col.card()
            // name on the left, price on the right
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.BOTTOM }
            head.addView(Design.title(this, p.name, 20f), LinearLayout.LayoutParams(0, -2, 1f))
            priceViews[p.id] = Design.title(this, p.shown, 26f).apply { fontFeatureSettings = "tnum" }.also { head.addView(it) }
            card.addView(head)
            card.addView(Design.body(this, p.per, Design.T_SMALL).apply { gravity = android.view.Gravity.END }, LinearLayout.LayoutParams(-1, -2))
            p.perks.forEachIndexed { i, perk ->
                val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
                line.addView(android.widget.ImageView(this).apply {
                    setImageDrawable(IconDrawable(context, Icon.CHECK, Design.pinkText(context), 20))
                }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
                line.addView(TextView(this).apply {
                    text = perk; textSize = Design.T_BODY; setTextColor(Design.text(context))
                    if (i == 0) dailyViews[p.id] = this
                }, LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (i == 0) 16 else 8) })
            }
            card.button("Recharge ${p.daily} replies") { choose(p) }
                .let { (it.layoutParams as LinearLayout.LayoutParams).topMargin = dp(20) }
            card.tag = p.id
        }
        status = col.status()
        val freeNote = if (Prefs.freeDaily > 0) " Free replies: ${Prefs.freeDaily} a day, used before your balance." else ""
        col.note(if (fromPlay) "Payments go through Google Play.$freeNote"
                 else "Payments go through Razorpay: UPI, cards or netbanking.$freeNote")

        Billing.onResult = { ok, msg ->
            runOnUiThread {
                status.text = msg
                toast(msg)
                refresh()
                if (ok) finish()
            }
        }
        Billing.onAlternative = { plan, token -> runOnUiThread { razorpay(plan, token) } }
        Billing.onCancel = null
        if (fromPlay) lifecycleScope.launch {
            if (Billing.load(this@PlansActivity)) {
                plans.forEach { p ->
                    Billing.price(p.id)?.let { p.shown = it; priceViews[p.id]?.text = it }
                    col.findViewWithTag<View>(p.id)?.visibility = if (Billing.notOnPlay(p.id)) View.GONE else View.VISIBLE
                }
            }
        }
    }

    /** "daily" for [plan] in /wingman/plans: {"plans": {"pro": {"daily": 75, …}}} (or a list of {"id": "pro", …}). */
    private fun dailyOf(o: JSONObject, plan: String): Int? {
        val ps = o.opt("plans")
        val p = when (ps) {
            is JSONObject -> ps.optJSONObject(plan)
            is org.json.JSONArray -> (0 until ps.length()).map { ps.optJSONObject(it) }.firstOrNull { it?.optString("id") == plan }
            else -> null
        } ?: return null
        return p.optInt("daily", 0).takeIf { it > 0 }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        lifecycleScope.launch { if (Voxtale.refreshPlan()) refresh() }
    }

    override fun onDestroy() {
        Billing.onResult = null
        Billing.onAlternative = null
        super.onDestroy()
    }

    private fun refresh() {
        // the balance card: what's left, today's free ones, and auto-recharge
        current.visibility = if (Voxtale.signedIn()) View.VISIBLE else View.GONE
        val bal = Prefs.balance
        currentText.text = (when { bal > 0 -> "You have $bal replies."; bal < 0 -> "Your balance is $bal replies. ${owed(bal)}"; else -> "Your balance is empty." }) +
            (if (Prefs.freeDaily > 0) " Free today: ${Prefs.freeLeft} of ${Prefs.freeDaily}." else "")
        manageButton.visibility = if (Prefs.paidEver || bal != 0) View.VISIBLE else View.GONE
        val a = Prefs.auto()
        autoSwitch?.let { sw ->
            sw.setOnCheckedChangeListener(null)
            sw.isChecked = a.optBoolean("enabled") || autoWithPurchase
            sw.setOnCheckedChangeListener { _, on -> setAuto(on) }
        }
        autoNote?.text = autoLine(a)
    }

    /** One line under the switch: what auto-recharge does now. */
    private fun autoLine(a: JSONObject): String {
        val pack = a.optString("pack", "popular"); val at = a.optInt("threshold", 50); val price = "₹${Billing.rupeesOf(pack)}"
        return when {
            autoWithPurchase -> "Turns on with this recharge (packs up to ₹$AUTO_MAX_RUPEES): pay with UPI or a card, and your bank lets you approve auto-pay."
            a.optString("status") == "pending" -> "A recharge of ${Billing.replies(pack)} replies is on its way. Your bank debits about a day after its notice."
            a.optString("status") == "failed" -> "Off: the last two recharges didn't go through. Recharge to turn it on again."
            a.optString("status") == "paused" -> "Off: you paused or cancelled it from your UPI app or bank."
            a.optBoolean("enabled") -> "On: when you're down to $at replies, $pack more for $price. Your bank messages you before each debit. At most ₹${a.optInt("month_cap", 50000) / 100} a month."
            else -> "When you're down to $at replies, $pack more for $price, so you never run out. Your bank messages you before each debit."
        }
    }

    /** The switch: on with the saved UPI Autopay or card, or (with none yet) on with the next recharge; off deletes it. */
    private fun setAuto(on: Boolean) {
        if (!Voxtale.signedIn()) { toast("Sign in first"); refresh(); return }
        lifecycleScope.launch {
            try {
                if (on) {
                    val r = Voxtale.autoSet(true, pack = picked)
                    if (r.optBoolean("need_setup")) { autoWithPurchase = true; toast("Pick a pack: auto-recharge turns on when you pay") }
                    else toast("Auto-recharge is on")
                } else {
                    autoWithPurchase = false
                    if (Prefs.auto().optBoolean("enabled") || Prefs.auto().optBoolean("has_token")) { Voxtale.autoOff(); toast("Auto-recharge is off") }
                }
            } catch (e: Exception) { toast(e.message ?: "Couldn't change auto-recharge") }
            refresh()
        }
    }

    /** Purchases, auto-recharges, free credits and each day's use, newest first. */
    private fun history() {
        lifecycleScope.launch {
            val items = runCatching { Voxtale.history() }.getOrNull()
            if (items == null) { toast("Couldn't load your history. Try again."); return@launch }
            val lines = (0 until items.length()).map { items.getJSONObject(it) }.joinToString("\n") { o ->
                val day = android.text.format.DateFormat.format("d MMM", (o.optDouble("created_at") * 1000).toLong())
                val what = historyLabel(o.optString("kind"), o.optString("ref"))
                val d = o.optInt("delta")
                "$day  ·  $what  ${if (d > 0) "+$d" else "$d"}"
            }.ifEmpty { "Nothing yet." }
            MaterialAlertDialogBuilder(this@PlansActivity).setTitle("Purchase history").setMessage(lines)
                .setPositiveButton("Close", null).show()
        }
    }

    private fun choose(p: Plan) = requireAge { chooseNow(p) }

    private fun chooseNow(p: Plan) {
        if (!Voxtale.signedIn()) {
            toast("Sign in with your email first (free), then recharge")
            finish(); return
        }
        // the summary says what's paid (and, with auto-recharge, what will be later); "Confirm and pay" is the yes
        PlanSummarySheet.show(this, summary(p)) { go(p.id) }
    }

    /**
     * What the buyer is about to pay: one price, never split into a fee. Google Play's cut comes out of what Wingman
     * receives, so the buyer pays the same as everywhere else. From Google Play, Play's own price once it has loaded
     * (it shows the buyer's currency); otherwise Wingman's price.
     */
    private fun summary(p: Plan): PlanSummarySheet.Summary {
        val price = if (fromPlay) Billing.label(this, p.id).orEmpty() else p.price
        val perks = p.perks + (if (autoWithPurchase && p.rupees <= AUTO_MAX_RUPEES) listOf("Auto-recharge: ${p.daily} more for $price when you're down to ${Prefs.auto().optInt("threshold", 50)}") else emptyList())
        return PlanSummarySheet.Summary("${p.daily} replies", perks, price, null, price, false,
            if (fromPlay) "By paying you confirm you're 18 or older" else "Pay with UPI, card or netbanking. By paying you confirm you're 18 or older")
    }

    private fun go(plan: String) {
        pendingPlan = plan
        if (!fromPlay) { razorpay(plan, null); return }
        lifecycleScope.launch {
            if (!Billing.buy(this@PlansActivity, plan)) {
                if (Billing.notOnPlay(plan)) { status.text = "That pack isn't on Google Play yet. Pick another one."; return@launch }
                if (!Billing.inIndia(this@PlansActivity)) { status.text = Billing.cantSell(); return@launch }
                status.text = "Google Play isn't available right now, so here's Razorpay (UPI, cards)."
                razorpay(plan, null)
            }
        }
    }

    /** Opens Razorpay's checkout ("Wingman") for [plan]; [playToken] when the buyer picked Razorpay on Play's choice screen. */
    private fun razorpay(plan: String, playToken: String?) {
        pendingPlan = plan
        status.text = "Opening payment…"
        lifecycleScope.launch {
            try {
                val o = try { Voxtale.billingStart(plan, auto = autoWithPurchase && playToken == null, playToken = playToken) }
                    catch (e: com.wingman.app.core.NeedAge) {
                        // the server hasn't had this phone's answer yet: send it (or ask), then once more
                        if (Prefs.ageConfirmedAt == 0L) { status.text = ""; requireAge { razorpay(plan, playToken) }; return@launch }
                        Voxtale.confirmAge(); Voxtale.billingStart(plan, auto = autoWithPurchase && playToken == null, playToken = playToken)
                    }
                val options = JSONObject()
                    .put("name", o.optString("name", "Wingman"))
                    .put("description", o.optString("description"))
                    .put("image", o.optString("image"))
                    .put("currency", o.optString("currency", "INR"))
                    .put("amount", o.optInt("amount"))
                    .put("theme", JSONObject().put("color", "#DB0A70"))
                    .put("prefill", JSONObject().put("email", o.optString("email")))
                options.put("order_id", o.getString("order_id"))
                // auto-recharge: the same payment saves UPI Autopay or the card (Razorpay's recurring flag)
                if (o.optBoolean("recurring")) options.put("customer_id", o.getString("customer_id")).put("recurring", "1")
                Checkout().apply { setKeyID(o.getString("key_id")) }.open(this@PlansActivity, options)
                status.text = ""
            } catch (e: Exception) {
                status.text = e.message ?: "Couldn't open the payment"
            }
        }
    }

    override fun onPaymentSuccess(paymentId: String?, data: PaymentData?) {
        val d = data?.data
        val sub = d?.optString("razorpay_subscription_id")?.takeIf { it.isNotBlank() }
        val order = data?.orderId?.takeIf { it.isNotBlank() } ?: d?.optString("razorpay_order_id")?.takeIf { it.isNotBlank() }
        status.text = "Payment done. Adding your replies…"
        lifecycleScope.launch {
            try {
                val r = Voxtale.billingVerify(paymentId.orEmpty(), data?.signature.orEmpty(), sub, if (sub == null) order else null)
                Voxtale.refreshPlan()
                autoWithPurchase = false
                if (r.optBoolean("pending")) {
                    status.text = "Paid. Your replies arrive in a minute or two."
                } else {
                    toast("${r.optInt("replies").takeIf { it > 0 } ?: pendingPlan?.let { Billing.replies(it) } ?: ""} replies added")
                    finish()
                }
            } catch (e: Exception) {
                status.text = "Paid. Your replies arrive in a minute or two. (${e.message})"
            }
            refresh()
        }
    }

    override fun onPaymentError(code: Int, description: String?, data: PaymentData?) {
        status.text = if (code == Checkout.PAYMENT_CANCELED) "Payment cancelled. Nothing was charged."
        else "Payment didn't go through. Try again or pick another way to pay."
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    companion object {
        /** The biggest pack auto-recharge can buy (the server's WINGMAN_AUTO_MAX). A bigger one is only ever paid once. */
        private const val AUTO_MAX_RUPEES = 199
        /** Where the plans were opened from (home, settings, update…), for the paywall_view event. */
        const val EXTRA_SOURCE = "source"
    }
}
