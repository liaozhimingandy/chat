package com.alsoapp.aim

import android.app.Application
import java.io.File
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.aim.core.common.AimAppState
import com.aim.core.common.AimSoundPlayer
import com.aim.core.common.AimTls
import com.aim.core.common.AimVoicePlayer
import com.aim.core.common.GroupRemarkStore
import com.aim.core.common.NetworkStatus
import com.aim.core.notification.NotificationCoordinator
import com.aim.core.navigation.LinkRouter
import com.aim.core.rtc.CallRepository
import com.aim.core.sdk.AimSdkManager
import com.aim.feature.browser.BrowserActivity
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class AimApplication : Application(), ImageLoaderFactory {
    @Inject lateinit var notificationCoordinator: NotificationCoordinator
    @Inject lateinit var callRepository: CallRepository
    @Inject lateinit var sdk: AimSdkManager

    /** 进程级后台作用域：只用于启动期预热，不承载业务状态。 */
    private val appScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default,
    )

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
        // 预热 SDK 客户端：冷启动（尤其无网络时 Go 侧初始化较慢）里，建客户端与恢复登录并行，
        // 首屏不用干等；创建本身不发网络请求，失败也不影响随后 bootstrap 的正常重试。
        appScope.launch { runCatching { sdk.ensureClient() } }
    }

    /**
     * 全局 Coil 图片加载同样信任 App 内置根证书，保证私有 CA 下的 HTTPS 头像/媒体可正常显示。
     * 同时注册动态图解码器：表情包里的 GIF / 动态 WebP 必须按原始动画播放，而不是只显示第一帧。
     */
    override fun newImageLoader(): ImageLoader {
        val material = AimTls.material(this)
        val animatedDecoders = if (android.os.Build.VERSION.SDK_INT >= 28) {
            coil.decode.ImageDecoderDecoder.Factory()
        } else {
            coil.decode.GifDecoder.Factory()
        }
        return ImageLoader.Builder(this)
            .components { add(animatedDecoders) }
            .okHttpClient {
                okhttp3.OkHttpClient.Builder()
                    .sslSocketFactory(material.socketFactory, material.trustManager)
                    .build()
            }
            .build()
    }
}