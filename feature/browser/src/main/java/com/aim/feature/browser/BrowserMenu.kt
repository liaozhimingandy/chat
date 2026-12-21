package com.aim.feature.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.aim.core.design.components.AimDivider
import com.aim.core.design.theme.AimShapes

/**
 * 浏览器「更多」菜单：只放浏览网页真正需要的动作，
 * 不做地址栏、标签页、书签这类完整浏览器的功能。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenu(
    canGoBack: Boolean,
    canGoForward: Boolean,
    onDismiss: () -> Unit,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onReload: () -> Unit,
    onCopyLink: () -> Unit,
    onShareLink: () -> Unit,
    onOpenInSystemBrowser: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AimShapes.xl,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp)) {
            MenuRow("刷新网页", Icons.Rounded.Refresh, enabled = true) { onDismiss(); onReload() }
            AimDivider(Modifier.padding(horizontal = 16.dp))
            MenuRow("复制链接", Icons.Rounded.ContentCopy, enabled = true) { onDismiss(); onCopyLink() }
            AimDivider(Modifier.padding(horizontal = 16.dp))
            MenuRow("分享链接", Icons.Rounded.Share, enabled = true) { onDismiss(); onShareLink() }
            AimDivider(Modifier.padding(horizontal = 16.dp))
            MenuRow("使用系统浏览器打开", Icons.Rounded.OpenInBrowser, enabled = true) {
                onDismiss()
                onOpenInSystemBrowser()
            }
            AimDivider(Modifier.padding(horizontal = 16.dp))
            // 前进/后退不可用时置灰，而不是隐藏，避免菜单高度跳动
            MenuRow("后退", Icons.AutoMirrored.Rounded.ArrowBack, enabled = canGoBack) { onDismiss(); onGoBack() }
            AimDivider(Modifier.padding(horizontal = 16.dp))
            MenuRow("前进", Icons.AutoMirrored.Rounded.ArrowForward, enabled = canGoForward) { onDismiss(); onGoForward() }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MenuRow(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}
