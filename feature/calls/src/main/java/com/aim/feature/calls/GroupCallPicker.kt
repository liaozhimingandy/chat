package com.aim.feature.calls

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.common.AimError
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimBannerTone
import com.aim.core.sdk.AimSdkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class GroupCallMemberUi(
    val userID: String,
    val nickname: String = "",
    val faceURL: String = "",
    val isSelf: Boolean = false,
) {
    val displayName: String get() = nickname.ifBlank { if (isSelf) "我" else userID }
}

data class GroupCallPickerState(
    val loading: Boolean = true,
    val groupID: String = "",
    val groupName: String = "",
    val groupFaceURL: String = "",
    val members: List<GroupCallMemberUi> = emptyList(),
    val selected: Set<String> = emptySet(),
    val error: String? = null,
) {
    val invitableCount: Int get() = members.count { !it.isSelf && it.userID in selected }
}

@HiltViewModel
class GroupCallPickerViewModel @Inject constructor(
    private val sdk: AimSdkManager,
) : ViewModel() {
    private val _state = MutableStateFlow(GroupCallPickerState())
    val state: StateFlow<GroupCallPickerState> = _state.asStateFlow()
    private var loadedGroupID: String = ""

    fun load(groupID: String, titleHint: String = "") {
        if (groupID.isBlank()) {
            _state.value = GroupCallPickerState(loading = false, error = "群聊不存在")
            return
        }
        if (loadedGroupID == groupID && _state.value.members.isNotEmpty() && _state.value.error == null) return
        loadedGroupID = groupID
        _state.value = GroupCallPickerState(loading = true, groupID = groupID, groupName = titleHint)
        viewModelScope.launch {
            try {
                val client = sdk.ensureClient()
                val me = sdk.currentUserID()
                val info = runCatching { client.im.groupsInfo(listOf(groupID)).firstOrNull() }.getOrNull()
                // 注意 SDK 参数顺序是 (groupID, filter, offset, count)，早期误写成 (0,200,0) 会被当成
                // offset=200 触发 "offset exceeds the length of the UID list"，这里只用命名参数避免错位
                val rawMembers = client.im.groupMembers(groupID, count = 200)
                val members = rawMembers.map { m ->
                    GroupCallMemberUi(
                        userID = m.userID,
                        nickname = m.nickname.orEmpty(),
                        faceURL = m.faceURL.orEmpty(),
                        isSelf = m.userID == me,
                    )
                }.sortedWith(compareByDescending<GroupCallMemberUi> { it.isSelf }.thenBy { it.displayName })
                if (members.isEmpty()) {
                    _state.update {
                        it.copy(
                            loading = false,
                            groupName = info?.groupName?.ifBlank { titleHint } ?: titleHint,
                            groupFaceURL = info?.faceURL.orEmpty(),
                            error = "没有可选择的群成员",
                        )
                    }
                    return@launch
                }
                // Default invite: all current group members except the initiator, capped at the safe limit.
                val defaultSelected = members.filter { !it.isSelf }.take(MAX_INVITE).map { it.userID }.toSet()
                _state.update {
                    it.copy(
                        loading = false,
                        groupName = info?.groupName?.ifBlank { titleHint } ?: titleHint,
                        groupFaceURL = info?.faceURL.orEmpty(),
                        members = members,
                        selected = defaultSelected,
                        error = null,
                    )
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        loading = false,
                        error = "加载群成员失败：${sdk.mapError(t).message}",
                    )
                }
            }
        }
    }

    fun toggle(userID: String) {
        val s = _state.value
        val member = s.members.firstOrNull { it.userID == userID } ?: return
        if (member.isSelf) return
        if (userID in s.selected) {
            _state.update { it.copy(selected = it.selected - userID) }
        } else {
            if (s.selected.size >= MAX_INVITE) {
                _state.update { it.copy(error = "一次最多邀请 $MAX_INVITE 位成员") }
            } else {
                _state.update { it.copy(selected = it.selected + userID, error = null) }
            }
        }
    }

    fun retry(groupID: String, titleHint: String = "") {
        loadedGroupID = ""
        load(groupID, titleHint)
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    companion object {
        const val MAX_INVITE = 8
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupCallPickerSheet(
    groupID: String,
    video: Boolean,
    titleHint: String = "",
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    viewModel: GroupCallPickerViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    LaunchedEffect(groupID) { viewModel.load(groupID, titleHint) }
    // skipPartiallyExpanded：群成员多时不进入「半屏」状态，避免底部「发起通话」按钮被裁掉
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        // 底部要避开系统导航栏，否则「发起语音/视频通话」按钮会被手势条压住、点不到
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AimAvatar(s.groupName.ifBlank { "群" }, s.groupFaceURL, size = 40.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("选择群成员", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = buildString {
                            if (s.groupName.isNotBlank()) append(s.groupName).append(" · ")
                            append(if (video) "视频通话" else "语音通话")
                            append(" · 已选 ${s.invitableCount}/${GroupCallPickerViewModel.MAX_INVITE}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (s.error != null) {
                Spacer(Modifier.height(8.dp))
                AimInfoBanner(
                    text = s.error ?: "",
                    tone = AimBannerTone.ERROR,
                    actionLabel = if (!s.loading && s.members.isEmpty()) "重试" else "关闭",
                    onAction = {
                        if (!s.loading && s.members.isEmpty()) viewModel.retry(groupID, titleHint)
                        else viewModel.clearError()
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            when {
                s.loading -> Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                s.members.isEmpty() -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    Text("暂无可邀请的群成员", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(s.members, key = { it.userID }) { m ->
                        val checked = m.isSelf || m.userID in s.selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !m.isSelf) { viewModel.toggle(m.userID) }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AimAvatar(m.displayName, m.faceURL, size = 40.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(m.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (m.isSelf) {
                                    Text("我（发起者）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (m.isSelf) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                                    Text("发起者", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                }
                            } else {
                                Checkbox(checked = checked, onCheckedChange = { viewModel.toggle(m.userID) })
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { onConfirm(s.selected.toList()) },
                enabled = !s.loading && s.members.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (video) "发起视频通话" else "发起语音通话")
            }
            TextButton(
                onClick = { viewModel.retry(groupID, titleHint) },
                enabled = !s.loading,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("刷新群成员")
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}