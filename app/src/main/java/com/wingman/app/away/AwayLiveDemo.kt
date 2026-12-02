package com.wingman.app.away

import android.content.Context
import com.wingman.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * A rehearsal of auto-reply for looking at the live log screens without a paid plan or real messages. Off unless this is
 * a debug build AND files/demo-away-live exists (adb shell run-as com.wingman.app touch files/demo-away-live).
 * Opening "What it replied" then seeds a few past chats (a friend, family, work) if the log is empty and plays one live reply to Noor:
 * a new message, the wait, thinking, and two parts typed and sent. The release build can never switch it on.
 */
object AwayLiveDemo {
    private var running = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun maybeStart(ctx: Context) {
        if (!BuildConfig.DEBUG || running) return
        if (!File(ctx.filesDir, "demo-away-live").exists()) return
        running = true
        val now = System.currentTimeMillis()
        if (AwayLog.all().isEmpty()) {
            val h = 3_600_000L
            listOf(
                AwayLog.Entry(now - 26 * h, "Instagram", "Noor", "Yesterday was fun", "Same. Next time I pick the place", "sent"),
                AwayLog.Entry(now - 5 * h, "WhatsApp", "Kabir", "Bro you coming tonight?", "Haan pakka, 9 baje\nSave me a seat", "sent"),
                AwayLog.Entry(now - 4 * h, "WhatsApp", "Mom", "Call me when free", "Looks like family: left it for you", "skipped"),
                AwayLog.Entry(now - 2 * h, "Slack", "Priya", "Can you look at the deck today?", "In a meeting till 4. Will look once I'm out", "test (not sent)"),
            ).forEach { AwayLog.add(it) }
        }
        scope.launch {
            delay(1500)
            val incoming = "Lunch this weekend?"
            val t = AwayLive.start("Instagram", "Noor", incoming, System.currentTimeMillis() + 4000)
            delay(4000)
            AwayLive.stage("Instagram", "Noor", t, AwayLive.Stage.Thinking)
            delay(2600)
            val parts = listOf("haan pakka", "Saturday ya Sunday, tu bata")
            parts.forEachIndexed { i, p ->
                val ms = AwayLive.typingMs(p) + if (i > 0) 600 else 0
                AwayLive.stage("Instagram", "Noor", t, AwayLive.Stage.Typing(p, System.currentTimeMillis(), ms, parts.take(i)))
                delay(ms)
            }
            AwayLog.add(AwayLog.Entry(System.currentTimeMillis(), "Instagram", "Noor", incoming, parts.joinToString("\n"), "sent"))
            AwayLive.clear("Instagram", "Noor", t)
            running = false
        }
    }
}
