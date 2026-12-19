package com.aim.core.common

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.atomic.AtomicInteger

/**
 * Process-wide UI visibility and active-chat tracking used by notification and RTC layers.
 * Kept free of AndroidX lifecycle-process dependency so every module can observe it.
 */
object AimAppState {
    @Volatile
    var appInForeground: Boolean = false
        private set

    /** Conversation currently visible to the user, if any. */
    @Volatile
    var currentConversationID: String? = null

    private val startedActivities = AtomicInteger(0)

    @Volatile
    private var attached = false

    fun attach(application: Application) {
        if (attached) return
        attached = true
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) {
                appInForeground = startedActivities.incrementAndGet() > 0
            }

            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) {
                val remaining = startedActivities.decrementAndGet().coerceAtLeast(0)
                if (remaining == 0) startedActivities.set(0)
                appInForeground = remaining > 0
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}