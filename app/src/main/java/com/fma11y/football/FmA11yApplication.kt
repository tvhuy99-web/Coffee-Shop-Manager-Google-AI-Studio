package com.fma11y.football

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.fma11y.football.data.AppLogger

class FmA11yApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.init(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (!AppLogger.isEnabled()) return
                val extrasSummary = activity.intent?.extras?.keySet()?.sorted()?.joinToString(",") ?: ""
                val restored = savedInstanceState != null
                val detail = if (extrasSummary.isNotEmpty()) "restored=$restored extras=[$extrasSummary]" else "restored=$restored"
                AppLogger.screen("CREATE", activity.javaClass.simpleName, detail)
            }

            override fun onActivityStarted(activity: Activity) {
                if (activity !is com.fma11y.football.ui.BaseScreenActivity) {
                    activity.findViewById<android.view.View>(android.R.id.content)?.let { content ->
                        com.fma11y.football.a11y.TalkBackHelpers.applyEdgeToEdgeInsets(content)
                    }
                }
            }

            override fun onActivityResumed(activity: Activity) {
                if (!AppLogger.isEnabled()) return
                AppLogger.screen("RESUME", activity.javaClass.simpleName)
            }

            override fun onActivityPaused(activity: Activity) {
                if (!AppLogger.isEnabled()) return
                AppLogger.screen("PAUSE", activity.javaClass.simpleName)
            }

            override fun onActivityStopped(activity: Activity) {
                if (AppLogger.isEnabled()) {
                    AppLogger.flushToDisk(syncDisk = false)
                }
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

            override fun onActivityDestroyed(activity: Activity) {
                if (!AppLogger.isEnabled()) return
                AppLogger.screen("DESTROY", activity.javaClass.simpleName, "finishing=${activity.isFinishing}")
                if (activity.isFinishing) {
                    AppLogger.flushToDisk(syncDisk = false)
                }
            }
        })
    }
}
