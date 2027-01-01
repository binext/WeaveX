package com.binext.weavex.activity.settings

import com.binext.weavex.features.FeatureCatalog
import com.binext.weavex.features.core.BaseFeature
import com.binext.weavex.features.core.FeatureIds as Id
import java.io.File

// 用声明构造轻量条目，不初始化真实 Hook 或访问微信。
fun main(args: Array<String>) {
    val rows = File(args.single()).readLines().map { it.split('\t') }
    val entries = FeatureCatalog.resolve(rows.map { it[0] to it[1] }).associateBy(FeatureCatalog::qualifiedName)
    val items = rows.reversed().map { (source, label, cats) ->
        object : BaseFeature() {}.apply {
            name = label
            technicalId = entries.getValue(source).id
            categories = cats.split(',')
        }
    }
    val ordinary = items.filterNot { it.technicalId in InternalFeatureGroups.ai }
    check(items.size - ordinary.size == 24)
    val categories = FeatureCategory.entries
    check(categories.size == 16 && categories[4] == FeatureCategory.PAYMENT)
    check(categories[5] == FeatureCategory.AI && categories[9] == FeatureCategory.NOTIFICATIONS)
    val sections = categories.associateWith { category ->
        val members = ordinary.filter { it.belongsTo(category) }
        val groups = FeatureDisplayOrder.sections(category.title, members)
        check(groups.none { it.title == "其他" })
        check(FeatureDisplayOrder.sections(category.title, members.reversed()) == groups)
        groups
    }
    val groups = sections.values.flatten()
    val placements = groups.flatMap { it.items }
    val ids = placements.map { it.technicalId }
    check(groups.size == 59 && ids.size == 261 && ids.toSet().size == 260)
    check(ids.groupingBy { it }.eachCount().filterValues { it > 1 } == mapOf(Id.HideContacts to 2))
    val internal = ordinary.filterNot { it.technicalId in ids }
    check(internal.size == 40 && internal.all { it.categories == listOf("API") })
    check(sections.getValue(FeatureCategory.NOTIFICATIONS).map { it.title to it.items.size } ==
        listOf("通知设置" to 3, "来电与通话" to 4))
    val future = object : BaseFeature() {}.apply { name = "未排位"; technicalId = "wx.9999" }
    val chat = sections.getValue(FeatureCategory.CHAT).flatMap { it.items }
    check(FeatureDisplayOrder.sections("聊天", listOf(future) + chat).last() ==
        FeatureDisplayOrder.Section("其他", listOf(future)))
    check(searchGroups("隐藏联系人", items).flatMap { it.features }.none { it.belongsTo(FeatureCategory.HIDDEN) })
    for (term in listOf("总结条数", "总结提示词")) {
        check(searchGroups(term, items).single().links.single().target == Id.ChatAiSummary)
    }
    check(searchGroups("实验室", items).single().category == FeatureCategory.AI)
    check(searchGroups("音视频通话", items).first { it.category == FeatureCategory.NOTIFICATIONS }.features.size == 4)
    check(searchGroups("通知与通话", items).single().features.size == 7)
    println("Navigation OK, ${ids.size} placements in ${groups.size} sections")
}
