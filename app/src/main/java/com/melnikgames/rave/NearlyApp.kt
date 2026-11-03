package com.melnikgames.rave
import android.app.Application
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

class NearlyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Fb.track(this)
        NewYearTheme.preload(this)
        HalloweenTheme.preload(this)
        ActiveSession.start(this)
        val factory = (if (BuildConfig.DEBUG) debugFactory() else null) ?: PlayIntegrityAppCheckProviderFactory.getInstance()
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(factory)
    }

    /** Debug-провайдер подключён только в debug-сборке (зависимость debugImplementation), поэтому берём его через рефлексию. */
    private fun debugFactory(): AppCheckProviderFactory? = try {
        Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
            .getMethod("getInstance").invoke(null) as AppCheckProviderFactory
    } catch (e: Throwable) {
        null
    }
}
