package com.binext.weavex.features.items.moments

import org.json.JSONArray
import org.json.JSONObject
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
    fun encode() = JSONObject().put("id", id).put("title", title).put("enabled", enabled)
        .put("keywords", keywords).put("exclusions", exclusions).put("templates", templates)
        .put("random", random).put("matchAll", matchAll)
        .apply { if (id.startsWith("preset:")) put("presetVersion", PRESET_VERSION) }

    companion object {
        private const val PRESET_VERSION = 1
        private val byId by lazy { presets().associateBy { it.id } }

        fun decode(raw: String): List<MomentsCommentRule> = runCatching {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                val id = o.getString("id")
                val enabled = o.optBoolean("enabled", true)
                val random = o.optBoolean("random", true)
                // 旧内置场景直接使用当前整套预设。保存后标记版本，让本版新编辑的内容生效。
                val preset = byId[id]
                if (preset != null && o.optInt("presetVersion") < PRESET_VERSION) {
                    preset.copy(enabled = enabled, random = random)
                } else MomentsCommentRule(id, o.getString("title"), enabled,
                    o.optString("keywords"), o.optString("exclusions"), o.optString("templates"),
                    random, o.optBoolean("matchAll", false))
            }.take(50)
        }.getOrDefault(emptyList())

        fun encode(rules: List<MomentsCommentRule>) = JSONArray().apply {
            rules.forEach { put(it.encode()) }
        }.toString()

        const val DEFAULT_EXCLUSIONS = "去世，离世，逝世，悼念，哀悼，追思，忌日，讣告，安息，病危，住院，抢救，重病，事故，遇难，受伤，走失，安乐死，食物中毒"

        private fun words(input: String) = input.split(Regex("[\\r\\n,，;；]+"))
            .map { it.trim() }.filter { it.isNotEmpty() }

        data class Match(val rule: MomentsCommentRule?, val reason: String, val details: String)

        /** 预览和正式匹配共用纯函数。只有发送阶段才会随机选句或推进轮换位置。 */
        fun evaluate(rules: List<MomentsCommentRule>, text: String, blocked: String): Match {
            fun firstHit(raw: String) = words(raw).firstOrNull { text.contains(it, ignoreCase = true) }
            firstHit(blocked)?.let { return Match(null, "命中全局排除词", "全局排除「$it」，停止评论") }
            val details = mutableListOf<String>()
            for (rule in rules.sortedBy { it.isGeneral }) {
                if (!rule.enabled || rule.choices().isEmpty()) continue
                val trigger = firstHit(rule.keywords)
                if (trigger == null && !rule.isGeneral) continue
                val excluded = firstHit(rule.exclusions)
                if (excluded != null) {
                    details += "${rule.title} · 排除「$excluded」"
                    continue
                }
                details += if (trigger == null) "使用通用评论库" else "${rule.title} · 命中「$trigger」"
                return Match(rule, "", details.joinToString("\n"))
            }
            val reason = when {
                rules.none { it.enabled && it.choices().isNotEmpty() } -> "没有已启用且有内容的评论库"
                details.isNotEmpty() -> "命中场景排除词，无其他可用评论"
                else -> "未命中场景，通用评论库不可用"
            }
            return Match(null, reason, (details + reason).joinToString("\n"))
        }

        fun presetFor(rule: MomentsCommentRule): MomentsCommentRule? = byId[rule.id]

        // 强场景词及负面排除词；预设仅供选择，绝不自动启用。
        fun presets() = listOf(
            MomentsCommentRule(id = "preset:birthday", title = "生日祝福", keywords = "生日快乐,生日蛋糕,今天我生日,祝我生日快乐,祝自己生日快乐,又长大一岁,今天是我的生日", exclusions = "忌日,悼念,去世,病逝,冥诞,追思,祭奠",
                templates = "生日快乐！\n祝你平安喜乐！\n愿新的一岁顺顺利利！\n祝岁岁安康！\n愿所有美好如期而至！\n新的一岁，顺心如意！\n愿你天天都有好心情！"),
            MomentsCommentRule(id = "preset:wedding", title = "婚礼喜事", keywords = "结婚啦,新婚快乐,喜结连理,领证啦,我们的婚礼,我们领证了,今天结婚啦,喜结良缘,我们结婚了", exclusions = "离婚,分手,遗憾,取消婚礼,参加婚礼,参加朋友的婚礼,当伴娘,当伴郎,婚礼跟拍,退婚",
                templates = "恭喜恭喜！\n新婚快乐，幸福美满！\n祝百年好合！\n愿一路相伴，平安喜乐！\n祝未来的日子甜甜蜜蜜！\n恭喜二位！\n祝你们一直这么幸福！"),
            MomentsCommentRule(id = "preset:baby", title = "亲子成长", keywords = "满月快乐,宝宝满月,周岁快乐,宝宝生日,百日宴,宝宝出生啦,陪娃过周末,遛娃日常,亲子时光,陪孩子长大,带娃出游,晒娃日常", exclusions = "生病,住院,去世,流产,发烧,不舒服,摔伤",
                templates = "祝宝宝健康快乐成长！\n愿宝宝平安健康！\n小小的幸福，满满的爱！\n祝小朋友茁壮成长！\n愿每一天都充满快乐！\n好温馨呀\n一起长大的日子真好\n满满的幸福感"),
            MomentsCommentRule(id = "preset:festival", title = "节日祝福", keywords = "春节快乐,新年快乐,中秋快乐,端午安康,元宵快乐,国庆快乐,节日快乐,新春快乐,元旦快乐,元宵节快乐,中秋安康,新年好", exclusions = "悼念,哀悼,灾难,去世,节哀,祭奠,缅怀",
                templates = "节日快乐！\n祝平安喜乐！\n愿一切顺遂！\n祝阖家幸福！\n愿好事常伴！\n也祝你节日快乐！\n愿你和家人都平安喜乐！"),
            MomentsCommentRule(id = "preset:travel", title = "旅行风景", keywords = "旅行日记,旅途风景,打卡风景,出发去旅行,旅拍,沿途风景,周末露营,旅行随记,自驾游记,旅途随拍,一路风景", exclusions = "事故,遇险,灾难,受伤,行程取消,迷路,被困,踩雷",
                templates = "风景真美！\n一路好风景！\n看着就很治愈！\n享受美好的旅途！\n好喜欢这样的风景！\n这地方真不错\n看得我也想出门了"),
            MomentsCommentRule(id = "preset:food", title = "美食分享", keywords = "美食分享,今日美食,美食打卡,自己做的饭,今日晚餐,美食日记,今天下厨,周末探店,今日份美食,晚餐打卡,家常菜分享", exclusions = "食物中毒,过敏,难吃,踩雷,翻车,吃坏,避雷,拉肚子",
                templates = "看起来很不错！\n隔着屏幕都觉得香！\n好有食欲！\n好好享受美食！\n看着就很诱人！\n看着就香\n这顿吃得不错呀"),
            MomentsCommentRule(id = "preset:achievement", title = "成就喜讯", keywords = "顺利毕业,成功上岸,拿到证书,升职啦,获奖啦,顺利通过考试,顺利拿证,考试通过啦,成功入职,通过答辩,顺利结业", exclusions = "没通过,落榜,失败,被裁,遗憾,没能,未能,没拿到,未通过,未上岸,可惜",
                templates = "恭喜取得好成绩！\n努力终于有了回报！\n太棒了，继续加油！\n祝未来越来越好！\n为你感到高兴！\n真替你开心！\n恭喜呀，辛苦有了回报！"),
            MomentsCommentRule(id = "preset:sports", title = "运动健身", keywords = "跑步打卡,健身打卡,运动打卡,马拉松完赛,今日骑行,晨跑打卡,夜跑打卡,今天跑了,跑完半马,顺利完赛,登山打卡", exclusions = "受伤,摔伤,骨折,事故,住院,退赛,扭伤,生病",
                templates = "坚持就是胜利！\n状态真不错！\n为坚持点赞！\n继续加油！\n享受运动的快乐！\n这份坚持真不错\n运动状态真好"),
            MomentsCommentRule(id = "preset:pet", title = "宠物日常", keywords = "猫咪日常,狗狗日常,萌宠日常,晒猫,晒狗,我家毛孩子,我家猫咪,我家狗狗,吸猫日常,毛孩子日常", exclusions = "去世,走失,生病,受伤,安乐死,寻宠,寻狗,寻猫,丢了",
                templates = "太可爱了！\n好治愈呀！\n萌化了！\n小家伙真可爱！\n看着心情都变好了！\n看着就开心\n太招人喜欢了"),
            MomentsCommentRule(id = "preset:art", title = "摄影随拍", keywords = "摄影作品,摄影分享,摄影日记,绘画作品,手绘作品,画展打卡,今日随拍,随手拍的,镜头里的,今天的晚霞,随拍分享", exclusions = "盗图,抄袭,侵权,翻车,未经授权,请勿转载,盗用",
                templates = "很有感觉！\n很喜欢这个画面！\n真有美感！\n很有自己的风格！\n好喜欢这份创意！\n这张很有感觉\n喜欢这个色调")
        )
    }
}
