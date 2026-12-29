package com.binext.weavex.features.items.moments

import h.Hchat.hooks.api.sns.SnsContentTypes

/** 用微信时间线内容类型筛选，媒体附件的 type 属于另一套编号。 */
internal enum class MomentContentFilter(val label: String) {
    TEXT("文字"), IMAGE("图片/图文"), LIVE_PHOTO("实况照片"), VIDEO("直接视频"),
    LINK("网页/文章"), VIDEO_LINK("视频分享"), MUSIC("音乐"), FINDER("视频号"),
    LIVE("直播"), NOTE("笔记"), SINGLE_PAGE("单页分享"), LITE("轻应用"),
    AUDIO("音乐分享"), OTHER_REST("其他类型"), UNKNOWN("未知");

    companion object {
        private val splitFromOther = setOf(FINDER, LIVE, NOTE, SINGLE_PAGE, LITE, AUDIO, OTHER_REST).map { it.name }
        fun expand(selection: Set<String>): Set<String> =
            if ("OTHER" in selection) selection - "OTHER" + splitFromOther else selection

        fun classify(raw: Int): MomentContentFilter = when (raw) {
            28, 36 -> FINDER
            34 -> LIVE
            26 -> NOTE
            30 -> SINGLE_PAGE
            41 -> LITE
            42, 47, 51 -> AUDIO
            else -> when (val previous = SnsContentTypes.classify(raw).name) {
                "OTHER" -> OTHER_REST
                else -> entries.firstOrNull { it.name == previous } ?: UNKNOWN
            }
        }

        fun mismatch(raw: Int?, selection: Set<String>): String? {
            if (selection.isEmpty()) return null
            if (raw == null) return "无法读取动态类型"
            val kind = classify(raw)
            val selected = expand(selection)
            if (kind.name in selected) return null
            val actual = if (kind == UNKNOWN || kind == OTHER_REST) "${kind.label}（$raw）" else kind.label
            return "类型不匹配 · $actual\n已选：" + entries.filter { it.name in selected }.joinToString("、") { it.label }
        }
    }
}
