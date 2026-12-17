// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.wingman

import android.content.Context
import android.os.Bundle

/**
 * Whether the Wingman app has an update waiting, for the keyboard's empty strip: "required", "available" or "".
 * Most people never open the app again once the keyboard works, so the keyboard is where they can learn about updates.
 * The app works it out (Play's in-app update info, or the server saying this build is too old) and answers STATUS;
 * the keyboard asks at most every few minutes and keeps the last answer.
 */
object WingmanUpdate {
    private const val ASK_EVERY_MS = 5 * 60_000L
    var state = ""
        private set
    private var askedAt = 0L

    /** Asks the app again if the last answer is old; [changed] runs when the answer differs from what was shown. */
    fun refresh(ctx: Context, changed: () -> Unit) {
        val now = System.currentTimeMillis()
        if (now - askedAt < ASK_EVERY_MS) return
        askedAt = now
        WingmanBridge.ask(ctx, WingmanBridge.STATUS, Bundle()) { b ->
            val s = b?.getString("update").orEmpty()
            if (s != state) { state = s; changed() }
        }
    }

    /** Opens Wingman's update (Play's own update screen, or "Update required"). */
    fun open(ctx: Context) {
        askedAt = 0L                       // ask again when the keyboard next shows: the update may be done by then
        WingmanBridge.ask(ctx, WingmanBridge.OPEN, Bundle().apply { putString("screen", "update") }) {}
    }
}
