package com.aim.android

import android.app.Application
import com.aim.core.notification.NotificationCoordinator
import com.aim.core.rtc.CallRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class AimApplication : Application() {
    @Inject lateinit var notificationCoordinator: NotificationCoordinator
    @Inject lateinit var callRepository: CallRepository

    override fun onCreate() {
        super.onCreate()
        // Field injection above eagerly instantiates NotificationCoordinator (local event notifications)
        // and CallRepository (incoming/active call tracking) for the lifetime of the process.
    }
}