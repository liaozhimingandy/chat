package com.aim.core.common

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 设备网络可用性（微信式「当前网络不可用」提示的数据源）。
 *
 * 只回答“这台手机当前有没有可用网络”，不关心 SDK 的登录/连接状态：
 * 断网时 SDK 会自己进入重连流程，界面只需要根据这里的结果展示/收起横幅。
 * 判定同时要求 NET_CAPABILITY_INTERNET 与 NET_CAPABILITY_VALIDATED，
 * 避免连上了 Wi-Fi 但需要网页认证、或飞行模式切换过程中误报“有网”。
 */
object NetworkStatus {

    private val _online = MutableStateFlow(true)

    /** true = 有可用网络；false = 无网络（飞行模式、断网、Wi-Fi 无外网）。 */
    val online: StateFlow<Boolean> = _online.asStateFlow()

    @Volatile
    private var bound = false

    fun bind(context: Context) {
        if (bound) return
        bound = true
        val app = context.applicationContext
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        _online.value = currentlyOnline(cm)
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _online.value = true
                }

                override fun onLost(network: Network) {
                    _online.value = currentlyOnline(cm)
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    _online.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                }
            })
        }
    }

    private fun currentlyOnline(cm: ConnectivityManager): Boolean {
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull() ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
