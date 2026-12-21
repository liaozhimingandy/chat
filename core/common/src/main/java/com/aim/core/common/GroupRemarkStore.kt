package com.aim.core.common

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 群备注：微信「备注」语义——只写本机，只有自己看得见，不同步给群成员、也不进服务端。
 *
 * 按当前登录账号隔离（键里带 userID），换账号不会串数据。
 */
object GroupRemarkStore {

    private const val PREFS = "aim_group_local"

    private var prefs: SharedPreferences? = null
    private var userIdProvider: () -> String = { "" }
    private var currentUser: String = ""
    private val cache = HashMap<String, String>()

    private val _version = MutableStateFlow(0)

    /** 备注变更计数，界面订阅它来刷新标题。 */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun init(context: Context, userIdProvider: () -> String) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        this.userIdProvider = userIdProvider
        currentUser = ""
        cache.clear()
    }

    fun get(groupID: String): String {
        syncUser()
        val key = key(groupID)
        cache[key]?.let { return it }
        val value = prefs?.getString(key, "").orEmpty()
        cache[key] = value
        return value
    }

    fun set(groupID: String, remark: String) {
        syncUser()
        val key = key(groupID)
        val trimmed = remark.trim()
        cache[key] = trimmed
        val editor = prefs?.edit() ?: return
        if (trimmed.isEmpty()) editor.remove(key) else editor.putString(key, trimmed)
        editor.apply()
        _version.value += 1
    }

    private fun syncUser() {
        val user = userIdProvider()
        if (user != currentUser) {
            currentUser = user
            cache.clear()
        }
    }

    private fun key(groupID: String): String = "$currentUser|${groupID.trim()}"
}

/**
 * 群标题统一文案：备注 > 群名 > 「群聊」，人数运行时拼接。
 * 例：有备注「家人」、10 人 → 「家人（10）」；无备注无名 → 「群聊（10）」。
 */
fun groupTitle(groupID: String, groupName: String, memberCount: Int): String {
    val remark = GroupRemarkStore.get(groupID).trim()
    val base = remark.ifBlank { groupName.trim().ifBlank { "群聊" } }
    return if (memberCount > 0) "$base($memberCount)" else base
}
