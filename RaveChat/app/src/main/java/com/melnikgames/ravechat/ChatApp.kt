package com.melnikgames.ravechat

import android.app.Application
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

class ChatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val factory = (if (BuildConfig.DEBUG) debugFactory() else null) ?: PlayIntegrityAppCheckProviderFactory.getInstance()
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(factory)
    }

    /** Debug-провайдер есть только в debug-сборке, поэтому берём его через рефлексию. */
    private fun debugFactory(): AppCheckProviderFactory? = try {
        Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
            .getMethod("getInstance").invoke(null) as AppCheckProviderFactory
    } catch (e: Throwable) {
        null
    }
}
