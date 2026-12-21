package com.wingman.app.assist

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.TileService
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.wingman.app.a11y.ChatExtractor
import com.wingman.app.a11y.ChatLine
import com.wingman.app.a11y.ChatSnapshot
import com.wingman.app.a11y.ScreenOcr
import com.wingman.app.core.KnownApps
import com.wingman.app.core.Prefs
import com.wingman.app.core.ReplyEngine
import com.wingman.app.core.Voxtale
import com.wingman.app.ui.Design
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/*
 * Assistant mode (a test): Wingman without the accessibility service, so payment apps (GPay, PhonePe, Paytm) have nothing
 * to object to. The person picks Wingman as the phone's digital assistant; then Wingman's keyboard or the "Wingman"
 * quick-settings tile (never the phone's own assistant gesture, see onPrepareShow) asks Android for the screen of the app in front: its text
 * (AssistStructure) and a screenshot. Wingman reads the chat from the text, or from the screenshot with the on-phone reader
 * (ScreenOcr) when the text is thin, writes 3 replies, and a tap copies one to paste. No bubble, no typing, no sending.
 * Nothing here runs unless Wingman is the chosen assistant.
 */

/** The assistant itself: Android keeps it running while Wingman is the chosen assistant. */
class WingmanAssistService : VoiceInteractionService() {
    override fun onReady() { super.onReady(); instance = this }
    override fun onShutdown() { if (instance === this) instance = null; super.onShutdown() }

    companion object {
        @Volatile var instance: WingmanAssistService? = null

        /** Opens Wingman over the app in front, with its screen. False when Wingman isn't the phone's assistant. */
        /** [silent]: for the reply keyboard, which shows the replies itself, so no panel opens. */
        fun trigger(silent: Boolean = false): Boolean {
            android.util.Log.i("WingmanAssist", "trigger: service ${instance != null}, silent $silent")
            val s = instance ?: return false
            return runCatching {
                s.showSession(Bundle().apply { putBoolean(SILENT, silent) },
                    VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT); true
            }.getOrDefault(false)
        }
        const val SILENT = "wingman_silent"
        /** Where the assistant is picked: Android's "Digital assistant app" page, one tap from the list; on vivo and iQOO
         *  that page's top row does nothing, so there it is Settings > Default apps, a step earlier. */
        val viaDefaultApps: Boolean get() = com.wingman.app.ui.Perms.brand == com.wingman.app.ui.Perms.Brand.VIVO

        fun isAssistant(ctx: Context): Boolean = runCatching {
            VoiceInteractionService.isActiveService(ctx, ComponentName(ctx, WingmanAssistService::class.java))
        }.getOrDefault(false)

        /** Android's "Digital assistant app" screen. Apps can't open the list where Wingman is picked (that needs a
         *  system-only permission), so it opens one step before it; ui/AssistantGuideActivity says what to tap there. */
        fun openSettings(ctx: Context, defaultApps: Boolean = viaDefaultApps) {
            // The two extras are what Android's own Settings search uses to scroll to a row and make it glow: the row to tap.
            // Not public API: a phone that doesn't know them just opens the page.
            val row = "default_assist"
            val voice = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).putExtra(":settings:fragment_args_key", row)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", row) })
            val apps = Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS")
            val tries = (if (defaultApps) listOf(apps, voice) else listOf(voice, apps)) + Intent(Settings.ACTION_SETTINGS)
            // CLEAR_TASK: a Settings page left open from before comes back as it was, without the glow
            for (i in tries) if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }.isSuccess) return
        }
    }
}

class WingmanAssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistSession(this)
}

/** The assistant role needs a speech recognizer; Wingman doesn't listen, so this one only says no. */
class WingmanRecognitionService : RecognitionService() {
    override fun onStartListening(intent: Intent?, listener: Callback?) { runCatching { listener?.error(SpeechRecognizer.ERROR_CLIENT) } }
    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}

/** The "Wingman" quick-settings tile: the same as the assistant gesture, for phones where that gesture opens something else. */
class WingmanAssistTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (WingmanAssistService.isAssistant(this@WingmanAssistTile)) android.service.quicksettings.Tile.STATE_ACTIVE
                else android.service.quicksettings.Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        android.util.Log.i("WingmanAssist", "tile clicked")
        if (WingmanAssistService.instance != null) {
            // Close the quick-settings shade first (a see-through activity that ends at once), then look at the app below.
            val i = Intent(this, AssistLaunchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(android.app.PendingIntent.getActivity(this, 1, i, android.app.PendingIntent.FLAG_IMMUTABLE))
            } else @Suppress("DEPRECATION") startActivityAndCollapse(i)
        } else {
            Toast.makeText(this, "Pick Wingman as your digital assistant first", Toast.LENGTH_LONG).show()
            val i = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(android.app.PendingIntent.getActivity(this, 0, i, android.app.PendingIntent.FLAG_IMMUTABLE))
            } else @Suppress("DEPRECATION") startActivityAndCollapse(i)
        }
    }
}

/** The assistant gesture on phones that open an app for it (see the manifest). Holding home by accident must show nothing,
 *  like the gesture in AssistSession: it ends at once. */
class AssistGestureActivity : android.app.Activity() {
    companion object {
        /** On low-memory phones only: Android's assistant list there shows an app only for this activity. */
        fun enableIfNeeded(ctx: Context) {
            if (ctx.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice != true) return
            val me = ComponentName(ctx, AssistGestureActivity::class.java); val on = android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            runCatching {
                if (ctx.packageManager.getComponentEnabledSetting(me) != on)
                    ctx.packageManager.setComponentEnabledSetting(me, on, android.content.pm.PackageManager.DONT_KILL_APP)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
        overridePendingTransition(0, 0)
    }
}

/** Opened by the tile so Android closes the shade: it ends at once and, a moment later, Wingman looks at the app below. */
class AssistLaunchActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
        overridePendingTransition(0, 0)
        android.os.Handler(mainLooper).postDelayed({ WingmanAssistService.trigger() }, 450)
    }
}

/** One look at the screen: what Android handed over, read into a chat, and the replies. */
class AssistSession(ctx: Context) : VoiceInteractionSession(ctx) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var structure: AssistStructure? = null
    private var gotAssist = false
    private var shot: Bitmap? = null
    private var gotShot = false
    private var started = false
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private var report = JSONObject()

    private var silent = false
    private var unasked = false

    /** Android keeps one session and shows it again and again, so who asked is looked at every time: the reply keyboard
     *  (no panel, it shows the replies itself), the tile (the panel), or neither. Neither means the phone's own assistant
     *  gesture (holding home or power, a corner swipe), which happens by accident, in the middle of a reel for one: then
     *  nothing opens, and nothing is read or sent. */
    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        super.onPrepareShow(args, showFlags)
        unasked = args?.containsKey(WingmanAssistService.SILENT) != true
        silent = args?.getBoolean(WingmanAssistService.SILENT) == true
        setUiEnabled(!silent && !unasked)
    }

    /** The session's own context has no theme; Wingman's buttons need the app's. */
    private val ui by lazy { android.view.ContextThemeWrapper(context, com.wingman.app.R.style.Theme_Wingman) }

    override fun onCreateContentView(): View {
        val context = ui
        val pal = Design.palette(context)
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        status = TextView(context).apply { textSize = 13f; setTextColor(pal.textDim) }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.rounded(pal.surface, dp(24).toFloat())
            setPadding(dp(20), dp(18), dp(20), dp(12))
            isClickable = true
            addView(Design.title(context, "Wingman", 20f))
            addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            addView(ScrollView(context).apply { addView(list) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            addView(Design.ghostButton(context, "Send test result to Wingman") { sendReport() })
            addView(Design.ghostButton(context, "Close") { hide() })
        }
        return FrameLayout(context).apply {
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            setOnClickListener { hide() }
            addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(24)) })
        }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        android.util.Log.i("WingmanAssist", "session shown, flags $showFlags")
        structure = null; gotAssist = false; shot = null; gotShot = false; started = unasked
        if (unasked) { android.util.Log.i("WingmanAssist", "gesture ignored"); hide(); return }
        report = JSONObject().put("assistFlag", showFlags and SHOW_WITH_ASSIST != 0).put("shotFlag", showFlags and SHOW_WITH_SCREENSHOT != 0)
        if (!silent) { list.removeAllViews(); status.text = "Reading the screen…" }
        // The text and the screenshot come separately (or not at all, if a setting or the app blocks them): wait a moment.
        scope.launch { delay(2500); start() }
    }

    override fun onHandleAssist(state: AssistState) {
        android.util.Log.i("WingmanAssist", "assist focused=${state.isFocused} windows=${state.assistStructure?.windowNodeCount}")
        if (!state.isFocused || unasked) return
        structure = state.assistStructure; gotAssist = true; maybeStart()
    }

    @Deprecated("Android 9 and older")
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) {
        if (Build.VERSION.SDK_INT >= 29) return
        this.structure = structure; gotAssist = true; maybeStart()
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        android.util.Log.i("WingmanAssist", "screenshot ${screenshot?.width}")
        if (unasked) return
        shot = screenshot; gotShot = true; maybeStart()
    }

    private fun maybeStart() { if (gotAssist && gotShot) scope.launch { start() } }

    private suspend fun start() {
        if (started) return
        started = true
        val r = ScreenRead.read(context, structure, shot, if (silent) AssistBus.keyboardTop else null)
        report.put("app", r.pkg ?: "?").put("windows", structure?.windowNodeCount ?: -1).put("textLines", r.textLines)
            .put("textSides", r.lines.count { it.fromMe != null }).put("shot", r.shotSize ?: "none").put("via", r.via)
        android.util.Log.i("WingmanAssist", "report $report")
        if (silent) { AssistBus.deliver(r); hide(); return }
        val pkg = r.pkg
        val lines = r.lines
        val shotB64 = r.shotB64
        val kind = r.kind
        val label = pkg?.let { KnownApps.labelOf(context, it) } ?: "this app"
        status.text = "$label · read from ${r.via} · ${r.textLines} text lines" + (r.shotSize?.let { " · screenshot $it" } ?: " · no screenshot")
        if (r.empty) {
            list.addView(Design.body(ui, "Nothing came through. Check Settings → Apps → Default apps → Digital assistant: \"Use text from screen\" and \"Use screenshot\" should be on."))
            return
        }
        val snap = r.snapshot
        // For the test: what Wingman read, so the person can see whether the chat came through right
        list.addView(Design.body(ui, "What Wingman read" + (snap.title?.let { " (chat: $it)" } ?: "") + ":\n" +
            lines.takeLast(8).joinToString("\n") { (when (it.fromMe) { true -> "Me: "; false -> "Them: "; else -> "?: " }) + it.text.take(80) }, 12f))
        list.addView(Design.body(ui, "Writing replies…"))
        try {
            val set = ReplyEngine.suggest(
                transcript = (if (kind == "chat") snap.transcript() else snap.screenText()).ifBlank { null },
                contact = snap.title, appLabel = label, tone = "Mix", instruction = "",
                language = Prefs.language, screenshotJpegB64 = shotB64, kind = kind
            )
            list.removeViewAt(list.childCount - 1)          // "Writing replies…"
            if (set.mood.isNotBlank()) list.addView(Design.body(ui, set.mood, 14f))
            set.replies.forEach { r -> list.addView(Design.primaryButton(ui, r.text) { copy(r.text, set.genId) }) }
            report.put("replies", set.replies.size)
        } catch (e: Exception) {
            list.removeViewAt(list.childCount - 1)
            list.addView(Design.body(ui, "Couldn't get replies: ${e.message ?: e.javaClass.simpleName}"))
            report.put("error", e.javaClass.simpleName)
        }
    }

    private fun copy(text: String, genId: String?) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("Wingman reply", text))
        genId?.let { id -> CoroutineScope(Dispatchers.IO).launch { runCatching { Voxtale.used(id) } } }
        Toast.makeText(context, "Copied. Long-press the message box and tap Paste.", Toast.LENGTH_LONG).show()
        report.put("copied", true)
        hide()
    }

    /** Counts only (which app, how much text, how it was read), never the chat. */
    private fun sendReport() {
        val r = report
        CoroutineScope(Dispatchers.IO).launch { Voxtale.diagnostic("assist_test", r) }
        Toast.makeText(context, "Sent. Thanks!", Toast.LENGTH_SHORT).show()
    }

    override fun onHide() { super.onHide(); shot = null }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
