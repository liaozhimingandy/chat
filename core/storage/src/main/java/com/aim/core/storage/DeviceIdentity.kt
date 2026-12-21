package com.aim.core.storage

import android.content.Context
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 稳定设备身份。
 *
 * 设备 ID 必须在首次安装后生成一次并长期复用（服务端 devices.device_id 全局唯一），
 * 不允许每次登录随机生成——否则设备列表会不断膨胀，撤销设备也失去意义。
 *
 * 存储放在 Keystore 加密的 SharedPreferences 里：设备 ID 本身不是凭证，但它与
 * Refresh Token 一起构成「哪个会话属于哪台设备」的判断依据，不应被其他应用读取。
 */
@Singleton
class DeviceIdentity @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "aim_device_identity",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse {
        // Keystore 不可用时退化为普通存储：设备 ID 仍是稳定值，只是不再加密。
        context.getSharedPreferences("aim_device_identity_fallback", Context.MODE_PRIVATE)
    }

    /** 稳定设备 ID：8~128 位，只含字母数字与 - _ .（服务端要求）。 */
    @Synchronized
    fun deviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, "").orEmpty()
        if (existing.isNotBlank()) return existing
        val generated = "android-" + UUID.randomUUID().toString().replace("-", "")
        prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
        return generated
    }

    fun deviceName(): String {
        val model = Build.MODEL.orEmpty().trim()
        val brand = Build.BRAND.orEmpty().trim()
        return when {
            model.isBlank() -> "Android 设备"
            brand.isBlank() || model.startsWith(brand, ignoreCase = true) -> model
            else -> "$brand $model"
        }
    }

    fun deviceType(): String = "android"

    fun platform(): String = "android"

    fun osVersion(): String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    /**
     * 设备描述，直接作为 /auth/logto/exchange、/auth/qr/create 的请求体。
     * app_version 由调用方传入（BuildConfig 版本号在不同模块可见性不同）。
     */
    fun describe(appVersion: String): Map<String, String> = mapOf(
        "device_id" to deviceId(),
        "device_type" to deviceType(),
        "device_name" to deviceName(),
        "platform" to platform(),
        "os_version" to osVersion(),
        "app_version" to appVersion,
    )

    private companion object {
        const val KEY_DEVICE_ID = "device_id"
    }
}
