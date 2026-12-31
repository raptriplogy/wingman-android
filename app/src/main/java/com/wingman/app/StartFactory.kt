package com.wingman.app

import android.annotation.SuppressLint
import android.content.Intent
import androidx.annotation.RequiresApi
import androidx.core.app.CoreComponentFactory

/** Makes sure [WingmanApp.start] ran before any screen, service or receiver of the app is made: Android can start one just
 *  after the first unlock, before it says the phone is unlocked. Android 9 and newer; older ones wait for that message. */
@RequiresApi(28)
@SuppressLint("RestrictedApi")
class StartFactory : CoreComponentFactory() {
    override fun instantiateActivity(cl: ClassLoader, className: String, intent: Intent?) =
        ready { super.instantiateActivity(cl, className, intent) }
    override fun instantiateService(cl: ClassLoader, className: String, intent: Intent?) =
        ready { super.instantiateService(cl, className, intent) }
    override fun instantiateReceiver(cl: ClassLoader, className: String, intent: Intent?) =
        ready { super.instantiateReceiver(cl, className, intent) }

    private inline fun <T> ready(make: () -> T): T { WingmanApp.app?.start(); return make() }
}
