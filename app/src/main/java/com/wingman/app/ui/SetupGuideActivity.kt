package com.wingman.app.ui

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.lang.ref.WeakReference

/**
 * The guide that stays on screen while the person is in Settings: a small picture-in-picture window, over Settings, that
 * keeps playing the "turn on the bubble" animation for this phone (GuideAnimView, Scene.ACCESSIBILITY) with the path
 * under it. Picture-in-picture needs no permission (Android 8+); phones without it, or with it switched off for Wingman,
 * get Settings and the toast as before (Perms.openAccessibility).
 *
 * It runs in its own task (manifest: taskAffinity, excludeFromRecents), so Settings opens full screen beside it. It goes
 * away when the bubble comes on (ReplyAccessibilityService.comeBack), when Wingman is back in front, when the person
 * closes the little window, or after 5 minutes. Expanded to full screen, it offers "Back to Settings".
 */
class SetupGuideActivity : AppCompatActivity() {

    companion object {
        private var current: WeakReference<SetupGuideActivity>? = null

        /** Can this phone show the floating guide? Not on low-RAM phones, not where Wingman's picture-in-picture is off. */
        fun supported(ctx: Context): Boolean {
            if (Build.VERSION.SDK_INT < 26) return false
            if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
            if (ctx.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true) return false
            val mode = runCatching {
                ctx.getSystemService(AppOpsManager::class.java)
                    .unsafeCheckOpNoThrow("android:picture_in_picture", android.os.Process.myUid(), ctx.packageName)
            }.getOrDefault(AppOpsManager.MODE_ALLOWED)
            return mode == AppOpsManager.MODE_ALLOWED
        }

        /** The bubble is on, or Wingman is back in front: the guide's job is done. */
        fun close() { current?.get()?.let { if (!it.isFinishing) it.finish() } }
    }

    private var opened = false
    private lateinit var pipView: View
    private lateinit var fullView: View
    private val stepRows = mutableListOf<Pair<TextView, TextView>>()
    private var lit = 0
    private val timeout = Runnable { finish() }
    private val cycle = object : Runnable {
        override fun run() { lit = (lit + 1) % stepRows.size; paintSteps(); window.decorView.postDelayed(this, 1_600) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        pipView = buildPip()
        fullView = buildFull()
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Design.bg(this@SetupGuideActivity))
            addView(pipView); addView(fullView)
        })
        showMode(pip = true)
        window.decorView.postDelayed(timeout, 5 * 60_000L)
        window.decorView.postDelayed(cycle, 1_600)
    }

    /**
     * The little window: Wingman's mark and "Turn on the bubble", then this phone's 2 or 3 steps as large lines, the one
     * to do now lit in the look's colour, moving on every 1.6 s. Plain text at the window's own size: the phone drawing
     * (GuideAnimView) is too small to read there, so it is kept for the full-size view.
     */
    private fun buildPip(): View {
        val pal = Design.palette(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.surface)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(View(this).apply { background = MarkDrawable(this@SetupGuideActivity, MarkDrawable.Kind.TILE) },
            LinearLayout.LayoutParams(dp(18), dp(18)))
        head.addView(TextView(this).apply {
            text = "Turn on the bubble"; textSize = 11f; typeface = Design.font(600); setTextColor(pal.text)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) })
        col.addView(head)
        Perms.bubbleStepsShort().forEachIndexed { i, step ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(5), dp(6), dp(5))
            }
            val num = TextView(this).apply {
                text = "${i + 1}"; textSize = 10f; typeface = Design.font(600); gravity = Gravity.CENTER
            }
            row.addView(num, LinearLayout.LayoutParams(dp(18), dp(18)))
            val words = TextView(this).apply { text = step; textSize = 11f; maxLines = 3; setLineSpacing(0f, 1.05f) }
            row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) })
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
            stepRows += num to words
        }
        col.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        col.addView(TextView(this).apply {
            text = "Wingman comes back by itself"; textSize = 9.5f; setTextColor(pal.muted); gravity = Gravity.CENTER
            maxLines = 2
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        paintSteps()
        return col
    }

    private fun paintSteps() {
        val pal = Design.palette(this)
        stepRows.forEachIndexed { i, (num, words) ->
            val on = i == lit
            num.background = Design.rounded(if (on) pal.accent else pal.tint, dp(9).toFloat())
            num.setTextColor(if (on) pal.onAccent else pal.textDim)
            words.setTextColor(if (on) pal.text else pal.textDim)
            words.typeface = Design.font(if (on) 600 else 400)
            (words.parent as View).background = if (on) Design.rounded(pal.tint, dp(8).toFloat()) else null
        }
    }

    /** Tapped open to full size: the animated phone, the path, and a way back to Settings. */
    private fun buildFull(): View {
        val pal = Design.palette(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Design.bg(this@SetupGuideActivity))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(GuideAnimView(this, GuideAnimView.Scene.ACCESSIBILITY),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(Design.title(this, "Turn on the bubble", 22f), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        root.addView(Design.body(this, Perms.bubbleStepsShort().mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")).apply {
            setTextColor(pal.textDim)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        root.addView(Design.primaryButton(this, "Back to Settings") { reopen() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(20) })
        return root
    }

    private fun showMode(pip: Boolean) {
        pipView.visibility = if (pip) View.VISIBLE else View.GONE
        fullView.visibility = if (pip) View.GONE else View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        if (opened) return
        opened = true
        // Into the little window first, then Settings full screen beside it
        window.decorView.post { reopen() }
    }

    private fun reopen() {
        val inPip = runCatching {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(4, 5)).build())
        }.getOrDefault(false)
        try {
            startActivity(Perms.accessibilityIntent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            try { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
        if (!inPip) finish()      // the phone said no to the little window: Settings alone, as before
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(inPip, newConfig)
        showMode(pip = inPip)
    }

    override fun onStop() {
        super.onStop()
        // The person closed the little window (it stops without coming back to full screen)
        if (isInPictureInPictureMode) return
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        window.decorView.removeCallbacks(timeout)
        window.decorView.removeCallbacks(cycle)
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
