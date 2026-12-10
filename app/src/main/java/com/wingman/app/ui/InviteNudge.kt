package com.wingman.app.ui

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wingman.app.core.Prefs
import com.wingman.app.core.Voxtale

/**
 * The one "invite friends" ask, in the app (never over a chat or while typing): once someone has picked [PICKS] replies,
 * at most once a week, and never again after two "Not now"s. The out-of-replies card and the keyboard offer it too, but only
 * as a second button next to Recharge.
 */
object InviteNudge {
    const val PICKS = 5
    private const val WEEK = 7 * 86_400_000L

    fun due(now: Long = System.currentTimeMillis()) =
        Prefs.rewardsOn && Voxtale.signedIn() && !Prefs.updateRequired && Prefs.nudgeNo < 2 && Prefs.nudgePicks >= PICKS && now - Prefs.nudgeAt > WEEK

    fun maybeShow(a: AppCompatActivity) {
        if (!due() || a.isFinishing || a.isDestroyed) return
        Prefs.nudgeAt = System.currentTimeMillis()
        MaterialAlertDialogBuilder(a)
            .setTitle("Is Wingman helping?")
            .setMessage("Share it with a friend. You get 25 free replies for each friend who starts using it, and they get 20 extra.")
            .setPositiveButton("Invite friends") { _, _ -> a.startActivity(Intent(a, RewardsActivity::class.java)) }
            .setNegativeButton("Not now") { _, _ -> Prefs.nudgeNo = Prefs.nudgeNo + 1 }
            .show()
    }
}
