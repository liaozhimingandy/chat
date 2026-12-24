package com.aim.feature.contacts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSecondaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar

/**
 * 「添加朋友」独立页面（对齐微信：通讯录 → 右上角 + → 添加朋友）。
 *
 * 流程：输入对方用户名（user_name）或用户 ID → 查询公开资料 → 直接进入对方资料页；
 * 对方不是好友时，资料页底部会出现「添加到通讯录」（即发起好友申请）按钮。
 */
@Composable
fun AddFriendScreen(
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenScan: () -> Unit = {},
    viewModel: ContactsViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }

    // 查到人就直接进公开资料页；先清掉查询态，返回时页面是干净的
    LaunchedEffect(s.lookupTarget?.userID) {
        val uid = s.lookupTarget?.userID ?: return@LaunchedEffect
        viewModel.clearLookup()
        onOpenUser(uid)
    }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "添加朋友", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            AimSectionCard(title = "按用户名查找") {
                AimTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        viewModel.clearLookupError()
                    },
                    label = "对方用户名或用户 ID",
                    placeholder = "例如 zhangsan（用户名）",
                )
                Spacer(Modifier.height(12.dp))
                AimPrimaryButton(
                    text = "搜索",
                    onClick = { viewModel.lookupUser(input) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.PersonSearch,
                    enabled = input.isNotBlank() && !s.lookupBusy,
                )
            }
            AimSectionCard(title = "扫一扫") {
                Text(
                    text = "扫描对方或群聊的 AIM 二维码，也可以从相册选择二维码图片。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                AimSecondaryButton(
                    text = "扫描二维码",
                    onClick = onOpenScan,
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.QrCodeScanner,
                )
            }
            if (s.lookupBusy) AimLoading("正在查询…")
            if (s.lookupError != null) {
                Text(
                    s.lookupError ?: "",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                "用户名精确匹配（不区分大小写）。搜索到对方后会先展示公开的头像、昵称与用户名；如果还不是好友，可以在资料页发起好友申请。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
