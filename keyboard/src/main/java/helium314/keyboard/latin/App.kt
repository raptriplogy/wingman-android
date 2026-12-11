// SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
package helium314.keyboard.latin

import android.app.Application
import android.content.Context
import android.os.Build
import helium314.keyboard.keyboard.emoji.SupportedEmojis
import helium314.keyboard.latin.define.DebugFlags
import helium314.keyboard.latin.dictionary.ExpandableDictionaryUtils
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.FoldableUtils
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.upgradeToolbarPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** HeliBoard's start-up. In Wingman the app's own Application (WingmanApp) calls [App.init]; this class stays for reference. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        init(this)
    }

    companion object {
        // used so JniUtils can access application once
        private var app: Application? = null
        fun getApp(): Application? {
            val application = app
            app = null
            return application
        }

        fun init(application: Application) {
        app = application
        val ctx: Context = application
        DebugFlags.init(ctx) // needed by several other inits, so do it first

        val scope = CoroutineScope(Dispatchers.Default)
        // other inits can be in parallel, except what depends on SubtypeSettings
        val jobs = listOf(
            scope.launch {
                SubtypeSettings.init(ctx)
                RichInputMethodManager.init(ctx)
                checkVersionUpgrade(ctx)
                helium314.keyboard.wingman.WingmanLanguages.setUpOnce(ctx)    // the languages of the phone's country, first time only
            },
            scope.launch { FoldableUtils.init(ctx) },
            scope.launch { Settings.init(ctx) },
            // upgrade toolbar on every debug apk start because we may work on adding a new toolbar key
            scope.launch { if (helium314.keyboard.wingman.WingmanBuild.DEV) upgradeToolbarPrefs(ctx.prefs()) },
            scope.launch { transferOldPinnedClips(ctx) }, // todo: remove in a few months, maybe end 2026
            scope.launch { Defaults.initDynamicDefaults(ctx) }
        )
        runBlocking { jobs.joinAll() } // word should be finished before anything else is started

        scope.launch { // do some uncritical work in background for faster startup
            SupportedEmojis.load(application)
            ExpandableDictionaryUtils.initUpToDateDicts(application)
            LayoutUtilsCustom.removeMissingLayouts(application)
            val packageInfo = application.packageManager.getPackageInfo(application.packageName, 0)
            @Suppress("DEPRECATION")
            Log.i(
                "startup", "Starting ${application.applicationInfo.processName} version ${packageInfo.versionName} (${
                    packageInfo.versionCode
                }) on Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
            )
        }
    }
    }
}
