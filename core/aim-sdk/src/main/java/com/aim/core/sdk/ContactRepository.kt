package com.aim.core.sdk

import com.aim.core.model.AimUser
import com.aim.core.model.Friend
import com.aim.core.model.FriendRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class ContactsState(
    val loading: Boolean = false,
    val error: String? = null,
    val friends: List<Friend> = emptyList(),
    val requests: List<FriendRequest> = emptyList(),
    val blacklist: List<AimUser> = emptyList(),
)

@Singleton
class ContactRepository @Inject constructor(
    private val api: AimHttpApi,
    private val sdk: AimSdkManager,
) {
    private val _state = MutableStateFlow(ContactsState())
    val state: StateFlow<ContactsState> = _state.asStateFlow()

    suspend fun refresh() {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        _state.value = _state.value.copy(loading = _state.value.friends.isEmpty(), error = null)
        try {
            val friends = runCatching { api.getFriends(uid) }.getOrDefault(emptyList())
                .sortedWith(compareByDescending<Friend> { it.isPinned }.thenBy { it.displayName.uppercase() })
            val requests = runCatching { api.getFriendRequests(uid) }.getOrDefault(emptyList())
            val blacklist = runCatching { api.getBlacklist(uid) }.getOrDefault(emptyList())
            _state.value = ContactsState(loading = false, error = null, friends = friends, requests = requests, blacklist = blacklist)
        } catch (e: Throwable) {
            _state.value = _state.value.copy(loading = false, error = sdk.mapError(e).message)
        }
    }

    suspend fun addFriend(toUserID: String, reqMsg: String): Result<Unit> = runCatching {
        val uid = sdk.currentUserID()
        val target = toUserID.trim()
        if (target.isBlank()) throw com.aim.core.common.AimError(1001, "请输入对方用户 ID")
        if (target == uid) throw com.aim.core.common.AimError(1001, "不能添加自己为好友")
        api.addFriend(uid, target, reqMsg.trim().ifBlank { "你好，我想加你为好友" })
        refresh()
    }

    suspend fun respondRequest(fromUserID: String, accept: Boolean): Result<Unit> = runCatching {
        val uid = sdk.currentUserID()
        api.respondFriend(fromUserID, uid, if (accept) 1 else 2)
        refresh()
    }

    suspend fun deleteFriend(friendUserID: String): Result<Unit> = runCatching {
        api.deleteFriend(sdk.currentUserID(), friendUserID)
        refresh()
    }

    suspend fun updateRemark(friendUserID: String, remark: String): Result<Unit> = runCatching {
        api.updateFriends(sdk.currentUserID(), friendUserID, remark = remark)
        refresh()
    }

    suspend fun setSpecialFollow(friendUserID: String, pinned: Boolean): Result<Unit> = runCatching {
        api.updateFriends(sdk.currentUserID(), friendUserID, isPinned = pinned)
        refresh()
    }

    suspend fun updateTags(friendUserID: String, tags: List<String>, groupName: String, currentEx: String): Result<Unit> = runCatching {
        val exObj = runCatching { JSONObject(currentEx) }.getOrElse { JSONObject() }
        exObj.put("tags", JSONArray(tags.map { it.trim() }.filter { it.isNotBlank() }))
        if (groupName.isNotBlank()) exObj.put("groupName", groupName.trim()) else exObj.remove("groupName")
        api.updateFriends(sdk.currentUserID(), friendUserID, ex = exObj.toString())
        refresh()
    }

    suspend fun addBlack(userID: String): Result<Unit> = runCatching {
        api.addBlack(sdk.currentUserID(), userID)
        refresh()
    }

    suspend fun removeBlack(userID: String): Result<Unit> = runCatching {
        api.removeBlack(sdk.currentUserID(), userID)
        refresh()
    }
}