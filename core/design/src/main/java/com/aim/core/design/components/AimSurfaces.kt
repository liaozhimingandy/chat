package com.aim.core.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 白色内容区域容器。
 *
 * 页面根背景统一是 [com.aim.core.design.theme.AimColor.PageBackground]（浅灰），
 * 列表 / 分组 / 表单这类"内容区"放在这层白色 Surface 上，形成 M3 的 Surface 层级，
 * 而不是给每一行单独套卡片。
 */
@Composable
fun AimListSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        content = content,
    )
}

/** 分组内部的细分割线（默认从内容左侧起始，与列表文字对齐）。 */
@Composable
fun AimGroupDivider(
    startPadding: Dp = 16.dp,
    endPadding: Dp = 0.dp,
) {
    Box(
        Modifier
            .padding(start = startPadding, end = endPadding)
            .fillMaxWidth()
            .height(0.7.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

/** 分组标题（位于白色分组之上，微信/iOS 风格的小号灰字）。 */
@Composable
fun AimGroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp),
    )
}