package com.aim.core.storage

import android.content.Context
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The AAR does not publish a separate Storage Path Provider class. AIMConfig.dataDir is the
 * public storage entry point; the Go SDK appends aim/accounts/<LocalAccountID>/... internally.
 * Business modules must call this provider and never concatenate storage paths themselves.
 */
@Singleton
class AimSdkStorageConfig @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun dataDir(): String = context.filesDir.absolutePath
}

@Singleton
class DeviceIdProvider @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("aim_device_identity", Context.MODE_PRIVATE)
    private val cached: String by lazy {
        prefs.getString("device_id_hash", null) ?: stableDeviceId(context).also {
            prefs.edit().putString("device_id_hash", it).apply()
        }
    }

    fun deviceId(): String = cached

    private fun stableDeviceId(context: Context): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val seed = if (androidId.isNotBlank() && androidId != "9774d56d682e549c") androidId else UUID.randomUUID().toString()
        return UUID.nameUUIDFromBytes(("aim-android-device:" + seed).toByteArray()).toString()
    }
}