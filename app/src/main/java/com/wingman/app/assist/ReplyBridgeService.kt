package com.wingman.app.assist

import com.wingman.app.ui.openAssistantSettings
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
 * Messages (Message.what, data in a Bundle, answer to msg.replyTo with the same what and arg1):
 * - [STATUS]: {} → {assistant: Boolean, signedIn: Boolean}
 * - [REPLIES]: {pkg, tone, instruction, their, fresh} → {mood, replies: String[], genId, source, error}; without fresh,
 *   the same ask gets the same set again (ReplyCache)
 *   source is "screen" (read through the assistant), "their" (the text the keyboard sent: copied or typed), or "".
 * - [USED]: {genId, text, pkg, contact} → {} (charges the reply, teaches Memory)
 * - [REPLIES] with "polish" (what they typed): three versions of it, with "labels" (Fixed, Smoother, Shorter or Formal)
 * - [SETUP]: {} → {} (opens Android's digital assistant settings)
 * - [OPEN]: {screen: "plans" or "rewards"} → {} (opens that Wingman screen)
 * "no_assistant" with lost = true: the phone switched the assistant off when it restarted (low-memory phones).
 * An answer with an error may carry need = "limit" (out of replies) and rewards = true (the Rewards page is there).
 */
class ReplyBridgeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val cache = ReplyCache<Bundle>(scope)

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            val to = msg.replyTo ?: return
            val what = msg.what
            val data = msg.data ?: Bundle()
            val ask = msg.arg1          // which ask this answers: two can be on their way at once
            fun answer(b: Bundle) = runCatching { to.send(Message.obtain(null, what, ask, 0).apply { this.data = b }) }
            when (what) {
                STATUS -> answer(Bundle().apply {
                    putBoolean("assistant", WingmanAssistService.instance != null)
                    putBoolean("signedIn", Voxtale.signedIn())
                    putString("update", com.wingman.app.core.Updater.keyboardState(this@ReplyBridgeService, scope))
                })
                // the keyboard's "Set up" / "Tired of copying?": the guide to the two taps in Settings, which checks on return
                SETUP -> { runCatching { openAssistantSettings() }; answer(Bundle()) }
                OPEN -> if (data.getString("screen") == "signin") {
                    // the panel's "out of free replies": Google's account sheet over the chat (no app screen)
                    runCatching { com.wingman.app.ui.QuickActivity.signIn(this@ReplyBridgeService) }
                    answer(Bundle())
                } else if (data.getString("screen") == "buy") {
                    // the panel's "Recharge": the packs and Google Play's payment sheet over the chat
                    runCatching { com.wingman.app.ui.QuickActivity.recharge(this@ReplyBridgeService) }
                    answer(Bundle())
                } else if (data.getString("screen") == "update") {
                    // the keyboard's update pill, without opening the app: "Restart" installs a downloaded update; otherwise
                    // Play's update runs over the chat (the website copy goes to the app's own update screen)
                    if (com.wingman.app.core.Updater.keyboardState(this@ReplyBridgeService, scope) == "ready")
                        com.wingman.app.core.Updater.finishFromKeyboard(this@ReplyBridgeService)
                    else runCatching { com.wingman.app.ui.QuickActivity.update(this@ReplyBridgeService) }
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
                    if (id != null) cache.drop { it.getString("genId") == id }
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
        val top = d.getInt("keyboardTop").takeIf { it > 0 }
        // Polish: what they typed, three ways; nothing to read from the screen
        d.getString("polish")?.trim()?.takeIf { it.isNotEmpty() }?.let { text ->
            // What they typed may be a note ("politely say no") rather than a draft: the AI decides, and the chat on screen
            // (when Wingman is the assistant and can read it quickly) lets a note's replies fit the conversation
            val seen = if (WingmanAssistService.instance == null) null else withTimeoutOrNull(2500) {
                suspendCancellableCoroutine<ScreenRead.Result?> { cont ->
                    if (!AssistBus.request(top) { r -> if (cont.isActive) cont.resume(r) }) cont.resume(null)
                }
            }?.takeIf { !it.empty && (pkg == null || it.pkg == pkg) }
            return cached(d, listOf("polish", pkg, text, seen?.title, seen?.transcript)) { polished(text, pkg, seen) }
        }
        val their = d.getString("their")?.trim()?.takeIf { it.isNotEmpty() }?.let { Copied.transcript(it, d.getBoolean("mine"), Prefs.myName) }
        val label = KnownApps.labelOf(this, pkg)
        var read: ScreenRead.Result? = null
        if (their == null) {
            read = withTimeoutOrNull(6000) {
                suspendCancellableCoroutine<ScreenRead.Result?> { cont ->
                    if (!AssistBus.request(top) { r -> if (cont.isActive) cont.resume(r) }) cont.resume(null)
                }
            }?.takeIf { !it.empty && (pkg == null || it.pkg == pkg) }
        }
        if (read == null && their == null && d.getString("instruction").isNullOrBlank()) {
            out.putString("error", if (WingmanAssistService.instance == null) "no_assistant" else "unreadable")
            out.putBoolean("lost", com.wingman.app.ui.Perms.assistantLost(this))
            return out
        }
        val tone = d.getString("tone") ?: "Mix"
        val instruction = d.getString("instruction").orEmpty()
        // a screenshot differs every time (its clock alone), so only asks read as text can be answered again
        if (read?.shotB64 != null) return suggested(pkg, tone, instruction, their, read)
        return cached(d, listOf("reply", pkg, tone, instruction, their, read?.title, read?.transcript)) {
            suggested(pkg, tone, instruction, their, read)
        }
    }

    private suspend fun suggested(pkg: String?, tone: String, instruction: String, their: String?, read: ScreenRead.Result?): Bundle {
        val out = Bundle()
        val label = KnownApps.labelOf(this, pkg)
        try {
            val set = ReplyEngine.suggest(
                transcript = (read?.transcript ?: their)?.ifBlank { null },
                contact = read?.title, appLabel = label, tone = tone,
                instruction = instruction, language = Prefs.language,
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

    private suspend fun polished(text: String, pkg: String?, seen: ScreenRead.Result?): Bundle {
        val out = Bundle()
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

    /** One answer per ask (see [ReplyCache]). [parts] is everything the replies are written from. */
    private suspend fun cached(d: Bundle, parts: List<String?>, make: suspend () -> Bundle): Bundle {
        val key = (parts + settings()).joinToString("\u0000") { it.orEmpty() }
        return Bundle(cache.get(key, d.getBoolean("fresh"), keep = { it.getString("error") == null }, make = make))
    }

    /** What else replies depend on: after a change here, or for another account, a set is written anew. */
    private fun settings() = listOf(Prefs.language, Prefs.myGender, Prefs.boldness.toString(), Prefs.replyCount.toString(), Prefs.myName,
        Prefs.aboutMe, Prefs.styleEnabled.toString(), Prefs.styleProfile, Prefs.learnOn.toString(), Prefs.voxtaleEmail)

    /** Out of replies: the keyboard offers Recharge and, when the server has it, inviting friends. */
    private fun limitInfo(e: AiException, out: Bundle) {
        // a guest out of free replies (the server's sign-in wall): the panel offers Google sign-in and the replies it gives
        if (e is com.wingman.app.core.NeedSignIn) { out.putString("need", "signin"); out.putInt("welcome", Prefs.welcomeReplies); return }
        // too many sets nobody picked from (main.py UNPICKED_DAILY): asking again can't work until tomorrow
        if (e.message.orEmpty().contains("without using one")) {
            out.putString("need", "unused"); out.putBoolean("signedIn", Voxtale.signedIn()); return
        }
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
