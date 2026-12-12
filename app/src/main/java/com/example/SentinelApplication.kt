package com.example

import android.app.Application
import com.example.service.SimGuardManager

class SentinelApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SimGuardManager.init(this)
        SimGuardManager.startBackgroundMonitoring(this)
    }
}
