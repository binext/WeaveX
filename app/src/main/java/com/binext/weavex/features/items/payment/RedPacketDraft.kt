package com.binext.weavex.features.items.payment

import android.content.SharedPreferences
import h.Hchat.hooks.items.payment.core.*
import h.Hchat.hooks.items.payment.core.RedPacketSettings as PacketPreferences
import h.Hchat.ui.miuix.cleanRedPacketReplySteps
import h.Hchat.ui.miuix.firstTemplate
import h.Hchat.ui.miuix.loadGlobalGroupRedPacketReplySteps
import h.Hchat.ui.miuix.loadGlobalRedPacketReplySteps
import h.Hchat.ui.miuix.redPacketReplyUsesText

internal data class ScopedDelayDraft(
    val mode: Int = -1,
    val fixed: String = "0",
    val min: String = "0",
    val max: String = "0",
    val inheritedMode: Int = 0
) {
    fun encode() = when (mode) {
        RedPacketRuleConfig.DELAY_CUSTOM -> "$mode,$fixed,0,0"
        RedPacketRuleConfig.DELAY_RANDOM -> "$mode,0,$min,$max"
        else -> "$mode,0,0,0"
    }
    fun valid() = mode == -1 || RedPacketDefaultDelay.parse(encode()) != null
}

internal fun scopedDelayDraft(raw: String, fallback: ScopedDelayDraft): ScopedDelayDraft {
    val stored = RedPacketDefaultDelay.parse(raw) ?: return fallback.copy(mode = -1)
    return ScopedDelayDraft(stored.mode, stored.fixed.toString(), stored.min.toString(), stored.max.toString())
}

// 即时选项、引擎开关和独立保存的规则不属于表单草稿。
internal data class RedPacketDraft(
    val keywords: String,
    val keywordMode: Int,
    val whitelist: String,
    val blacklist: String,
    val listMode: Int,
    val wishText: String,
    val privateReplySteps: List<RedPacketReplyStep>,
    val groupReplySteps: List<RedPacketReplyStep>,
    val notifyText: String,
    val notifyToastText: String,
    val failText: String,
    val failToastText: String,
    val announceText: String,
    val timeFormat: String,
    val wishEnabled: Boolean,
    val replyEnabled: Boolean,
    val notifySystemEnabled: Boolean,
    val notifyToastEnabled: Boolean,
    val notifySoundEnabled: Boolean,
    val announceEnabled: Boolean,
    val notifyFailedSystemEnabled: Boolean,
    val notifyFailedToastEnabled: Boolean,
) {
    companion object {
        fun read(sp: SharedPreferences) = RedPacketDraft(
            keywords = sp.getString(PacketPreferences.KEY_KEYWORDS, "") ?: "",
            keywordMode = sp.getInt(PacketPreferences.KEY_KW_MODE, 0),
            whitelist = sp.getString(PacketPreferences.KEY_WHITELIST, "") ?: "",
            blacklist = sp.getString(PacketPreferences.KEY_BLACKLIST, "") ?: "",
            listMode = sp.getInt(PacketPreferences.KEY_MODE, 0),
            wishText = sp.getString(PacketPreferences.KEY_WISH_TEXT, "谢谢老板") ?: "谢谢老板",
            privateReplySteps = loadGlobalRedPacketReplySteps(sp),
            groupReplySteps = loadGlobalGroupRedPacketReplySteps(sp),
            notifyText = sp.getString(PacketPreferences.KEY_NOTIFY_TEXT, "抢到红包 {amount} 元") ?: "",
            notifyToastText = sp.getString(
                PacketPreferences.KEY_NOTIFY_TOAST_TEXT,
                sp.getString(PacketPreferences.KEY_NOTIFY_TEXT, "抢到红包 {amount} 元") ?: "抢到红包 {amount} 元"
            ) ?: "",
            failText = sp.getString(PacketPreferences.KEY_NOTIFY_FAILED_TEXT, "未抢到红包") ?: "",
            failToastText = sp.getString(
                PacketPreferences.KEY_NOTIFY_FAILED_TOAST_TEXT,
                sp.getString(PacketPreferences.KEY_NOTIFY_FAILED_TEXT, "未抢到红包") ?: "未抢到红包"
            ) ?: "",
            announceText = sp.getString(PacketPreferences.KEY_ANNOUNCE_TEXT, "抢到红包 {amount} 元") ?: "",
            timeFormat = PaymentTemplateTimeFormatter.normalizePattern(
                sp.getString(PacketPreferences.KEY_TIME_FORMAT, PacketPreferences.DEFAULT_TIME_FORMAT)
            ),
            wishEnabled = sp.getBoolean(PacketPreferences.KEY_WISH_ENABLE, false),
            replyEnabled = sp.getBoolean(PacketPreferences.KEY_REPLY_ENABLE, false),
            notifySystemEnabled = sp.getBoolean(PacketPreferences.KEY_NOTIFY_SYSTEM_ENABLE, false),
            notifyToastEnabled = sp.getBoolean(PacketPreferences.KEY_NOTIFY_TOAST_ENABLE, false),
            notifySoundEnabled = sp.getBoolean(PacketPreferences.KEY_NOTIFY_SOUND_ENABLE, false),
            announceEnabled = sp.getBoolean(PacketPreferences.KEY_ANNOUNCE_ENABLE, false),
            notifyFailedSystemEnabled = sp.getBoolean(PacketPreferences.KEY_NOTIFY_FAILED_SYSTEM_ENABLE, false),
            notifyFailedToastEnabled = sp.getBoolean(PacketPreferences.KEY_NOTIFY_FAILED_TOAST_ENABLE, false),
        )
    }

    fun values(privateDelay: ScopedDelayDraft, groupDelay: ScopedDelayDraft): Map<String, Any> {
        val normalizedTimeFormat = PaymentTemplateTimeFormatter.normalizePattern(timeFormat)
        val cleanPrivateReplySteps = cleanRedPacketReplySteps(privateReplySteps)
        val cleanGroupReplySteps = cleanRedPacketReplySteps(groupReplySteps)
        val firstReply = cleanPrivateReplySteps.firstOrNull()
        val firstReplyText = firstReply?.content.orEmpty()
        val firstReplyMode = firstReply?.mode ?: RedPacketRuleConfig.REPLY_OFF
        val firstReplyDelayMs = firstReply?.delayMs?.coerceAtLeast(0L) ?: 0L
        return mapOf(
            PacketPreferences.KEY_WISH_ENABLE to wishEnabled,
            PacketPreferences.KEY_REPLY_ENABLE to replyEnabled,
            PacketPreferences.KEY_NOTIFY_SYSTEM_ENABLE to notifySystemEnabled,
            PacketPreferences.KEY_NOTIFY_TOAST_ENABLE to notifyToastEnabled,
            PacketPreferences.KEY_NOTIFY_SOUND_ENABLE to notifySoundEnabled,
            PacketPreferences.KEY_ANNOUNCE_ENABLE to announceEnabled,
            PacketPreferences.KEY_NOTIFY_FAILED_SYSTEM_ENABLE to notifyFailedSystemEnabled,
            PacketPreferences.KEY_NOTIFY_FAILED_TOAST_ENABLE to notifyFailedToastEnabled,
            PacketPreferences.KEY_MODE to listMode,
            PacketPreferences.KEY_KW_MODE to keywordMode,
            PacketPreferences.KEY_KEYWORDS to (if (keywordMode == 0) "" else keywords),
            PacketPreferences.KEY_WHITELIST to whitelist,
            PacketPreferences.KEY_BLACKLIST to blacklist,
            PacketPreferences.KEY_WISH_TEXT to wishText,
            PacketPreferences.KEY_REPLY_TYPE to firstReplyMode,
            PacketPreferences.KEY_REPLY_TEMPLATES to (if (redPacketReplyUsesText(firstReplyMode)) firstReplyText else ""),
            PacketPreferences.KEY_REPLY_TEXT to (if (redPacketReplyUsesText(firstReplyMode)) firstTemplate(firstReplyText) else ""),
            PacketPreferences.KEY_REPLY_MEDIA_PATHS to (if (firstReplyMode != RedPacketRuleConfig.REPLY_OFF && !redPacketReplyUsesText(firstReplyMode)) {
                firstReplyText.trim()
            } else {
                ""
            }),
            PacketPreferences.KEY_REPLY_ITEMS to (RedPacketRuleConfig.encodeReplySteps(cleanPrivateReplySteps)),
            PacketPreferences.KEY_REPLY_GROUP_ITEMS to (RedPacketRuleConfig.encodeReplySteps(cleanGroupReplySteps)),
            PacketPreferences.KEY_NOTIFY_TEXT to notifyText,
            PacketPreferences.KEY_NOTIFY_TOAST_TEXT to notifyToastText,
            PacketPreferences.KEY_NOTIFY_FAILED_TEXT to failText,
            PacketPreferences.KEY_NOTIFY_FAILED_TOAST_TEXT to failToastText,
            PacketPreferences.KEY_ANNOUNCE_TEXT to announceText,
            PacketPreferences.KEY_TIME_FORMAT to normalizedTimeFormat,
            RedPacketDefaultDelay.PRIVATE_KEY to (if (privateDelay.mode == -1) "" else privateDelay.encode()),
            RedPacketDefaultDelay.GROUP_KEY to (if (groupDelay.mode == -1) "" else groupDelay.encode()),
            PacketPreferences.KEY_REPLY_DELAY_VALUE to ((firstReplyDelayMs / 1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
            PacketPreferences.KEY_REPLY_DELAY_UNIT to 1,
            PacketPreferences.KEY_REPLY_CUSTOM_ENABLE to (firstReplyDelayMs > 0L),
            PacketPreferences.KEY_REPLY_RANDOM to (firstReply?.random ?: false),
        )
    }
}

internal class RedPacketDraftStore(
    private val sp: SharedPreferences,
    private val initial: Map<String, Any>,
) {
    private val stored = sp.all.filterKeys { it in initial }

    fun save(current: Map<String, Any>): String? {
        val changed = current.filter { (key, value) -> initial[key] != value }.keys.toMutableSet()
        if (changed.isEmpty()) return null
        // 私聊和群聊的旧键有继承关系。首次编辑回复时一并固定两个列表和兼容字段。
        val replyKeys = setOf(
            PacketPreferences.KEY_REPLY_ENABLE, PacketPreferences.KEY_REPLY_TYPE,
            PacketPreferences.KEY_REPLY_TEMPLATES, PacketPreferences.KEY_REPLY_TEXT,
            PacketPreferences.KEY_REPLY_MEDIA_PATHS, PacketPreferences.KEY_REPLY_ITEMS,
            PacketPreferences.KEY_REPLY_GROUP_ITEMS, PacketPreferences.KEY_REPLY_DELAY_VALUE,
            PacketPreferences.KEY_REPLY_DELAY_UNIT, PacketPreferences.KEY_REPLY_CUSTOM_ENABLE,
            PacketPreferences.KEY_REPLY_RANDOM,
        )
        if (changed.any { it in replyKeys }) changed += replyKeys
        if (PacketPreferences.KEY_NOTIFY_TEXT in changed) changed += PacketPreferences.KEY_NOTIFY_TOAST_TEXT
        if (PacketPreferences.KEY_NOTIFY_FAILED_TEXT in changed) changed += PacketPreferences.KEY_NOTIFY_FAILED_TOAST_TEXT
        if (PacketPreferences.KEY_KW_MODE in changed) changed += PacketPreferences.KEY_KEYWORDS
        val error = "保存失败，请核对红包设置后重试"
        return runCatching {
            val latest = sp.all
            if (changed.any { latest[it] != stored[it] && latest[it] != current[it] }) {
                return "其他入口已修改相关配置，请重新打开核对"
            }
            val editor = sp.edit()
            for (key in changed) {
                when (val value = current.getValue(key)) {
                    is Boolean -> editor.putBoolean(key, value)
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    else -> return error
                }
            }
            if (!editor.commit()) return error
            val written = sp.all
            if (changed.all { written[it] == current[it] }) null else error
        }.getOrElse { error }
    }
}
