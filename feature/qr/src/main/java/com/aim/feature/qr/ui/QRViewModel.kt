package com.aim.feature.qr.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.AimUser
import com.aim.core.model.GroupInfo
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.GroupRepository
import com.aim.core.sdk.SessionState
import com.aim.feature.qr.data.GroupAcceptResult
import com.aim.feature.qr.data.GroupInviteConfig
import com.aim.feature.qr.data.InviteRelation
import com.aim.feature.qr.data.InviteType
import com.aim.feature.qr.data.QRException
import com.aim.feature.qr.data.QrInvite
import com.aim.feature.qr.data.ResolvedInvite
import com.aim.feature.qr.domain.QRUseCase
import com.aim.feature.qr.util.InviteParseResult
import com.aim.feature.qr.util.InviteQrParser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ------------------------------ 我的二维码 ------------------------------

data class MyQRCodeUiState(
    val user: AimUser? = null,
    val invite: QrInvite? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
)

@HiltViewModel
class MyQRCodeViewModel @Inject constructor(
    private val qr: QRUseCase,
    auth: AuthRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(MyQRCodeUiState())
    val state: StateFlow<MyQRCodeUiState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            auth.state.collect { session ->
                _state.update { it.copy(user = (session as? SessionState.SignedIn)?.user) }
            }
        }
        load(force = true)
    }

    fun load(force: Boolean = false) {
        val current = _state.value
        if (!force && loadJob?.isActive == true) return
        loadJob?.cancel()
        val cached = qr.cachedFriendInvite()
        _state.update {
            it.copy(
                invite = cached ?: it.invite,
                loading = cached == null && it.invite == null,
                error = null,
            )
        }
        loadJob = viewModelScope.launch {
            qr.createFriendInvite()
                .onSuccess { inv ->
                    _state.update { it.copy(invite = inv, loading = false, error = null) }
                }
                .onFailure { e ->
                    val msg = qr.describeError(e)
                    _state.update { st ->
                        st.copy(
                            loading = false,
                            error = if (st.invite != null) "网络异常，仍显示上次二维码（$msg）" else msg,
                        )
                    }
                }
        }
    }

    fun retry() = load(force = true)

    fun refreshInvite() {
        val current = _state.value
        if (current.refreshing) return
        _state.update { it.copy(refreshing = true, error = null, notice = null) }
        viewModelScope.launch {
            qr.refreshFriendInvite()
                .onSuccess { inv ->
                    _state.update {
                        it.copy(
                            invite = inv,
                            refreshing = false,
                            error = null,
                            notice = "已刷新个人二维码，旧二维码已失效",
                        )
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            refreshing = false,
                            error = "刷新失败，仍显示原二维码：${qr.describeError(e)}",
                        )
                    }
                }
        }
    }

    fun clearError() { _state.update { it.copy(error = null) } }
    fun clearNotice() { _state.update { it.copy(notice = null) } }
}

// ------------------------------ 群二维码 ------------------------------

data class GroupQRCodeUiState(
    val group: GroupInfo? = null,
    val invite: QrInvite? = null,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val permissionDenied: Boolean = false,
)

@HiltViewModel
class GroupQRCodeViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val qr: QRUseCase,
    private val groups: GroupRepository,
) : ViewModel() {
    val groupID: String = savedStateHandle.get<String>("groupID").orEmpty()
    private val _state = MutableStateFlow(GroupQRCodeUiState())
    val state: StateFlow<GroupQRCodeUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            groups.detail.collect { detail ->
                val g = detail.group
                if (g != null && g.groupID == groupID) {
                    _state.update { it.copy(group = g) }
                }
            }
        }
        viewModelScope.launch {
            groups.loadDetail(groupID)
            groups.detail.value.group?.takeIf { it.groupID == groupID }?.let { g ->
                _state.update { it.copy(group = g) }
            }
        }
        loadInvite()
    }

    fun loadInvite() {
        val cached = qr.cachedGroupInvite(groupID)
        if (cached != null) {
            _state.update { it.copy(invite = cached, loading = false, error = null, permissionDenied = false) }
            syncStatus(cached)
        } else {
            generate(GroupInviteConfig.DEFAULT, replaceExisting = true, successNotice = null)
        }
    }

    private fun syncStatus(current: QrInvite) {
        viewModelScope.launch {
            qr.syncGroupInvite(groupID, current)
                .onSuccess { updated ->
                    _state.update { st ->
                        st.copy(
                            invite = updated,
                            loading = false,
                            error = null,
                            notice = if (updated == null) "当前群二维码已失效，请重新生成" else st.notice,
                        )
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(loading = false, error = "网络异常，仍显示上次二维码（${qr.describeError(e)}）")
                    }
                }
        }
    }

    private fun generate(config: GroupInviteConfig, replaceExisting: Boolean, successNotice: String?) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, loading = false, error = null, notice = null, permissionDenied = false) }
        viewModelScope.launch {
            qr.createGroupInvite(groupID, config, replaceExisting)
                .onSuccess { inv ->
                    _state.update {
                        it.copy(
                            invite = inv,
                            busy = false,
                            loading = false,
                            error = null,
                            notice = successNotice,
                            permissionDenied = false,
                        )
                    }
                }
                .onFailure { e ->
                    val code = (e as? QRException)?.code ?: 0
                    val permissionDenied = code == 1905
                    _state.update { st ->
                        // 重新生成时旧凭证可能已被撤销，不能再把失效的旧二维码展示出来
                        val nextInvite = if (replaceExisting && !permissionDenied) qr.cachedGroupInvite(groupID) else st.invite
                        st.copy(
                            invite = nextInvite,
                            busy = false,
                            loading = false,
                            error = qr.describeError(e),
                            permissionDenied = permissionDenied,
                        )
                    }
                }
        }
    }

    fun regenerate(config: GroupInviteConfig) {
        if (_state.value.busy) return
        if (_state.value.invite == null) {
            generate(config, replaceExisting = true, successNotice = "群二维码已生成")
        } else {
            generate(config, replaceExisting = true, successNotice = "已重新生成群二维码，旧二维码已失效")
        }
    }

    fun revoke() {
        val inv = _state.value.invite ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            qr.revokeGroupInvite(groupID, inv.inviteId)
                .onSuccess { revoked ->
                    _state.update {
                        if (revoked) {
                            it.copy(invite = null, busy = false, notice = "已撤销群二维码，原二维码已失效")
                        } else {
                            it.copy(busy = false, error = "撤销失败，请稍后重试")
                        }
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(busy = false, error = qr.describeError(e)) }
                }
        }
    }

    fun refreshStatus() {
        val inv = _state.value.invite
        if (inv == null) {
            loadInvite()
            return
        }
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            qr.syncGroupInvite(groupID, inv)
                .onSuccess { updated ->
                    _state.update { st ->
                        st.copy(
                            invite = updated,
                            busy = false,
                            loading = false,
                            notice = if (updated == null) "当前群二维码已失效，请重新生成" else null,
                        )
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(busy = false, error = qr.describeError(e)) }
                }
        }
    }

    fun clearError() { _state.update { it.copy(error = null) } }
    fun clearNotice() { _state.update { it.copy(notice = null) } }
}

// ------------------------------ 扫码/链接邀请预览 ------------------------------

data class InvitePreviewUiState(
    val url: String = "",
    val loading: Boolean = true,
    val resolved: ResolvedInvite? = null,
    val relation: InviteRelation = InviteRelation.NONE,
    val submitting: Boolean = false,
    val accepted: Boolean = false,
    val successMessage: String? = null,
    val error: String? = null,
    val joinedNow: Boolean = false,
)

@HiltViewModel
class InvitePreviewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val qr: QRUseCase,
) : ViewModel() {
    private val rawUrl: String = normalizeLaunchUrl(savedStateHandle.get<String>("url").orEmpty())
    private val _state = MutableStateFlow(InvitePreviewUiState(url = rawUrl))
    val state: StateFlow<InvitePreviewUiState> = _state.asStateFlow()

    init {
        resolve()
    }

    fun resolve() {
        _state.update { it.copy(loading = true, error = null, resolved = null, relation = InviteRelation.NONE, accepted = false, successMessage = null, joinedNow = false) }
        val parsed = InviteQrParser.parse(rawUrl)
        if (parsed !is InviteParseResult.Valid) {
            _state.update { it.copy(loading = false, error = (parsed as InviteParseResult.Invalid).reason) }
            return
        }
        _state.update { it.copy(url = parsed.canonicalUrl) }
        viewModelScope.launch {
            qr.resolveInvite(parsed.canonicalUrl)
                .onSuccess { resolved ->
                    if (!resolved.isFriendInvite && !resolved.isGroupInvite) {
                        _state.update { it.copy(loading = false, error = "不支持的邀请类型") }
                        return@onSuccess
                    }
                    val relation = if (resolved.isFriendInvite) {
                        qr.friendRelation(resolved.user?.userID ?: resolved.targetID)
                    } else {
                        qr.groupRelation(resolved.group?.groupID ?: resolved.targetID)
                    }
                    _state.update {
                        it.copy(
                            loading = false,
                            resolved = resolved,
                            relation = relation,
                            error = null,
                        )
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(loading = false, error = qr.describeError(e)) }
                }
        }
    }

    fun acceptFriend(reqMsg: String = DEFAULT_FRIEND_REQ_MSG) {
        val st = _state.value
        val resolved = st.resolved ?: return
        if (st.submitting || st.accepted) return
        if (st.relation == InviteRelation.SELF || st.relation == InviteRelation.FRIEND || st.relation == InviteRelation.PENDING) return
        _state.update { it.copy(submitting = true, error = null, successMessage = null) }
        viewModelScope.launch {
            qr.acceptFriendInvite(st.url, reqMsg)
                .onSuccess { result ->
                    val message = if (result.needApproval || result.status == "applied") {
                        "好友申请已发送，等待对方同意"
                    } else {
                        "好友申请已发送"
                    }
                    _state.update {
                        it.copy(
                            submitting = false,
                            accepted = true,
                            relation = InviteRelation.PENDING,
                            successMessage = message,
                            error = null,
                        )
                    }
                }
                .onFailure { e ->
                    val code = (e as? QRException)?.code ?: 0
                    when (code) {
                        1304 -> _state.update { it.copy(submitting = false, relation = InviteRelation.FRIEND, error = "你们已经是好友") }
                        1907 -> _state.update { it.copy(submitting = false, accepted = true, relation = InviteRelation.PENDING, successMessage = "已有待处理的好友申请，无需重复发送") }
                        1301 -> _state.update { it.copy(submitting = false, relation = InviteRelation.SELF, error = "不能添加自己为好友") }
                        else -> _state.update { it.copy(submitting = false, error = qr.describeError(e)) }
                    }
                }
        }
    }

    fun acceptGroup(reqMsg: String = "") {
        val st = _state.value
        val resolved = st.resolved ?: return
        if (!resolved.isGroupInvite) return
        if (st.submitting || st.accepted || st.relation == InviteRelation.MEMBER) return
        _state.update { it.copy(submitting = true, error = null, successMessage = null) }
        viewModelScope.launch {
            qr.acceptGroupInvite(st.url, reqMsg)
                .onSuccess { result: GroupAcceptResult ->
                    if (result.joined) {
                        _state.update {
                            it.copy(
                                submitting = false,
                                accepted = true,
                                relation = InviteRelation.MEMBER,
                                successMessage = "已加入群聊",
                                joinedNow = true,
                                error = null,
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                submitting = false,
                                accepted = true,
                                successMessage = "入群申请已提交，等待管理员审核",
                                error = null,
                            )
                        }
                    }
                }
                .onFailure { e ->
                    val code = (e as? QRException)?.code ?: 0
                    if (code == 1908) {
                        _state.update {
                            it.copy(
                                submitting = false,
                                accepted = true,
                                relation = InviteRelation.MEMBER,
                                successMessage = "你已经是该群成员，可直接进入群聊",
                                error = null,
                            )
                        }
                    } else {
                        _state.update { it.copy(submitting = false, error = qr.describeError(e)) }
                    }
                }
        }
    }

    fun clearError() { _state.update { it.copy(error = null) } }
    fun clearSuccess() { _state.update { it.copy(successMessage = null) } }
    fun consumeJoinedNow() { _state.update { it.copy(joinedNow = false) } }

    private fun normalizeLaunchUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.contains("://")) return trimmed
        if (trimmed.contains("%3A", ignoreCase = true)) {
            return runCatching { java.net.URLDecoder.decode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        }
        return trimmed
    }

    companion object {
        const val DEFAULT_FRIEND_REQ_MSG = "通过二维码添加好友"
    }
}