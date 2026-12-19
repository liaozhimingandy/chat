package com.aim.feature.profile

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

@Composable
fun PermissionSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val resumedTick = rememberResumedTick()
    var localTick by remember { mutableIntStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        localTick++
    }
    val items = remember {
        buildList {
            add(PermissionRowData("摄像头", "扫码、视频通话与拍照发送", Manifest.permission.CAMERA, Icons.Rounded.CameraAlt))
            add(PermissionRowData("麦克风", "语音消息、语音通话与视频通话", Manifest.permission.RECORD_AUDIO, Icons.Rounded.Mic))
            notificationPermission()?.let {
                add(PermissionRowData("通知", "接收新消息与来电提醒", it, Icons.Rounded.Notifications))
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "权限管理", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AimSettingsGroup(
                title = "应用权限",
                items = items.map { item ->
                    val granted = remember(resumedTick, localTick, item.permission) {
                        isPermissionGranted(context, item.permission)
                    }
                    AimSettingItem(
                        icon = item.icon,
                        title = item.title,
                        value = if (granted) "已允许" else "未允许",
                        valueColor = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        onClick = { permissionLauncher.launch(item.permission) },
                    )
                },
                modifier = Modifier.padding(bottom = 18.dp),
            )
            AimPrimaryButton(
                text = "打开系统设置",
                onClick = { openAppSystemSettings(context) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private data class PermissionRowData(
    val title: String,
    val description: String,
    val permission: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)