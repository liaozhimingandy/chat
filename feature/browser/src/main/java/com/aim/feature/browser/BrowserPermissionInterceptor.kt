package com.aim.feature.browser

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.webkit.WebChromeClient
import android.widget.Toast
import com.just.agentweb.PermissionInterceptor

/**
 * 网页请求原生权限（摄像头 / 麦克风 / 定位等）的统一闸门。
 *
 * 这是通讯软件：网页不允许任意启用麦克风、摄像头，也不允许拿到定位。
 * 除「无权限时不拦截、但也不授权」这一条外，一切网页发起的权限请求都直接拒绝，
 * 并且明确提示用户，而不是静默失败。
 *
 * 返回 true 表示拦截（AgentWeb 不会继续走系统运行时权限流程）。
 */
class BrowserPermissionInterceptor(
    private val activity: Activity,
) : PermissionInterceptor {

    override fun intercept(url: String, permissions: Array<out String>, action: String): Boolean {
        // AgentWeb 用空数组 + 非空 action 表示一次「权限检查」，这类调用不拦，交给它的回调链
        if (permissions.isEmpty()) return false

        // 已经授予的权限不用拦，避免影响网页正常功能（例如页面自身已经拿到的定位）
        val allGranted = permissions.all { permission ->
            activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) return false

        val sensitive = permissions.any {
            it == Manifest.permission.RECORD_AUDIO ||
                it == Manifest.permission.CAMERA ||
                it == Manifest.permission.ACCESS_FINE_LOCATION ||
                it == Manifest.permission.ACCESS_COARSE_LOCATION
        }
        val message = when {
            sensitive && permissions.any { it == Manifest.permission.CAMERA || it == Manifest.permission.RECORD_AUDIO } ->
                "网页不能使用麦克风或摄像头"
            sensitive -> "网页不能获取你的位置"
            else -> "网页不能使用该权限"
        }
        runCatching { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show() }
        return true
    }
}
