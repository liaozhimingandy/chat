package com.aim.core.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aim.core.design.theme.AimShapes

/** 聊天背景预设：0 = 跟随主题，1-5 为浅/深色自适配的预设底。 */
val AIM_CHAT_BACKGROUND_PRESETS = listOf("默认", "米色", "青绿", "雾蓝", "暖粉", "浅灰")

@Composable
fun aimChatBackgroundColor(index: Int): Color {
    val dark = isSystemInDarkTheme()
    return when (index) {
        1 -> if (dark) Color(0xFF2C2822) else Color(0xFFF3EFE6)
        2 -> if (dark) Color(0xFF22302A) else Color(0xFFE8F1EA)
        3 -> if (dark) Color(0xFF1F2A33) else Color(0xFFE7EEF7)
        4 -> if (dark) Color(0xFF302726) else Color(0xFFF4ECE9)
        5 -> if (dark) Color(0xFF151516) else Color(0xFFDCDCDC)
        else -> MaterialTheme.colorScheme.background
    }
}

/**
 * 聊天背景选择弹窗：会话级与全局默认共用同一套预设，保证两处观感一致。
 */
@Composable
fun AimChatBackgroundDialog(
    current: Int,
    title: String = "选择聊天背景",
    description: String = "背景仅在本机生效，不影响对方界面。",
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    (0..3).forEach { index -> BackgroundSwatch(index, index == current, onPick) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    (4..5).forEach { index -> BackgroundSwatch(index, index == current, onPick) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        shape = AimShapes.lg,
    )
}

@Composable
private fun BackgroundSwatch(index: Int, selected: Boolean, onPick: (Int) -> Unit) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(aimChatBackgroundColor(if (index == 0) 0 else index))
            .clickable { onPick(index) },
        contentAlignment = Alignment.Center,
    ) {
        if (index == 0) {
            Text("默认", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(3.dp))
            }
        }
        Spacer(Modifier.height(0.dp))
    }
}
