package com.binext.weavex.features.items.contacts

import android.content.SharedPreferences
import h.Hchat.hooks.items.groupleave.GroupLeaveMonitorSettings as Keys
import h.Hchat.hooks.items.membertitle.MemberTitleStore

internal fun readReplyGroups(prefs: SharedPreferences): String =
    prefs.getString(Keys.KEY_LISTEN_GROUPS, "").orEmpty().replace(',', '|')

internal fun saveReplyGroups(prefs: SharedPreferences, previous: String, next: String): String? =
    runCatching {
        if (readReplyGroups(prefs) != previous) return "监听群已变化，请重新打开核对"
        prefs.edit().putString(Keys.KEY_LISTEN_GROUPS, next).apply()
        check(readReplyGroups(prefs) == next)
        null
    }.getOrElse { "监听群保存失败，请重试" }

/** 比较原始草稿，避免仅打开旧值就把缺省值、格式化后的颜色和群分隔符写回。 */
internal class GroupNoticeDraft(
    private val prefs: SharedPreferences,
    private val initial: Map<String, Any>,
) {
    private val stored = prefs.all.filterKeys { it in initial }

    fun save(current: Map<String, Any>): String? {
        val changes = current.filter { (key, value) -> initial[key] != value }
        if (changes.isEmpty()) return null
        val values = changes.mapValues { (key, value) ->
            when (key) {
                Keys.KEY_WXID_COLOR -> MemberTitleStore.cleanColor(value.toString())
                    .ifEmpty { return "请检查提醒消息样式中的链接颜色" }
                Keys.KEY_DELAY_SECONDS -> value.toString().toIntOrNull()?.takeIf { it in 0..600 }
                    ?: return "整体延迟应为 0 至 600 秒"
                Keys.KEY_PROMPT_DELAY_MS, Keys.KEY_IMAGE_DELAY_MS, Keys.KEY_VOICE_DELAY_MS,
                Keys.KEY_EMOJI_DELAY_MS, Keys.KEY_VIDEO_DELAY_MS, Keys.KEY_FILE_DELAY_MS,
                Keys.KEY_FAVORITE_DELAY_MS -> value.toString().toIntOrNull()?.takeIf { it >= 0 }
                    ?: return "请检查发送延迟，应填写非负整数"
                else -> value
            }
        }
        return runCatching {
            val latest = prefs.all
            if (values.keys.any { latest[it] != stored[it] && latest[it] != values[it] }) {
                return "其他入口已修改相关配置，请重新打开核对"
            }
            val editor = prefs.edit()
            for ((key, value) in values) {
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    else -> error("Unsupported setting")
                }
            }
            editor.apply()
            val written = prefs.all
            check(values.all { (key, value) -> written[key] == value })
            null
        }.getOrElse { "设置保存失败，请核对后重试" }
    }
}
