package com.wingman.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.wingman.app.core.Prefs
import com.wingman.app.core.Updater
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Wingman's update sheet. It offers the new version (what's new, size, "your settings stay") with Update, Later and
 * Skip this version.
 *
 * - Play Store copy: Update hands over to Google Play (which asks once in its own small dialog), and the sheet then shows
 *   Play's download as it goes, and "Restart to update" when it is in. The download is Play's, so "Keep in background"
 *   just closes the sheet; a sheet opened later shows the same update where it has got to ([Updater.stage]).
 * - Sideloaded copy: Update downloads the APK inside Wingman ([Updater.startDownload]) with the same progress, then
 *   "Checking the file…", then Install, which opens Android's installer. The first time, Android wants "Install unknown
 *   apps" switched on for Wingman: that is a step here, and the download starts by itself when they come back.
 * - A required update (the server's floor, ui/UpdateRequiredActivity) uses the same sheet with no Later, Skip or Not now,
 *   and it can't be swiped or tapped away.
 */
class UpdateSheet private constructor(
    private val a: AppCompatActivity, private val offer: Updater.Offer, private val required: Boolean = false
) {

    private val dialog = BottomSheetDialog(a, com.wingman.app.R.style.ThemeOverlay_Wingman_Sheet)
    private val backdrop = SheetBackdrop(a)
    private val content = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private var screen = ""                    // which screen is drawn now
    private var watcher: Job? = null

    // the download screen's moving parts
    private var title: TextView? = null
    private var percent: TextView? = null
    private var bar: ProgressLine? = null
    private var amount: TextView? = null
    private var left: TextView? = null

    private var askingToAllow = false          // the "Install unknown apps" step is showing
    private var installFailed = false

    private val lifecycle = LifecycleEventObserver { _, e ->
        if (e == Lifecycle.Event.ON_DESTROY) dialog.dismiss()
        if (e == Lifecycle.Event.ON_RESUME) backFromSettings()
    }

    init {
        dialog.setContentView(NestedScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            addView(content, ViewGroup.LayoutParams(MATCH, WRAP))
        })
        // The sheet draws its own rounded top (with the marigold corner) on the sheet view itself, which Material pads
        // above the gesture bar, so the colour runs to the bottom edge. (Set again once shown: Material puts its own
        // shape there when the sheet is first laid out.)
        val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        sheet?.background = backdrop
        sheet?.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> if (v.background !== backdrop) v.background = backdrop }
        if (required) {
            dialog.setCancelable(false)
            dialog.setCanceledOnTouchOutside(false)
            dialog.behavior.isDraggable = false
        }
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        content.setPadding(a.dp(24), 0, a.dp(24), a.dp(12))
        dialog.setOnDismissListener {
            watcher?.cancel()
            a.lifecycle.removeObserver(lifecycle)
            if (askingToAllow) Prefs.raw().edit().remove("updateWantCode").apply()
            if (current?.get() === this) current = null
        }
    }

    private fun open() {
        current = WeakReference(this)
        a.lifecycle.addObserver(lifecycle)
        dialog.show()
        watcher = a.lifecycleScope.launch { Updater.stage.collect { render(it) } }
    }

    /** "Update" on the sideloaded copy: the download, after the "Install unknown apps" switch if Android still needs it. */
    private fun updateSideloaded() {
        if (!Updater.canInstall(a)) { askingToAllow = true; render(Updater.stage.value); return }
        askingToAllow = false
        Updater.startDownload(a, offer)
    }

    private fun openInstallSetting() {
        // Some Android versions close Wingman when this switch goes on; remembering the build lets the next open carry on.
        Prefs.raw().edit().putInt("updateWantCode", offer.code).apply()
        try {
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
        } catch (e: Exception) {
            a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}")))
        }
    }

    /** Back in Wingman: if they were sent to switch on "Install unknown apps" and did, carry on by itself. */
    private fun backFromSettings() {
        if (!askingToAllow || !Updater.canInstall(a)) return
        Prefs.raw().edit().remove("updateWantCode").apply()
        askingToAllow = false
        if (Updater.stage.value is Updater.Stage.Ready) { render(Updater.stage.value); install() } else updateSideloaded()
    }

    private fun install() {
        if (!Updater.canInstall(a)) { askingToAllow = true; render(Updater.stage.value); return }
        val failed = !Updater.install(a)
        if (failed != installFailed) { installFailed = failed; screen = ""; render(Updater.stage.value) }
    }

    private fun later() {
        Prefs.raw().edit().putLong("updateLaterAt", System.currentTimeMillis()).apply()
        dialog.dismiss()
    }

    private fun skip() {
        Prefs.raw().edit().putInt("updateSkipped", offer.code).apply()
        dialog.dismiss()
    }

    // ------------------------------------------------------------------------------------------------ drawing

    private fun render(s: Updater.Stage) {
        val next = when {
            askingToAllow -> "allow"
            s is Updater.Stage.Idle -> "offer"
            s is Updater.Stage.Starting || s is Updater.Stage.Downloading || s is Updater.Stage.Checking -> "download"
            s is Updater.Stage.Ready -> "ready"
            s is Updater.Stage.Installing -> "installing"
            else -> "failed"
        }
        if (next != screen) {
            val first = screen.isEmpty()
            screen = next
            content.removeAllViews()
            title = null; percent = null; bar = null; amount = null; left = null; cancelButton = null
            content.addView(View(a).apply { background = Design.rounded(Design.outlineStrong(a), a.dp(2).toFloat()) },
                LinearLayout.LayoutParams(a.dp(36), a.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.dp(10) })
            when (next) {
                "offer" -> offer()
                "allow" -> allowInstall()
                "download" -> download()
                "ready" -> ready()
                "installing" -> installing()
                "failed" -> failed(s as? Updater.Stage.Failed)
            }
            // One quiet move between steps: the new step settles in from just below.
            if (!first && ValueAnimator.areAnimatorsEnabled()) {
                content.alpha = 0.35f; content.translationY = a.dp(10).toFloat()
                content.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
            }
        }
        if (next == "download") progress(s)
    }

    private val versionLine get() = if (offer.name.isNotBlank()) "Wingman ${offer.name}" else null

    /** Title and the line under it; both keep clear of the marigold corner. */
    private fun head(icon: Icon, titleText: String, metaText: String?) {
        backdrop.set(icon)
        title = Design.title(a, titleText, Design.T_HEADLINE).also {
            ViewCompat.setAccessibilityHeading(it, true)
            content.addView(it, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(22); marginEnd = a.dp(92) })
        }
        if (!metaText.isNullOrBlank()) content.addView(
            Design.body(a, metaText, Design.T_SMALL).apply { fontFeatureSettings = "tnum" },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(6); marginEnd = a.dp(92) }
        )
    }

    private fun para(text: String, top: Int = 18): TextView = Design.body(a, text, Design.T_BODY).also {
        it.setTextColor(Design.text(a)); it.setLineSpacing(0f, 1.3f)
        content.addView(it, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(top) })
    }

    private fun main(label: String, top: Int = 24, onClick: () -> Unit): Button =
        Design.primaryButton(a, label, onClick).also { content.addView(it, content.lp(top)) }

    private fun quiet(label: String, onClick: () -> Unit): Button =
        Design.ghostButton(a, label, onClick).also { content.addView(it, content.lp(4)) }

    private fun offer() {
        val size = if (offer.size > 0) "${Updater.megabytes(offer.size)} MB" else null
        val named = offer.name.isNotBlank()
        head(
            Icon.SPARK, if (named) "A new Wingman is ready" else "A new version of Wingman is ready",
            listOfNotNull("Version ${offer.name}".takeIf { named }, size).joinToString("  ·  ")
        )

        val notes = tidyNotes(offer.notes)
        if (notes.isNotEmpty()) {
            val box = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                background = Design.rounded(Design.tint(a), a.dp(Design.radius(20)).toFloat())
                setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(16))
            }
            box.addView(TextView(a).apply {
                text = "What's new"; textSize = Design.T_LABEL; typeface = Design.font(600); setTextColor(Design.pinkText(a))
            })
            notes.forEach { line ->
                val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
                if (notes.size > 1) row.addView(
                    ImageView(a).apply { setImageDrawable(IconDrawable(a, Icon.SPARK, Design.pinkText(a), 12)) },
                    LinearLayout.LayoutParams(a.dp(12), a.dp(12)).apply { topMargin = a.dp(5); marginEnd = a.dp(10) }
                )
                row.addView(TextView(a).apply {
                    text = line; textSize = Design.T_BODY; setTextColor(Design.text(a)); setLineSpacing(0f, 1.3f)
                    maxLines = 4; ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(6) })
            }
            content.addView(box, content.lp(20))
        }

        val keep = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        keep.addView(ImageView(a).apply { setImageDrawable(IconDrawable(a, Icon.CHECK, Design.goodText(a), 20)) },
            LinearLayout.LayoutParams(a.dp(20), a.dp(20)).apply { marginEnd = a.dp(10); marginStart = a.dp(2) })
        keep.addView(Design.body(a, "Your settings stay as they are", Design.T_SMALL).apply { setTextColor(Design.text(a)) })
        content.addView(keep, content.lp(16))

        main("Update") { if (offer.fromPlay) Updater.startPlayUpdate(a) else updateSideloaded() }
        if (required) return
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Design.ghostButton(a, "Later") { later() }, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(Design.ghostButton(a, "Skip this version") { skip() }, LinearLayout.LayoutParams(0, WRAP, 1.6f))
        content.addView(row, content.lp(4))
    }

    /** The sideloaded copy's first update: Android wants "Install unknown apps" on for Wingman. */
    private fun allowInstall() {
        head(Icon.LOCK, "First, one switch", null)
        para("This update comes straight from Wingman, not the Play Store, so Android asks you once.")
        // A picture of the switch they are about to see.
        val hint = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Design.rounded(Design.tint(a), a.dp(Design.radius(20)).toFloat())
            setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        hint.addView(TextView(a).apply {
            text = "Allow from this source"; textSize = Design.T_BODY; typeface = Design.font(500); setTextColor(Design.text(a))
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        hint.addView(View(a).apply { background = SwitchHint(a) }, LinearLayout.LayoutParams(a.dp(48), a.dp(28)))
        content.addView(hint, content.lp(16))
        para("Turn it on, then come back. The download starts by itself.", top = 16).apply {
            setTextColor(Design.textDim(a)); textSize = Design.T_SMALL
        }
        main("Open the setting") { openInstallSetting() }
        if (!required) quiet("Not now") { dialog.dismiss() }
    }

    private fun download() {
        head(Icon.DOWN, "Downloading the update", versionLine)
        percent = TextView(a).apply {
            textSize = 44f; typeface = Design.font(600); setTextColor(Design.text(a))
            letterSpacing = -0.03f; fontFeatureSettings = "tnum"; includeFontPadding = false
            content.addView(this, content.lp(26))
        }
        bar = ProgressLine(a).also {
            content.addView(it, LinearLayout.LayoutParams(MATCH, a.dp(10)).apply { topMargin = a.dp(14) })
        }
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        amount = Design.body(a, "", Design.T_SMALL).apply { fontFeatureSettings = "tnum" }
        left = Design.body(a, "", Design.T_SMALL).apply { fontFeatureSettings = "tnum"; gravity = Gravity.END }
        row.addView(amount, LinearLayout.LayoutParams(WRAP, WRAP))
        row.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
        content.addView(row, content.lp(10))
        if (!required) content.addView(Design.tonalButton(a, "Keep in background") {
            Updater.keepInBackground(a)          // asks for notifications if needed, then shows the progress there
            dialog.dismiss()
        }, content.lp(24))
        if (offer.fromPlay) content.addView(
            Design.body(a, "Google Play finishes the download either way", Design.T_SMALL).apply { gravity = Gravity.CENTER_HORIZONTAL },
            content.lp(10)
        ) else cancelButton = quiet("Cancel") { Updater.cancelDownload() }
    }

    private var cancelButton: View? = null

    /** The download screen's numbers, from what Google Play reports. */
    private fun progress(s: Updater.Stage) {
        if (s is Updater.Stage.Checking) {
            // The sideloaded copy's file check: the same screen, so nothing jumps.
            backdrop.set(Icon.CHECK)
            title?.text = "Checking the file…"
            percent?.text = "100%"
            bar?.set(null)
            amount?.text = "Making sure it arrived whole"
            left?.text = ""
            cancelButton?.visibility = View.INVISIBLE
            return
        }
        val d = s as? Updater.Stage.Downloading
        val known = d != null && d.total > 0
        if (d == null || (!known && d.done == 0L)) {
            // Play is asking, or lining the download up.
            title?.text = "Starting the update…"
            percent?.text = "0%"
            bar?.set(null)
            amount?.text = if (offer.fromPlay) "Waiting for Google Play" else "Connecting"
            left?.text = ""
            return
        }
        val pct = if (known) (d.done * 100 / d.total).toInt().coerceIn(0, 100) else 0
        title?.text = "Downloading the update"
        percent?.text = if (known) "$pct%" else "${Updater.megabytes(d.done)} MB"
        percent?.contentDescription = if (known) "$pct percent downloaded" else null
        bar?.set(if (known) d.done.toFloat() / d.total else null)
        amount?.text = if (known) "${Updater.megabytes(d.done)} of ${Updater.megabytes(d.total)} MB" else ""
        left?.text = d.secondsLeft?.takeIf { d.done < d.total }?.let { Updater.timeLeft(it).replaceFirstChar(Char::uppercase) }.orEmpty()
    }

    private fun ready() {
        if (!offer.fromPlay) {
            head(Icon.CHECK, "Ready to install", versionLine)
            if (installFailed) para("Android's installer didn't open. Try once more.").setTextColor(Design.dangerText(a))
            else para("Android will ask you to confirm. Tap Update there, and your settings stay as they are.")
            main("Install") { install() }
            if (!required) quiet("Later") { later() }
            return
        }
        head(Icon.CHECK, "Ready to update", versionLine)
        para("Wingman closes for a moment and opens again as the new version. Your settings stay as they are.")
        main("Restart to update") { Updater.restartToUpdate(a) }
        if (!required) quiet("Later") { later() }
    }

    private fun installing() {
        head(Icon.CHECK, "Updating Wingman…", versionLine)
        para("This takes a few seconds. Wingman opens again by itself.")
        content.addView(ProgressLine(a).apply { set(null) }, LinearLayout.LayoutParams(MATCH, a.dp(10)).apply { topMargin = a.dp(24); bottomMargin = a.dp(28) })
    }

    private fun failed(f: Updater.Stage.Failed?) {
        head(Icon.WARN, "The update stopped", versionLine)
        para(f?.message?.ifBlank { null } ?: "Google Play couldn't finish the download. Check your internet and try again.")
        main("Try again") { if (offer.fromPlay) Updater.startPlayUpdate(a) else updateSideloaded() }
        if (!required) quiet("Not now") { Updater.dismissFailure(); dialog.dismiss() }
    }

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private var current: WeakReference<UpdateSheet>? = null

        /** The sheet on screen right now, if there is one. */
        fun current(): UpdateSheet? = current?.get()?.takeIf { it.dialog.isShowing }

        /** Shows the sheet for [offer]; with a Play update already under way it opens on that (progress, or ready). */
        fun show(activity: AppCompatActivity, offer: Updater.Offer, required: Boolean = false) {
            if (activity.isFinishing || activity.isDestroyed) return
            current()?.let { if (required && (!it.required || it.a !== activity)) it.dialog.dismiss() else return }
            UpdateSheet(activity, offer, required).open()
        }

        /**
         * The server's notes are one commit-style line (sometimes a few). Shown as up to three short lines: list marks
         * and full stops dropped, first letter capital, anything long cut at a word with "…".
         */
        fun tidyNotes(raw: String): List<String> {
            var lines = raw.replace("\r", "").split('\n').map { it.trim().trimStart('-', '*', '•', '·').trim() }.filter { it.isNotEmpty() }
            if (lines.size == 1 && lines[0].contains("; ")) lines = lines[0].split("; ").map { it.trim() }.filter { it.isNotEmpty() }
            return lines.take(3).map { line ->
                var t = line.replace(Regex("\\s+"), " ").trimEnd('.').replaceFirstChar(Char::uppercase)
                if (t.length > 140) t = t.take(140).substringBeforeLast(' ').trimEnd(',', ':', ';') + "…"
                t
            }
        }
    }
}

/**
 * The sheet's surface: rounded at the top, with the brand's marigold shape coming in from the top-right corner and the
 * round bubble on it (the same picture as the home screen's status card). The bubble's mark says which step this is.
 */
private class SheetBackdrop(private val ctx: Context) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val rect = RectF()
    private var icon: Icon = Icon.SPARK
    private var mark: IconDrawable? = null

    fun set(i: Icon) {
        if (i == icon && mark != null) return
        icon = i
        mark = IconDrawable(ctx, i, Design.VIOLET, 26)
        invalidateSelf()
    }

    override fun draw(c: Canvas) {
        val d = ctx.resources.displayMetrics.density
        val r = 28 * d
        rect.set(bounds)
        clip.reset()
        clip.addRoundRect(rect, floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW)
        c.save(); c.clipPath(clip)
        p.style = Paint.Style.FILL; p.color = Design.surface(ctx)
        c.drawRect(rect, p)
        p.color = Design.AMBER
        c.drawCircle(rect.right - 14 * d, rect.top + 8 * d, 76 * d, p)
        val bx = rect.right - 46 * d; val by = rect.top + 44 * d; val br = 25 * d
        p.color = Color.WHITE
        c.drawCircle(bx, by, br, p)
        mark?.let {
            val h = (13 * d).toInt()
            it.setBounds(bx.toInt() - h, by.toInt() - h, bx.toInt() + h, by.toInt() + h)
            it.draw(c)
        }
        c.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A switch drawn in its "on" position, for the picture of the setting they need to turn on. */
private class SwitchHint(private val ctx: Context) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    override fun draw(c: Canvas) {
        val d = ctx.resources.displayMetrics.density
        r.set(bounds)
        p.color = Design.VIOLET
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
        p.color = Color.WHITE
        c.drawCircle(r.right - r.height() / 2, r.centerY(), r.height() / 2 - 4 * d, p)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * The download's bar: a thick rounded line that fills with rani pink. It glides to each new value, and with no value
 * (waiting, or installing) a short piece travels along it instead.
 */
private class ProgressLine(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var shown = 0f
    private var sweep = 0f
    private var busy = false
    private var glide: ValueAnimator? = null
    private val travel = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { sweep = it.animatedValue as Float; invalidate() }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO        // the percentage next to it is read out
    }

    /** A fraction from 0 to 1, or null for "working on it". */
    fun set(fraction: Float?) {
        if (fraction == null) {
            if (!busy) { busy = true; glide?.cancel(); startTravel() }
            invalidate(); return
        }
        if (busy) { busy = false; travel.cancel() }
        val to = fraction.coerceIn(0f, 1f)
        glide?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled() || to < shown) { shown = to; invalidate(); return }
        glide = ValueAnimator.ofFloat(shown, to).apply {
            duration = 240; interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun startTravel() {
        if (busy && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled() && !travel.isStarted) travel.start()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); startTravel() }

    override fun onDetachedFromWindow() {
        travel.cancel(); glide?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val w = width.toFloat(); val rad = h / 2
        p.color = Design.tint(context)
        r.set(0f, 0f, w, h); c.drawRoundRect(r, rad, rad, p)
        p.color = Design.VIOLET
        if (busy) {
            if (!ValueAnimator.areAnimatorsEnabled()) { p.alpha = 150; c.drawRoundRect(r, rad, rad, p); p.alpha = 255; return }
            if (!travel.isStarted) travel.start()
            val piece = w * 0.32f
            val x = -piece + (w + piece) * sweep
            c.save(); c.clipRect(0f, 0f, w, h)
            r.set(x, 0f, x + piece, h); c.drawRoundRect(r, rad, rad, p)
            c.restore()
        } else if (shown > 0f) {
            r.set(0f, 0f, maxOf(h, w * shown), h); c.drawRoundRect(r, rad, rad, p)
        }
    }
}
