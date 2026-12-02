package com.wingman.app.away

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.wingman.app.WingmanApp
import com.wingman.app.R
import com.wingman.app.core.ChatHistory
import com.wingman.app.core.KnownApps
import com.wingman.app.core.Prefs
import com.wingman.app.core.ReplyEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Away mode. Watches message notifications from the apps you pick and answers through the
 * notification's own Reply action (the same path a smartwatch uses). It only sees what the
 * notification shows, usually the last few messages of that chat.
 */
class AwayReplyListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val pending = HashMap<String, Job>()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Prefs.raw().edit().putLong("listenerConnectedAt", System.currentTimeMillis()).apply()
    }

    /** Last thing auto-reply saw / decided, shown on the home screen so you can see why it did (or didn't) reply. */
    private fun status(text: String) {
        Prefs.raw().edit().putString("awayStatus", text).putLong("awayStatusAt", System.currentTimeMillis()).apply()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg == packageName) return
        val appLabel = KnownApps.label(pkg)
        if (pkg !in Prefs.awayApps) {
            if (KnownApps.MESSAGING.containsKey(pkg)) {
                val n0 = sbn.notification
                if (n0.flags and Notification.FLAG_GROUP_SUMMARY == 0) parse(n0)?.let { ChatHistory.add(ChatHistory.key(pkg, it.contact), it.msgs) }
                if (Prefs.awayEnabled) status("Saw a $appLabel message, but $appLabel isn't ticked for auto-reply (Advanced settings)")
            }
            return
        }
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing) return

        val parsed = parse(n) ?: run { if (Prefs.awayEnabled) status("Saw a $appLabel notification but couldn't read a message in it"); return }
        ChatHistory.add(ChatHistory.key(pkg, parsed.contact), parsed.msgs)
        if (!Prefs.awayEnabled) { status("Saw a $appLabel message, but auto-reply is OFF"); return }
        if (!Prefs.awayAllowed()) { status("Saw a $appLabel message, but auto-reply needs you signed in"); return }
        val conv = "$pkg|${parsed.contact}"
        if (parsed.lastFromMe) {
            // You (or Wingman) just replied in this chat: never answer ourselves, and drop any reply still waiting.
            pending.remove(conv)?.cancel()
            return
        }
        if (pkg in KnownApps.SMS_APPS && looksLikeBusinessSender(parsed.contact)) {
            status("Skipped ${parsed.contact}: looks like a bank / company SMS")
            return
        }
        if (parsed.isGroup && !Prefs.awayGroups) { status("Skipped ${parsed.contact}: it's a group (groups are off)"); return }

        val contactLow = parsed.contact.lowercase()
        if (Prefs.nameList(Prefs.awayBlockList).any { contactLow.contains(it) }) { status("Skipped ${parsed.contact}: on your never-reply list"); return }
        val allow = Prefs.nameList(Prefs.awayAllowOnly)
        if (allow.isNotEmpty() && allow.none { contactLow.contains(it) }) { status("Skipped ${parsed.contact}: not on your only-reply list"); return }

        if (parsed.lastTimestamp <= Prefs.lastSeen(conv)) return // repost of something we already handled
        Prefs.setLastSeen(conv, parsed.lastTimestamp)

        val action = findReplyAction(n) ?: run { status("Skipped ${parsed.contact}: $appLabel gave no Reply button on this notification"); return }
        status("Message from ${parsed.contact} ($appLabel), replying in ${Prefs.awayDelaySec}s…")

        // Several messages in a row → wait, then answer the whole burst once.
        pending.remove(conv)?.cancel()
        val key = sbn.key
        // Keep the CPU awake through the short wait + AI call, so it still works with the screen off.
        val wake = (getSystemService(POWER_SERVICE) as android.os.PowerManager)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Wingman:autoReply")
        try { wake.acquire((Prefs.awayDelaySec + 120) * 1000L) } catch (_: Exception) {}
        val token = AwayLive.start(appLabel, parsed.contact, parsed.lastText, System.currentTimeMillis() + Prefs.awayDelaySec * 1000L)
        pending[conv] = scope.launch {
          try {
            delay(Prefs.awayDelaySec * 1000L)
            pending.remove(conv)
            if (!stillWaiting(key)) {
                // Notification is gone: you opened the chat or dismissed it yourself, so you're not away.
                AwayLog.add(AwayLog.Entry(System.currentTimeMillis(), appLabel, parsed.contact, parsed.lastText, "you opened the chat yourself", "skipped"))
                status("Skipped ${parsed.contact}: you opened the chat before Wingman replied")
                return@launch
            }
            handle(conv, appLabel, parsed, action, n.contentIntent, token)
          } finally {
            AwayLive.clear(appLabel, parsed.contact, token)
            try { if (wake.isHeld) wake.release() } catch (_: Exception) {}
          }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // Leave pending replies alone here; stillWaiting() checks right before sending.
    }

    /** "AX-HDFCBK", "VM-AMAZON", short codes like "56767": never auto-reply to these. */
    private fun looksLikeBusinessSender(name: String): Boolean {
        val n = name.trim()
        if (Regex("""^[A-Z]{2}-[A-Z0-9]{3,9}(-[A-Z])?$""").matches(n)) return true
        if (Regex("""^\d{3,7}$""").matches(n)) return true
        if (Regex("""^[A-Z0-9]{5,9}$""").matches(n) && n.any { it.isDigit() } && n.any { it.isLetter() }) return true
        return false
    }

    private fun stillWaiting(key: String): Boolean = try {
        val active = activeNotifications ?: return true
        val pkg = key.split('|').getOrNull(1)
        active.any { it.key == key } || (pkg != null && active.any { it.packageName == pkg && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 })
    } catch (e: Exception) { true }

    /** MIUI and others sometimes unbind notification listeners; ask to be reconnected. */
    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        try {
            requestRebind(android.content.ComponentName(this, AwayReplyListenerService::class.java))
        } catch (_: Exception) {
        }
    }

    private suspend fun handle(
        conv: String,
        appLabel: String,
        parsed: Parsed,
        action: NotificationCompat.Action,
        openIntent: PendingIntent?,
        token: Long
    ) {
        val now = System.currentTimeMillis()
        val chatMode = Prefs.awayMode == "chat"
        if (now < Prefs.pausedUntil(conv)) {
            status("Paused for ${parsed.contact}: they asked if it's a bot, so you're taking over this chat")
            return
        }
        if (chatMode) {
            if (Prefs.chatReplyTimes(conv).size >= Prefs.chatMaxPerChatHour) {
                AwayLog.add(AwayLog.Entry(now, appLabel, parsed.contact, parsed.lastText, "", "limited (chat hourly cap)"))
                status("Paused ${parsed.contact}: hit ${Prefs.chatMaxPerChatHour} replies this hour")
                return
            }
        } else {
            val cooldownMs = Prefs.awayCooldownMin * 60_000L
            if (cooldownMs > 0 && now - Prefs.lastReplied(conv) < cooldownMs) {
                AwayLog.add(AwayLog.Entry(now, appLabel, parsed.contact, parsed.lastText, "", "limited (cooldown)"))
                status("Skipped ${parsed.contact}: already replied in the last ${Prefs.awayCooldownMin} min")
                return
            }
            if (Prefs.recentReplyTimes().size >= Prefs.awayMaxPerHour) {
                AwayLog.add(AwayLog.Entry(now, appLabel, parsed.contact, parsed.lastText, "", "limited (hourly cap)"))
                status("Skipped ${parsed.contact}: hit ${Prefs.awayMaxPerHour} auto-replies this hour")
                return
            }
        }

        AwayLive.stage(appLabel, parsed.contact, token, AwayLive.Stage.Thinking)
        val decision = try {
            val histKey = ChatHistory.key(conv.substringBefore('|'), parsed.contact)
            val full = ChatHistory.transcript(histKey, last = 40, isGroup = parsed.isGroup)
            ReplyEngine.awayReply(full.ifBlank { parsed.transcript }, parsed.contact, appLabel, parsed.isGroup)
        } catch (e: Exception) {
            if (e is com.wingman.app.core.NeedPro) Prefs.awayEnabled = false      // the server says this account isn't Pro (any more)
            AwayLog.add(AwayLog.Entry(now, appLabel, parsed.contact, parsed.lastText, e.message ?: "error", "failed"))
            status("Couldn't write a reply to ${parsed.contact}: ${e.message}")
            return
        }

        if (decision.urgent && Prefs.awayUrgentAlert) alertUrgent(parsed.contact, appLabel, parsed.lastText, decision.reason, openIntent)
        if (decision.handoff) {
            Prefs.pauseChat(conv, now + 12 * 3_600_000L)
            alertUrgent(parsed.contact, appLabel, parsed.lastText, "They asked if they're talking to a bot, so Wingman stopped for this chat. Over to you.", openIntent)
        }

        if (decision.skip || decision.reply.isBlank()) {
            AwayLog.add(AwayLog.Entry(now, appLabel, parsed.contact, parsed.lastText, decision.reason, "skipped"))
            status("Skipped ${parsed.contact}: ${decision.reason.ifBlank { "no reply needed" }}")
            return
        }

        // The "(auto-reply)" tag is only for "I'm busy" mode; in chat mode Wingman talks as you.
        val text = if (!chatMode && Prefs.awayTagOn && Prefs.awayTag.isNotBlank()) "${decision.reply} ${Prefs.awayTag.trim()}" else decision.reply
        if (Prefs.awayTestMode) {
            val ms = AwayLive.typingMs(text)
            AwayLive.stage(appLabel, parsed.contact, token, AwayLive.Stage.Typing(text, System.currentTimeMillis(), ms, emptyList()))
            delay(ms)
            AwayLog.add(AwayLog.Entry(now, appLabel, parsed.contact, parsed.lastText, text, "test (not sent)"))
            status("🧪 Practice mode: would have sent to ${parsed.contact}: $text")
            Prefs.setLastReplied(conv, now)
            return
        }
        // Several lines = several quick messages, sent one after another like a person would.
        val parts = ReplyEngine.messages(text).ifEmpty { listOf(text) }
        var ok = false
        for ((n, part) in parts.withIndex()) {
            // "Type" each part for a moment before sending it, like a person would (and so the log screen can show it)
            val ms = AwayLive.typingMs(part) + if (n > 0) kotlin.random.Random.nextLong(300, 1000) else 0L
            AwayLive.stage(appLabel, parsed.contact, token, AwayLive.Stage.Typing(part, System.currentTimeMillis(), ms, parts.take(n)))
            delay(ms)
            if (!sendViaRemoteInput(action, part)) break
            ok = true
        }
        status(if (ok) "Replied to ${parsed.contact}: $text" else "${parsed.contact}: $appLabel refused the reply")
        if (ok) {
            com.wingman.app.core.Voxtale.used(decision.genId)       // an auto-reply is charged once it's sent
            Prefs.setLastReplied(conv, now)
            Prefs.recordReplyTime(now)
            if (chatMode) Prefs.recordChatReply(conv, now)
            ChatHistory.add(ChatHistory.key(conv.substringBefore('|'), parsed.contact), listOf(ChatHistory.Msg(now, true, null, text)))
        }
        AwayLog.add(
            AwayLog.Entry(
                now, appLabel, parsed.contact, parsed.lastText, text,
                when { !ok -> "failed"; decision.urgent -> "urgent"; else -> "sent" }
            )
        )
    }

    // ------------------------------------------------------------------ parsing

    private data class Parsed(
        val contact: String,
        val isGroup: Boolean,
        val transcript: String,
        val lastText: String,
        val lastFromMe: Boolean,
        val lastTimestamp: Long,
        val msgs: List<ChatHistory.Msg> = emptyList()
    )

    private val countOnly = Regex("""^\d+\s+(new\s+)?messages?.*""", RegexOption.IGNORE_CASE)

    private fun parse(n: Notification): Parsed? {
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        if (style != null && style.messages.isNotEmpty()) {
            val msgs = style.messages.filter { !it.text.isNullOrBlank() }
            if (msgs.isEmpty()) return null
            val last = msgs.last()
            val isGroup = style.isGroupConversation
            val myName = style.user.name?.toString()?.takeIf { it.isNotBlank() }
            fun isMe(m: NotificationCompat.MessagingStyle.Message): Boolean {
                val p = m.person ?: return true // a message with no sender is the device owner's
                if (p.key != null && p.key == style.user.key) return true
                return myName != null && p.name?.toString() == myName
            }
            val contact = (style.conversationTitle ?: last.person?.name ?: n.extras.getCharSequence(Notification.EXTRA_TITLE))
                ?.toString()?.trim().orEmpty().ifEmpty { "Unknown" }
            val transcript = msgs.takeLast(12).joinToString("\n") { m ->
                when {
                    isMe(m) -> "Me: ${m.text}"
                    isGroup -> "Them (${m.person?.name ?: "someone"}): ${m.text}"
                    else -> "Them: ${m.text}"
                }
            }
            val hist = msgs.map { m ->
                ChatHistory.Msg(m.timestamp, isMe(m), m.person?.name?.toString(), m.text.toString())
            }
            return Parsed(contact, isGroup, transcript, last.text.toString(), isMe(last), last.timestamp, hist)
        }
        // Older-style notification: just title + text
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() || text.isEmpty() || countOnly.matches(text)) return null
        return Parsed(title, false, "Them: $text", text, false, n.`when`, listOf(ChatHistory.Msg(n.`when`, false, title, text)))
    }

    private fun findReplyAction(n: Notification): NotificationCompat.Action? {
        val actions = buildList {
            for (i in 0 until NotificationCompat.getActionCount(n)) NotificationCompat.getAction(n, i)?.let { add(it) }
            addAll(NotificationCompat.WearableExtender(n).actions)
        }
        val withInput = actions.filter { a ->
            a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true
        }
        return withInput.firstOrNull { it.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_REPLY }
            ?: withInput.firstOrNull { it.title?.toString()?.contains("reply", ignoreCase = true) == true }
            ?: withInput.firstOrNull()
    }

    private fun sendViaRemoteInput(action: NotificationCompat.Action, text: String): Boolean {
        val inputs = action.remoteInputs ?: return false
        val intent = Intent()
        val results = Bundle()
        inputs.forEach { results.putCharSequence(it.resultKey, text) }
        RemoteInput.addResultsToIntent(inputs, intent, results)
        RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return try {
            action.actionIntent?.send(this, 0, intent) ?: return false
            true
        } catch (e: PendingIntent.CanceledException) {
            false
        }
    }

    private fun alertUrgent(contact: String, app: String, text: String, reason: String, open: PendingIntent?) {
        val nm = NotificationManagerCompat.from(this)
        if (!nm.areNotificationsEnabled()) return
        val note = NotificationCompat.Builder(this, WingmanApp.CHANNEL_URGENT)
            .setSmallIcon(R.drawable.ic_stat_wingman)
            .setContentTitle("⚠ $contact may need you ($app)")
            .setContentText(if (reason.isNotBlank()) reason else text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n\n${reason.ifBlank { "Looks urgent" }}"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .apply { if (open != null) setContentIntent(open) }
            .build()
        try {
            nm.notify(("$app|$contact").hashCode(), note)
        } catch (_: SecurityException) {
        }
    }
}
