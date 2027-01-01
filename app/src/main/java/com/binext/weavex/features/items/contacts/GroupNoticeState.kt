package com.binext.weavex.features.items.contacts

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import com.binext.weavex.preferences.observePreferences
import h.Hchat.hooks.items.groupleave.GroupLeaveMonitorSettings as Keys
import h.Hchat.preferences.HchatStorage

internal data class GroupNoticeState(
    val leave: Boolean,
    val invite: Boolean,
    val reply: Boolean,
    val allGroups: Boolean,
    val specified: Set<String>,
    val replyCount: Int,
) {
    val scope get() = if (allGroups) "全部群" else "指定 ${specified.size} 个群"
    fun includes(group: String) = leave && (allGroups || group in specified)
    val summary: String get() = listOf(
        "退群系统消息 " + if (leave) scope else "关",
        "邀请详情 " + if (invite) scope else "关",
        "群内真实回复 " + when {
            !reply -> "关"
            replyCount == 0 -> "已开，未选群"
            else -> "已开，监听 $replyCount 个群"
        },
    ).joinToString(" · ")

    companion object {
        fun read(prefs: SharedPreferences): GroupNoticeState {
            fun groups(key: String) = prefs.getString(key, "").orEmpty()
                .split('|', ',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            return GroupNoticeState(
                prefs.getBoolean(Keys.KEY_ENABLE, Keys.DEFAULT_ENABLE),
                prefs.getBoolean(Keys.KEY_INVITE_DETAIL_ENABLE, Keys.DEFAULT_INVITE_DETAIL_ENABLE),
                prefs.getBoolean(Keys.KEY_REPLY_ENABLE, Keys.DEFAULT_REPLY_ENABLE),
                prefs.getString(Keys.KEY_NOTICE_SCOPE, Keys.DEFAULT_NOTICE_SCOPE) != Keys.NOTICE_SCOPE_SPECIFIC,
                groups(Keys.KEY_NOTICE_GROUPS),
                groups(Keys.KEY_LISTEN_GROUPS).size,
            )
        }

        @Composable
        fun observe(context: Context): GroupNoticeState? {
            val prefs = runCatching { HchatStorage.preferences(context, Keys.PREFS_NAME) }.getOrNull()
                ?: return null
            return observePreferences(prefs) { runCatching { read(it) }.getOrNull() }
        }
    }
}
