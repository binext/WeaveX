package com.binext.weavex.features.items.contacts

import android.content.SharedPreferences
import h.Hchat.hooks.items.groupleave.GroupLeaveMonitorSettings as Keys
import java.lang.reflect.Proxy

// 只读取合成设置，任何写入、消息发送或未约定的读取都应失败。
fun main() {
    val data = mutableMapOf<String, Any>()
    val prefs = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
        arrayOf(SharedPreferences::class.java)) { _, method, args ->
        when (method.name) {
            "getBoolean", "getString" -> data[args[0]] ?: args[1]
            else -> error(method.name)
        }
    } as SharedPreferences
    fun reopen() = GroupNoticeState.read(prefs)
    data[Keys.KEY_NOTICE_SCOPE] = Keys.NOTICE_SCOPE_SPECIFIC
    data[Keys.KEY_NOTICE_GROUPS] = "one|two, one| "
    data[Keys.KEY_LISTEN_GROUPS] = "three| three"
    for (mask in 0..7) {
        data[Keys.KEY_ENABLE] = (mask and 1) != 0
        data[Keys.KEY_INVITE_DETAIL_ENABLE] = (mask and 2) != 0
        data[Keys.KEY_REPLY_ENABLE] = (mask and 4) != 0
        val before = data.toMap()
        val state = reopen()
        check(state == reopen() && before == data)
        check(state.leave == data[Keys.KEY_ENABLE] && state.invite == data[Keys.KEY_INVITE_DETAIL_ENABLE])
        check(state.reply == data[Keys.KEY_REPLY_ENABLE] && state.replyCount == 1)
        check(state.specified == setOf("one", "two") && !state.allGroups)
        check(state.includes("one") == state.leave && !state.includes("three"))
    }
    data[Keys.KEY_NOTICE_GROUPS] = ""
    data[Keys.KEY_LISTEN_GROUPS] = ""
    check(!reopen().includes("one") && "已开，未选群" in reopen().summary)
    data[Keys.KEY_NOTICE_SCOPE] = Keys.NOTICE_SCOPE_ALL
    check(reopen().includes("one") && reopen().replyCount == 0)
    println("GroupNoticeState OK")
}
