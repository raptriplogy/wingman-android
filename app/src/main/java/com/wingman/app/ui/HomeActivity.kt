package com.wingman.app.ui

import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationBarView
import com.wingman.app.core.Prefs
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.launch

/**
 * Wingman's main screen, made for people who won't read. Four tabs in a bottom bar:
 *  - Home ([HomePage]): one card that says whether Wingman works, with the one button that fixes it; replies left today;
 *    and only the setup that still needs doing.
 *  - Ask ([AskPage]): questions about a chat they are stuck on, answered (only where the server has it).
 *  - Auto-reply ([AwayPage]): the switch, what it is doing right now, and how it should reply.
 *  - Settings ([SettingsPage]): account, replies, the bubble, chat memory and help, as plain rows.
 * This class owns the bar, the refreshes on resume and the few actions more than one tab needs.
 */
class HomeActivity : AppCompatActivity() {

    private var home: HomePage? = null
    private var ask: AskPage? = null
    private var away: AwayPage? = null
    private var settings: SettingsPage? = null
    private lateinit var nav: BottomNavigationView
    private val pageViews = mutableMapOf<Int, View>()
    private val idHome = View.generateViewId()
    private val idAsk = View.generateViewId()
    private val idAway = View.generateViewId()
    private val idSettings = View.generateViewId()
    private val tabs = listOf(idHome, idAsk, idAway, idSettings)

    /** The plan is being asked for right now / the last ask didn't get through (no internet). */
    var planLoading = false; private set
    /** Still asking after a few seconds: the screen stops saying "Checking…" and offers "Try again" (the ask carries on). */
    private var planSlow = false
    private var planAsk = 0
    val planChecking get() = planLoading && !planSlow

    override fun onCreate(savedInstanceState: Bundle?) {
        // The splash plays its exit only on a real launch from the app's icon: not when Android recreates this screen,
        // not when a notification opens it, and not on the way to the first-run guide.
        val onboarded = Prefs.raw().getBoolean("onboardingDone", false)
        val launched = savedInstanceState == null && intent?.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
            !intent.getBooleanExtra(com.wingman.app.core.Updater.EXTRA_SHOW_UPDATE, false)
        Splash.install(this, flourish = launched && onboarded)
        super.onCreate(savedInstanceState)
        if (!onboarded) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
        // Set up before the keyboard (the bubble days): the bubble's accessibility goes off, and the keyboard and assistant
        // steps of onboarding show once
        if (!Prefs.raw().getBoolean(OnboardingActivity.MOVED, false)) {
            if (Perms.bubbleOn(this)) com.wingman.app.a11y.ReplyAccessibilityService.retire()
            else Prefs.raw().edit().putBoolean(Perms.EVER_ON, false).apply()     // no "your phone switched the bubble off" card
            if (Perms.keyboardDefault(this) && Perms.assistantOn(this)) Prefs.raw().edit().putBoolean(OnboardingActivity.MOVED, true).apply()
            else {
                startActivity(Intent(this, OnboardingActivity::class.java).putExtra(OnboardingActivity.EXTRA_UPGRADE, true))
                finish()
                return
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Design.bg(this@HomeActivity))
        }
        val pages = FrameLayout(this)
        root.addView(pages, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        home = HomePage(this).also { pageViews[idHome] = scroller(it.content) }
        ask = AskPage(this).also { pageViews[idAsk] = scroller(it.content) }
        away = AwayPage(this).also { pageViews[idAway] = scroller(it.content) }
        settings = SettingsPage(this).also { pageViews[idSettings] = scroller(it.content) }
        pageViews.values.forEach { pages.addView(it, FrameLayout.LayoutParams(-1, -1)) }

        nav = BottomNavigationView(this).apply {
            val pal = Design.palette(context)
            val on = pal.navOn; val off = pal.textDim
            val colors = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(on, off))
            menu.add(0, idHome, 0, "Home").icon = IconDrawable(context, Icon.HOME, off)
            menu.add(0, idAsk, 1, "Ask").icon = IconDrawable(context, Icon.ASK, off)
            menu.add(0, idAway, 2, "Auto-reply").icon = IconDrawable(context, Icon.REPLY, off)
            menu.add(0, idSettings, 3, "Settings").icon = IconDrawable(context, Icon.SLIDERS, off)
            itemIconTintList = colors
            itemTextColor = colors
            itemActiveIndicatorColor = ColorStateList.valueOf(pal.navIndicator)
            itemRippleColor = ColorStateList.valueOf((on and 0x00FFFFFF) or 0x1F000000)
            labelVisibilityMode = NavigationBarView.LABEL_VISIBILITY_LABELED
            elevation = 0f
            // the page colour with a hairline on top, instead of a shadow
            background = LayerDrawable(arrayOf(
                GradientDrawable().apply { setColor(pal.outline) },
                GradientDrawable().apply { setColor(pal.bg) }
            )).apply { setLayerInset(1, 0, dp(1), 0, 0) }
            setOnItemSelectedListener { show(it.itemId); true }
        }
        root.addView(nav, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)

        // Edge to edge: the status bar pads the top; the bar pads itself above the gesture area; and while the keyboard
        // is up the bar steps aside so the box being typed in stays in view.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            nav.visibility = if (ime > 0) View.GONE else View.VISIBLE
            v.setPadding(bars.left, bars.top, bars.right, if (ime > 0) ime else 0)
            insets
        }
        showAskTab()
        val start = tabs[(savedInstanceState?.getInt("tab", 0) ?: 0).coerceIn(tabs.indices)]
        nav.selectedItemId = if (start == idAsk && !Prefs.chatOn) idHome else start
        show(nav.selectedItemId)
    }

    private fun scroller(content: View) = ScrollView(this).apply {
        addView(content)
        clipToPadding = false
        isVerticalScrollBarEnabled = false
        visibility = View.GONE
    }

    private fun show(id: Int) {
        pageViews.forEach { (k, v) -> v.visibility = if (k == id) View.VISIBLE else View.GONE }
        home?.onShown(id == idHome)
    }

    /** The Ask tab is there only where the server has Ask Wingman. */
    private fun showAskTab() {
        val item = nav.menu.findItem(idAsk)
        if (item.isVisible == Prefs.chatOn) return
        if (!Prefs.chatOn && nav.selectedItemId == idAsk) nav.selectedItemId = idHome
        item.isVisible = Prefs.chatOn
    }

    fun openAutoReplyTab() { nav.selectedItemId = idAway }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::nav.isInitialized) outState.putInt("tab", tabs.indexOf(nav.selectedItemId))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)          // the update notification, tapped while Wingman was already open
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        Perms.pickKeyboardIfBack(this, hasFocus)
        // Android's "Choose keyboard" list is only a pop-up over this screen: show what was picked once it closes
        if (hasFocus && home != null) window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) refresh() }, 300)
    }

    override fun onResume() {
        super.onResume()
        if (!Perms.justLeftForSettings()) SetupGuideActivity.close()
        if (Perms.bubbleOn(this)) Perms.setupFinished(this)
        if (home == null) return
        // The server said this build is too old: the "Update Wingman" screen goes over everything until it's updated.
        if (Prefs.updateRequired) {
            startActivity(Intent(this, UpdateRequiredActivity::class.java))
            return
        }
        refreshPlan()
        com.wingman.app.core.Billing.sync(this)          // Play renewals or a purchase the server never heard about
        // Look again once the bubble service has had time to connect (and after the grace period in Perms.bubbleStuck).
        lifecycleScope.launch { kotlinx.coroutines.delay(7_000); refresh() }
        val fromNote = intent?.getBooleanExtra(com.wingman.app.core.Updater.EXTRA_SHOW_UPDATE, false) == true
        if (fromNote) intent.removeExtra(com.wingman.app.core.Updater.EXTRA_SHOW_UPDATE)
        com.wingman.app.core.Updater.check(this, fromNotification = fromNote)
        askNotificationsForBubble()
        askWriteAsOnce()
    }

    // People who set up Wingman before the "I write as" question was in onboarding: asked once
    private fun askWriteAsOnce() {
        val p = Prefs.raw()
        if (p.getBoolean("genderAsked", false) || Prefs.myGender != com.wingman.app.core.Gender.AUTO) return
        p.edit().putBoolean("genderAsked", true).apply()
        pickWriteAs { refresh() }
    }

    // Asked once, after the person first hides the bubble from the bubble itself: the bubble can't show Android's dialog,
    // so it comes here, with a line saying what it's for.
    private val bubbleNotifPermission = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) com.wingman.app.a11y.BubbleNotice.notificationsAllowed(this) }

    private fun askNotificationsForBubble() {
        val notice = com.wingman.app.a11y.BubbleNotice
        if (!notice.shouldAskForNotifications(this)) return
        notice.askedForNotifications()
        confirm(
            "Bring the bubble back in one tap",
            "When you hide the Wingman bubble, Wingman can leave a notification with a “Show bubble” button. Allow notifications for that?",
            yes = "Allow", no = "Not now"
        ) {
            if (android.os.Build.VERSION.SDK_INT >= 33) bubbleNotifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onPause() {
        away?.save()
        home?.onShown(false)
        super.onPause()
    }

    /** Asks the server for the plan and replies left, and redraws before and after. */
    fun refreshPlan(announce: Boolean = false) {
        planLoading = true
        planSlow = false
        val ask = ++planAsk
        refresh()
        lifecycleScope.launch {
            kotlinx.coroutines.delay(8_000)
            if (planLoading && ask == planAsk) { planSlow = true; refresh() }
        }
        lifecycleScope.launch {
            val ok = Voxtale.refreshPlan()
            if (ask != planAsk) return@launch          // a newer ask is on its way
            planLoading = false
            planSlow = false
            if (!ok && announce) toast("Couldn't reach Wingman. Check your internet.")
            refresh()
            val resumed = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            if (Prefs.updateRequired && resumed)
                startActivity(Intent(this@HomeActivity, UpdateRequiredActivity::class.java))
            else if (resumed) GiftCelebration.maybeShow(this@HomeActivity)      // a free Max just arrived: confetti, once
            if (ok) com.wingman.app.core.Referral.sendWaiting()?.let { toast(it); refresh() }   // the friend's code, after sign-in
            if (resumed && !isFinishing) InviteNudge.maybeShow(this@HomeActivity)
        }
    }

    /** Redraws all the tabs from what the phone and the last server answer say. */
    fun refresh() {
        if (home == null || isDestroyed) return
        // A plan that no longer includes auto-reply switches it off (only once the server has actually answered).
        if (Prefs.awayEnabled && !Prefs.awayAllowed() && Prefs.planName.isNotEmpty()) Prefs.awayEnabled = false
        if (::nav.isInitialized) showAskTab()
        home?.refresh()
        ask?.refresh()
        away?.refresh()
        settings?.refresh()
        if (::nav.isInitialized) home?.onShown(nav.selectedItemId == idHome)
    }

    // ---------------------------------------------------------------- what more than one tab needs

    /** Has replies bought (or a tester's gift) in the balance. */
    val paidPlan get() = Prefs.balance > 0

    /** The chip by the replies: "Auto-recharge on", or "" (nothing to say). */
    fun planLabel(): String = if (Prefs.auto().optBoolean("enabled")) "Auto-recharge on" else ""

    /** [source] says where the plans were opened from (home, settings…), for the paywall_view event. */
    fun openPlans(source: String = "home") =
        startActivity(Intent(this, PlansActivity::class.java).putExtra(PlansActivity.EXTRA_SOURCE, source))
    fun openSignIn() = startActivity(Intent(this, SignInActivity::class.java))

    fun batteryExempt(): Boolean = Perms.backgroundOk(this)

    /** Android's Allow dialog where Wingman may show it, otherwise the closest Settings page (Perms.batteryWays). The
     *  cards redraw in onResume when the person comes back. */
    fun askBatteryExemption() {
        if (batteryExempt()) { toast("Already allowed"); refresh(); return }
        when (Perms.openBattery(this)) {
            null -> toast("Open Settings → Apps → Wingman → Battery and choose Unrestricted")
            Perms.BatteryWay.DIALOG -> {}
            Perms.BatteryWay.APP_BATTERY -> toast("Choose Unrestricted (under “Allow background usage” on newer phones)")
            Perms.BatteryWay.LIST -> toast(if (Perms.isSamsung) "Pick “All”, then switch Wingman off" else "Pick “All apps”, then Wingman → Don't optimise")
            Perms.BatteryWay.APP_INFO -> toast("Open Battery and choose Unrestricted")
        }
    }

    fun openAppInfo() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    fun openAutostart() {
        if (!Perms.openAutostart(this)) toast("Open Battery or Autostart here and allow Wingman")
    }

    fun openAccessibility() = Perms.openAccessibility(this, "home")
    fun openMessageAccess() = startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    fun notifAccessOn() = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    fun openUrl(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { toast(url) }
    }

    fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
}
