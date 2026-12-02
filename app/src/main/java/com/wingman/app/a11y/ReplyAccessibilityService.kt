package com.wingman.app.a11y

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import android.provider.Settings
import android.util.Base64
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import com.wingman.app.core.AiException
import com.wingman.app.core.Analytics
import com.wingman.app.core.LimitHit
import com.wingman.app.core.NeedSignIn
import com.wingman.app.core.NeedUpdate
import com.wingman.app.core.NetworkError
import com.wingman.app.core.ChatHistory
import com.wingman.app.core.KnownApps
import com.wingman.app.core.Memory
import com.wingman.app.core.Languages
import com.wingman.app.core.Prefs
import com.wingman.app.core.ReplyEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ReplyAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var overlay: OverlayController
    private var currentPkg: String? = null
    private var snapshot: ChatSnapshot? = null
    // For learning (core/Memory): this panel showed replies, and whether one of them was used before it closed.
    private var repliesShown = false
    private var replyUsed = false
    /** The server's id for the replies on screen: the first one used charges one reply (Voxtale.used), then it's cleared. */
    private var genId: String? = null

    /** The chat the panel is for, as Memory keys it (app label + contact), or null when it isn't a texting chat. */
    private fun memoryChat(): String? {
        val snap = snapshot ?: return null
        if (KnownApps.kindOf(snap.packageName) != "chat" || snap.title.isNullOrBlank()) return null
        return Memory.chatKey(KnownApps.labelOf(this, snap.packageName), snap.title)
    }
    private var job: Job? = null
    private var snoozeJob: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        // The bubble has made way for the Wingman keyboard: an older Wingman's switch, still on, turns itself off (once)
        if (Prefs.raw().getBoolean(RETIRE, false)) {
            Prefs.raw().edit().putBoolean(RETIRE, false).apply()
            Analytics.event("bubble_retired", "when" to "connect")
            disableSelf()
            return
        }
        instance = this
        overlay = OverlayController(this)
        applyScope()
        // Counted once each time the person switches the service on (not on every reconnect Android makes).
        if (!Prefs.raw().getBoolean("a11yCounted", false)) {
            Prefs.raw().edit().putBoolean("a11yCounted", true).apply()
            Analytics.event("accessibility_enabled", "brand" to com.wingman.app.ui.Perms.brand.name, "came_back" to (Prefs.raw().getLong(com.wingman.app.ui.Perms.WAIT_AT, 0L) > 0).toString())
        }
        refreshBubble()
        Prefs.raw().edit().putBoolean(com.wingman.app.ui.Perms.EVER_ON, true).apply()
        comeBack()
        // People mostly use the bubble and rarely open Wingman itself, so the update check runs here too (once a day).
        scope.launch {
            while (true) {
                com.wingman.app.core.Updater.checkInBackground(this@ReplyAccessibilityService)
                delay(3 * 3_600_000L)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val said = event.packageName?.toString() ?: return
        if (said == packageName && frontApp() == packageName) { wingmanInFront(); refreshBubble(); return }    // Wingman's own screens: no bubble
        if (isTransient(said)) return
        // A dialog or toast from Android itself can send this event: go by the app window that's really in front.
        val pkg = frontApp()?.takeIf { !isTransient(it) } ?: said
        if (pkg != currentPkg) {
            currentPkg = pkg
            if (overlay.panelOpen && pkg != snapshot?.packageName) overlay.closePanel()
            refreshBubble()
        }
    }

    /**
     * Which apps the service works in: only [KnownApps.BUBBLE_APPS] (and Wingman itself) unless "Show in every app" is on.
     * Payment and bank apps check the accessibility services that are switched on and refuse to run beside one that can
     * read every app; limited like this, Wingman never gets events from them. Called when the service starts and when
     * the Settings switch changes.
     */
    fun applyScope() {
        runCatching {
            val info = serviceInfo ?: return
            info.packageNames = (KnownApps.BUBBLE_APPS + packageName).toTypedArray()
            serviceInfo = info
        }
    }

    private var leaveJob: Job? = null

    /** Limited to chat apps, the service hears nothing when the person goes from a chat to another app, so while the
     *  bubble shows it checks the app in front twice a second and hides the bubble once they have left. */
    private fun watchForLeaving(showing: Boolean) {
        leaveJob?.cancel()
        if (!showing) return
        leaveJob = scope.launch {
            while (true) {
                delay(500)
                val front = frontApp()
                if (front == null || isTransient(front) || front == currentPkg) continue
                currentPkg = front
                if (overlay.panelOpen && front != snapshot?.packageName) overlay.closePanel()
                refreshBubble()
                return@launch
            }
        }
    }

    /** The app whose window is active right now (not a keyboard, overlay or system window), or null if unknown. */
    private fun frontApp(): String? = runCatching {
        windows.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
            ?.root?.packageName?.toString()
    }.getOrNull()

    /** Keyboards, system UI and our own windows shouldn't change which app we think is in front. */
    private fun isTransient(pkg: String): Boolean {
        if (pkg == packageName || pkg == "com.android.systemui" || pkg == "android") return true
        val ime = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        return ime.startsWith("$pkg/")
    }

    /**
     * Shows or hides the bubble for the app in front: the Settings switch, the 1-hour snooze and the apps it was hidden
     * in ([Prefs.bubbleShouldShow]). While snoozed, a refresh is lined up for the moment the snooze ends, so the bubble
     * comes back by itself. Nothing here reads the screen.
     */
    fun refreshBubble() {
        if (!::overlay.isInitialized) return
        val pkg = currentPkg
        val show = pkg != null && Prefs.bubbleShouldShow(pkg) && !overlay.panelOpen && frontApp() != packageName &&
            pkg in KnownApps.BUBBLE_APPS
        overlay.setBubbleVisible(show)
        watchForLeaving(show)
        snoozeJob?.cancel()
        val wait = Prefs.bubbleSnoozeUntil - System.currentTimeMillis()
        if (wait > 0) snoozeJob = scope.launch { delay(wait + 250); refreshBubble() }
        BubbleNotice.shownAgain(this)
    }

    /** The bubble's own ways to hide it: dragged onto ✕ or "Hide for 1 hour" (an hour), "Hide in <app>", or "Hide until I
     *  turn it back on" (the Settings switch off). [how] is for the analytics event only. */
    fun hideBubble(how: String) {
        when (how) {
            "drag", "menu_hour" -> Prefs.bubbleSnoozeUntil = System.currentTimeMillis() + SNOOZE_MS
            "menu_app" -> Prefs.bubbleHiddenApps = Prefs.bubbleHiddenApps + (currentPkg ?: return)
            "menu_off" -> Prefs.bubbleEnabled = false
        }
        overlay.setBubbleVisible(false)
        BubbleNotice.hidden(this, how)
        refreshBubble()
    }

    /** "Undo" on the "Bubble hidden for 1 hour" chip. */
    fun undoSnooze() {
        Prefs.bubbleSnoozeUntil = 0L
        refreshBubble()
    }

    /** Settings → "Reset bubble position": back to its first place (Prefs already reset). */
    fun resetBubblePosition() { if (::overlay.isInitialized) overlay.onScreenChanged() }

    /** The name of the app in front, for "Hide in WhatsApp". */
    fun currentAppLabel(): String = KnownApps.labelOf(this, currentPkg)

    /** Opens Wingman itself (from the panel: "Update Wingman"). */
    /**
     * Just switched on from Wingman's "Turn on bubble" (Perms.openAccessibility, under 10 minutes ago): bring Wingman back,
     * so the person doesn't have to find their way out of Settings. Android lets an accessibility service start an
     * activity right after it's bound (AccessibilityServiceConnection binds with BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS);
     * where a phone blocks it anyway (Xiaomi's and vivo's own pop-up permission), the "Bubble is on" pill offers a tap back.
     * Never on a reconnect Android makes by itself (boot, an update): those have no recent wait.
     */
    private fun comeBack() {
        com.wingman.app.ui.Perms.setupFinished(this)
        val sp = Prefs.raw()
        val at = sp.getLong(com.wingman.app.ui.Perms.WAIT_AT, 0L)
        if (at == 0L) return
        sp.edit().remove(com.wingman.app.ui.Perms.WAIT_AT).apply()
        if (System.currentTimeMillis() - at > 10 * 60_000L) return
        val target = if (sp.getString(com.wingman.app.ui.Perms.WAIT_FROM, "") == "onboarding" && !sp.getBoolean("onboardingDone", false))
            com.wingman.app.ui.OnboardingActivity::class.java else com.wingman.app.ui.HomeActivity::class.java
        val i = Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        Analytics.event("bubble_came_back")
        // A moment later, so Android's "Allow" dialog has closed and the switch shows on before Wingman covers it
        val h = android.os.Handler(mainLooper)
        h.postDelayed({
            runCatching { startActivity(i) }
            // Only where the phone kept Wingman from coming forward: then the pill offers the tap back
            h.postDelayed({ if (frontApp() != packageName) overlay.showBackChip { runCatching { startActivity(i) } } }, 1_200)
        }, 700)
    }

    /** Wingman's own screen is in front: the "go back" pill has done its job. */
    private fun wingmanInFront() { if (::overlay.isInitialized) overlay.hideBackChip() }

    /** "Get 50 more today" in the panel: the top-up card over the chat (ui/TopUpActivity). */
    fun openTopUp() {
        overlay.closePanel()
        Analytics.event("topup_open")
        try {
            startActivity(Intent(this, com.wingman.app.ui.TopUpActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { openApp() }
    }

    fun openApp() {
        overlay.closePanel()
        try {
            startActivity(Intent(this, com.wingman.app.ui.HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } catch (_: Exception) {}
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::overlay.isInitialized) overlay.onScreenChanged()      // rotation, a folding phone, a new display size
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Prefs.raw().edit().putBoolean("a11yCounted", false).apply()     // switched off: the next switch-on counts again
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (::overlay.isInitialized) overlay.removeAll()
        scope.cancel()
        instance = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ screen reading

    private fun screenSize(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
            return b.width() to b.height()
        }
        val m = resources.displayMetrics
        return m.widthPixels to m.heightPixels
    }

    /** Root node of the chat app's window (never our own overlay). */
    private fun targetRoot(pkg: String?): AccessibilityNodeInfo? {
        val roots = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { it.root }
            .filter { it.packageName?.toString() != packageName }
        if (pkg != null) roots.firstOrNull { it.packageName?.toString() == pkg }?.let { return it }
        return roots.firstOrNull() ?: rootInActiveWindow?.takeIf { it.packageName?.toString() != packageName }
    }

    fun onBubbleTapped() {
        Analytics.event("bubble_tap")
        val (w, h) = screenSize()
        val root = targetRoot(currentPkg)
        // A chat keeps its last 40 lines; an email, a review page or a post is read further (all of it that's on screen).
        val page = KnownApps.kindOf(root?.packageName?.toString() ?: currentPkg) != "chat"
        snapshot = root?.let { runCatching { ChatExtractor.extract(it, w, h, if (page) 140 else 40, page) }.getOrNull() }
        val pkg = snapshot?.packageName ?: currentPkg
        repliesShown = false; replyUsed = false
        // What the user sent since the last tap: a reply Wingman typed in (sent as is, edited, or not sent) and lines
        // they wrote themselves. Only from a text read with both sides seen, so a misread side doesn't teach anything.
        memoryChat()?.let { chat ->
            val lines = snapshot?.lines.orEmpty().filter { !it.label }      // real messages only, not buttons' names
            if (lines.any { it.fromMe == false } && lines.any { it.fromMe == true }) {
                Memory.reconcile(chat, lines.filter { it.fromMe == true }.map { it.text })
                    ?.let { Analytics.event("reply_outcome", "outcome" to it, "mem" to Memory.arm()) }
            }
        }
        overlay.openPanel(snapshot?.title, KnownApps.labelOf(this, pkg), KnownApps.kindOf(pkg))
        if (Prefs.bubbleAutoRun) generate(overlay.selectedTone, "", forceScreenshot = false)
    }

    fun onPanelClosed() {
        if (repliesShown && !replyUsed) {          // replies came, none was used
            Memory.ignored(); Analytics.event("reply_outcome", "outcome" to "ignored", "mem" to Memory.arm())
        }
        repliesShown = false; replyUsed = false
        frontApp()?.takeIf { !isTransient(it) }?.let { currentPkg = it }      // the app we're over may not have changed events
        refreshBubble()
    }

    /** [via] says what asked for new replies after the first set (new, screen, tone, language, instruction), for the
     *  "regenerate" event; null for the first set after a tap on the bubble. */
    fun generate(tone: String, instruction: String, forceScreenshot: Boolean, via: String? = null) {
        if (via != null) { Analytics.event("regenerate", "via" to via); Memory.regenerated() }
        job?.cancel()
        job = scope.launch {
            overlay.showLoading(if (forceScreenshot) "Reading screenshot…" else "Thinking…")
            try {
                val snap = snapshot
                val kind = KnownApps.kindOf(snap?.packageName ?: currentPkg)
                val chat = kind == "chat"
                // Not a chat: there are no sides to read, so it's the words on screen that count
                val tooLittleText = snap == null ||
                    (if (chat) snap.messageCount() < Prefs.minTextLines else snap.screenText().length < 120)
                val saved = if (!chat) "" else ChatHistory.findByContact(snap?.packageName, snap?.title)
                    ?.let { ChatHistory.transcript(it, last = 30) }.orEmpty()
                var screen = if (chat) snap?.transcript().orEmpty() else snap?.screenText().orEmpty()
                var shot: String? = null
                var readByOcr = false
                if (forceScreenshot || tooLittleText) {
                    val bmp = captureScreenBitmap()
                    if (bmp != null) {
                        val lang = overlay.selectedLanguage
                        val seen = "$saved $screen"
                        // Scripts the free on-phone reader can't read (Bengali, Tamil, Arabic…) go straight to the vision AI.
                        val needVision = Languages.needsVision(lang) || Languages.textNeedsVision(seen)
                        if (!needVision) {
                            val lines = ScreenOcr.readChat(bmp, Languages.prefersDevanagari(lang) || Languages.textIsDevanagari(seen))
                            if (lines.count { it.fromMe != null } >= 2 || lines.size >= 3) {
                                val read = ChatSnapshot(snap?.packageName.orEmpty(), snap?.title, lines, null)
                                screen = if (chat) read.transcript() else read.screenText()
                                readByOcr = true
                            }
                        }
                        if (readByOcr) bmp.recycle()
                        else shot = withContext(Dispatchers.Default) { toJpegBase64(bmp) }
                    }
                }
                if (shot == null && !readByOcr && tooLittleText) {
                    overlay.showError(
                        if (Build.VERSION.SDK_INT < 30) "Couldn't read this chat, and screenshot reading needs Android 11+. Type what you want to say and tap Go."
                        else "Couldn't read this chat (the app may block it). Type what you want to say and tap Go."
                    )
                    if (instruction.isBlank()) return@launch
                }
                val transcript = when {
                    saved.isBlank() -> screen
                    screen.isBlank() -> saved
                    else -> "Earlier in this chat (saved by Wingman):\n$saved\n\nOn screen right now (most recent):\n$screen"
                }
                val replies = ReplyEngine.suggest(
                    transcript = transcript.ifBlank { null },
                    contact = snap?.title,
                    appLabel = KnownApps.labelOf(this@ReplyAccessibilityService, snap?.packageName ?: currentPkg),
                    tone = tone,
                    instruction = instruction,
                    language = overlay.selectedLanguage,
                    screenshotJpegB64 = shot,
                    kind = kind
                )
                genId = replies.genId
                overlay.showSuggestions(replies.replies, usedScreenshot = shot != null, mood = replies.mood)
                repliesShown = true
            } catch (e: NeedUpdate) {
                Analytics.event("generate_failed", "reason" to "update")
                overlay.showUpdateNeeded()
            } catch (e: AiException) {
                Analytics.event("generate_failed", "reason" to when (e) {
                    is LimitHit -> "limit"; is NeedSignIn -> "signin"; is NetworkError -> "network"; else -> "server"
                })
                if (e is LimitHit && com.wingman.app.core.Voxtale.signedIn()) overlay.showLimit() else overlay.showError(e.message ?: "Something went wrong")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Analytics.event("generate_failed", "reason" to "other")
                overlay.showError("Couldn't get replies: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /** Hides our overlay and grabs the screen (Android 11+). */
    private suspend fun captureScreenBitmap(): Bitmap? {
        if (Build.VERSION.SDK_INT < 30) return null
        return captureScreenBitmap30()
    }

    @RequiresApi(30)
    private suspend fun captureScreenBitmap30(): Bitmap? {
        overlay.setHiddenForCapture(true)
        return try {
            delay(250) // inside the try, so a cancelled request still shows the panel again
            suspendCancellableCoroutine<Bitmap> { cont ->
                takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val buffer = result.hardwareBuffer
                        val hw = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                        val soft = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle()
                        buffer.close()
                        if (soft != null) cont.resume(soft)
                        else cont.resumeWithException(IllegalStateException("empty screenshot"))
                    }

                    override fun onFailure(errorCode: Int) {
                        cont.resumeWithException(IllegalStateException("screenshot failed ($errorCode)"))
                    }
                })
            }
        } catch (e: Exception) {
            null // fall back to text only
        } finally {
            overlay.setHiddenForCapture(false)
        }
    }

    private fun toJpegBase64(src: Bitmap): String {
        val long = maxOf(src.width, src.height)
        val scale = if (long > 1568) 1568f / long else 1f
        val bmp = if (scale < 1f)
            Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true)
        else src
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
        if (bmp !== src) bmp.recycle()
        src.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    // ------------------------------------------------------------------ inserting / sending

    /** The first reply used from this set: one reply off today's free ones or the balance. */
    private fun charge() {
        val id = genId ?: return
        genId = null
        scope.launch { com.wingman.app.core.Voxtale.used(id) }
    }

    fun copyToClipboard(text: String, index: Int? = null, label: String = "") {
        if (index != null) Analytics.event("reply_used", "how" to "copy", "index" to index)
        replyUsed = true
        charge()
        memoryChat()?.let { Memory.picked(it, label, text, "copy") }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Wingman reply", text))
        toast("Copied")
    }

    fun insertReply(text: String, send: Boolean, index: Int? = null, label: String = "") {
        if (index != null) Analytics.event("reply_used", "how" to if (send) "send" else "insert", "index" to index)
        replyUsed = true
        charge()
        memoryChat()?.let { Memory.picked(it, label, text, if (send) "send" else "insert") }
        if (send && index != null) Analytics.event("reply_outcome", "outcome" to "sent", "mem" to Memory.arm())
        val pkg = snapshot?.packageName ?: currentPkg
        overlay.closePanel()
        scope.launch {
            delay(250) // let the chat app redraw after the panel closes
            // With Send, a reply written as several lines goes out as several messages, the way people text.
            // Insert types it all into the box (as lines) so it can be checked first.
            // An email, a review reply or a post is one message with its paragraphs; only a chat splits lines into texts.
            val parts = if (send && KnownApps.kindOf(pkg) == "chat") com.wingman.app.core.ReplyEngine.messages(text).ifEmpty { listOf(text) }
                        else listOf(text)
            for ((n, part) in parts.withIndex()) {
                if (n > 0) delay(700L + kotlin.random.Random.nextLong(0, 900))    // a person's pause between two texts
                when (typeInto(pkg, part)) {
                    Typed.OK -> {}
                    Typed.NO_BOX -> {
                        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Wingman reply", part))
                        toast(if (n == 0) "Couldn't find the message box. Reply copied, long-press to paste" else "Couldn't find the message box for the next message. It's copied")
                        return@launch
                    }
                    Typed.REFUSED -> { toast("Reply copied, paste it in the box"); return@launch }
                }
                if (send && !pressSend(pkg, part)) { toast("Reply typed, tap Send yourself"); return@launch }
            }
        }
    }

    private enum class Typed { OK, NO_BOX, REFUSED }

    /**
     * Taps the chat app's Send button for [typed]. WhatsApp shows Send in place of the mic only once the box has text, and
     * on a slower phone (many Xiaomi and Redmi models) that takes longer than a moment, so it looks for up to ~3 s. When
     * the text is still in the box after the tap (the tap landed before the app was ready), it taps once more.
     */
    private suspend fun pressSend(pkg: String?, typed: String): Boolean {
        delay(300)
        var taps = 0; var found = 0
        for (attempt in 0 until 14) {
            if (attempt > 0) delay(200)
            val btn = targetRoot(pkg)?.let { findSendButton(it) } ?: continue
            found++
            if (!clickNode(btn)) continue
            taps++
            delay(700)
            if (!stillInBox(pkg, typed)) return true
            if (taps >= 2) break                // never more than two taps, so a slow app can't get it twice
        }
        if (taps > 0 && !stillInBox(pkg, typed)) return true
        reportSendFailed(pkg, found, taps)
        return false
    }

    /**
     * Tells the server (as an automatic feedback) what the bottom of the chat looked like when Send couldn't be pressed,
     * at most once a day per app: the ids and labels of the buttons near the message box, never any chat text.
     */
    private fun reportSendFailed(pkg: String?, found: Int, taps: Int) {
        val app = pkg ?: return
        val sp = Prefs.raw()
        val key = "sendFailReported_$app"
        val day = System.currentTimeMillis() / 86_400_000L
        if (sp.getLong(key, -1) == day) return
        sp.edit().putLong(key, day).apply()
        val root = targetRoot(app) ?: return
        val (_, h) = screenSize()
        val box = findInputField(root)
        val boxTop = box?.let { android.graphics.Rect().also { r -> it.getBoundsInScreen(r) }.top } ?: (h * 3 / 4)
        val buttons = org.json.JSONArray()
        walk(root) { n ->
            if (!n.isVisibleToUser || n.isEditable || buttons.length() >= 25) return@walk
            val r = android.graphics.Rect().also { n.getBoundsInScreen(it) }
            if (r.bottom < boxTop - 40) return@walk       // only the bar with the message box, not the chat
            if (!(n.isClickable || n.className?.toString()?.contains("Button") == true || n.viewIdResourceName != null)) return@walk
            buttons.put(org.json.JSONObject()
                .put("id", n.viewIdResourceName?.substringAfter(":id/").orEmpty())
                .put("desc", n.contentDescription?.toString().orEmpty().take(30))
                .put("class", n.className?.toString()?.substringAfterLast('.').orEmpty())
                .put("clickable", n.isClickable).put("enabled", n.isEnabled)
                .put("at", "${r.left},${r.top},${r.right},${r.bottom}"))
        }
        val details = org.json.JSONObject().put("app", app).put("send_found", found).put("taps", taps)
            .put("box_found", box != null).put("type_like_human", Prefs.typeLikeHuman)
            .put("app_version", runCatching { packageManager.getPackageInfo(app, 0).versionName }.getOrNull().orEmpty())
            .put("buttons", buttons)
        Analytics.event("send_failed", "app" to app, "found" to found, "taps" to taps)
        scope.launch { com.wingman.app.core.Voxtale.diagnostic("send failed in $app", details) }
    }

    /** The message box still holds [typed] (so it wasn't sent). */
    private fun stillInBox(pkg: String?, typed: String): Boolean {
        val box = targetRoot(pkg)?.let { findInputField(it) } ?: return false
        box.refresh()
        val now = box.text?.toString()?.trim().orEmpty()
        val want = typed.trim()
        return now.isNotEmpty() && (now == want || (want.length > 8 && now.contains(want.take(8))))
    }

    /**
     * Types [text] into the chat app's message box. The app may still be redrawing (the keyboard coming back after the panel
     * closes, a slow phone), so a stale screen or a refused edit is tried again with a fresh read of the screen, for about
     * 1.5 s, before falling back to the clipboard (pasting with ACTION_PASTE, and if even that is refused, leaving it copied).
     */
    private suspend fun typeInto(pkg: String?, text: String): Typed {
        var sawBox = false
        repeat(6) { attempt ->
            if (attempt > 0) delay(250)
            val box = targetRoot(pkg)?.let { findInputField(it) } ?: return@repeat
            sawBox = true
            box.refresh()
            if (!box.isFocused) {
                box.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                if (!box.isFocused) box.performAction(AccessibilityNodeInfo.ACTION_CLICK)   // some apps focus their box only on a tap
            }
            if (if (Prefs.typeLikeHuman) typeIntoField(box, text) else setText(box, text)) return Typed.OK
        }
        if (!sawBox) return Typed.NO_BOX
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Wingman reply", text))
        val box = targetRoot(pkg)?.let { findInputField(it) } ?: return Typed.REFUSED
        box.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return if (box.performAction(AccessibilityNodeInfo.ACTION_PASTE)) Typed.OK else Typed.REFUSED
    }

    private fun setText(field: AccessibilityNodeInfo, text: CharSequence): Boolean =
        field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        })

    /**
     * Types the reply in a few letters at a time, like a person: a little slower after spaces and a pause after
     * punctuation. Chat apps see real typing too (WhatsApp shows "typing…" to the other person). Long replies type
     * faster so it never takes more than about 4 seconds. Whole emoji and accented letters are never split.
     * If the box stops taking text part-way, the full reply is set at once.
     */
    private suspend fun typeIntoField(field: AccessibilityNodeInfo, text: String): Boolean {
        val bounds = java.text.BreakIterator.getCharacterInstance().run {
            setText(text)
            generateSequence(first()) { next().takeIf { it != java.text.BreakIterator.DONE } }.toList()
        }.filter { it > 0 }
        if (bounds.isEmpty()) return setText(field, text)
        val step = (bounds.size / 90 + 1).coerceAtMost(6)                  // letters per keystroke: 1 for short replies
        val base = (2400L / (bounds.size / step).coerceAtLeast(1)).coerceIn(15L, 55L)
        var i = step - 1
        while (i < bounds.size - 1) {
            val end = bounds[i]
            if (!setText(field, text.substring(0, end))) return setText(field, text)
            val last = text[end - 1]
            delay(base + kotlin.random.Random.nextLong(0, base) + when {
                last in ".!?," -> 180L
                last == ' ' -> 30L
                else -> 0L
            })
            i += step
        }
        return setText(field, text)
    }

    private fun findInputField(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }?.let { return it }
        var best: AccessibilityNodeInfo? = null
        var bestBottom = -1
        walk(root) { n ->
            if (n.isEditable && n.isVisibleToUser) {
                val r = android.graphics.Rect().also { n.getBoundsInScreen(it) }
                if (r.bottom > bestBottom) { best = n; bestBottom = r.bottom }
            }
        }
        return best
    }

    private val sendWords = Regex("""(?i)(^|\b)(send|send message|भेजें|পাঠান)(\b|$)""")
    private val notSend = Regex("""(?i)(voice|audio|record|sticker|gif|emoji|camera|attach|money|payment)""")

    private fun findSendButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestScore = Int.MIN_VALUE
        walk(root) { n ->
            if (!n.isVisibleToUser) return@walk
            val id = n.viewIdResourceName.orEmpty().substringAfter(":id/")
            val label = (n.contentDescription ?: n.text ?: "").toString()
            val idHit = id == "send" || id.startsWith("send_") || id.endsWith("_send") || id.contains("send_button")
            val labelHit = sendWords.containsMatchIn(label) && label.length < 30
            if ((idHit || labelHit) && !notSend.containsMatchIn(label + " " + id)) {
                val r = android.graphics.Rect().also { n.getBoundsInScreen(it) }
                val score = r.bottom + r.right + if (idHit) 5000 else 0
                if (score > bestScore) { best = n; bestScore = score }
            }
        }
        return best
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        var hops = 0
        while (n != null && hops < 5) {
            if (n.isClickable && n.isEnabled) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            n = n.parent; hops++
        }
        return false
    }

    private fun walk(root: AccessibilityNodeInfo, visit: (AccessibilityNodeInfo) -> Unit) {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var count = 0
        while (stack.isNotEmpty() && count++ < 5000) {
            val n = stack.removeLast()
            visit(n)
            for (i in 0 until n.childCount) n.getChild(i)?.let { stack.addLast(it) }
        }
    }

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        const val SNOOZE_MS = 3_600_000L
        @Volatile
        var instance: ReplyAccessibilityService? = null
            private set

        private const val RETIRE = "a11yRetire"

        /** People who used the bubble before the keyboard: Wingman switches its accessibility access off (Android lets a
         *  service do that to itself), so payment apps stop warning about it. Now if it's running, else when Android next
         *  starts it. Switching it on again by hand in Settings still works. */
        fun retire() {
            // not "the phone switched your bubble off" (Perms.bubbleSwitchedOffByPhone): we did, on purpose
            Prefs.raw().edit().putBoolean(com.wingman.app.ui.Perms.EVER_ON, false).apply()
            val running = instance
            if (running == null) { Prefs.raw().edit().putBoolean(RETIRE, true).apply(); return }
            Analytics.event("bubble_retired", "when" to "now")
            running.disableSelf()
        }
    }
}
