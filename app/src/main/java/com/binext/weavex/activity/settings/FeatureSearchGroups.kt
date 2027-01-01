package com.binext.weavex.activity.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.binext.weavex.features.core.BaseFeature
import com.binext.weavex.features.core.FeatureIds as Id
import com.binext.weavex.features.core.FeaturesProvider
import com.binext.weavex.ui.style.RoundIconBox
import com.binext.weavex.ui.style.WxPalette
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Chevron_right
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

internal data class AiLink(val title: String, val hint: String, val target: String? = null)

internal data class FeatureSearchGroup(
    val category: FeatureCategory,
    val features: List<BaseFeature>,
    val links: List<AiLink> = emptyList(),
)

private fun aiLinks(term: String, items: List<BaseFeature>): List<AiLink> = buildList {
    fun matches(text: String) = text.contains(term, ignoreCase = true)
    if (matches("AI 助手") || matches("实验室")) {
        add(AiLink("AI 助手", "好友、群组、总结、说明与设置"))
        return@buildList
    }
    if (matches("AI 接口") || matches("模型") || matches("密钥") || matches("AI 设置") ||
        matches("API Key") || matches("AI 总开关")) {
        add(AiLink("AI 接口与总开关", "前往 AI 设置，手动配置连接", "ai.settings"))
    }
    for (item in items) {
        if (item.technicalId !in InternalFeatureGroups.ai || item.unavailableReason != null) continue
        val summary = item.technicalId == Id.ChatAiSummary
        if (!matches(item.name) && !(summary && listOf("聊天记录总结", "总结条数", "总结提示词").any(::matches))) continue
        val hint = when (item.technicalId) {
            Id.ChatAiSummary -> "设置总结条数和提示词，长按聊天输入栏使用"
            Id.AiAutoReplyFeature -> "在好友档案中单独开启或关闭自动回复"
            Id.AiGroupDigestFeature -> "在群组页选择要总结的群聊"
            Id.AiSuggestGesture -> "双击好友消息获取回复建议"
            else -> item.description.ifBlank { "在 AI 助手中查看使用说明" }
        }
        add(AiLink(item.name, hint, item.technicalId))
    }
}

internal fun searchGroups(query: String, items: List<BaseFeature>): List<FeatureSearchGroup> {
    val term = query.trim()
    if (term.isEmpty()) return emptyList()
    val matches = items.filter { feature ->
        feature.technicalId !in InternalFeatureGroups.ai && !feature.belongsTo(FeatureCategory.HIDDEN) &&
            feature.unavailableReason == null &&
            (feature.name.contains(term, true) || feature.displayName.contains(term, true) ||
                feature.description.contains(term, true) ||
                (feature.belongsTo(FeatureCategory.MEDIA) && "聊天".contains(term)) ||
                (feature.belongsTo(FeatureCategory.NOTIFICATIONS) && term == FeatureCategory.NOTIFICATIONS.title))
    }
    return FEATURE_CATEGORIES.mapNotNull { category ->
        if (category == FeatureCategory.AI) {
            val links = aiLinks(term, items)
            if (links.isEmpty()) null else FeatureSearchGroup(category, emptyList(), links)
        } else {
            val members = matches.filter { it.belongsTo(category) }
            if (members.isEmpty()) null else FeatureSearchGroup(category, FeatureDisplayOrder.sort(category.title, members))
        }
    }
}

@Composable
internal fun rememberFeatureSearchGroups(query: String): List<FeatureSearchGroup> =
    remember(query) { searchGroups(query, FeaturesProvider.ALL_HOOK_ITEMS) }

internal fun LazyListScope.featureSearchResults(
    groups: List<FeatureSearchGroup>,
    query: String,
    checked: Set<String>,
    onOpenCategory: (String, String?) -> Unit,
) {
    if (groups.isEmpty()) {
        item(key = "feature-search-empty") {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("没有找到匹配的功能", color = WxPalette.textSecondary(), fontSize = 13.sp)
            }
        }
    }
    if (groups.isNotEmpty()) {
        item(key = "feature-search-hint") {
            Text(
                text = "长按普通功能可定位至所属分类，点击 AI 结果查看对应入口",
                modifier = Modifier.padding(start = 12.dp, top = 10.dp),
                color = WxPalette.textSecondary(),
                fontSize = 12.sp,
            )
        }
    }
    for ((entry, features, links) in groups) {
        val category = entry.title
        item(key = "feature-search-group:$category") {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { onOpenCategory(category, features.firstOrNull()?.technicalId ?: links.firstOrNull()?.target) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val accent = entry.tint
                RoundIconBox(
                    icon = entry.icon,
                    tint = accent,
                    background = accent.copy(alpha = 0.12f),
                    size = 28,
                    iconSize = 16,
                )
                Text(
                    text = category,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = WxPalette.textPrimary(),
                )
                Text("${features.size + links.size} 项", fontSize = 12.sp, color = WxPalette.textSecondary())
                Icon(
                    imageVector = MaterialSymbols.Outlined.Chevron_right,
                    contentDescription = "打开$category",
                    modifier = Modifier.size(18.dp),
                    tint = WxPalette.textSecondary(),
                )
            }
        }
        itemsIndexed(links, key = { _, link -> "ai:${link.target}" }) { index, link ->
            Column(Modifier.groupedCardItem(index, links.size).fillMaxWidth()
                .clickable(role = Role.Button) { onOpenCategory(category, link.target) }
                .padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(link.title, fontSize = 14.sp, color = WxPalette.textPrimary())
                Text(link.hint, fontSize = 12.sp, color = WxPalette.textSecondary())
            }
        }
        itemsIndexed(features, key = { _, feature -> "feature-search-result:$category:${feature.technicalId}" }) { index, feature ->
            Column(Modifier.groupedCardItem(index, features.size)) {
                CatRow(feature, feature.technicalId in checked, query.trim()) {
                    onOpenCategory(category, feature.technicalId)
                }
            }
        }
    }
}
