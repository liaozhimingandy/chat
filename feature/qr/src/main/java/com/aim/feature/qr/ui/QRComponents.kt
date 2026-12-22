package com.aim.feature.qr.ui

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimSecondaryButton
import com.aim.core.design.components.AimSettingsRow
import com.aim.feature.qr.util.QRCodeGenerator
import com.aim.feature.qr.util.QRShareUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun rememberQrBitmap(content: String?): Bitmap? {
    return remember(content) {
        if (content.isNullOrBlank()) null
        else runCatching { QRCodeGenerator.generate(content, QRCodeGenerator.DEFAULT_SIZE_PX) }.getOrNull()
    }
}

/**
 * 二维码展示卡片：始终白底黑码，在深色/浅色主题下都保持足够对比度，方便直接扫码。
 */
@Composable
fun QrCodeCard(
    bitmap: Bitmap?,
    description: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        shadowElevation = 2.dp,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = description,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).padding(10.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.Icon(
                        Icons.Rounded.QrCode2,
                        contentDescription = null,
                        tint = Color(0xFF444444),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "二维码生成失败",
                        color = Color(0xFF444444),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
fun QrMessageBanners(
    error: String?,
    notice: String?,
    onDismissError: () -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (error.isNullOrBlank() && notice.isNullOrBlank()) return
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!error.isNullOrBlank()) {
            AimInfoBanner(
                text = error,
                tone = AimBannerTone.ERROR,
                actionLabel = "知道了",
                onAction = onDismissError,
            )
        }
        if (!notice.isNullOrBlank()) {
            AimInfoBanner(
                text = notice,
                tone = AimBannerTone.SUCCESS,
                actionLabel = "关闭",
                onAction = onDismissNotice,
            )
        }
    }
}

/**
 * 保存/分享按钮。点击「分享」弹出底部菜单，可选择分享二维码图片或邀请链接。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrActionButtons(
    bitmap: Bitmap?,
    inviteUrl: String,
    imageFileName: String,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    shareImageChooserTitle: String = "分享二维码",
    shareLinkChooserTitle: String = "分享邀请链接",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showShareSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val doSave: () -> Unit = {
        val bmp = bitmap
        if (bmp == null) {
            onMessage("二维码尚未生成，请稍后再试")
        } else {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    QRShareUtils.saveToGallery(context, bmp, imageFileName)
                }
                result.onSuccess { onMessage("已保存到相册") }
                    .onFailure { onMessage(it.message?.ifBlank { "保存失败，请稍后重试" } ?: "保存失败，请稍后重试") }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            doSave()
        } else {
            onMessage("未授予存储权限，无法保存到相册")
        }
    }

    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AimSecondaryButton(
            text = "保存到相册",
            onClick = {
                if (QRShareUtils.needsLegacyStoragePermission() && !QRShareUtils.hasLegacyStoragePermission(context)) {
                    permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    doSave()
                }
            },
            modifier = Modifier.weight(1f),
            enabled = bitmap != null && inviteUrl.isNotBlank(),
            icon = Icons.Rounded.Download,
        )
        AimSecondaryButton(
            text = "分享",
            onClick = { showShareSheet = true },
            modifier = Modifier.weight(1f),
            enabled = bitmap != null && inviteUrl.isNotBlank(),
            icon = Icons.Rounded.Share,
        )
    }

    if (showShareSheet) {
        ModalBottomSheet(
            onDismissRequest = { showShareSheet = false },
            sheetState = sheetState,
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    text = "分享二维码",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                AimSettingsRow(
                    icon = Icons.Rounded.QrCode2,
                    title = "分享二维码图片",
                    subtitle = "以图片形式发送给好友",
                    onClick = {
                        showShareSheet = false
                        val bmp = bitmap
                        if (bmp == null) {
                            onMessage("二维码尚未生成，请稍后再试")
                        } else {
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    QRShareUtils.shareImage(context, bmp, imageFileName, shareImageChooserTitle)
                                }
                                result.onFailure { onMessage(it.message?.ifBlank { "分享失败" } ?: "分享失败") }
                            }
                        }
                    },
                )
                AimSettingsRow(
                    icon = Icons.Rounded.Link,
                    title = "分享邀请链接",
                    subtitle = "复制或发送邀请链接",
                    onClick = {
                        showShareSheet = false
                        QRShareUtils.shareLink(context, inviteUrl, shareLinkChooserTitle)
                            .onFailure { onMessage(it.message?.ifBlank { "分享失败" } ?: "分享失败") }
                    },
                )
            }
        }
    }
}