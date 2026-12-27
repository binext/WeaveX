package com.binext.weavex.features.items.moments

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/** 自定义和场景预设共用同一规则结构，列表第一条命中生效。 */
internal data class MomentsCommentRule(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val enabled: Boolean = true,
    val keywords: String = "",
    val exclusions: String = "",
    val templates: String = "",
    val random: Boolean = true,
    val matchAll: Boolean = false,
) {
    val isGeneral get() = matchAll && keywords.isBlank()
    fun choices() = templates.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().toList()
    private fun words(input: String) = input.split(Regex("[\\r\\n,，;；]+")).map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
    fun matches(text: String): Boolean {
        if (!enabled || choices().isEmpty()) return false
        val lower = text.lowercase(Locale.ROOT)
        if (words(exclusions).any { it in lower }) return false
        val include = words(keywords)
        return if (include.isEmpty()) matchAll else include.any { it in lower }
    }
    fun encode() = JSONObject().put("id", id).put("title", title).put("enabled", enabled)
        .put("keywords", keywords).put("exclusions", exclusions).put("templates", templates)
        .put("random", random).put("matchAll", matchAll)

    companion object {
        fun decode(raw: String): List<MomentsCommentRule> = runCatching {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                MomentsCommentRule(o.getString("id"), o.getString("title"), o.optBoolean("enabled", true),
                    o.optString("keywords"), o.optString("exclusions"), o.optString("templates"),
                    o.optBoolean("random", true), o.optBoolean("matchAll", false))
            }.take(50)
        }.getOrDefault(emptyList())

        fun encode(rules: List<MomentsCommentRule>) = JSONArray().apply {
            rules.forEach { put(it.encode()) }
        }.toString()

        fun select(rules: List<MomentsCommentRule>, text: String) =
            rules.firstOrNull { !it.isGeneral && it.matches(text) }
                ?: rules.firstOrNull { it.isGeneral && it.matches(text) }

        fun presetFor(rule: MomentsCommentRule): MomentsCommentRule? = presets().firstOrNull {
            it.id == rule.id || (it.title == rule.title && it.keywords == rule.keywords)
        }

        // 强场景词及负面排除词；预设仅供选择，绝不自动启用。
        fun presets() = listOf(
            MomentsCommentRule(id = "preset:birthday", title = "生日祝福", keywords = "生日快乐,生日蛋糕,今天我生日,祝我生日快乐", exclusions = "忌日,悼念,去世,病逝",
                templates = "生日快乐！\n祝你平安喜乐！\n愿新的一岁顺顺利利！\n祝岁岁安康！\n愿所有美好如期而至！"),
            MomentsCommentRule(id = "preset:wedding", title = "婚礼喜事", keywords = "结婚啦,新婚快乐,喜结连理,领证啦,我们的婚礼", exclusions = "离婚,分手,遗憾,取消婚礼",
                templates = "恭喜恭喜！\n新婚快乐，幸福美满！\n祝百年好合！\n愿一路相伴，平安喜乐！\n祝未来的日子甜甜蜜蜜！"),
            MomentsCommentRule(id = "preset:baby", title = "宝宝成长", keywords = "满月快乐,周岁快乐,宝宝生日,百日宴,宝宝出生啦", exclusions = "生病,住院,去世,流产",
                templates = "祝宝宝健康快乐成长！\n愿宝宝平安健康！\n小小的幸福，满满的爱！\n祝小朋友茁壮成长！\n愿每一天都充满快乐！"),
            MomentsCommentRule(id = "preset:festival", title = "节日祝福", keywords = "春节快乐,新年快乐,中秋快乐,端午安康,元宵快乐,国庆快乐,节日快乐", exclusions = "悼念,哀悼,灾难,去世",
                templates = "节日快乐！\n祝平安喜乐！\n愿一切顺遂！\n祝阖家幸福！\n愿好事常伴！"),
            MomentsCommentRule(id = "preset:travel", title = "旅行风景", keywords = "旅行日记,旅途风景,打卡风景,出发去旅行,旅拍,沿途风景", exclusions = "事故,遇险,灾难,受伤",
                templates = "风景真美！\n一路好风景！\n看着就很治愈！\n享受美好的旅途！\n好喜欢这样的风景！"),
            MomentsCommentRule(id = "preset:food", title = "美食分享", keywords = "美食分享,今日美食,美食打卡,自己做的饭,今日晚餐,美食日记", exclusions = "食物中毒,过敏,难吃,踩雷",
                templates = "看起来很不错！\n隔着屏幕都觉得香！\n好有食欲！\n好好享受美食！\n看着就很诱人！"),
            MomentsCommentRule(id = "preset:achievement", title = "工作成就", keywords = "顺利毕业,成功上岸,拿到证书,升职啦,获奖啦,顺利通过考试", exclusions = "没通过,落榜,失败,被裁,遗憾",
                templates = "恭喜取得好成绩！\n努力终于有了回报！\n太棒了，继续加油！\n祝未来越来越好！\n为你感到高兴！"),
            MomentsCommentRule(id = "preset:sports", title = "运动健身", keywords = "跑步打卡,健身打卡,运动打卡,马拉松完赛,今日骑行", exclusions = "受伤,摔伤,骨折,事故,住院",
                templates = "坚持就是胜利！\n状态真不错！\n为坚持点赞！\n继续加油！\n享受运动的快乐！"),
            MomentsCommentRule(id = "preset:pet", title = "宠物日常", keywords = "猫咪日常,狗狗日常,萌宠日常,晒猫,晒狗,我家毛孩子", exclusions = "去世,走失,生病,受伤,安乐死",
                templates = "太可爱了！\n好治愈呀！\n萌化了！\n小家伙真可爱！\n看着心情都变好了！"),
            MomentsCommentRule(id = "preset:art", title = "摄影艺术", keywords = "摄影作品,摄影分享,摄影日记,绘画作品,手绘作品,画展打卡", exclusions = "盗图,抄袭,侵权,翻车",
                templates = "很有感觉！\n很喜欢这个画面！\n真有美感！\n很有自己的风格！\n好喜欢这份创意！")
        )
    }
}
