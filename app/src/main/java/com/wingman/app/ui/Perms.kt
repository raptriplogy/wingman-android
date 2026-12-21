package com.wingman.app.ui

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.wingman.app.a11y.ReplyAccessibilityService

/** One place to check every permission Wingman needs. */
object Perms {
    /** The Wingman keyboard (the keyboard module, part of this app) is switched on in Android's keyboard list. */
    fun keyboardOn(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == ctx.packageName }
    }.getOrDefault(false)

    /** The Wingman keyboard is the one people type with. */
    fun keyboardDefault(ctx: Context): Boolean =
        android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty().startsWith(ctx.packageName + "/")

    /** Wingman is the phone's digital assistant, so ✦ can read the chat on screen. */
    fun assistantOn(ctx: Context): Boolean = com.wingman.app.assist.WingmanAssistService.isAssistant(ctx)

    /** Wingman is still the picked assistant, but the phone isn't running it: low-memory phones (Android Go) switch it off
     *  at every restart, and picking it again while it's already picked does nothing. They have to pick None first. */
    fun assistantLost(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 29 &&
        ctx.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true && !assistantOn(ctx) &&
        runCatching { ctx.getSystemService(android.app.role.RoleManager::class.java).isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT) }.getOrDefault(false)

    fun bubbleOn(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val cn = ComponentName(ctx, ReplyAccessibilityService::class.java)
        return enabled.split(':').any { it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true) }
    }

    fun messageAccessOn(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun backgroundOk(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    /** Wingman holds REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, so Android's own "Let app always run in background? Allow / Deny"
     *  dialog can be shown. Only the sideloaded build declares it (src/debug/AndroidManifest.xml): Play restricts it to
     *  some kinds of app, so the Play bundle leaves it out and gets a Settings page instead. */
    fun canAskBattery(ctx: Context) = ctx.packageManager.checkPermission(
        android.Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, ctx.packageName) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Where "Allow in background" takes the person, best first. */
    enum class BatteryWay {
        DIALOG,        // Android's Allow / Deny dialog, inside Wingman
        APP_BATTERY,   // Wingman's own battery page (Android 12+): pick Unrestricted
        LIST,          // the battery optimisation list: find Wingman, pick Don't optimise (Unrestricted on newer Android)
        APP_INFO,      // last resort: App info
    }

    private fun pkg(ctx: Context) = android.net.Uri.parse("package:${ctx.packageName}")

    @android.annotation.SuppressLint("BatteryLife")
    private fun intentFor(ctx: Context, way: BatteryWay): android.content.Intent = when (way) {
        BatteryWay.DIALOG -> android.content.Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg(ctx))
        // Not in the SDK, but AOSP Settings has exported it since Android 12; phones without it fall through to the list
        BatteryWay.APP_BATTERY -> android.content.Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL", pkg(ctx))
        BatteryWay.LIST -> android.content.Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        BatteryWay.APP_INFO -> android.content.Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(ctx))
    }

    /** The ways this phone and build can open, best first. Xiaomi's app page is its own (no Unrestricted there), so it
     *  goes to the list. */
    fun batteryWays(ctx: Context): List<BatteryWay> = buildList {
        if (canAskBattery(ctx)) add(BatteryWay.DIALOG)
        if (Build.VERSION.SDK_INT >= 31 && !isXiaomi) add(BatteryWay.APP_BATTERY)
        add(BatteryWay.LIST)
        add(BatteryWay.APP_INFO)
    }.filter { it == BatteryWay.APP_INFO || intentFor(ctx, it).resolveActivity(ctx.packageManager) != null }

    /** The way "Allow in background" will open on this phone, for the words around the button. */
    fun batteryWay(ctx: Context): BatteryWay = batteryWays(ctx).first()

    /** Opens the best way that works; returns the one it opened (null if none did). */
    fun openBattery(activity: android.app.Activity): BatteryWay? {
        for (way in batteryWays(activity)) {
            try { activity.startActivity(intentFor(activity, way)); return way } catch (_: Exception) {}
        }
        return null
    }

    /** What to do on the page [way] opens, in a sentence. */
    fun batteryHowTo(way: BatteryWay): String = when (way) {
        BatteryWay.DIALOG -> "Tap below and choose Allow."
        // Android 15+ shows "Allow background usage" already switched on while Wingman is still Optimized: the person has
        // to tap the words to reach Unrestricted (the switch alone doesn't do it).
        BatteryWay.APP_BATTERY -> "Tap below and choose Unrestricted. If you see “Allow background usage”, tap those words, then Unrestricted."
        BatteryWay.LIST -> if (isSamsung) "Tap below, pick “All” at the top, then switch Wingman off in the list."
            else "Tap below, pick “All apps” at the top, then Wingman → Don't optimise (or Unrestricted)."
        BatteryWay.APP_INFO -> "Tap below, open Battery and choose Unrestricted."
    }

    /** Phone families whose Settings differ (Accessibility path, autostart, killing apps). STOCK: Pixel, Motorola, Nothing,
     *  Lava and anything close to plain Android. */
    enum class Brand(val label: String) { SAMSUNG("Samsung"), XIAOMI("Xiaomi"), VIVO("vivo"), OPPO("Oppo"), TRANSSION("Infinix"), STOCK("") }

    val brand: Brand = brandOf(Build.MANUFACTURER, Build.BRAND)

    internal fun brandOf(maker: String?, brandName: String?): Brand {
        val m = "${maker.orEmpty()} ${brandName.orEmpty()}".lowercase()
        return when {
            "samsung" in m -> Brand.SAMSUNG
            "xiaomi" in m || "redmi" in m || "poco" in m -> Brand.XIAOMI
            "vivo" in m || "iqoo" in m -> Brand.VIVO
            "oppo" in m || "realme" in m || "oneplus" in m -> Brand.OPPO
            "infinix" in m || "tecno" in m || "itel" in m || "transsion" in m -> Brand.TRANSSION
            else -> Brand.STOCK
        }
    }

    /** The brand as people say it, for titles ("Stop vivo closing Wingman"). */
    val brandName: String = when (brand) {
        Brand.VIVO -> if (Build.BRAND.equals("iqoo", true) || Build.MANUFACTURER.equals("iqoo", true)) "iQOO" else "vivo"
        Brand.OPPO -> when {
            Build.BRAND.equals("realme", true) || Build.MANUFACTURER.equals("realme", true) -> "realme"
            Build.BRAND.equals("oneplus", true) || Build.MANUFACTURER.equals("oneplus", true) -> "OnePlus"
            else -> "Oppo"
        }
        Brand.TRANSSION -> Build.BRAND.replaceFirstChar { it.uppercase() }.ifBlank { "Infinix" }
        else -> brand.label
    }

    val isXiaomi: Boolean = brand == Brand.XIAOMI
    val isSamsung: Boolean = brand == Brand.SAMSUNG

    /** The section inside Accessibility that holds Wingman's switch, as this brand names it (null: Wingman is listed on
     *  the Accessibility page itself, as on Pixel). From the brands' help pages and the owner's iQOO; see
     *  docs in GuideAnimView for the picture. */
    fun a11ySection(b: Brand = brand): String? = when (b) {
        Brand.SAMSUNG -> "Installed apps"
        Brand.VIVO -> "Downloaded services"
        Brand.XIAOMI, Brand.OPPO, Brand.TRANSSION -> "Downloaded apps"
        Brand.STOCK -> null
    }

    /** Accessibility settings, asked to scroll to and highlight Wingman's row. The two extras are what Android's own
     *  Settings reads for this (SettingsPreferenceFragment), not public API: phones that don't know them just open the
     *  list as before. */
    fun accessibilityIntent(ctx: Context): android.content.Intent {
        val key = ComponentName(ctx, ReplyAccessibilityService::class.java).flattenToString()
        return android.content.Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .putExtra(":settings:fragment_args_key", key)
            .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", key) })
    }

    /**
     * "Turn on bubble", from onboarding ([from] = "onboarding") or Home. Notes the time so the service can bring Wingman
     * back once the switch is on (ReplyAccessibilityService.onServiceConnected), opens Accessibility at Wingman's row, and
     * says the path in a toast that stays over Settings for a few seconds.
     */
    fun openAccessibility(activity: android.app.Activity, from: String) {
        com.wingman.app.core.Prefs.raw().edit().putLong(WAIT_AT, System.currentTimeMillis()).putString(WAIT_FROM, from).apply()
        // Best: the guide keeps playing in a small window over Settings (SetupGuideActivity opens Settings itself)
        if (SetupGuideActivity.supported(activity)) {
            try {
                activity.startActivity(android.content.Intent(activity, SetupGuideActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {}
        }
        postPathNotice(activity)
        try { activity.startActivity(accessibilityIntent(activity)) } catch (_: Exception) {
            try { activity.startActivity(android.content.Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {
                activity.startActivity(android.content.Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(activity)))
            }
        }
        android.widget.Toast.makeText(activity, bubblePathShort(), android.widget.Toast.LENGTH_LONG).show()
    }

    private const val PATH_NOTICE_ID = 4711

    /** Without the floating guide: the path stays in the notification shade while the person is in Settings (when
     *  notifications are allowed). Cleared once the bubble is on. */
    private fun postPathNotice(ctx: Context) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val note = androidx.core.app.NotificationCompat.Builder(ctx, com.wingman.app.WingmanApp.CHANNEL_BUBBLE)
            .setSmallIcon(com.wingman.app.R.drawable.ic_stat_wingman)
            .setContentTitle("Turning on the Wingman bubble")
            .setContentText(bubblePathShort())
            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(bubblePathShort() + ", then tap Allow."))
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(10 * 60_000L)
            .build()
        try { nm.notify(PATH_NOTICE_ID, note) } catch (_: SecurityException) {}
    }

    /** Wingman's screen flashes back for a moment while the floating guide shrinks and Settings opens: not a real return. */
    fun justLeftForSettings(): Boolean =
        System.currentTimeMillis() - com.wingman.app.core.Prefs.raw().getLong(WAIT_AT, 0L) < 2_500L ||
            android.os.SystemClock.elapsedRealtime() - leftAt < 2_500L

    private var leftAt = -10_000L

    /** Set while the person is off switching the keyboard on, so the "Choose keyboard" list opens when they're back. */
    private var pickNext = false

    /** Android's keyboard list with the floating guide over it (SetupGuideActivity), or alone on phones without it. */
    fun openKeyboard(activity: android.app.Activity) {
        leftAt = android.os.SystemClock.elapsedRealtime(); pickNext = true
        if (SetupGuideActivity.supported(activity) && runCatching { SetupGuideActivity.openForKeyboard(activity) }.isSuccess) return
        openKeyboardList(activity)
        android.widget.Toast.makeText(activity, keyboardStepsShort().joinToString(", then "), android.widget.Toast.LENGTH_LONG).show()
    }

    /** The list itself, opened fresh, with Wingman's row glowing where the phone can (see WingmanAssistService.openSettings). */
    fun openKeyboardList(ctx: Context) {
        val row = runCatching {
            ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java).inputMethodList.first { it.packageName == ctx.packageName }.id
        }.getOrNull()
        val list = android.content.Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
        if (row != null) list.putExtra(":settings:fragment_args_key", row)
            .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", row) })
        for (i in listOf(list, android.content.Intent(Settings.ACTION_SETTINGS))) if (runCatching {
            ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }.isSuccess) return
    }

    /** Back in front after openKeyboard: with the keyboard now on but not chosen, opens "Choose keyboard" for them, once.
     *  Call from onWindowFocusChanged (Android shows that list only over a focused window). */
    fun pickKeyboardIfBack(activity: android.app.Activity, hasFocus: Boolean) {
        if (!hasFocus || !pickNext) return
        if (!keyboardOn(activity)) { if (!justLeftForSettings()) pickNext = false; return }
        pickNext = false
        if (keyboardDefault(activity)) return
        activity.window.decorView.postDelayed({
            if (activity.hasWindowFocus()) activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showInputMethodPicker()
        }, 500)
    }

    /** The two taps in the keyboard list, for the floating guide. */
    fun keyboardStepsShort(): List<String> = listOf("Turn on the Wingman switch", "Tap OK")

    /** Opens the phone's assistant settings with the floating guide over them (SetupGuideActivity), or alone on phones
     *  without it. [viaApps]: through Settings > Default apps. */
    fun openAssistant(activity: android.app.Activity, viaApps: Boolean = com.wingman.app.assist.WingmanAssistService.viaDefaultApps) {
        leftAt = android.os.SystemClock.elapsedRealtime()
        if (SetupGuideActivity.supported(activity) && runCatching { SetupGuideActivity.openForAssistant(activity, viaApps) }.isSuccess) return
        com.wingman.app.assist.WingmanAssistService.openSettings(activity, viaApps)
        android.widget.Toast.makeText(activity, assistantStepsShort(viaApps, assistantLost(activity)).joinToString(". "), android.widget.Toast.LENGTH_LONG).show()
    }

    /** The two taps in the assistant settings, for the floating guide. The first says where, not only the words: a phone in
     *  Hindi has other words there. */
    fun assistantStepsShort(viaApps: Boolean, lost: Boolean = false): List<String> =
        listOf(if (viaApps) "Tap \u201cDigital assistant app\u201d" else if (lost) "Tap the top row (Wingman)" else "Tap the top row (Google)",
            if (lost) "Choose None, then Wingman" else "Choose Wingman, then OK")

    /** The bubble is on: the guide and the path notice go. */
    fun setupFinished(ctx: Context) {
        SetupGuideActivity.close()
        runCatching { NotificationManagerCompat.from(ctx).cancel(PATH_NOTICE_ID) }
    }

    /** Xiaomi's own permission page for Wingman ("Display pop-up windows while running in the background", which lets
     *  Wingman come back by itself), else App info. Not public API (miui.intent.action.APP_PERM_EDITOR). */
    fun openXiaomiPermissions(activity: android.app.Activity) {
        val tries = listOf(
            android.content.Intent("miui.intent.action.APP_PERM_EDITOR").setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity"),
            android.content.Intent("miui.intent.action.APP_PERM_EDITOR").setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.AppPermissionsEditorActivity"),
        ).map { it.putExtra("extra_pkgname", activity.packageName) }
        for (i in tries) { try { activity.startActivity(i); return } catch (_: Exception) {} }
        try { activity.startActivity(android.content.Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(activity))) } catch (_: Exception) {}
    }

    const val WAIT_AT = "bubbleWaitAt"
    const val WAIT_FROM = "bubbleWaitFrom"

    /** The steps in Settings as short lines, for the small floating guide (SetupGuideActivity). */
    fun bubbleStepsShort(b: Brand = brand): List<String> = listOfNotNull(
        a11ySection(b)?.let { "Tap “$it”" },
        "Tap “Wingman reply bubble”",
        if (b == Brand.SAMSUNG) "Top switch ON, then Allow" else "Switch it ON, then Allow",
    )

    /** The path in one line, for the toast over Settings. */
    fun bubblePathShort(b: Brand = brand): String =
        (listOfNotNull(a11ySection(b), "Wingman reply bubble") + (if (b == Brand.SAMSUNG) "top switch ON" else "switch ON")).joinToString(" → ")

    /** Switched on in Settings but Android hasn't started it (or stopped it): the bubble can't show. */
    fun bubbleStuck(ctx: Context) = bubbleOn(ctx) && ReplyAccessibilityService.instance == null &&
        // Android connects the service a moment after Wingman starts: don't cry "stopped" in those first seconds.
        android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis() > 6_000

    /**
     * Wingman is set as an accessibility shortcut (the small person icon next to Back, or a volume-key shortcut).
     * One tap on it turns Wingman OFF, so people lose the bubble without knowing why. Best effort: some phones
     * don't let apps read these settings, and then this says false.
     */
    fun shortcutOn(ctx: Context): Boolean {
        val cn = ComponentName(ctx, ReplyAccessibilityService::class.java)
        val names = setOf(cn.flattenToString(), cn.flattenToShortString()).map { it.lowercase() }
        return listOf("accessibility_button_targets", "accessibility_shortcut_target_service").any { key ->
            val v = runCatching { Settings.Secure.getString(ctx.contentResolver, key) }.getOrNull().orEmpty().lowercase()
            v.split(':').any { it in names }
        }
    }

    /** Where to find the switch on this phone, in a sentence. Samsung shows two switches and people pick the wrong one. */
    @Suppress("UNUSED_PARAMETER")
    fun bubbleHowTo(ctx: Context): String {
        val back = " Wingman comes back by itself once it's on."
        return when (brand) {
            Brand.SAMSUNG -> "Tap below → “Installed apps” → “Wingman reply bubble” → switch the TOP switch ON → Allow.$back\n\n" +
                "Don't use “Wingman reply bubble shortcut”: that only adds a small icon, and tapping that icon turns Wingman off."
            Brand.STOCK -> "Tap below → “Wingman reply bubble” (under “Downloaded apps”) → switch it ON → Allow.$back"
            else -> "Tap below → “${a11ySection()}” → “Wingman reply bubble” → switch it ON → Allow.$back"
        }
    }

    /** The same directions as [bubbleHowTo], as short numbered steps for the home screen. [button] is the label of the button to tap. */
    fun bubbleSteps(button: String): List<String> = when (brand) {
        Brand.SAMSUNG -> listOf("Tap “$button”", "Open “Installed apps”, then “Wingman reply bubble”", "Switch the TOP switch on, then tap Allow")
        Brand.STOCK -> listOf("Tap “$button”", "Tap “Wingman reply bubble” (under “Downloaded apps”)", "Switch it on, then tap Allow")
        else -> listOf("Tap “$button”", "Open “${a11ySection()}”, then “Wingman reply bubble”", "Switch it on, then tap Allow")
    }

    // ---------------------------------------------------------------- keeping Wingman alive (brands that close apps)

    /** Brands with their own "autostart" list that closes apps not on it (and can switch the bubble off with them). */
    val hasAutostart: Boolean = brand in setOf(Brand.XIAOMI, Brand.VIVO, Brand.OPPO, Brand.TRANSSION)

    /** The brand's autostart screens, best first. None are public API: each is tried and the next used if it fails
     *  (missing, or not exported on this version), then App info. From dontkillmyapp.com and developer forums. */
    private fun autostartScreens(b: Brand = brand): List<ComponentName> = when (b) {
        Brand.XIAOMI -> listOf(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
        Brand.VIVO -> listOf(
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.PurviewTabActivity"),
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"))
        Brand.OPPO -> listOf(
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"))
        Brand.TRANSSION -> listOf(ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"))
        else -> emptyList()
    }

    /** Opens the brand's autostart list, or App info when none opens. True when the autostart list itself opened. */
    fun openAutostart(activity: android.app.Activity): Boolean {
        for (cn in autostartScreens()) {
            try { activity.startActivity(android.content.Intent().setComponent(cn).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return true }
            catch (_: Exception) {}
        }
        try { activity.startActivity(android.content.Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(activity))) } catch (_: Exception) {}
        return false
    }

    /** What to switch on, for the brand (and what to do on App info when the list didn't open). */
    fun autostartHowTo(b: Brand = brand): String = when (b) {
        Brand.XIAOMI -> "Turn Wingman ON in the Autostart list."
        Brand.VIVO -> "Turn Wingman ON in the Autostart (background start) list. Also in Settings → Battery → High background power consumption, allow Wingman."
        Brand.OPPO -> "Turn Wingman ON in the Auto-launch list. Also on Wingman's App info → Battery usage, allow background activity."
        Brand.TRANSSION -> "Turn Wingman ON in Phone Master's Auto-start list."
        else -> ""
    }

    /** The bubble was on before and is now off, without the person saying so in Wingman: the phone most likely switched it
     *  off (vivo, Xiaomi and Samsung do, to save battery). */
    fun bubbleSwitchedOffByPhone(ctx: Context): Boolean =
        !bubbleOn(ctx) && com.wingman.app.core.Prefs.raw().getBoolean(EVER_ON, false)

    const val EVER_ON = "bubbleEverOn"

    /** Samsung shows a second switch that people pick by mistake; null on other phones. */
    val bubbleCaution: String? = if (isSamsung)
        "Don't use “Wingman reply bubble shortcut”. That only adds a small icon, and tapping that icon turns Wingman off." else null

    /** Installed from a file (not Play Store) on Android 13+ → Android blocks Accessibility until "Allow restricted settings".
     *  Once the person has allowed it, Android's own app-op says so and the unlock steps stop showing. */
    fun needsRestrictedSettings(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val installer = try {
            ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
        } catch (e: Exception) { null }
        if (installer == "com.android.vending") return false
        return restrictedOpMode(ctx) != android.app.AppOpsManager.MODE_ALLOWED
    }

    /** Android's "access restricted settings" app-op for Wingman: MODE_ALLOWED after "Allow restricted settings", MODE_ERRORED
     *  while blocked. Not public API, so -1 when this phone can't say (then the installer alone decides). */
    private fun restrictedOpMode(ctx: Context): Int = try {
        ctx.getSystemService(android.app.AppOpsManager::class.java)
            .unsafeCheckOpNoThrow("android:access_restricted_settings", android.os.Process.myUid(), ctx.packageName)
    } catch (_: Exception) { -1 }

    /** Where ⋮ is on App info, for the unlock words. */
    fun restrictedHowTo(): String = when (brand) {
        Brand.SAMSUNG -> "1. Tap below to open App info\n2. Tap ⋮ (top-right corner)\n3. Tap “Allow restricted settings” and confirm with your PIN or fingerprint"
        Brand.XIAOMI -> "1. Tap below to open App info\n2. Tap ⋮ (top-right corner; on some Xiaomi phones scroll down instead)\n3. Tap “Allow restricted settings” and confirm"
        else -> "1. Tap below to open App info\n2. Tap ⋮ (top-right corner)\n3. Tap “Allow restricted settings” and confirm"
    }
}
