package com.wingman.app.core

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import java.io.File
import java.security.MessageDigest
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.wingman.app.BuildConfig
import com.wingman.app.ui.UpdateSheet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Updates.
 *
 * - **Play Store copy:** Google Play's in-app updates, shown inside Wingman. Normal updates are *flexible*: Play asks,
 *   downloads in the background (only the changed parts), and Wingman's own update sheet (ui/UpdateSheet) shows the offer,
 *   the progress and "Restart to update". A release given in-app update priority 4 or 5 (set when publishing through the
 *   Play Developer API) is *immediate*: Play's full-screen "Update required". This copy never downloads or installs an APK.
 * - **Sideloaded copy:** it asks api.voxtale.live/wingman/latest whether a newer build exists and, if so, offers it in the
 *   same sheet: Wingman downloads the APK itself (progress in the sheet), checks its SHA-256 against the server's, and
 *   hands it to Android's installer. Play can't update this copy (its signing key is different). The install permission
 *   and the file provider this needs exist only in the sideloaded build (app/src/debug).
 */
object Updater {
    private const val CHECK_EVERY_MS = 30 * 60_000L        // every app open, at most twice an hour
    private const val LATER_WAIT_MS = 24 * 3_600_000L       // "Later" means: don't ask again for a day
    private const val BACKGROUND_EVERY_MS = 24 * 3_600_000L // the bubble's background check: once a day
    private const val IMMEDIATE_PRIORITY = 4                // Play in-app update priority from which the update is required
    private const val NOTIFICATION_ID = 4207
    const val EXTRA_SHOW_UPDATE = "showUpdate"              // set by the update notification
    private val base get() = BuildConfig.VOXTALE_API.trimEnd('/')
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    private var manager: AppUpdateManager? = null
    private var listening = false

    private fun play(ctx: Context) = Billing.fromPlay(ctx) || UpdaterDemo.on(ctx)
    private fun manager(ctx: Context) = manager
        ?: (UpdaterDemo.manager(ctx) ?: AppUpdateManagerFactory.create(ctx.applicationContext)).also { manager = it }

    /** What the update sheet offers. [name] and [notes] come from Wingman's server when it knows this build; [size] is 0 if unknown. */
    data class Offer(
        val code: Int, val name: String, val notes: String, val size: Long, val fromPlay: Boolean, val url: String,
        val sha256: String = ""
    )

    /** Where the update has got to, for the sheet to draw: Play's flexible update, or the sideloaded copy's own download. */
    sealed interface Stage {
        data object Idle : Stage
        /** Asked Play; waiting for its "Update?" dialog or for the download to begin. */
        data object Starting : Stage
        /** [total] is 0 if Play hasn't said; [secondsLeft] is null until the speed has settled. */
        data class Downloading(val done: Long, val total: Long, val secondsLeft: Int?) : Stage
        /** Downloaded: one tap restarts Wingman into the new version. */
        /** Sideloaded copy only: the download is in, and its SHA-256 is being checked against the server's. */
        data object Checking : Stage
        /** Play: one tap restarts Wingman into the new version. Sideloaded: the file is ready for Android's installer. */
        data object Ready : Stage
        data object Installing : Stage
        /** [message] says what went wrong and what to do (empty for Play, which has one message). */
        data class Failed(val message: String = "") : Stage
    }

    private val _stage = MutableStateFlow<Stage>(Stage.Idle)
    val stage: StateFlow<Stage> = _stage
    private var offer: Offer? = null
    private var front: WeakReference<AppCompatActivity>? = null
    private var eta: Eta? = null
    private var readyOfferedAt = 0L

    /**
     * On app open (HomeActivity.onResume): at most every 30 minutes and not for a day after "Later". [force] is Settings'
     * "Check for updates" and says what it found; [fromNotification] means they tapped the update notification.
     * Also picks up a Play update that is downloading or was downloaded while Wingman was closed, or resumes a required one.
     */
    fun check(activity: AppCompatActivity, force: Boolean = false, fromNotification: Boolean = false) {
        front = WeakReference(activity)
        if (UpdateSheet.current() != null) return          // the sheet is up and shows whatever is going on
        if (play(activity)) checkPlay(activity, force, fromNotification) else checkSideloaded(activity, force, fromNotification)
    }

    // ------------------------------------------------------------------ required update (ui/UpdateRequiredActivity)

    /**
     * The server says this build is too old. Play Store copy: Play's full-screen (immediate) update, whatever the release's
     * priority; if Play has nothing to offer yet (the release is still rolling out), its store page. Sideloaded copy: the
     * update sheet with no way to put it off ([UpdateSheet.show] with required = true).
     */
    fun startRequired(activity: AppCompatActivity) {
        front = WeakReference(activity)
        if (play(activity)) {
            val um = manager(activity)
            activity.lifecycleScope.launch {
                val info = playInfo(activity)
                if (activity.isFinishing || activity.isDestroyed) return@launch
                val started = info != null && (
                    info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS ||
                        (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE))
                    ) && startImmediate(um, activity, info)
                if (!started) openStorePage(activity)
            }
            return
        }
        restore(activity)
        when (_stage.value) {
            Stage.Idle -> {}
            else -> { offer?.let { UpdateSheet.show(activity, it, required = true); return } }
        }
        activity.lifecycleScope.launch {
            val info = try { withContext(Dispatchers.IO) { fetchLatest() } } catch (e: Exception) { null }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            val code = info?.optInt("version_code") ?: 0
            if (info == null || code <= BuildConfig.VERSION_CODE) {
                toast(activity, "Couldn't find the new version. Check your internet and try again.")
                return@launch
            }
            val o = sideloadOffer(info)
            offer = o
            UpdateSheet.show(activity, o, required = true)
        }
    }

    private fun openStorePage(ctx: Context) {
        val id = ctx.packageName
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$id")).setPackage("com.android.vending"))
        } catch (e: Exception) {
            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=$id"))) }
            catch (_: Exception) { toast(ctx, "Open the Play Store and update Wingman") }
        }
    }

    // ------------------------------------------------------------------ Play Store copy

    private fun checkPlay(activity: AppCompatActivity, force: Boolean, fromNotification: Boolean) {
        val um = manager(activity)
        val sp = Prefs.raw()
        val asked = force || fromNotification
        if (force) toast(activity, "Checking for updates…")
        activity.lifecycleScope.launch {
            val info = playInfo(activity) ?: run {
                if (force) toast(activity, "Couldn't reach Google Play. Try again later.")
                return@launch
            }
            if (activity.isFinishing || activity.isDestroyed || UpdateSheet.current() != null) return@launch
            val now = System.currentTimeMillis()
            val later = now - sp.getLong("updateLaterAt", 0L) < LATER_WAIT_MS
            when {
                // Downloaded earlier (maybe while Wingman was closed): offer the restart, but not on every return to the app.
                info.installStatus() == InstallStatus.DOWNLOADED -> {
                    _stage.value = Stage.Ready
                    if (asked || (!later && now - readyOfferedAt >= CHECK_EVERY_MS)) {
                        readyOfferedAt = now
                        UpdateSheet.show(activity, playOffer(info))
                    }
                }
                // Still downloading from before: follow it, and show it if they asked.
                info.installStatus() == InstallStatus.DOWNLOADING || info.installStatus() == InstallStatus.PENDING -> {
                    watch(um)
                    if (_stage.value is Stage.Idle) _stage.value =
                        Stage.Downloading(info.bytesDownloaded(), info.totalBytesToDownload(), null)
                    if (asked) UpdateSheet.show(activity, playOffer(info))
                }
                // A required update that was interrupted: Play continues it.
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS ->
                    startImmediate(um, activity, info)
                info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE ->
                    if (force) toast(activity, "You have the newest Wingman (${BuildConfig.VERSION_NAME}, build ${BuildConfig.VERSION_CODE}).")
                info.updatePriority() >= IMMEDIATE_PRIORITY && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) ->
                    startImmediate(um, activity, info)
                info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> {
                    if (!asked) {
                        if (later || sp.getInt("updateSkipped", 0) == info.availableVersionCode()) return@launch
                        if (now - sp.getLong("updateCheckedAt", 0L) < CHECK_EVERY_MS) return@launch
                    }
                    sp.edit().putLong("updateCheckedAt", now).apply()
                    val o = playOffer(info)
                    if (activity.isFinishing || activity.isDestroyed || UpdateSheet.current() != null) return@launch
                    _stage.value = Stage.Idle
                    UpdateSheet.show(activity, o)
                }
            }
        }
    }

    /** Play knows the version code and the size; Wingman's server adds the version name and what's new, if it has this build. */
    private suspend fun playOffer(info: AppUpdateInfo): Offer {
        val code = info.availableVersionCode()
        offer?.takeIf { it.code == code && it.fromPlay }?.let { return it.copy(size = maxOf(it.size, info.totalBytesToDownload())) }
        val demo = UpdaterDemo.latest()
        val latest = demo ?: withTimeoutOrNull(2500) {
            try { withContext(Dispatchers.IO) { fetchLatest() } } catch (e: Exception) { null }
        }?.takeIf { it.optInt("version_code") == code }
        return Offer(
            code, latest?.optString("version_name").orEmpty(), latest?.optString("notes").orEmpty().trim(),
            info.totalBytesToDownload(), true, ""
        ).also { offer = it }
    }

    private suspend fun playInfo(ctx: Context): AppUpdateInfo? = suspendCancellableCoroutine { cont ->
        manager(ctx).appUpdateInfo
            .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
            .addOnFailureListener { if (cont.isActive) cont.resume(null) }
    }

    private fun startImmediate(um: AppUpdateManager, activity: AppCompatActivity, info: AppUpdateInfo): Boolean = try {
        // Play shows its own full screen; the result comes back to the activity, which needs nothing from it.
        @Suppress("DEPRECATION")
        um.startUpdateFlowForResult(info, activity, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build(), REQUEST_CODE)
    } catch (e: Exception) { false }

    /**
     * "Update" on the sheet (and "Try again"): asks Play for the flexible update. Play shows its own small "Update?"
     * dialog; a yes starts the download (see [watch]), a no puts the sheet back on the offer.
     */
    fun startPlayUpdate(activity: AppCompatActivity) {
        if (_stage.value is Stage.Starting || _stage.value is Stage.Downloading) return
        val um = manager(activity)
        _stage.value = Stage.Starting
        watch(um)
        activity.lifecycleScope.launch {
            val info = playInfo(activity)
            if (info == null || !info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) { _stage.value = Stage.Failed(); return@launch }
            if (info.installStatus() == InstallStatus.DOWNLOADED) { _stage.value = Stage.Ready; return@launch }
            val answer = activity.activityResultRegistry.register(
                "wingman.update.play", ActivityResultContracts.StartIntentSenderForResult()
            ) { r ->
                // "No thanks" in Play's dialog: back to the offer (the sheet is still there).
                if (r.resultCode != android.app.Activity.RESULT_OK && _stage.value is Stage.Starting) _stage.value = Stage.Idle
            }
            val ok = try {
                um.startUpdateFlowForResult(info, answer, AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build())
            } catch (e: Exception) { false }
            if (!ok) _stage.value = Stage.Failed() else UpdaterDemo.accepted(um)
        }
    }

    /** "Restart to update": Play installs the downloaded update and reopens Wingman. */
    fun restartToUpdate(ctx: Context) {
        _stage.value = Stage.Installing
        manager(ctx).completeUpdate().addOnFailureListener { _stage.value = Stage.Failed() }
        UpdaterDemo.restarted(manager(ctx))
    }

    /** Follows Play's flexible update from the moment they say yes: progress, then ready (or failed). One listener, kept. */
    private fun watch(um: AppUpdateManager) {
        if (listening) return
        listening = true
        um.registerListener(InstallStateUpdatedListener { state ->
            when (state.installStatus()) {
                InstallStatus.PENDING -> if (_stage.value !is Stage.Downloading) _stage.value = Stage.Starting
                InstallStatus.DOWNLOADING -> {
                    val total = state.totalBytesToDownload()
                    val e = eta ?: Eta().also { eta = it }
                    _stage.value = Stage.Downloading(
                        state.bytesDownloaded(), total, e.secondsLeft(state.bytesDownloaded(), total, android.os.SystemClock.uptimeMillis())
                    )
                }
                InstallStatus.DOWNLOADED -> {
                    eta = null
                    _stage.value = Stage.Ready
                    // Downloaded in the background: if Wingman is in front, bring the sheet back to say so.
                    val a = front?.get()
                    if (a != null && UpdateSheet.current() == null && !a.isFinishing && !a.isDestroyed &&
                        a.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                    ) {
                        readyOfferedAt = System.currentTimeMillis()
                        UpdateSheet.show(a, offer ?: Offer(0, "", "", 0L, true, ""))
                    }
                }
                InstallStatus.INSTALLING -> _stage.value = Stage.Installing
                InstallStatus.FAILED -> { eta = null; _stage.value = Stage.Failed() }
                InstallStatus.CANCELED -> { eta = null; _stage.value = Stage.Idle }
                InstallStatus.INSTALLED -> { eta = null; _stage.value = Stage.Idle }
                else -> {}
            }
        })
    }

    /** After "Not now" on a failed update: nothing going on any more. */
    fun dismissFailure() { if (_stage.value is Stage.Failed) _stage.value = Stage.Idle }

    /** Time left, from the speed over the last few seconds (smoothed, so the number doesn't jump about). */
    private class Eta {
        private var lastAt = 0L
        private var lastDone = 0L
        private var speed = 0.0          // bytes a second
        private var samples = 0

        fun secondsLeft(done: Long, total: Long, nowMs: Long): Int? {
            if (lastAt == 0L) { lastAt = nowMs; lastDone = done; return null }
            val dt = nowMs - lastAt
            if (dt >= 1000) {
                val s = (done - lastDone) * 1000.0 / dt
                speed = if (samples == 0) s else speed * 0.65 + s * 0.35
                samples++; lastAt = nowMs; lastDone = done
            }
            if (samples < 2 || speed < 1.0 || total <= 0) return null
            return ((total - done) / speed).toInt().coerceAtLeast(0)
        }
    }

    /** "21.3" for a size in bytes (megabytes, one decimal). */
    fun megabytes(bytes: Long): String = String.format(java.util.Locale.US, "%.1f", bytes / 1_048_576.0)

    /** "about 20 sec left", rounded so it doesn't flicker. */
    fun timeLeft(seconds: Int): String = when {
        seconds < 8 -> "a few seconds left"
        seconds < 55 -> "about ${((seconds + 4) / 5) * 5} sec left"
        else -> "about ${(seconds + 30) / 60} min left"
    }

    private const val REQUEST_CODE = 4208

    // ------------------------------------------------------------------ sideloaded copy

    private val downloads = CoroutineScope(SupervisorJob() + Dispatchers.IO)      // app-wide: outlives the sheet
    private var download: Job? = null
    @Volatile private var call: Call? = null
    private var restored = false
    private var readyFile: File? = null

    private fun checkSideloaded(activity: AppCompatActivity, force: Boolean, fromNotification: Boolean) {
        val sp = Prefs.raw()
        val now = System.currentTimeMillis()
        val asked = force || fromNotification
        restore(activity)
        // A download is running, has stopped, or is waiting to be installed: show that, without asking the server.
        when (_stage.value) {
            is Stage.Starting, is Stage.Downloading, Stage.Checking, is Stage.Failed -> {
                if (asked) offer?.let { UpdateSheet.show(activity, it) }
                return
            }
            Stage.Ready -> {
                // Offer the install when Wingman opens, but not on every return to it.
                val later = now - sp.getLong("updateLaterAt", 0L) < LATER_WAIT_MS
                if (asked || (!later && now - readyOfferedAt >= CHECK_EVERY_MS)) {
                    readyOfferedAt = now
                    offer?.let { UpdateSheet.show(activity, it) }
                }
                return
            }
            else -> {}
        }
        // They went to switch on "Install unknown apps" and Android closed Wingman meanwhile: carry on where they were.
        val wanted = sp.getInt("updateWantCode", 0)
        if (!asked && wanted == 0) {
            if (now - sp.getLong("updateCheckedAt", 0L) < CHECK_EVERY_MS) return
            if (now - sp.getLong("updateLaterAt", 0L) < LATER_WAIT_MS) return
        }
        if (force) toast(activity, "Checking for updates…")
        activity.lifecycleScope.launch {
            val info = try { withContext(Dispatchers.IO) { fetchLatest() } } catch (e: Exception) {
                if (force) toast(activity, "Couldn't check for updates. Try again later.")
                return@launch
            }
            sp.edit().putLong("updateCheckedAt", System.currentTimeMillis()).remove("updateWantCode").apply()
            val code = info?.optInt("version_code") ?: 0
            if (info == null || code <= BuildConfig.VERSION_CODE) {
                if (force) toast(activity, "You have the newest Wingman (${BuildConfig.VERSION_NAME}, build ${BuildConfig.VERSION_CODE}).")
                return@launch
            }
            val resume = wanted == code && canInstall(activity)
            if (!asked && !resume && sp.getInt("updateSkipped", 0) == code) return@launch
            if (activity.isFinishing || activity.isDestroyed || UpdateSheet.current() != null) return@launch
            if (_stage.value !is Stage.Idle) return@launch
            val o = sideloadOffer(info)
            offer = o
            if (resume) startDownload(activity, o)
            UpdateSheet.show(activity, o)
        }
    }

    private fun sideloadOffer(info: JSONObject) = Offer(
        info.optInt("version_code"), info.optString("version_name"), info.optString("notes").trim(), info.optLong("size"),
        false, base + info.optString("url", "/wingman/apk").ifEmpty { "/wingman/apk" }, info.optString("sha256")
    )

    /** Android 8+: Wingman needs "Install unknown apps" once before it can hand its update to the installer. */
    fun canInstall(ctx: Context) = android.os.Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /**
     * "Update" on the sideloaded copy's sheet (and "Try again"): downloads the APK inside Wingman, checks it against the
     * server's SHA-256, and leaves it ready for Android's installer. Only one download at a time; it carries on when
     * the sheet is closed, for as long as Wingman is running.
     */
    @Synchronized
    fun startDownload(ctx: Context, o: Offer) {
        if (o.fromPlay) return
        when (_stage.value) {
            is Stage.Starting, is Stage.Downloading, Stage.Checking -> return
            Stage.Ready -> if (offer?.code == o.code && readyFile?.exists() == true) return
            else -> {}
        }
        val app = ctx.applicationContext
        offer = o
        _stage.value = Stage.Starting
        download = downloads.launch {
            try {
                val file = fetchApk(app.cacheDir, o)
                readyFile = file
                Prefs.raw().edit().putString("updateReady", JSONObject()
                    .put("version_code", o.code).put("version_name", o.name).put("notes", o.notes).put("size", o.size)
                    .put("sha256", o.sha256).put("url", o.url.removePrefix(base)).toString())
                    .putLong("updateReadyBytes", file.length()).apply()
                _stage.value = Stage.Ready
                withContext(Dispatchers.Main) { announceReady() }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                clearFiles(app); _stage.value = Stage.Idle
            } catch (e: Exception) {
                clearFiles(app)                                            // a bad or partial file is never kept
                _stage.value = if (call?.isCanceled() == true) Stage.Idle else Stage.Failed(explain(e))
            } finally {
                call = null
            }
        }
    }

    /** "Cancel" while downloading: stops it and throws away what has arrived. */
    fun cancelDownload() {
        call?.cancel()
        download?.cancel()
    }

    /** "Install": hands the downloaded file to Android's installer, which asks them to confirm. False if it couldn't. */
    fun install(activity: AppCompatActivity): Boolean {
        val file = readyFile?.takeIf { it.exists() } ?: run {
            // the phone cleared its cache: download again
            _stage.value = Stage.Idle
            offer?.let { startDownload(activity, it) }
            return true
        }
        return try {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", file)
            activity.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Finished with the sheet closed: if Wingman is in front, bring the sheet back to say so. */
    private fun announceReady() {
        val a = front?.get() ?: return
        if (UpdateSheet.current() != null || a.isFinishing || a.isDestroyed ||
            !a.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        readyOfferedAt = System.currentTimeMillis()
        UpdateSheet.show(a, offer ?: return)
    }

    /**
     * After Wingman was closed: a finished download is still in the cache, so it can be installed without downloading
     * again. Once that build (or a newer one) is installed, the file goes.
     */
    @Synchronized
    private fun restore(ctx: Context) {
        if (restored) return
        restored = true
        if (_stage.value !is Stage.Idle) return
        val sp = Prefs.raw()
        val saved = sp.getString("updateReady", null) ?: return
        val o = try { sideloadOffer(JSONObject(saved)) } catch (e: Exception) { null }
        val file = o?.let { apkFile(ctx.cacheDir, it) }
        if (o != null && file != null && o.code > BuildConfig.VERSION_CODE && file.exists() &&
            file.length() == sp.getLong("updateReadyBytes", -1L)
        ) { offer = o; readyFile = file; _stage.value = Stage.Ready } else clearFiles(ctx)
    }

    private fun clearFiles(ctx: Context) {
        File(ctx.cacheDir, "updates").listFiles()?.forEach { it.delete() }
        readyFile = null
        Prefs.raw().edit().remove("updateReady").remove("updateReadyBytes").apply()
    }

    private fun apkFile(cacheDir: File, o: Offer) = File(File(cacheDir, "updates"), "Wingman-${o.code}.apk")

    private suspend fun fetchApk(cacheDir: File, o: Offer): File {
        val dir = File(cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }                     // only ever one downloaded update
        Prefs.raw().edit().remove("updateReady").remove("updateReadyBytes").apply()
        val out = apkFile(cacheDir, o)
        val c = http.newCall(Request.Builder().url(o.url).build())
        call = c
        c.execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val body = r.body ?: throw java.io.IOException("empty answer")
            val total = body.contentLength().takeIf { it > 0 } ?: o.size
            val e = Eta()
            var done = 0L
            var shownAt = 0L
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val n = input.read(buf); if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - shownAt >= 120) {
                            shownAt = now
                            _stage.value = Stage.Downloading(done, total, e.secondsLeft(done, total, now))
                        }
                    }
                }
            }
            if (total > 0 && done < total) throw java.io.IOException("the download stopped early")
        }
        // The file check: the SHA-256 the server published must match what arrived.
        _stage.value = Stage.Checking
        val began = android.os.SystemClock.uptimeMillis()
        val md = MessageDigest.getInstance("SHA-256")
        out.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                kotlin.coroutines.coroutineContext.ensureActive()
                val n = input.read(buf); if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (o.sha256.isNotEmpty() && !sha.equals(o.sha256, ignoreCase = true)) throw DamagedFile()
        delay((CHECK_SHOWS_MS - (android.os.SystemClock.uptimeMillis() - began)).coerceAtLeast(0L))   // long enough to read
        return out
    }

    private class DamagedFile : java.io.IOException()

    /** Why it stopped, in words that say what to do. */
    private fun explain(e: Exception): String = when {
        e is DamagedFile -> "The file didn't arrive in one piece, so it was thrown away. Try again."
        e.message.orEmpty().contains("ENOSPC") || e.message.orEmpty().contains("No space", ignoreCase = true) ->
            "Your phone is out of space. Free up some room and try again."
        e.message.orEmpty().startsWith("HTTP ") -> "Wingman's server didn't answer properly. Try again in a minute."
        else -> "The internet dropped. Check your connection and try again."
    }

    private const val CHECK_SHOWS_MS = 900L

    private fun fetchLatest(): JSONObject? {
        http.newCall(Voxtale.versionHeaders(Request.Builder().url("$base/wingman/latest")).build()).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return JSONObject(r.body?.string().orEmpty()).also { Voxtale.noteUpdateGate(it) }
        }
    }

    // ------------------------------------------------------------------ the bubble's daily check

    /**
     * People mostly use the bubble and may never open Wingman, so the bubble's service checks once a day and, when there's
     * a newer version, posts one notification for it. Tapping it opens Wingman, which shows the update (Play's sheet or the
     * download dialog).
     */
    suspend fun checkInBackground(ctx: Context) {
        val sp = Prefs.raw()
        if (System.currentTimeMillis() - sp.getLong("updateBgCheckedAt", 0L) < BACKGROUND_EVERY_MS) return
        val code: Int = if (play(ctx)) {
            val info = playInfo(ctx) ?: return
            if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) { sp.edit().putLong("updateBgCheckedAt", System.currentTimeMillis()).apply(); return }
            info.availableVersionCode()
        } else {
            val info = try { withContext(Dispatchers.IO) { fetchLatest() } } catch (e: Exception) { return } ?: return
            info.optInt("version_code").takeIf { it > BuildConfig.VERSION_CODE && it != sp.getInt("updateSkipped", 0) } ?: run {
                sp.edit().putLong("updateBgCheckedAt", System.currentTimeMillis()).apply(); return
            }
        }
        sp.edit().putLong("updateBgCheckedAt", System.currentTimeMillis()).apply()
        if (sp.getInt("updateNotified", 0) == code) return
        val nm = androidx.core.app.NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val open = android.app.PendingIntent.getActivity(
            ctx, 7, Intent(ctx, com.wingman.app.ui.HomeActivity::class.java)
                .putExtra(EXTRA_SHOW_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val note = androidx.core.app.NotificationCompat.Builder(ctx, com.wingman.app.WingmanApp.CHANNEL_UPDATES)
            .setSmallIcon(com.wingman.app.R.drawable.ic_stat_wingman)
            .setColor(0xFFDB0A70.toInt())
            .setContentTitle("Wingman update ready")
            .setContentText("Tap to update. Your settings stay as they are.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(NOTIFICATION_ID, note)
            sp.edit().putInt("updateNotified", code).apply()
        } catch (_: SecurityException) {
        }
    }

    // ---------------------------------------------------------------- for the keyboard's strip

    private const val KEYBOARD_EVERY_MS = 6 * 3_600_000L     // the keyboard's check: at most every 6 hours

    /** What the keyboard shows in its empty strip: "required" (Wingman must be updated: the server says this build is too
     *  old, or Play marks the update as required), "available" (an optional update is on Play or the website), or "".
     *  Answers from what is saved, and refreshes that in the background when it is older than 6 hours. */
    fun keyboardState(ctx: Context, scope: kotlinx.coroutines.CoroutineScope): String {
        // an update already on its way (the keyboard shares Wingman's process, so this is live): say so, then "Restart"
        when (_stage.value) {
            is Stage.Ready -> return "ready"
            is Stage.Starting, is Stage.Downloading, is Stage.Installing -> return "downloading"
            else -> {}
        }
        val sp = Prefs.raw()
        if (sp.getBoolean("kbUpdateReady", false) && sp.getInt("kbUpdateCode", 0) > BuildConfig.VERSION_CODE) return "ready"
        if (Prefs.updateRequired) return "required"
        if (System.currentTimeMillis() - sp.getLong("kbUpdateCheckedAt", 0L) > KEYBOARD_EVERY_MS)
            scope.launch { runCatching { refreshForKeyboard(ctx) } }
        if (sp.getInt("kbUpdateCode", 0) <= BuildConfig.VERSION_CODE) return ""
        return if (sp.getInt("kbUpdatePriority", 0) >= IMMEDIATE_PRIORITY) "required" else "available"
    }

    private suspend fun refreshForKeyboard(ctx: Context) {
        val sp = Prefs.raw()
        sp.edit().putLong("kbUpdateCheckedAt", System.currentTimeMillis()).apply()
        if (play(ctx)) {
            val info = playInfo(ctx) ?: return
            val on = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE ||
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
            sp.edit().putInt("kbUpdateCode", if (on) info.availableVersionCode() else 0)
                .putInt("kbUpdatePriority", if (on) info.updatePriority() else 0)
                .putBoolean("kbUpdateReady", info.installStatus() == InstallStatus.DOWNLOADED).apply()
        } else {
            val info = withContext(Dispatchers.IO) { fetchLatest() } ?: return
            val code = info.optInt("version_code")
            sp.edit().putInt("kbUpdateCode", if (code > BuildConfig.VERSION_CODE) code else 0).putInt("kbUpdatePriority", 0).apply()
        }
    }

    /**
     * The keyboard's update pill, run from a see-through screen over the chat (ui/QuickActivity), so nobody has to open
     * the app. A required update: Play's own full-screen update, which installs and reopens. An optional one: Play's small
     * "Update?" dialog; a yes downloads in the background and the keyboard then says "Restart" ([finishFromKeyboard]).
     * The website copy can't be updated from here (Android's installer needs the app): [done] gets false, open the app.
     */
    fun startFromKeyboard(activity: AppCompatActivity, done: (handled: Boolean) -> Unit) {
        if (!play(activity)) { done(false); return }
        val um = manager(activity)
        watch(um)
        activity.lifecycleScope.launch {
            val info = playInfo(activity)
            if (info == null) { toast(activity, "Couldn't reach Google Play. Try again later."); done(true); return@launch }
            when {
                info.installStatus() == InstallStatus.DOWNLOADED -> { finishFromKeyboard(activity); done(true) }
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS ||
                    (info.updatePriority() >= IMMEDIATE_PRIORITY && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) ||
                    (Prefs.updateRequired && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) ->
                    if (!startImmediate(um, activity, info)) { openStorePage(activity); done(true) }    // Play's screen answers the activity
                info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE && info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> {
                    _stage.value = Stage.Starting
                    val answer = activity.activityResultRegistry.register(
                        "wingman.update.keyboard", ActivityResultContracts.StartIntentSenderForResult()
                    ) { r ->
                        if (r.resultCode == android.app.Activity.RESULT_OK)
                            toast(activity, "Updating in the background. The keyboard will say when it's ready.")
                        else if (_stage.value is Stage.Starting) _stage.value = Stage.Idle
                        done(true)
                    }
                    val ok = try { um.startUpdateFlowForResult(info, answer, AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build()) }
                             catch (e: Exception) { false }
                    if (!ok) { _stage.value = Stage.Idle; openStorePage(activity); done(true) }
                    else if (um is com.google.android.play.core.appupdate.testing.FakeAppUpdateManager) {
                        // the debug rehearsal: no Play dialog comes back, so it says yes and downloads here
                        UpdaterDemo.accepted(um); answer.unregister(); done(true)
                    }
                }
                else -> { openStorePage(activity); done(true) }
            }
        }
    }

    /** "Restart" in the keyboard: Play installs the downloaded update. Wingman (and its keyboard) restart in a moment. */
    fun finishFromKeyboard(ctx: Context) {
        Prefs.raw().edit().putBoolean("kbUpdateReady", false).apply()
        restartToUpdate(ctx)
    }

    // ---------------------------------------------------------------- "Keep in background": the progress as a notification

    private const val PROGRESS_ID = 4102
    private var following: kotlinx.coroutines.Job? = null

    /** "Keep in background" on the update sheet: asks once for the notification permission (Android 13+) and then shows
     *  the download's progress in a notification, "ready" when it is in (a tap opens the update), or that it stopped. */
    fun keepInBackground(activity: AppCompatActivity) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
                activity, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            androidx.core.app.ActivityCompat.requestPermissions(activity, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 41)
        val ctx = activity.applicationContext
        following?.cancel()
        following = downloads.launch {
            var lastPct = -1
            var lastAt = 0L
            _stage.collect { st ->
                val nm = androidx.core.app.NotificationManagerCompat.from(ctx)
                if (!nm.areNotificationsEnabled()) return@collect      // they said no: nothing to show, the download goes on
                val b = androidx.core.app.NotificationCompat.Builder(ctx, com.wingman.app.WingmanApp.CHANNEL_UPDATES)
                    .setSmallIcon(com.wingman.app.R.drawable.ic_stat_wingman)
                    .setColor(0xFFDB0A70.toInt())
                    .setOnlyAlertOnce(true)
                    .setSilent(true)
                    .setContentIntent(android.app.PendingIntent.getActivity(ctx, 8,
                        Intent(ctx, com.wingman.app.ui.HomeActivity::class.java).putExtra(EXTRA_SHOW_UPDATE, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE))
                val note = when (st) {
                    is Stage.Starting -> b.setContentTitle("Updating Wingman").setContentText("Starting the download…")
                        .setProgress(0, 0, true).setOngoing(true)
                    is Stage.Downloading -> {
                        val pct = if (st.total > 0) (st.done * 100 / st.total).toInt() else -1
                        val now = android.os.SystemClock.uptimeMillis()
                        if (pct == lastPct || (now - lastAt < 700 && pct in 1..99)) return@collect   // no more than ~1 a second
                        lastPct = pct; lastAt = now
                        val left = st.secondsLeft?.let { if (it >= 60) " · about ${(it + 59) / 60} min left" else " · ${it}s left" } ?: ""
                        b.setContentTitle("Updating Wingman")
                            .setContentText(if (pct >= 0) "$pct%$left" else "Downloading…")
                            .setProgress(100, pct.coerceAtLeast(0), pct < 0).setOngoing(true)
                    }
                    Stage.Checking -> b.setContentTitle("Updating Wingman").setContentText("Checking the download…")
                        .setProgress(0, 0, true).setOngoing(true)
                    Stage.Ready -> b.setContentTitle("Wingman update ready").setContentText("Tap to finish updating.")
                        .setAutoCancel(true).setSilent(false)
                    is Stage.Failed -> b.setContentTitle("Wingman update stopped")
                        .setContentText(st.message.ifBlank { "Tap to try again." }).setAutoCancel(true)
                    Stage.Installing, Stage.Idle -> { nm.cancel(PROGRESS_ID); return@collect }
                }
                try { nm.notify(PROGRESS_ID, note.build()) } catch (_: SecurityException) { }
                if (st == Stage.Ready || st is Stage.Failed) following?.cancel()
            }
        }
    }

    private fun toast(ctx: Context, m: String) = Toast.makeText(ctx, m, Toast.LENGTH_LONG).show()
}
