package com.wingman.app.a11y

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.wingman.app.WingmanApp
import com.wingman.app.core.Analytics
import com.wingman.app.core.KnownApps
import com.wingman.app.core.Prefs

/**
 * The quiet "Wingman bubble hidden" notification, posted when the bubble is hidden from the bubble itself (dragged onto ✕,
 * or its long-press menu), so it's never gone without a way back. Its "Show bubble" brings it back everywhere. It goes
 * away once the bubble shows again. Only when notifications are allowed; nothing is asked for.
 */
object BubbleNotice {
    private const val ID = 4209
    private const val HIDDEN = "bubbleHiddenFromBubble"
    private const val EVER_HIDDEN = "bubbleEverHiddenFromBubble"
    private const val ASKED = "bubbleNotifAsked"

    /** The bubble was just hidden from the bubble itself ([how]: drag, menu_hour, menu_app, menu_off). */
    fun hidden(ctx: Context, how: String) {
        Analytics.event("bubble_hidden", "how" to how)
        Prefs.raw().edit().putBoolean(HIDDEN, true).putBoolean(EVER_HIDDEN, true).apply()
        post(ctx)
    }

    /** Home asks for the notification permission (Android 13+) once the person has hidden the bubble from the bubble:
     *  the notice is the way back, and without the permission Android drops it. Asked once. */
    fun shouldAskForNotifications(ctx: Context): Boolean =
        android.os.Build.VERSION.SDK_INT >= 33 &&
            Prefs.raw().getBoolean(EVER_HIDDEN, false) && !Prefs.raw().getBoolean(ASKED, false) &&
            !NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    fun askedForNotifications() = Prefs.raw().edit().putBoolean(ASKED, true).apply()

    /** The permission just came: if the bubble is still hidden, the notice it missed is posted now. */
    fun notificationsAllowed(ctx: Context) {
        if (Prefs.raw().getBoolean(HIDDEN, false) && Prefs.bubbleHiddenAnyhow()) post(ctx)
    }

    private fun post(ctx: Context) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val text = when {
            !Prefs.bubbleEnabled -> "Switched off. Tap Show bubble to bring it back."
            Prefs.bubbleSnoozed() -> "Back at " + android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(Prefs.bubbleSnoozeUntil)) + "."
            else -> "Hidden in " + Prefs.bubbleHiddenApps.joinToString(", ") { KnownApps.labelOf(ctx, it) } + "."
        }
        val open = PendingIntent.getActivity(
            ctx, 9, Intent(ctx, com.wingman.app.ui.HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val show = PendingIntent.getBroadcast(
            ctx, 10, Intent(ctx, BubbleShowReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val note = NotificationCompat.Builder(ctx, WingmanApp.CHANNEL_BUBBLE)
            .setSmallIcon(com.wingman.app.R.drawable.ic_stat_wingman)
            .setColor(0xFFDB0A70.toInt())
            .setContentTitle("Wingman bubble hidden")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Show bubble", show)
            .apply { if (Prefs.bubbleSnoozed()) setTimeoutAfter(Prefs.bubbleSnoozeUntil - System.currentTimeMillis()) }
            .build()
        try { nm.notify(ID, note) } catch (_: SecurityException) {}
    }

    /** Called whenever the bubble's state is looked at: once nothing hides it any more, the notification goes and the
     *  comeback is counted (once). */
    fun shownAgain(ctx: Context) {
        if (Prefs.bubbleHiddenAnyhow() || !Prefs.raw().getBoolean(HIDDEN, false)) return
        Prefs.raw().edit().putBoolean(HIDDEN, false).apply()
        NotificationManagerCompat.from(ctx).cancel(ID)
        Analytics.event("bubble_shown")
    }

    /** "Show bubble" (the notification, the home screen): no snooze, no hidden apps, switched on. */
    fun showEverywhere(ctx: Context) {
        Prefs.bubbleSnoozeUntil = 0L
        Prefs.bubbleHiddenApps = emptySet()
        Prefs.bubbleEnabled = true
        shownAgain(ctx)
        ReplyAccessibilityService.instance?.refreshBubble()
    }
}

/** The notification's "Show bubble". */
class BubbleShowReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Prefs.init(context)
        BubbleNotice.showEverywhere(context)
    }
}
