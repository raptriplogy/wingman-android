package com.wingman.app.core

import android.content.Context
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics

/**
 * Counts how Wingman is used, in Wingman's own Google Analytics 4 property (Firebase project "Wingman"). Screens and app opens
 * are counted by Firebase itself; these are the few events we add. Never a chat, a reply, a contact or the email: only what
 * happened (signed in, asked for replies, bought a plan). No advertising ID (removed in AndroidManifest.xml).
 * Never a package name of a chat app either. Crashes go to Firebase Crashlytics (stack traces and the phone model).
 */
object Analytics {
    private var fa: FirebaseAnalytics? = null

    fun init(ctx: Context) {
        // (a build without app/google-services.json has no Firebase project: nothing is counted)
        fa = try { FirebaseAnalytics.getInstance(ctx.applicationContext) } catch (_: Exception) { null }
        // Play Store copy or sideloaded APK: every report can be split by it (and crash reports carry it too)
        val channel = Voxtale.channelOf(ctx.packageName)
        Voxtale.channel = channel
        try { fa?.setUserProperty("channel", channel) } catch (_: Exception) {}
        try { com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance().setCustomKey("channel", channel) } catch (_: Exception) {}
    }

    fun event(name: String, vararg params: Pair<String, Any?>) {
        val b = Bundle()
        for ((k, v) in params) when (v) {
            is String -> b.putString(k, v.take(100))
            is Int -> b.putLong(k, v.toLong())
            is Long -> b.putLong(k, v)
            is Double -> b.putDouble(k, v)
            is Boolean -> b.putString(k, v.toString())
            null -> {}
            else -> b.putString(k, v.toString().take(100))
        }
        try { fa?.logEvent(name, b) } catch (_: Exception) {}
    }

    /** A property every later event carries, e.g. "theme" (the look: classic). */
    fun userProperty(name: String, value: String) {
        try { fa?.setUserProperty(name, value.take(36)) } catch (_: Exception) {}
    }

    /** "guest", "free", "plus", "pro", "max" or "week": lets the dashboard split everything by plan. */
    fun plan(plan: String) {
        try { fa?.setUserProperty("plan", plan.take(36)) } catch (_: Exception) {}
    }
}
