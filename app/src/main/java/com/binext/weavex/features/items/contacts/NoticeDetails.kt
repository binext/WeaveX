package com.binext.weavex.features.items.contacts

import android.content.SharedPreferences
import h.Hchat.hooks.items.groupleave.GroupLeaveMonitorSettings as Keys
import h.Hchat.hooks.items.membertitle.MemberTitleStore

internal enum class NoticePage(val title: String) {
    Style("提醒消息样式"), Join("默认进群回复"), Leave("默认退群回复"), Delivery("发送方式与延迟")
}

// 每层记录进入时的草稿。名单、模板和单群绑定独立保存，不参与返回还原。
internal data class NoticeEdit(val page: NoticePage, val before: NoticeDetails)

internal data class NoticeDetails(
    val joinEnabled: Boolean,
    val leftEnabled: Boolean,
    val leaveNoticeText: String,
    val inviteNoticeText: String,
    val wxidColor: String,
    val delaySeconds: String,
    val promptType: String,
    val bothOrder: String,
    val joinText: String,
    val leftText: String,
    val joinCardTitle: String,
    val joinCardDesc: String,
    val leftCardTitle: String,
    val leftCardDesc: String,
    val mediaOrder: String,
    val mediaSequence: String,
    val joinImages: String,
    val leftImages: String,
    val joinVoices: String,
    val leftVoices: String,
    val joinEmojis: String,
    val leftEmojis: String,
    val joinVideos: String,
    val leftVideos: String,
    val joinFiles: String,
    val leftFiles: String,
    val joinFavorites: String,
    val leftFavorites: String,
    val promptDelay: String,
    val imageDelay: String,
    val voiceDelay: String,
    val emojiDelay: String,
    val videoDelay: String,
    val fileDelay: String,
    val favoriteDelay: String,
) {
    companion object {
        fun read(sp: SharedPreferences) = NoticeDetails(
            joinEnabled = sp.getBoolean(Keys.KEY_JOIN_REPLY_ENABLE, Keys.DEFAULT_JOIN_REPLY_ENABLE),
            leftEnabled = sp.getBoolean(Keys.KEY_LEFT_REPLY_ENABLE, Keys.DEFAULT_LEFT_REPLY_ENABLE),
            leaveNoticeText = sp.getString(
                Keys.KEY_LEAVE_NOTICE_TEXT,
                Keys.DEFAULT_LEAVE_NOTICE_TEXT
            ) ?: Keys.DEFAULT_LEAVE_NOTICE_TEXT,
            inviteNoticeText = sp.getString(
                Keys.KEY_INVITE_NOTICE_TEXT,
                Keys.DEFAULT_INVITE_NOTICE_TEXT
            ) ?: Keys.DEFAULT_INVITE_NOTICE_TEXT,
            wxidColor = MemberTitleStore.cleanColor(
                sp.getString(
                    Keys.KEY_WXID_COLOR,
                    Keys.DEFAULT_WXID_COLOR
                )?.substringBefore(',')
            ).ifEmpty { Keys.DEFAULT_WXID_COLOR },
            delaySeconds = sp.getInt(Keys.KEY_DELAY_SECONDS, Keys.DEFAULT_DELAY_SECONDS).toString(),
            promptType = sp.getString(Keys.KEY_PROMPT_TYPE, Keys.DEFAULT_PROMPT_TYPE) ?: Keys.DEFAULT_PROMPT_TYPE,
            bothOrder = sp.getString(Keys.KEY_BOTH_ORDER, Keys.DEFAULT_BOTH_ORDER) ?: Keys.DEFAULT_BOTH_ORDER,
            joinText = sp.getString(Keys.KEY_JOIN_TEXT, Keys.DEFAULT_JOIN_TEXT) ?: Keys.DEFAULT_JOIN_TEXT,
            leftText = sp.getString(Keys.KEY_LEFT_TEXT, Keys.DEFAULT_LEFT_TEXT) ?: Keys.DEFAULT_LEFT_TEXT,
            joinCardTitle = sp.getString(Keys.KEY_JOIN_CARD_TITLE, Keys.DEFAULT_JOIN_CARD_TITLE) ?: Keys.DEFAULT_JOIN_CARD_TITLE,
            joinCardDesc = sp.getString(Keys.KEY_JOIN_CARD_DESC, Keys.DEFAULT_JOIN_CARD_DESC) ?: Keys.DEFAULT_JOIN_CARD_DESC,
            leftCardTitle = sp.getString(Keys.KEY_LEFT_CARD_TITLE, Keys.DEFAULT_LEFT_CARD_TITLE) ?: Keys.DEFAULT_LEFT_CARD_TITLE,
            leftCardDesc = sp.getString(Keys.KEY_LEFT_CARD_DESC, Keys.DEFAULT_LEFT_CARD_DESC) ?: Keys.DEFAULT_LEFT_CARD_DESC,
            mediaOrder = sp.getString(Keys.KEY_MEDIA_ORDER, Keys.DEFAULT_MEDIA_ORDER) ?: Keys.DEFAULT_MEDIA_ORDER,
            mediaSequence = sp.getString(Keys.KEY_MEDIA_SEQUENCE, Keys.DEFAULT_MEDIA_SEQUENCE) ?: Keys.DEFAULT_MEDIA_SEQUENCE,
            joinImages = sp.getString(Keys.KEY_JOIN_IMAGE_PATHS, "").orEmpty(),
            leftImages = sp.getString(Keys.KEY_LEFT_IMAGE_PATHS, "").orEmpty(),
            joinVoices = sp.getString(Keys.KEY_JOIN_VOICE_PATHS, "").orEmpty(),
            leftVoices = sp.getString(Keys.KEY_LEFT_VOICE_PATHS, "").orEmpty(),
            joinEmojis = sp.getString(Keys.KEY_JOIN_EMOJI_PATHS, "").orEmpty(),
            leftEmojis = sp.getString(Keys.KEY_LEFT_EMOJI_PATHS, "").orEmpty(),
            joinVideos = sp.getString(Keys.KEY_JOIN_VIDEO_PATHS, "").orEmpty(),
            leftVideos = sp.getString(Keys.KEY_LEFT_VIDEO_PATHS, "").orEmpty(),
            joinFiles = sp.getString(Keys.KEY_JOIN_FILE_PATHS, "").orEmpty(),
            leftFiles = sp.getString(Keys.KEY_LEFT_FILE_PATHS, "").orEmpty(),
            joinFavorites = sp.getString(Keys.KEY_JOIN_FAVORITE_PATHS, "").orEmpty(),
            leftFavorites = sp.getString(Keys.KEY_LEFT_FAVORITE_PATHS, "").orEmpty(),
            promptDelay = sp.getInt(Keys.KEY_PROMPT_DELAY_MS, Keys.DEFAULT_PROMPT_DELAY_MS).toString(),
            imageDelay = sp.getInt(Keys.KEY_IMAGE_DELAY_MS, Keys.DEFAULT_MEDIA_DELAY_MS).toString(),
            voiceDelay = sp.getInt(Keys.KEY_VOICE_DELAY_MS, Keys.DEFAULT_MEDIA_DELAY_MS).toString(),
            emojiDelay = sp.getInt(Keys.KEY_EMOJI_DELAY_MS, Keys.DEFAULT_MEDIA_DELAY_MS).toString(),
            videoDelay = sp.getInt(Keys.KEY_VIDEO_DELAY_MS, Keys.DEFAULT_MEDIA_DELAY_MS).toString(),
            fileDelay = sp.getInt(Keys.KEY_FILE_DELAY_MS, Keys.DEFAULT_MEDIA_DELAY_MS).toString(),
            favoriteDelay = sp.getInt(Keys.KEY_FAVORITE_DELAY_MS, Keys.DEFAULT_MEDIA_DELAY_MS).toString(),
        )
    }
}
