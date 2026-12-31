package com.wingman.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.wingman.app.core.Prefs
import com.wingman.app.ui.Design
import com.wingman.app.ui.Looks

class WingmanApp : Application() {
    override fun onCreate() {
        super.onCreate()
        app = this
        helium314.keyboard.latin.App.init(this)     // the Wingman Keyboard (HeliBoard) starts with the app
        // After a restart the keyboard is needed to type the phone's password, before the phone opens Wingman's own storage
        if (!start()) registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { if (start()) unregisterReceiver(this) }
        }, IntentFilter(Intent.ACTION_USER_UNLOCKED))
    }

    private var started = false

    /** Everything but the keyboard, once. False while the phone hasn't been unlocked since it restarted: only the keyboard
     *  can run then. Called again when it is unlocked, or by [StartFactory] if a screen or service of Wingman's comes first. */
    fun start(): Boolean {
        if (started) return true
        try { Prefs.init(this) } catch (_: IllegalStateException) { return false }     // its storage is still locked
        started = true
        com.wingman.app.assist.AssistGestureActivity.enableIfNeeded(this)
        // Play Store copy or sideloaded APK: crash reports carry it (Wingman has no analytics since 8 Dec 2026; active users
        // are counted on the server from reply requests)
        com.wingman.app.core.Voxtale.channel = com.wingman.app.core.Voxtale.channelOf(packageName)
        try { com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance().setCustomKey("channel", com.wingman.app.core.Voxtale.channel) } catch (_: Exception) {}
        Design.init(this)
        Looks.init(this)            // after Prefs: settles the look of a phone that has none yet
        registerActivityLifecycleCallbacks(LookKeeper())
        // Wingman got its own accounts and server (18 Nov 2026): a session or guest pass from Voxtale's server means nothing
        // there, so forget them once; the phone starts as a new guest and signs in again.
        if (Prefs.raw().getInt("accountsVersion", 1) < 2) {
            Prefs.voxtaleSession = ""; Prefs.wingmanGuest = ""
            Prefs.raw().edit().putInt("accountsVersion", 2).apply()
        }
        if (Prefs.deviceId.isBlank()) {
            android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ANDROID_ID)
                ?.takeIf { it.length >= 8 }?.let { Prefs.deviceId = it }
        }
        com.wingman.app.core.Referral.readInstallReferrer(this)    // a friend's code from the Play Store link, read once
        com.wingman.app.core.ChatHistory.init(this)
        com.wingman.app.core.Memory.init(this)            // after ChatHistory: its daily prune trims old saved chats too
        com.wingman.app.core.Coach.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_URGENT,
                "Urgent messages (away mode)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Away mode flags messages that look like they need you personally" }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATES, "App updates", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "Tells you when a new version of Wingman is ready to install" }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_BUBBLE, "Bubble hidden", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "A quiet reminder, with a button to bring the Wingman bubble back, while you have it hidden"; setShowBadge(false) }
        )
        return true
    }

    /**
     * Moves the home-screen icon back to Classic's entry (a phone that had an older look) once no screen of Wingman's
     * is visible. Looks.applyIconIfPending then also checks the first-run guide is done and that no
     * other app's screen (Settings, Google Play) is open on top of Wingman's task: switching the launcher entry removes
     * the task it was started from.
     */
    private class LookKeeper : ActivityLifecycleCallbacks {
        private var started = 0
        override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
        override fun onActivityStarted(a: android.app.Activity) { started++ }
        override fun onActivityStopped(a: android.app.Activity) {
            started = (started - 1).coerceAtLeast(0)
            if (started == 0 && !a.isChangingConfigurations) Looks.applyIconIfPending(a.applicationContext)
        }
        override fun onActivityResumed(a: android.app.Activity) {}
        override fun onActivityPaused(a: android.app.Activity) {}
        override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
        override fun onActivityDestroyed(a: android.app.Activity) {}
    }

    companion object {
        /** The running app; null before it starts. */
        var app: WingmanApp? = null
            private set
        const val CHANNEL_BUBBLE = "bubble"
        const val CHANNEL_URGENT = "urgent"
        const val CHANNEL_UPDATES = "updates"
    }
}
