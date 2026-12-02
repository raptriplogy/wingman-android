package com.wingman.app.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager
import com.wingman.app.BuildConfig
import org.json.JSONObject
import java.io.File

/**
 * A rehearsal of Google Play's in-app update, for looking at the update sheet without publishing anything: Play's real
 * flow only runs in a copy installed from the Play Store. Off unless this is a debug build AND the file
 * files/demo-play-update exists in Wingman's private storage (adb shell run-as com.wingman.app touch files/demo-play-update).
 * Then Play's own FakeAppUpdateManager stands in: an update is "available", "Update" downloads it over about 20 seconds,
 * and "Restart to update" pretends to install. Put the word fail in the file to make the download fail.
 * The Play Store bundle is a release build, so this can never switch on there.
 */
internal object UpdaterDemo {
    private const val BYTES = 9_353_780L
    private var fake: FakeAppUpdateManager? = null
    private var mode = ""
    private val main = Handler(Looper.getMainLooper())

    fun on(ctx: Context): Boolean {
        if (!BuildConfig.DEBUG) return false
        val f = File(ctx.filesDir, "demo-play-update")
        if (!f.exists()) return false
        mode = try { f.readText().trim() } catch (e: Exception) { "" }
        return true
    }

    fun manager(ctx: Context): AppUpdateManager? {
        if (!on(ctx)) return null
        return fake ?: FakeAppUpdateManager(ctx.applicationContext).also {
            it.setUpdateAvailable(BuildConfig.VERSION_CODE + 41)
            fake = it
        }
    }

    /** What Wingman's server would say about the rehearsal's build. */
    fun latest(): JSONObject? = fake?.let {
        JSONObject().put("version_code", BuildConfig.VERSION_CODE + 41).put("version_name", "1.0.41")
            .put("notes", "Faster replies in long chats\nAuto-reply waits a moment before answering\nSmaller fixes")
    }

    /** They tapped Update: the pretend buyer says yes in Play's dialog, and the download ticks along. */
    fun accepted(um: AppUpdateManager) {
        val f = um as? FakeAppUpdateManager ?: return
        main.postDelayed({
            f.userAcceptsUpdate()
            f.downloadStarts()
            f.setTotalBytesToDownload(BYTES)          // the fake only takes sizes once the download has begun
            var done = 0L
            val step = object : Runnable {
                override fun run() {
                    done += BYTES / 80
                    if (mode.contains("fail") && done > BYTES * 0.45) { f.downloadFails(); f.setUpdateAvailable(BuildConfig.VERSION_CODE + 41); return }
                    if (done >= BYTES) { f.setBytesDownloaded(BYTES); f.downloadCompletes(); return }
                    f.setBytesDownloaded(done)
                    main.postDelayed(this, 250)
                }
            }
            main.postDelayed(step, 400)
        }, 1500)
    }

    fun restarted(um: AppUpdateManager) {
        val f = um as? FakeAppUpdateManager ?: return
        main.postDelayed({ f.installCompletes() }, 1500)
    }
}
