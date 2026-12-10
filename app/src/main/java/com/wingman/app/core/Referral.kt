package com.wingman.app.core

import android.content.Context
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import java.net.URLDecoder

/**
 * Invite friends (the server's referrals.py). A friend's share link is the Play Store link with
 * referrer=utm_source=friend&utm_content=<CODE>; Google Play hands that string to the app once it is installed. It is read
 * once, kept on the phone, and sent to the server only after the friend signs in (POST /wingman/referral/claim), so
 * nothing leaves the phone before then. A code can also be typed on the Rewards page.
 */
object Referral {
    private val CODE = Regex("^[A-Z0-9]{4,12}$")

    /** The code in an install referrer string ("utm_source=friend&utm_content=ABC234"), or null. */
    fun codeFrom(referrer: String?): String? {
        if (referrer.isNullOrBlank()) return null
        val params = referrer.split('&').mapNotNull { p ->
            val k = p.substringBefore('=', "")
            if (k.isEmpty()) null else k to runCatching { URLDecoder.decode(p.substringAfter('='), "UTF-8") }.getOrDefault("")
        }.toMap()
        if (params["utm_source"] != "friend") return null
        return params["utm_content"]?.trim()?.uppercase()?.takeIf { CODE.matches(it) }
    }

    /** Reads Google Play's install referrer once (at app start), then sends any code that is waiting. */
    fun readInstallReferrer(ctx: Context) {
        if (Prefs.refRead) return
        val client = InstallReferrerClient.newBuilder(ctx.applicationContext).build()
        runCatching {
            client.startConnection(object : InstallReferrerStateListener {
                override fun onInstallReferrerSetupFinished(code: Int) {
                    when (code) {
                        InstallReferrerClient.InstallReferrerResponse.OK -> {
                            runCatching { codeFrom(client.installReferrer.installReferrer) }.getOrNull()?.let { Prefs.refCode = it }
                            Prefs.refRead = true
                        }
                        // no Play Store (the sideloaded copy) or not supported: nothing will ever come
                        InstallReferrerClient.InstallReferrerResponse.FEATURE_NOT_SUPPORTED -> Prefs.refRead = true
                        else -> {}                 // Play busy or not there right now: try again next start
                    }
                    runCatching { client.endConnection() }
                }
                override fun onInstallReferrerServiceDisconnected() {}
            })
        }
    }

    /** Sends the waiting code once signed in. True when the server took it (the friend's bonus is in the balance). */
    suspend fun sendWaiting(): String? {
        val code = Prefs.refCode.ifBlank { return null }
        if (!Voxtale.signedIn() || !Prefs.rewardsOn) return null
        return try {
            val msg = Voxtale.claimCode(code)
            Prefs.refCode = ""
            msg
        } catch (e: NetworkError) {
            null                                    // try again later
        } catch (e: AiException) {
            Prefs.refCode = ""                      // refused (own code, old account, used phone): don't ask again
            null
        }
    }
}
