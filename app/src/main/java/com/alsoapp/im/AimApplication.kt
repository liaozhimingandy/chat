package com.alsoapp.im

import android.app.Application
import java.io.File
import com.aim.core.common.AimAppState
import com.aim.core.common.AimSoundPlayer
import com.aim.core.common.AimVoicePlayer
import com.aim.core.common.GroupRemarkStore
import com.aim.core.common.NetworkStatus
import com.aim.core.notification.NotificationCoordinator
import com.aim.core.navigation.LinkRouter
import com.aim.core.rtc.CallRepository
import com.aim.core.sdk.AimSdkManager
import com.aim.feature.browser.BrowserActivity
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class AimApplication : Application() {
    @Inject lateinit var notificationCoordinator: NotificationCoordinator
    @Inject lateinit var callRepository: CallRepository
    @Inject lateinit var sdk: AimSdkManager

    override fun onCreate() {
        super.onCreate()
        AimSoundPlayer.init(this)
        AimVoicePlayer.init(this)
        AimAppState.attach(this)
        // 群备注只存本机、按当前登录账号隔离
        GroupRemarkStore.init(this) { sdk.currentUserID() }
        // 网络可用性监听：消息页据此展示「当前网络不可用」横幅
        NetworkStatus.bind(this)
        // 全 App 唯一的链接入口：普通 http/https 一律在 AIM 内置浏览器打开
        LinkRouter.installBrowser { context, url -> BrowserActivity.start(context, url) }
        // A fresh process cannot have an in-flight message upload; any staging files under these
        // folders are leftovers from a killed process. Persisted outbox metadata lives separately.
        Thread {
            runCatching {
                listOf("aim_outbox", "aim_upload").forEach { folder ->
                    File(cacheDir, folder).listFiles()?.forEach { runCatching { it.deleteRecursively() } }
                }
            }
        }.start()
        // Eagerly instantiate local-event notification coordinator and call state machine.
    }
}