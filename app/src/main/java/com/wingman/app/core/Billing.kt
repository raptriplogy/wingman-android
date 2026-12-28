package com.wingman.app.core

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.UserChoiceBillingListener
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Google Play Billing for Wingman's plans. Plus, Pro and Max are Play subscriptions (one monthly base plan each), the Week
 * Pass a one-time product. User choice billing is switched on: where Google allows it (India, once the app is enrolled in
 * Play Console), Play first asks the buyer "Google Play or Razorpay?", and picking Razorpay calls [onAlternative] with
 * Google's token instead of charging through Play. Every purchase goes to the server (/wingman/play/verify), which checks
 * it with Google, acknowledges it and turns the plan on; [sync] sends owned purchases again when the app opens.
 */
object Billing : PurchasesUpdatedListener {
    /** The recharge packs, Play consumables the server consumes so they can be bought again. Their reply counts come
     *  from the server ([replies]), so a pack can grow without a new Play product. */
    val PRODUCTS = linkedMapOf("small" to "wingman_pack_small", "popular" to "wingman_pack_popular", "value" to "wingman_pack_value",
        "big" to "wingman_pack_big")
    private val DEFAULT_REPLIES = mapOf("small" to 75, "popular" to 250, "value" to 600, "big" to 1500)

    /** Replies in [pack]: what /wingman/me last said, else the defaults. */
    fun replies(pack: String): Int {
        val arr = runCatching { org.json.JSONArray(com.wingman.app.core.Prefs.packsJson) }.getOrNull()
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == pack && o.optInt("replies") > 0) return o.optInt("replies")
        }
        return DEFAULT_REPLIES[pack] ?: 0
    }
    private val INAPP = PRODUCTS.values.toList()
    private val SUBS = emptySet<String>()
    /** Wingman's own prices in rupees (what Razorpay charges); also the purchase event's value when Play's isn't in rupees. */
    val RUPEES = mapOf("small" to 19, "popular" to 49, "value" to 99, "big" to 199)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var client: BillingClient? = null
    val details = mutableMapOf<String, ProductDetails>()

    /** Called after a purchase changed the plan (the screen refreshes) or failed (the message to show). */
    var onResult: ((ok: Boolean, message: String) -> Unit)? = null
    /** Play's payment sheet was closed without paying (the keyboard's quick recharge closes then). */
    var onCancel: (() -> Unit)? = null
    /** The buyer picked Razorpay on Play's choice screen: open Razorpay for [plan] with Google's [token]. */
    var onAlternative: ((plan: String, token: String) -> Unit)? = null

    /** Installed from the Play Store: Play Billing works. The sideloaded APK pays with Razorpay directly. */
    fun fromPlay(ctx: Context): Boolean = try {
        val installer = if (android.os.Build.VERSION.SDK_INT >= 30)
            ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
        else @Suppress("DEPRECATION") ctx.packageManager.getInstallerPackageName(ctx.packageName)
        installer == "com.android.vending"
    } catch (e: Exception) { false }

    /** The phone's country ("IN", "PK"): Play's answer (the account's Play country) once it is known, else the SIM's,
     *  else the phone's region. */
    fun country(ctx: Context): String {
        val play = Prefs.raw().getString("playCountry", null).orEmpty()
        if (play.isNotBlank()) return play.uppercase(java.util.Locale.ROOT)
        val sim = try {
            (ctx.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager)?.simCountryIso.orEmpty()
        } catch (e: Exception) { "" }
        return sim.ifBlank { java.util.Locale.getDefault().country }.uppercase(java.util.Locale.ROOT)
    }

    /** Razorpay and rupee prices are only for India: elsewhere the Play build sells through Google Play alone. */
    fun inIndia(ctx: Context) = country(ctx) == "IN"

    /** Play answered, but has no packs for this country (or it never answered): what to tell a buyer outside India. */
    private var noPacks = false
    fun cantSell() = if (noPacks) "Recharge isn't available in your country yet." else "Google Play isn't available right now. Try again in a minute."

    /** The price to show for [plan]: Play's, else Wingman's own in rupees for a buyer in India, else null (not known yet). */
    fun label(ctx: Context, plan: String): String? = price(plan) ?: if (inIndia(ctx)) "₹${RUPEES[plan]}" else null

    private suspend fun ready(ctx: Context): BillingClient? {
        client?.takeIf { it.isReady }?.let { return it }
        val c = client ?: BillingClient.newBuilder(ctx.applicationContext)
            .setListener(this)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableUserChoiceBilling(UserChoiceBillingListener { choice ->
                val productId = choice.products.firstOrNull()?.id
                val plan = PRODUCTS.entries.firstOrNull { it.value == productId }?.key
                if (plan != null) onAlternative?.invoke(plan, choice.externalTransactionToken)
            })
            .build().also { client = it }
        val ok = suspendCancellableCoroutine { cont ->
            c.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(r: BillingResult) {
                    if (cont.isActive) cont.resume(r.responseCode == BillingClient.BillingResponseCode.OK)
                }
                override fun onBillingServiceDisconnected() {
                    if (cont.isActive) cont.resume(false)
                }
            })
        }
        return if (ok) c else null
    }

    /** Loads Play's prices (shown in the buyer's currency). False when Play isn't reachable. */
    suspend fun load(ctx: Context): Boolean {
        val c = ready(ctx) ?: return false
        c.getBillingConfigAsync(com.android.billingclient.api.GetBillingConfigParams.newBuilder().build()) { r, config ->
            val country = config?.countryCode
            if (r.responseCode == BillingClient.BillingResponseCode.OK && !country.isNullOrBlank())
                Prefs.raw().edit().putString("playCountry", country).apply()
        }
        for ((type, ids) in listOf(BillingClient.ProductType.SUBS to SUBS.toList(), BillingClient.ProductType.INAPP to INAPP)) {
            if (ids.isEmpty()) continue
            val params = QueryProductDetailsParams.newBuilder().setProductList(ids.map {
                QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build()
            }).build()
            val res = c.queryProductDetails(params)
            if (type == BillingClient.ProductType.INAPP)
                noPacks = res.billingResult.responseCode == BillingClient.BillingResponseCode.OK && res.productDetailsList.isNullOrEmpty()
            res.productDetailsList?.forEach { details[it.productId] = it }
        }
        return details.isNotEmpty()
    }

    /**
     * Play's price for a plan ("₹59"), or null in the sideloaded app and before Play's prices first loaded. Play's prices
     * are higher than Wingman's own (they cover Google's cut), so every screen of the Play build shows this one: the
     * last price seen is kept on the phone, for the bubble (which never loads Play) and for the moment before [load].
     */
    fun price(plan: String): String? {
        val d = details[PRODUCTS[plan]]
        val live = d?.oneTimePurchaseOfferDetails?.formattedPrice
            ?: d?.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
        if (live != null) {
            val clean = live.removeSuffix(".00")
            if (Prefs.raw().getString("playPrice_$plan", null) != clean) Prefs.raw().edit().putString("playPrice_$plan", clean).apply()
            return clean
        }
        return Prefs.raw().getString("playPrice_$plan", null)
    }

    /** Opens Play's purchase sheet for [plan]. False when Play can't sell it here (then the caller offers Razorpay). */
    suspend fun buy(activity: Activity, plan: String): Boolean {
        val c = ready(activity) ?: return false
        if (details.isEmpty()) load(activity)
        val d = details[PRODUCTS[plan]] ?: return false
        val product = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d)
        d.subscriptionOfferDetails?.firstOrNull()?.offerToken?.let { product.setOfferToken(it) }
        val flow = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(product.build()))
            .apply { if (Prefs.billingTag.isNotBlank()) setObfuscatedAccountId(Prefs.billingTag) }
            .build()
        return c.launchBillingFlow(activity, flow).responseCode == BillingClient.BillingResponseCode.OK
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> purchases?.forEach { p -> scope.launch { send(p, announce = true) } }
            BillingClient.BillingResponseCode.USER_CANCELED -> onCancel?.invoke()
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> onResult?.invoke(false, "You already have this plan. Pull down to refresh.")
            else -> onResult?.invoke(false, "Google Play couldn't finish the payment (${result.debugMessage.ifBlank { "code ${result.responseCode}" }}).")
        }
    }

    /** Sends one purchase to the server. Pending ones (cash or UPI still processing) wait for Play to call again. */
    private suspend fun send(p: Purchase, announce: Boolean) {
        if (p.purchaseState == Purchase.PurchaseState.PENDING) {
            if (announce) onResult?.invoke(false, "Payment is processing. Your plan turns on as soon as Google confirms it.")
            return
        }
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED || !Voxtale.signedIn()) return
        val productId = p.products.firstOrNull() ?: return
        try {
            Voxtale.playVerify(productId, p.purchaseToken)
            Voxtale.refreshPlan()
            val plan = PRODUCTS.entries.first { it.value == productId }.key
            if (announce) {
                onResult?.invoke(true, "${replies(plan)} replies added")
            }
        } catch (e: Exception) {
            // The server acknowledges; if it couldn't be reached, acknowledge here so Google doesn't refund it after 3 days,
            // and the next sync turns the plan on.
            if (!p.isAcknowledged) client?.acknowledgePurchase(
                AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) {}
            if (announce) onResult?.invoke(false, "Paid. Turning your plan on failed for now (${e.message}); it will try again next time you open Wingman.")
        }
    }

    /** Sends the purchases this Google account owns to the server again (renewals, a purchase the app never reported). */
    fun sync(ctx: Context) = scope.launch {
        if (!fromPlay(ctx)) return@launch
        // Play's prices, kept on the phone for the bubble and the first moment of the plans screen (see price)
        if (details.isNotEmpty() || load(ctx)) PRODUCTS.keys.forEach { price(it) }
        if (!Voxtale.signedIn()) return@launch
        val c = ready(ctx) ?: return@launch
        for (type in listOf(BillingClient.ProductType.SUBS, BillingClient.ProductType.INAPP)) {
            val res = c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build())
            res.purchasesList.forEach { send(it, announce = false) }
        }
    }

    /** The price paid in rupees: Play's own when it is in INR, else Wingman's list price. */
    private fun rupees(plan: String): Double {
        val d = details[PRODUCTS[plan]]
        val phase = d?.oneTimePurchaseOfferDetails?.let { it.priceAmountMicros to it.priceCurrencyCode }
            ?: d?.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.let { it.priceAmountMicros to it.priceCurrencyCode }
        return if (phase != null && phase.second == "INR") phase.first / 1_000_000.0 else (RUPEES[plan] ?: 0).toDouble()
    }

    fun planName(plan: String) = if (plan in PRODUCTS) "${replies(plan)} replies" else "Wingman"
}
