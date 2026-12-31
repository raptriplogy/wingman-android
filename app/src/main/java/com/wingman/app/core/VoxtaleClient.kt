package com.wingman.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** A friendly, user-facing error. */
open class AiException(message: String) : Exception(message)

/** A guest used its free replies: the person should sign in (free). */
class NeedSignIn(message: String) : AiException(message)

/** Something only Wingman Pro can do (away mode). */
class NeedPro(message: String) : AiException(message)

/** Today's replies are used up (the server answered with X-Wingman-Need: limit). */
class LimitHit(message: String) : AiException(message)

/** The server needs the 18+ answer first (X-Wingman-Need: age): ask, POST /wingman/age, then try again. */
class NeedAge(message: String) : AiException(message)

/** This build is too old for the server (HTTP 426, X-Wingman-Need: update): Wingman must be updated to keep replying. */
class NeedUpdate(message: String) : AiException(message)

/** The server couldn't be reached (no internet, a timeout). */
class NetworkError(message: String) : AiException(message)

/** Ask Wingman: this message's id can't be used again (answered and paid for, but the answer is lost): send it with a new one. */
class NewIdNeeded : AiException("Please send that message again.")

/** Ask Wingman: an earlier try of this message is still being answered. */
private class StillWriting : AiException("Wingman is still answering that one.")

/** The guest pass is no longer valid (a newer one was made for this phone): get a new one and try again. */
private class GuestExpired : AiException("guest pass expired")

/** Anything that can turn a prompt (+ optional screenshot) into text. */
interface AiClient {
    suspend fun complete(
        system: String,
        userText: String,
        imageJpegBase64: String? = null,
        maxTokens: Int = 1200,
        wantJson: Boolean = true,
        kind: String = "reply"       // "reply", "away" or "style": the server keeps away mode for Pro
    ): String

    /** The prompts are built on the server: [task] is "reply", "away" or "style", [facts] what the prompt needs (the chat,
     *  tone, instruction, language, the user's style for this person...). Returns the model's raw answer. */
    suspend fun write(task: String, facts: JSONObject, imageJpegBase64: String? = null): String
}

/**
 * Wingman's own API (a separate hosted server, every route under api.voxtale.live/wingman/) runs the AI, so no AI key ships in the app.
 * The person signs in with their Voxtale account (an emailed 6-digit code); the server keeps the daily free-reply cap.
 */
object Voxtale {
    private val base get() = com.wingman.app.BuildConfig.VOXTALE_API.trimEnd('/')
    private val JSON = "application/json".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(100, TimeUnit.SECONDS)
        .callTimeout(110, TimeUnit.SECONDS)
        .build()

    fun signedIn() = Prefs.voxtaleSession.isNotBlank()

    /** "play" for the Play Store copy (app.wingman.replies), "sideload" for the APK; set at app start (WingmanApp). Sent
     *  with every call, with this build's version code, so the server can tell a build that must update. */
    @Volatile var channel = "sideload"
    fun channelOf(packageName: String) = if (packageName == "app.wingman.replies") "play" else "sideload"

    /** The two headers every call to Wingman's server carries (also the update check in [Updater]). */
    fun versionHeaders(b: Request.Builder): Request.Builder = b
        .header("X-Wingman-Version", com.wingman.app.BuildConfig.VERSION_CODE.toString())
        .header("X-Wingman-Channel", channel)

    /** Reads update_required / min_version_code from /wingman/me or /wingman/latest. */
    fun noteUpdateGate(o: JSONObject) {
        if (!o.has("update_required")) return
        val required = o.optBoolean("update_required", false)
        Prefs.setUpdateRequired(required, o.optInt("min_version_code", 0))
    }

    /** Emails a 6-digit sign-in code. A new account needs [over18] = true. */
    suspend fun requestCode(email: String, over18: Boolean) = withContext(Dispatchers.IO) {
        // app=wingman: the code email comes from "Wingman" in Wingman's own look, not Voxtale's
        post("/wingman/auth/request", JSONObject().put("email", email.trim()).put("age_attested", over18)).close()
    }

    /** Trades the emailed code for a session and keeps it on this phone. */
    suspend fun verify(email: String, code: String) = withContext(Dispatchers.IO) {
        post("/wingman/auth/verify", JSONObject().put("email", email.trim()).put("code", code.trim())).use { keepSession(it, email.trim().lowercase()) }
        runCatching { refreshPlanNow() }   // also tells the server this phone's guest replies are over
        Unit
    }

    /** Trades a Google ID token (core/GoogleSignIn) for a session. A new account needs [over18] = true. */
    suspend fun signInWithGoogle(idToken: String, over18: Boolean) = withContext(Dispatchers.IO) {
        post("/wingman/auth/google", JSONObject().put("credential", idToken).put("age_attested", over18)).use {
            keepSession(it, runCatching { JSONObject(it.body?.string().orEmpty()).optString("email") }.getOrDefault(""))
        }
        runCatching { refreshPlanNow() }   // the plan, the email from an older server (/wingman/me), and it ends this phone's guest replies
        Unit
    }

    private fun keepSession(resp: okhttp3.Response, email: String) {
        val session = resp.headers("Set-Cookie").firstNotNullOfOrNull { c ->
            c.substringBefore(';').takeIf { it.startsWith("$COOKIE=") }?.substringAfter('=')
        }
        if (session.isNullOrBlank()) throw AiException("Signed in, but no session came back. Please try again.")
        Prefs.voxtaleEmail = email              // first: Ask Wingman's chats are kept apart by it, and never shown to the next account
        Prefs.voxtaleSession = session
    }

    /** This phone's guest pass, made on first use (POST /wingman/guest). */
    private fun guestToken(fresh: Boolean = false): String {
        if (!fresh && Prefs.wingmanGuest.isNotBlank()) return Prefs.wingmanGuest
        val id = Prefs.deviceId.ifBlank { throw NeedSignIn("Open Wingman and sign in with your email (Step 1) first.") }
        Prefs.wingmanGuest = ""
        send("/wingman/guest", JSONObject().put("device_id", id)).use { resp ->
            val o = JSONObject(resp.body?.string().orEmpty())
            Prefs.wingmanGuest = o.optString("token")
            Prefs.planName = "guest"
            Prefs.planLeft = o.optInt("left", 0)
            Prefs.planLimit = o.optInt("limit", 0)
            if (o.has("welcome")) Prefs.welcomeReplies = o.optInt("welcome", 0)
            Prefs.planAway = false
        }
        return Prefs.wingmanGuest
    }

    /** Asks the server what this phone may do now (plan, replies left today, away mode) and keeps the answer in Prefs.
     *  False when it couldn't be reached; the last answer stays. */
    suspend fun refreshPlan(): Boolean = withContext(Dispatchers.IO) { runCatching { refreshPlanNow() }.isSuccess }

    private fun refreshPlanNow() {
        if (!signedIn() && Prefs.wingmanGuest.isBlank()) guestToken()
        val session = Prefs.voxtaleSession
        val o = try {
            send("/wingman/me", null, "GET").use { JSONObject(it.body?.string().orEmpty()) }
        } catch (e: GuestExpired) {
            guestToken(fresh = true)
            send("/wingman/me", null, "GET").use { JSONObject(it.body?.string().orEmpty()) }
        }
        Prefs.planName = o.optString("plan")
        Prefs.planLeft = o.optInt("left", 0)
        Prefs.planLimit = o.optInt("limit", 0)
        if (o.has("welcome")) Prefs.welcomeReplies = o.optInt("welcome", 0)
        Prefs.planAway = o.optBoolean("away", false)
        Prefs.planProUntil = if (o.isNull("pro_until")) 0L else (o.optDouble("pro_until", 0.0) * 1000).toLong()
        Prefs.subSource = if (o.isNull("sub_source")) "" else o.optString("sub_source")
        Prefs.subStatus = if (o.isNull("sub_status")) "" else o.optString("sub_status")
        Prefs.weekUsed = o.optBoolean("week_pass_used", false)
        Prefs.balance = o.optInt("balance", 0)
        Prefs.freeLeft = o.optInt("free_left", 0)
        Prefs.freeDaily = o.optInt("free_daily", 0)
        Prefs.paidEver = o.optBoolean("paid", false)
        Prefs.autoJson = (o.optJSONObject("auto") ?: JSONObject()).toString()
        o.optJSONArray("packs")?.let { Prefs.packsJson = it.toString() }
        Prefs.billingTag = o.optString("billing_tag", "")
        Prefs.planGift = o.optBoolean("gift", false)
        Prefs.giftReason = if (o.isNull("gift_reason")) "" else o.optString("gift_reason")
        Prefs.rewardsOn = o.optBoolean("referrals", false)
        Prefs.chatOn = o.optBoolean("chat", false)
        Prefs.chatPicturesOn = o.optBoolean("chat_pictures", false)
        Prefs.chatPictureCost = o.optInt("chat_picture_cost", 1)
        noteUpdateGate(o)
        o.optString("email").takeIf { it.isNotBlank() && signedIn() && Prefs.voxtaleSession == session }?.let { Prefs.voxtaleEmail = it }   // a Google sign-in learns it here
    }

    // ---------------------------------------------------------------- invite friends

    /** The Rewards page: this account's code and link, the ladder, and its friends (GET /wingman/referral). */
    suspend fun referral(): JSONObject = withContext(Dispatchers.IO) {
        try {
            send("/wingman/referral", null, "GET").use { JSONObject(it.body?.string().orEmpty()) }
        } catch (e: java.io.IOException) { throw NetworkError(networkMessage(e)) }
    }

    /** A friend's code (from the install link or typed). The server checks this phone's guest pass, so one is made first if
     *  this phone has none. Returns the server's message; a refusal is an [AiException] with its reason. */
    suspend fun claimCode(code: String): String = withContext(Dispatchers.IO) {
        try {
            if (Prefs.wingmanGuest.isBlank()) runCatching { guestToken() }
            post("/wingman/referral/claim", JSONObject().put("code", code.trim())).use { resp ->
                val o = JSONObject(resp.body?.string().orEmpty())
                if (o.has("balance")) { Prefs.balance = o.optInt("balance", Prefs.balance); Prefs.planLeft = Prefs.balance + Prefs.freeLeft }
                o.optString("message")
            }.also { runCatching { refreshPlanNow() } }   // making a guest pass above wrote guest numbers: put the account's back
        } catch (e: java.io.IOException) { throw NetworkError(networkMessage(e)) }
    }

    // ---------------------------------------------------------------- paid plans

    /** Prices from the server, for when Google Play can't show its own (the sideloaded app). */
    suspend fun plans(): JSONObject = withContext(Dispatchers.IO) {
        send("/wingman/plans", null, "GET").use { JSONObject(it.body?.string().orEmpty()) }
    }

    /** Opens a Razorpay checkout on the server: a subscription (Plus, Pro, Max) or an order (Week Pass). [playToken] is
     *  Google's token when the person picked Razorpay on Play's choice screen. */
    suspend fun billingStart(pack: String, auto: Boolean, playToken: String?): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("pack", pack).put("auto", auto)
        if (playToken != null) body.put("play_token", playToken)
        post("/wingman/billing/start", body).use { JSONObject(it.body?.string().orEmpty()) }
    }

    /** Razorpay said the payment went through: the server checks the signature and turns the plan on. */
    suspend fun billingVerify(paymentId: String, signature: String, subscriptionId: String?, orderId: String?): JSONObject =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("razorpay_payment_id", paymentId).put("razorpay_signature", signature)
            if (subscriptionId != null) body.put("razorpay_subscription_id", subscriptionId)
            if (orderId != null) body.put("razorpay_order_id", orderId)
            post("/wingman/billing/verify", body).use { JSONObject(it.body?.string().orEmpty()) }
        }

    /** Auto-recharge: turn on with the saved token, change pack or threshold (enabled + pack/threshold), or off. The
     *  answer is the new state; "need_setup" means the next recharge has to be paid with auto on to save a token. */
    suspend fun autoSet(enabled: Boolean, pack: String? = null, threshold: Int? = null): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("enabled", enabled)
        if (pack != null) body.put("pack", pack)
        if (threshold != null) body.put("threshold", threshold)
        post("/wingman/autorecharge", body).use { JSONObject(it.body?.string().orEmpty()) }.also { Prefs.autoJson = it.toString() }
    }

    suspend fun autoOff(): JSONObject = withContext(Dispatchers.IO) {
        send("/wingman/autorecharge", null, "DELETE").use { JSONObject(it.body?.string().orEmpty()) }.also { Prefs.autoJson = it.toString() }
    }

    /** The balance's history: purchases, auto-recharges, free credits, each day's use. */
    suspend fun history(): org.json.JSONArray = withContext(Dispatchers.IO) {
        send("/wingman/wallet/history", null, "GET").use { JSONObject(it.body?.string().orEmpty()).optJSONArray("items") ?: org.json.JSONArray() }
    }

    /** Sends this phone's "Yes, I'm 18 or older" to the server (for the account, or the guest pass). */
    suspend fun confirmAge() = withContext(Dispatchers.IO) {
        runCatching { if (!signedIn() && Prefs.wingmanGuest.isBlank()) guestToken() }
        post("/wingman/age", JSONObject()).close()
    }

    /** Stops a Razorpay plan renewing (it lasts to the end of the paid month). */
    suspend fun billingCancel() = withContext(Dispatchers.IO) { post("/wingman/billing/cancel", JSONObject()).close() }

    /** A Google Play purchase: the server checks it with Google and turns the plan on. */
    suspend fun playVerify(productId: String, token: String): JSONObject = withContext(Dispatchers.IO) {
        post("/wingman/play/verify", JSONObject().put("product_id", productId).put("purchase_token", token))
            .use { JSONObject(it.body?.string().orEmpty()) }
    }

    /** Ends the session on the server too (best effort) and forgets it here. */
    suspend fun signOut() = withContext(Dispatchers.IO) {
        runCatching { post("/wingman/auth/logout", JSONObject()).close() }
        Prefs.voxtaleSession = ""
        Prefs.voxtaleEmail = ""
    }

    /** Deletes the Wingman account on the server (DELETE /wingman/account) and forgets it on this phone. */
    suspend fun deleteAccount() = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {     // to the end, even if its screen closes
        post("/wingman/account", JSONObject(), method = "DELETE").close()
        withContext(Dispatchers.Main) { Coach.store.deleteAccount(Prefs.voxtaleEmail) }
        Prefs.voxtaleSession = ""
        Prefs.voxtaleEmail = ""
    }

    // ---------------------------------------------------------------- Ask Wingman (core/Coach)

    /** One message to Ask Wingman (POST /wingman/chat). Its id makes asking again safe: after a dropped connection the
     *  same answer comes back, charged once, and while the first try is still being answered this waits for it. */
    suspend fun chat(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val session = Prefs.voxtaleSession
        val until = System.currentTimeMillis() + 120_000
        var blips = 0
        while (true) {
            // signed out, or in as somebody else, while waiting: never charge that account for it
            if (session.isBlank() || Prefs.voxtaleSession != session) throw NeedSignIn("Sign in to ask Wingman.")
            try {
                val o = post("/wingman/chat", body).use { JSONObject(it.body?.string().orEmpty()) }
                if (Prefs.voxtaleSession == session && o.has("balance")) {
                    Prefs.balance = o.optInt("balance", Prefs.balance)
                    Prefs.planLeft = Prefs.balance + Prefs.freeLeft
                }
                return@withContext o
            } catch (e: StillWriting) {
                if (System.currentTimeMillis() > until) throw AiException("Wingman took too long. Try again.")
                kotlinx.coroutines.delay(2_000)
            } catch (e: java.net.UnknownHostException) {
                throw NetworkError("No internet. Your message is kept here.")
            } catch (e: java.io.IOException) {
                if (++blips > 2 || System.currentTimeMillis() > until) throw NetworkError("Couldn't reach Wingman. Your message is kept here.")
                kotlinx.coroutines.delay(1_000L * blips)
            } catch (e: org.json.JSONException) {
                throw AiException("Wingman's answer didn't arrive whole. Try again.")
            } catch (e: AiException) {
                if (e is NeedSignIn && Prefs.voxtaleSession == session) Prefs.voxtaleSession = ""     // the server no longer knows this sign-in
                if (Prefs.voxtaleSession.isBlank()) throw NeedSignIn("You've been signed out. Sign in and try again.")
                throw e
            }
        }
        @Suppress("UNREACHABLE_CODE") throw AiException("")
    }

    /** "Send feedback" in Settings (POST /wingman/feedback). */
    suspend fun feedback(message: String) = withContext(Dispatchers.IO) {
        post("/wingman/feedback", JSONObject().put("message", message.trim().take(2000))
            .put("version", com.wingman.app.BuildConfig.VERSION_CODE).put("channel", channel)).close()
    }

    /** A diagnostic the app sends by itself (no chat text in it), filed with feedback (POST /wingman/feedback). Never throws. */
    suspend fun diagnostic(what: String, details: JSONObject) {
        withContext(Dispatchers.IO) {
            runCatching {
                post("/wingman/feedback", JSONObject().put("message", "[auto] $what").put("auto", what).put("details", details)
                    .put("device", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}")
                    .put("version", com.wingman.app.BuildConfig.VERSION_CODE).put("channel", channel)).close()
            }
        }
    }

    /** A reported reply (core/Reports), when no separate REPORT_URL was built in (POST /wingman/report). */
    suspend fun report(o: JSONObject): Boolean = withContext(Dispatchers.IO) {
        runCatching { post("/wingman/report", o).close() }.isSuccess
    }

    const val PRIVACY_URL = "https://voxtale.live/wingman/privacy"
    const val DELETE_URL = "https://voxtale.live/wingman/delete-account"

    val client = object : AiClient {
        override suspend fun complete(
            system: String, userText: String, imageJpegBase64: String?, maxTokens: Int, wantJson: Boolean, kind: String
        ): String {
            // pick: this app tells the server which set was used (used()). The server charges a set as it's written, an auto-reply when it's sent
            val body = JSONObject().put("system", system).put("text", userText)
                .put("max_tokens", maxTokens).put("want_json", wantJson).put("kind", kind).put("pick", kind == "reply" || kind == "away")
            if (imageJpegBase64 != null) body.put("image_jpeg_base64", imageJpegBase64)
            return call("/wingman/complete", body, kind, imageJpegBase64 != null)
        }

        override suspend fun write(task: String, facts: JSONObject, imageJpegBase64: String?): String {
            val body = JSONObject().put("task", task).put("facts", facts).put("pick", task == "reply" || task == "away" || task == "polish")
                .put("guest_pick", true)     // a guest is charged only for a reply they use, like an account (used())
            if (imageJpegBase64 != null) body.put("image_jpeg_base64", imageJpegBase64)
            return call("/wingman/write", body, task, imageJpegBase64 != null)
        }

        private suspend fun call(path: String, body: JSONObject, kind: String, screenshot: Boolean): String = withContext(Dispatchers.IO) {
            if (!signedIn()) guestToken()       // no sign-in yet: this phone's free guest replies
            lastGenId = null
            var lastNetworkError: java.io.IOException? = null
            repeat(2) { attempt ->        // one retry on a network blip
                try {
                    post(path, body).use { resp ->
                        val o = JSONObject(resp.body?.string().orEmpty())
                        lastGenId = o.optString("id").ifBlank { null }
                        if (o.has("balance")) { Prefs.balance = o.optInt("balance"); Prefs.planLeft = Prefs.balance + Prefs.freeLeft }
                        else if (lastGenId == null && Prefs.planLeft > 0) Prefs.planLeft = Prefs.planLeft - 1    // a guest's reply is used now
                        return@withContext o.optString("text").ifBlank {
                            throw AiException("The AI sent back nothing. Try again.")
                        }
                    }
                } catch (e: GuestExpired) {
                    guestToken(fresh = true)
                } catch (e: java.io.IOException) {
                    lastNetworkError = e
                    if (attempt == 0) Thread.sleep(800)
                }
            }
            throw NetworkError(networkMessage(lastNetworkError ?: java.io.IOException()))
        }
    }

    /** The id of the last set of replies written with pick (null from an older server): passed to [used]. */
    @Volatile var lastGenId: String? = null

    /** One of a set of replies was used (sent, typed in or copied): the server charges one reply for the set, once. Never
     *  throws; the balance on this phone follows what the server says. */
    suspend fun used(id: String?) {
        if (id.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                post("/wingman/used", JSONObject().put("id", id)).use { resp ->
                    val o = JSONObject(resp.body?.string().orEmpty())
                    if (o.has("left")) { Prefs.planLeft = o.optInt("left", Prefs.planLeft); return@use }    // a guest's free replies
                    Prefs.balance = o.optInt("balance", Prefs.balance)
                    Prefs.freeLeft = o.optInt("free_left", Prefs.freeLeft)
                    Prefs.planLeft = Prefs.balance + Prefs.freeLeft
                    if (o.optString("charged") != "null") Prefs.nudgePicks = Prefs.nudgePicks + 1     // for the invite nudge
                }
            }
        }
    }

    /** POSTs JSON with the session cookie; any non-2xx becomes an [AiException] with the server's message. */
    private fun post(path: String, json: JSONObject, method: String = "POST"): okhttp3.Response = send(path, json, method)

    /** Calls the server with the session cookie and this phone's guest pass; any non-2xx becomes an [AiException]. */
    private fun send(path: String, json: JSONObject?, method: String = "POST"): okhttp3.Response {
        val req = versionHeaders(Request.Builder().url(base + path))
            .header("content-type", "application/json")
            .apply { if (Prefs.voxtaleSession.isNotBlank()) header("Cookie", "$COOKIE=${Prefs.voxtaleSession}") }
            .apply { if (Prefs.wingmanGuest.isNotBlank()) header("X-Wingman-Guest", Prefs.wingmanGuest) }
            .method(method, if (method == "GET") null else (json ?: JSONObject()).toString().toRequestBody(JSON))
            .build()
        val resp = http.newCall(req).execute()
        if (resp.isSuccessful) return resp
        val txt = resp.use { it.body?.string().orEmpty() }
        val detail = runCatching { JSONObject(txt).optString("detail") }.getOrDefault("").ifBlank { txt.take(150) }
        if (resp.code == 401 && path != "/wingman/auth/verify" && path != "/wingman/auth/google") {
            if (Prefs.voxtaleSession.isBlank() && Prefs.wingmanGuest.isNotBlank()) throw GuestExpired()
            Prefs.voxtaleSession = ""
            throw AiException("You've been signed out. Open Wingman and sign in again (Step 1).")
        }
        val need = resp.header("X-Wingman-Need")
        if (resp.code == 426 || need == "update") {
            Prefs.setUpdateRequired(true)
            throw NeedUpdate(detail.ifBlank { "This version of Wingman is too old. Open Wingman and update it to keep getting replies." })
        }
        when (need) {
            "signin" -> { Prefs.planLeft = 0; throw NeedSignIn("$detail Open Wingman to sign in.") }
            "pro" -> { Prefs.planAway = false; throw NeedPro(detail) }
            "age" -> throw NeedAge(detail)
            "wait" -> throw StillWriting()
            "new_id" -> throw NewIdNeeded()
            "limit", "recharge" -> {
                // some replies left, only too few for what was asked (screenshots in Ask Wingman): the keyboard can still use them
                // no number means none left; a balance already below zero stays as it was
                val has = resp.header("X-Wingman-Balance")?.toIntOrNull()
                val below = if (need == "recharge") minOf(Prefs.balance, 0) else 0
                Prefs.planLeft = if (has == null) below else has + Prefs.freeLeft
                if (need == "recharge") Prefs.balance = has ?: below
                throw LimitHit(detail.ifBlank { "You've used today's replies." })
            }
        }
        throw AiException(detail.ifBlank { "Server error ${resp.code}. Try again." })
    }

    private const val COOKIE = "wm_session"   // Wingman's own API, not Voxtale's vx_session

    fun networkMessage(e: java.io.IOException): String = when (e) {
        is java.net.UnknownHostException -> "No internet, or your phone is blocking Wingman's data. Check Settings → Apps → Wingman → mobile data / background data."
        is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "The AI took too long. Tap 🔄 New replies to try again."
        else -> "Network problem (${e.javaClass.simpleName}). Try again."
    }
}
