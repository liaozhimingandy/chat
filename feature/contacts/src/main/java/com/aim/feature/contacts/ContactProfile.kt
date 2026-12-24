package com.aim.feature.contacts

import com.aim.core.model.AimUser
import com.aim.core.model.Friend

/**
 * 资料页的展示模型：把「是不是好友」以及该显示哪些字段收敛到一处，
 * 界面只负责渲染，不再各自判断 remark / tags / user 的兜底关系。
 *
 * 规则（对齐微信）：
 * - 好友：显示展示名（备注 > 昵称）、备注、昵称、分组与标签、聊天与好友设置。
 * - 非好友：只显示公开资料（头像 + 昵称 + 「非好友」身份），不显示任何私有字段，
 *   也不展示 userID 等内部标识。
 */
data class ContactProfile(
    val isFriend: Boolean,
    val displayName: String,
    val nickname: String,
    val remark: String,
    val tagList: List<String>,
    val groupName: String,
    val avatarUrl: String,
    val avatarName: String,
    /** 对方公开用户名（user_name）；空串表示对方未设置。 */
    val userName: String = "",
) {
    /** 头部副信息：用户名（公开）排最前，其后是身份或昵称回显。 */
    val subtitles: List<String>
        get() = buildList {
            if (userName.isNotBlank()) add("@$userName")
            when {
                !isFriend -> add(IDENTITY_STRANGER)
                remark.isNotBlank() && nickname.isNotBlank() -> add("昵称：$nickname")
                else -> add(IDENTITY_FRIEND)
            }
        }

    val identityLabel: String get() = if (isFriend) IDENTITY_FRIEND else IDENTITY_STRANGER

    /** 备注、标签、分组、聊天设置等私有资料只有好友才可见。 */
    val showsPrivateInfo: Boolean get() = isFriend

    /** 有备注时头部已用备注作标题，资料区才需要单独回显昵称，避免重复。 */
    val showsNicknameRow: Boolean get() = isFriend && remark.isNotBlank() && nickname.isNotBlank()

    val tagsForHeader: List<String> get() = if (isFriend) tagList else emptyList()

    val remarkLabel: String get() = remark.ifBlank { "未设置" }

    val groupLabel: String get() = groupName.ifBlank { "未分组" }

    val groupAndTagsLabel: String
        get() = buildString {
            append(groupLabel)
            if (tagList.isNotEmpty()) append(" · ${tagList.size} 个标签")
        }

    companion object {
        const val IDENTITY_FRIEND = "好友"
        const val IDENTITY_STRANGER = "非好友"
        const val FALLBACK_NAME = "用户资料"

        fun of(friend: Friend?, user: AimUser?): ContactProfile {
            // 非好友时 friend 为 null，昵称必须回退到公开资料里的昵称（之前写成链式 ifBlank，friend 为空就永远拿不到）
            val nickname = friend?.nickname?.takeIf { it.isNotBlank() }
                ?: user?.nickname.orEmpty().ifBlank { user?.userID.orEmpty() }
            val remark = friend?.remark.orEmpty()
            val displayName = when {
                remark.isNotBlank() -> remark
                nickname.isNotBlank() -> nickname
                else -> FALLBACK_NAME
            }
            return ContactProfile(
                isFriend = friend != null,
                displayName = displayName,
                nickname = nickname,
                remark = remark,
                tagList = friend?.tags.orEmpty(),
                groupName = friend?.groupName.orEmpty(),
                avatarUrl = user?.faceURL?.ifBlank { friend?.faceURL.orEmpty() }.orEmpty(),
                avatarName = displayName,
                userName = user?.userName.orEmpty(),
            )
        }
    }
}
