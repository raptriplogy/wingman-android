// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.wingman

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger

/**
 * Talks to the Wingman app, which does everything about replies (reading the chat, the AI, charging). This keyboard only
 * sends small requests and shows the answers. The Wingman app accepts only apps signed with Wingman's key.
 */
object WingmanBridge {
    const val STATUS = 1
    const val REPLIES = 2
    const val USED = 3
    const val SETUP = 4
    /** Opens a Wingman screen: {screen: "plans" or "rewards"} (Wingman builds from Dec 2026; older ones ignore it). */
    const val OPEN = 5
    private const val ACTION = "com.wingman.app.REPLIES"
    private val PACKAGES = listOf("com.wingman.app", "app.wingman.replies")

    private var service: Messenger? = null
    private var bound = false
    private val waiting = ArrayList<Pair<Message, (Bundle?) -> Unit>>()
    private val callbacks = HashMap<Int, (Bundle?) -> Unit>()      // by the ask's number (Message.arg1)
    private var asked = 0

    private val incoming = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) { callbacks.remove(msg.arg1)?.invoke(msg.data) }
    })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = Messenger(binder)
            waiting.toList().forEach { (m, cb) -> send(m, cb) }
            waiting.clear()
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null; bound = false }
    }

    /** True when the Wingman app is installed (from the website or Google Play). */
    fun installed(ctx: Context) = target(ctx) != null

    private fun target(ctx: Context): Intent? = (listOf(ctx.packageName) + PACKAGES).firstNotNullOfOrNull { p ->
        val i = Intent(ACTION).setPackage(p)
        if (ctx.packageManager.queryIntentServices(i, 0).isNotEmpty()) i else null
    }

    /** Sends [what] with [data]; [done] gets the answer (null if Wingman isn't installed or doesn't answer). */
    fun ask(ctx: Context, what: Int, data: Bundle, done: (Bundle?) -> Unit) {
        val m = Message.obtain(null, what, ++asked, 0).apply { this.data = data; replyTo = incoming }
        if (service != null) { send(m, done); return }
        val i = target(ctx) ?: run { done(null); return }
        waiting.add(m to done)
        if (!bound) bound = runCatching { ctx.applicationContext.bindService(i, connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) { waiting.clear(); done(null) }
    }

    private fun send(m: Message, done: (Bundle?) -> Unit) {
        val n = m.arg1
        callbacks[n] = done
        runCatching { service!!.send(m) }.onFailure { callbacks.remove(n); service = null; bound = false; done(null) }
    }
}
