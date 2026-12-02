package com.wingman.app.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.os.SystemClock
import android.view.ViewAnimationUtils
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import kotlin.math.hypot

/**
 * Wingman's splash. Android draws the first part itself (res/drawable/splash_icon: the bubble pops in, its bow tie
 * wiggles and it winks while the spark eye twinkles, on rani pink, or aubergine in dark mode). This adds the way out: the
 * mark gives a little hop, then the whole pink screen closes in on it like a bubble and pops, and the home screen is there.
 *
 * It never holds the app back: Wingman loads underneath as usual, nothing here waits for the network, and the cover is
 * gone about 0.4 s after Wingman's first screen is ready (about 1.1 s after the tap on a quick phone). With animations switched off in Android's settings there is no hold and no flourish.
 */
object Splash {
    private const val ICON_MS = 800L      // the length of splash_icon's animation
    private const val EXIT_MS = 430L

    /**
     * Call first thing in onCreate, before super. [flourish] is true only for a real launch from the app's icon; opened
     * any other way (a notification, coming back after Android cleared it), the splash just goes as soon as Wingman is drawn.
     */
    fun install(a: Activity, flourish: Boolean) {
        // The splash in the look's colours: before Android 12 the compat splash reads them from the activity's theme now;
        // on Android 13+ Android keeps the theme set here for the next launch (12 shows the manifest's Classic splash).
        if (android.os.Build.VERSION.SDK_INT < 31) a.setTheme(Looks.splashTheme())
        if (android.os.Build.VERSION.SDK_INT >= 33) runCatching { a.splashScreen.setSplashScreenTheme(Looks.splashTheme()) }
        val splash = a.installSplashScreen()
        if (!flourish) return
        splash.setOnExitAnimationListener { p ->
            if (!ValueAnimator.areAnimatorsEnabled()) { p.remove(); return@setOnExitAnimationListener }
            // Wingman is drawn and ready. If the wink is still playing, let it finish (at most 0.8 s from when
            // it began); on a slower start it finished long ago and the exit plays at once.
            p.view.postDelayed({ exit(p) }, runCatching { iconTimeLeft(p) }.getOrDefault(0L))
        }
    }

    /** How much of the icon's animation is still to play. Android versions differ on which clock its start time uses. */
    private fun iconTimeLeft(p: SplashScreenViewProvider): Long {
        val start = p.iconAnimationStartMillis
        if (start <= 0L) return 0L
        val elapsed = listOf(SystemClock.uptimeMillis() - start, System.currentTimeMillis() - start)
            .firstOrNull { it in 0L..60_000L } ?: return 0L
        return (ICON_MS - elapsed).coerceIn(0L, ICON_MS)
    }

    private fun exit(p: SplashScreenViewProvider) {
        val cover = p.view
        // Android sometimes shows the splash with no icon at all (for example when Wingman is opened from the
        // installer's "Open" button), and asking for the icon then throws. No icon, no flourish: just leave.
        val icon = runCatching { p.iconView }.getOrNull()
        if (icon == null || !cover.isAttachedToWindow) { runCatching { p.remove() }; return }
        val at = IntArray(2).also { icon.getLocationInWindow(it) }
        val cx = at[0] + icon.width / 2
        val cy = at[1] + icon.height / 2
        val far = hypot(maxOf(cx, cover.width - cx).toFloat(), maxOf(cy, cover.height - cy).toFloat())

        // A small lift, then the icon shrinks away with a twist as the screen closes on it.
        icon.animate().scaleX(1.08f).scaleY(1.08f).setDuration(150).setInterpolator(DecelerateInterpolator(2f)).withEndAction {
            icon.animate().scaleX(0f).scaleY(0f).rotation(40f).setDuration(EXIT_MS - 150).setInterpolator(AccelerateInterpolator(1.6f)).start()
        }.start()

        val close = try {
            ViewAnimationUtils.createCircularReveal(cover, cx, cy, far, 0f)
        } catch (e: Exception) { p.remove(); return }
        close.startDelay = 110
        close.duration = EXIT_MS - 110
        close.interpolator = PathInterpolator(0.5f, 0f, 0.75f, 0.6f)        // slow start, quick finish: a pop
        close.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) { p.remove() }
        })
        close.start()
    }
}
