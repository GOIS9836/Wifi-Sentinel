package com.example

import android.app.Application
import com.example.service.SimGuardManager
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

class SentinelApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SimGuardManager.init(this)
        SimGuardManager.startBackgroundMonitoring(this)

        if (FirebaseApp.getApps(this).isEmpty()) return

        val providerFactory = if (BuildConfig.DEBUG) {
            DebugAppCheckProviderFactory.getInstance()
        } else {
            PlayIntegrityAppCheckProviderFactory.getInstance()
        }
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(providerFactory)
    }
}
