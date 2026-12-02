package com.wingman.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wingman.app.R
import com.wingman.app.core.Prefs
import com.wingman.app.core.Updater
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.launch

/**
 * "Update Wingman": shown over everything when the server says this build is too old (Prefs.updateRequired). It can't be
 * closed (Back only sends Wingman to the background). Play Store copy: Play's full-screen update; sideloaded copy: the
 * download sheet without Later or Skip. "Manage account" stays, so people can still stop a plan or delete the account.
 * It closes by itself once the server no longer asks for the update (and never shows in the new version).
 */
class UpdateRequiredActivity : AppCompatActivity() {

    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = column()
        setScrollContent(col)
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_mark)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: android.view.View, o: android.graphics.Outline) =
                    o.setRoundRect(0, 0, v.width, v.height, dp(18).toFloat())
            }
        }, LinearLayout.LayoutParams(dp(72), dp(72)).apply { topMargin = dp(72); gravity = Gravity.CENTER_HORIZONTAL })
        col.addView(Design.title(this, "Update Wingman", Design.T_DISPLAY).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(28) })
        col.addView(Design.body(this,
            "This version is too old to write replies. Update to keep going: it takes a minute, and your settings, " +
                "plan and saved chats stay as they are.", Design.T_BODY).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        col.addView(Design.primaryButton(this, "Update now") { Updater.startRequired(this) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(32) })
        col.addView(Design.ghostButton(this, "Manage account") { manageAccount() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        // No way back into the old version: Back just leaves Wingman.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { moveTaskToBack(true) }
        })
    }

    override fun onResume() {
        super.onResume()
        if (!Prefs.updateRequired) { finish(); return }
        // Ask again: the floor may have moved (or this is already the new build); then start the update once by itself.
        lifecycleScope.launch {
            Voxtale.refreshPlan()
            if (!Prefs.updateRequired) { finish(); return@launch }
            if (!started) { started = true; Updater.startRequired(this@UpdateRequiredActivity) }
        }
    }

    private fun manageAccount() {
        val options = listOf("My plan", "Delete my account", "Privacy policy")
        pickOne("Manage account", options, -1) {
            when (it) {
                0 -> startActivity(Intent(this, PlansActivity::class.java).putExtra(PlansActivity.EXTRA_SOURCE, "update"))
                1 -> askDeleteAccount { }
                else -> try {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Voxtale.PRIVACY_URL)))
                } catch (_: Exception) {}
            }
        }
    }
}
