package com.wingman.app.assist

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.wingman.app.core.AiException
import com.wingman.app.core.KnownApps
import com.wingman.app.core.Memory
import com.wingman.app.core.Prefs
import com.wingman.app.core.ReplyEngine
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Wingman's replies for the Wingman Keyboard, a separate app (built on HeliBoard). The keyboard binds here (only apps signed
 * with Wingman's key may: the signature permission in the manifest) and sends small messages; everything about replies
 * stays in this app: reading the chat through the assistant role, the AI, charging, memory.
 *
 * Messages (Message.what, data in a Bundle, answer to msg.replyTo with the same what):
 * - [STATUS]: {} → {assistant: Boolean, signedIn: Boolean}
 * - [REPLIES]: {pkg, tone, instruction, their} → {mood, replies: String[], genId, source, error}
 *   source is "screen" (read through the assistant), "their" (the text the keyboard sent: copied or typed), or "".
 * - [USED]: {genId, text, pkg, contact} → {} (charges the reply, teaches Memory)
 * - [REPLIES] with "polish" (what they typed): three versions of it, with "labels" (Fixed, Smoother, Shorter or Formal)
 * - [SETUP]: {} → {} (opens Android's digital assistant settings)
 * - [OPEN]: {screen: "plans" or "rewards"} → {} (opens that Wingman screen)
 * An answer with an error may carry need = "limit" (out of replies) and rewards = true (the Rewards page is there).
 */
class ReplyBridgeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            val to = msg.replyTo ?: return
            val what = msg.what
            val data = msg.data ?: Bundle()
            fun answer(b: Bundle) = runCatching { to.send(Message.obtain(null, what).apply { this.data = b }) }
            when (what) {
                STATUS -> answer(Bundle().apply {
                    putBoolean("assistant", WingmanAssistService.instance != null)
                    putBoolean("signedIn", Voxtale.signedIn())
                    putString("update", com.wingman.app.core.Updater.keyboardState(this@ReplyBridgeService, scope))
                })
                SETUP -> { WingmanAssistService.openSettings(this@ReplyBridgeService); answer(Bundle()) }
                OPEN -> if (data.getString("screen") == "update") {
                    // the keyboard's update pill: Home opens the update (Play's own flow, or the required screen)
                    runCatching { startActivity(Intent(this@ReplyBridgeService, com.wingman.app.ui.HomeActivity::class.java)
                        .putExtra(com.wingman.app.core.Updater.EXTRA_SHOW_UPDATE, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
                    answer(Bundle())
                } else {
                    val screen = if (data.getString("screen") == "rewards") com.wingman.app.ui.RewardsActivity::class.java
                                 else com.wingman.app.ui.PlansActivity::class.java
                    runCatching { startActivity(Intent(this@ReplyBridgeService, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(com.wingman.app.ui.PlansActivity.EXTRA_SOURCE, "keyboard_limit")) }
                    answer(Bundle())
                }
                USED -> {
                    val id = data.getString("genId")
                    val app = KnownApps.labelOf(this@ReplyBridgeService, data.getString("pkg"))
                    scope.launch { id?.let { runCatching { Voxtale.used(it) } } }
                    runCatching { Memory.picked(Memory.chatKey(app, data.getString("contact")), "", data.getString("text").orEmpty(), "keyboard") }
                    answer(Bundle())
                }
                REPLIES -> scope.launch { answer(replies(data)) }
            }
        }
    })

    private suspend fun replies(d: Bundle): Bundle {
        val out = Bundle()
        val pkg = d.getString("pkg")
        // Polish: what they typed, three ways; nothing to read from the screen
        d.getString("polish")?.trim()?.takeIf { it.isNotEmpty() }?.let { text ->
            // What they typed may be a note ("politely say no") rather than a draft: the AI decides, and the chat on screen
            // (when Wingman is the assistant and can read it quickly) lets a note's replies fit the conversation
            val seen = if (WingmanAssistService.instance == null) null else withTimeoutOrNull(2500) {
                suspendCancellableCoroutine<ScreenRead.Result?> { cont ->
                    if (!AssistBus.request { r -> if (cont.isActive) cont.resume(r) }) cont.resume(null)
                }
            }?.takeIf { !it.empty && (pkg == null || it.pkg == pkg) }
            try {
                val set = ReplyEngine.polish(text, KnownApps.labelOf(this, pkg), KnownApps.kindOf(pkg).let { if (it == "other") "chat" else it },
                    contact = seen?.title, transcript = seen?.transcript?.ifBlank { null })
                out.putString("mood", set.mood)
                out.putStringArray("replies", set.replies.map { it.text }.toTypedArray())
                out.putStringArray("labels", set.replies.map { it.tone }.toTypedArray())
                out.putString("genId", set.genId)
                out.putString("source", "polish")
                out.putString("polishMode", set.mode)
            } catch (e: AiException) {
                out.putString("error", e.message ?: "Couldn't polish it")
                limitInfo(e, out)
            } catch (e: Exception) {
                out.putString("error", "Couldn't polish it: ${e.message ?: e.javaClass.simpleName}")
            }
            return out
        }
        val their = d.getString("their")?.trim()?.takeIf { it.isNotEmpty() }
        val label = KnownApps.labelOf(this, pkg)
        var read: ScreenRead.Result? = null
        if (their == null) {
            read = withTimeoutOrNull(6000) {
                suspendCancellableCoroutine<ScreenRead.Result?> { cont ->
                    if (!AssistBus.request { r -> if (cont.isActive) cont.resume(r) }) cont.resume(null)
                }
            }?.takeIf { !it.empty && (pkg == null || it.pkg == pkg) }
        }
        if (read == null && their == null && d.getString("instruction").isNullOrBlank()) {
            out.putString("error", if (WingmanAssistService.instance == null) "no_assistant" else "unreadable")
            return out
        }
        try {
            val set = ReplyEngine.suggest(
                transcript = (read?.transcript ?: their?.let { "Them: $it" })?.ifBlank { null },
                contact = read?.title, appLabel = label, tone = d.getString("tone") ?: "Mix",
                instruction = d.getString("instruction").orEmpty(), language = Prefs.language,
                screenshotJpegB64 = read?.shotB64,
                kind = read?.kind ?: KnownApps.kindOf(pkg).let { if (it == "other") "chat" else it }
            )
            out.putString("mood", set.mood)
            out.putStringArray("replies", set.replies.map { it.text }.toTypedArray())
            out.putString("genId", set.genId)
            out.putString("contact", read?.title)
            out.putString("source", if (read != null) "screen" else "their")
        } catch (e: AiException) {
            out.putString("error", e.message ?: "Couldn't get replies")
                limitInfo(e, out)
        } catch (e: Exception) {
            out.putString("error", "Couldn't get replies: ${e.message ?: e.javaClass.simpleName}")
        }
        return out
    }

    /** Out of replies: the keyboard offers Recharge and, when the server has it, inviting friends. */
    private fun limitInfo(e: AiException, out: Bundle) {
        if (e !is com.wingman.app.core.LimitHit) return
        out.putString("need", "limit")
        out.putBoolean("rewards", Prefs.rewardsOn && Voxtale.signedIn())
    }

    override fun onCreate() { super.onCreate(); Prefs.init(this); Memory.init(this) }
    override fun onBind(intent: Intent?): IBinder = messenger.binder

    companion object {
        const val STATUS = 1
        const val REPLIES = 2
        const val USED = 3
        const val SETUP = 4
        const val OPEN = 5
    }
}
