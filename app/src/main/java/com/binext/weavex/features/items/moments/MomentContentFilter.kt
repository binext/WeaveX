package com.binext.weavex.features.items.moments

import h.Hchat.hooks.api.sns.SnsContentTypes

/** 用微信时间线内容类型筛选，媒体附件的 type 属于另一套编号。 */
internal enum class MomentContentFilter(val label: String) {
    TEXT("文字"), IMAGE("图片/图文"), LIVE_PHOTO("实况照片"), VIDEO("直接视频"),
    LINK("网页链接"), ARTICLE("公众号文章"), VIDEO_LINK("视频分享"), MUSIC("音乐"), FINDER("视频号"),
    LIVE("直播"), NOTE("笔记"), SINGLE_PAGE("小程序单页"), LITE("轻应用"),
    AUDIO("音乐分享"), OTHER_REST("其他类型"), UNKNOWN("未知");

    companion object {
        private val splitFromOther = setOf(FINDER, LIVE, NOTE, SINGLE_PAGE, LITE, AUDIO, OTHER_REST).map { it.name }
        fun expand(selection: Set<String>): Set<String> =
            if ("OTHER" in selection) selection - "OTHER" + splitFromOther else selection

        // 3240 的 SnsUtil 和单页点击处理都按 30 进入小程序。41 仍是轻应用。
        // 网页的 ContentObj.g（字段 4）是跳转地址。只认文章地址，避免把公众号主页、活动页或嵌套链接算作文章。
        private fun isArticle(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
            if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) return false
            if (!uri.host.equals("mp.weixin.qq.com", true) || uri.rawUserInfo != null) return false
            val path = uri.rawPath.orEmpty()
            return (path.startsWith("/s/") && path.length > 3) ||
                (path in setOf("/s", "/mp/appmsg/show") && !uri.rawQuery.isNullOrBlank())
        }

        fun classify(raw: Int, url: String? = null): MomentContentFilter = when (raw) {
            3 -> if (isArticle(url)) ARTICLE else LINK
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

        fun mismatch(raw: Int?, selection: Set<String>, url: String? = null): String? {
            if (selection.isEmpty()) return null
            if (raw == null) return "无法读取动态类型"
            val kind = classify(raw, url)
            val selected = expand(selection)
            if (kind.name in selected) return null
            val actual = if (kind == UNKNOWN || kind == OTHER_REST) "${kind.label}（$raw）" else kind.label
            return "类型不匹配 · $actual\n已选：" + entries.filter { it.name in selected }.joinToString("、") { it.label }
        }
    }
}
