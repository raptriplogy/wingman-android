package com.wingman.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.wingman.app.R
import com.wingman.app.core.Analytics
import com.wingman.app.core.Prefs

/**
 * Wingman's look: Classic, the rani pink, marigold and aubergine Wingman started with. Every colour, shape and font comes
 * from [Design]. (Builds before 66 also had Daak and Mel; a phone that had one of them moves to Classic, see [Looks.init].)
 */
enum class Look(val id: String, val title: String, val blurb: String, val alias: String) {
    // Classic's launcher entry keeps the activity's old name, so icons pinned before looks existed still work.
    CLASSIC("classic", "Classic", "Rani pink and marigold", "com.wingman.app.ui.MainActivity");

    companion object {
        fun of(id: String?): Look? = values().firstOrNull { it.id == id }
    }
}

object Looks {
    /** New installs start here, and the manifest turns on its launcher entry. */
    val DEFAULT = Look.CLASSIC
    /** The launcher entry the manifest turns on (keep in step with AndroidManifest.xml): Classic's, which keeps the old
     *  ".ui.MainActivity" name, so an update never disables the entry an existing task or pinned icon points at. */
    val MANIFEST_ICON = Look.CLASSIC

    private const val KEY = "look"
    private const val KEY_CARD = "lookCardPending"
    private const val KEY_ICON_PENDING = "lookIconPending"

    /** What a phone starts with when no look is saved yet. */
    data class Start(val look: Look, val showNewLooksCard: Boolean)

    /**
     * The first run of this version. A phone that finished the first-run guide before looks existed stays on Classic, so
     * nothing changes under it, and gets the one-time "New looks" card; a new install starts in [DEFAULT]. Null when a
     * look is already saved (nothing to do).
     */
    fun start(saved: String?, onboarded: Boolean): Start? = when {
        Look.of(saved) != null -> null
        onboarded -> Start(Look.CLASSIC, showNewLooksCard = true)
        else -> Start(DEFAULT, showNewLooksCard = false)
    }

    /** The launcher entries of the looks that are gone (Daak, Mel). They stay in the manifest, showing Classic's icon, so a
     *  phone that had one switched on keeps an icon after the update until Wingman switches it back to Classic's. */
    val LEGACY_ALIASES = listOf("com.wingman.app.ui.LauncherDaak", "com.wingman.app.ui.LauncherMel")

    /** The launcher entries to switch on and off so only [look]'s icon shows: (alias, enabled), the new one first. */
    fun iconSwitches(look: Look): List<Pair<String, Boolean>> =
        listOf(look.alias to true) + LEGACY_ALIASES.map { it to false }

    @Volatile private var cached: Look? = null

    val current: Look
        get() = cached ?: (Look.of(Prefs.raw().getString(KEY, null)) ?: DEFAULT).also { cached = it }

    /** Once, at app start (WingmanApp): settles the look of a phone that has none saved yet. */
    fun init(ctx: Context) {
        val sp = Prefs.raw()
        // A phone that had Daak or Mel: Classic now, and its home-screen icon goes back to Classic's entry once Wingman is left
        val saved = sp.getString(KEY, null)
        if (saved != null && Look.of(saved) == null) {
            sp.edit().putString(KEY, Look.CLASSIC.id).putBoolean(KEY_ICON_PENDING, true).putBoolean(KEY_CARD, false).apply()
            cached = Look.CLASSIC
        }
        val s = start(sp.getString(KEY, null), sp.getBoolean("onboardingDone", false))
        if (s != null) {
            sp.edit().putString(KEY, s.look.id).putBoolean(KEY_CARD, s.showNewLooksCard).apply()
            cached = s.look
            // A look other than the manifest's entry moves the icon. Switching off the launcher entry a
            // task was started from removes that task, so it happens now only when Wingman has no task at all; otherwise
            // once the person has finished the guide and left Wingman (applyIconIfPending).
            if (s.look != MANIFEST_ICON) {
                if (appTasks(ctx).isEmpty()) applyIcon(ctx, s.look)
                else sp.edit().putBoolean(KEY_ICON_PENDING, true).apply()
            }
        }
        Analytics.userProperty("theme", current.id)
    }

    /**
     * Called when no screen of Wingman's is visible: moves the home-screen icon to the current look, if it changed.
     * Switching off the launcher entry Wingman's task was started from removes that task (it also leaves Recents), so
     * this waits until the person has really left: never during the first-run guide, and never while another app's
     * screen sits on top of Wingman's task (Accessibility or battery settings, Google Play's purchase sheet, the
     * contact picker), which would close under them.
     */
    fun applyIconIfPending(ctx: Context) {
        val sp = Prefs.raw()
        if (!sp.getBoolean(KEY_ICON_PENDING, false)) return
        if (!canSwitchIcon(sp.getBoolean("onboardingDone", false), appTasks(ctx).map { it.topActivity?.packageName }, ctx.packageName)) return
        applyIcon(ctx, current)
        sp.edit().putBoolean(KEY_ICON_PENDING, false).apply()
    }

    /** Whether the icon may switch now: the guide is done and no task of Wingman's shows another app's screen on top
     *  ([tops]: the package of each task's top screen, null when unknown). */
    fun canSwitchIcon(onboarded: Boolean, tops: List<String?>, ownPackage: String): Boolean =
        onboarded && tops.all { it == null || it == ownPackage }

    private data class TaskTop(val topActivity: ComponentName?)

    private fun appTasks(ctx: Context): List<TaskTop> = runCatching {
        ctx.getSystemService(android.app.ActivityManager::class.java).appTasks.mapNotNull { t ->
            runCatching { TaskTop(t.taskInfo?.topActivity) }.getOrNull()
        }
    }.getOrDefault(emptyList())

    private fun applyIcon(ctx: Context, look: Look) {
        val pm = ctx.packageManager
        for ((alias, on) in iconSwitches(look)) {
            val cn = ComponentName(ctx.packageName, alias)
            val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            runCatching {
                val now = pm.getComponentEnabledSetting(cn)
                val effectiveOn = now == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                    (now == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && alias == MANIFEST_ICON.alias)
                if (effectiveOn != on) pm.setComponentEnabledSetting(cn, want, PackageManager.DONT_KILL_APP)
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun splashTheme(look: Look = current): Int = R.style.Theme_Wingman_Splash
}
