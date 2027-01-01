package com.fma11y.football

import android.app.Application
import com.fma11y.football.data.AppLogger

class FmA11yApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.init(this)
    }
}
