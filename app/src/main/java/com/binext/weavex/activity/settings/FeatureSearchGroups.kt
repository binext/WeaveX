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
import com.binext.weavex.ui.style.RoundIconBox
import com.binext.weavex.ui.style.WxPalette
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Chevron_right
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

internal data class FeatureSearchGroup(val category: String, val features: List<BaseFeature>)

@Composable
internal fun rememberFeatureSearchGroups(query: String): List<FeatureSearchGroup> {
    val term = query.trim()
    return remember(term) {
        if (term.isEmpty()) return@remember emptyList()
        val matches = VisibleHookItems.filter { feature ->
            feature.unavailableReason == null &&
                "密友功能" !in feature.categories &&
                (feature.name.contains(term, ignoreCase = true) ||
                    feature.displayName.contains(term, ignoreCase = true) ||
                    feature.description.contains(term, ignoreCase = true) ||
                    // 旧分类名仍可搜到迁出的媒体功能，结果只展示在新分类下。
                    ("媒体与文件" in feature.categories && "聊天".contains(term)) ||
                    feature.categories.any { it.contains(term, ignoreCase = true) })
        }
        FEATURE_CATEGORIES.mapNotNull { (category, _) ->
            val members = matches.filter { category in it.categories }
            if (members.isEmpty()) null else FeatureSearchGroup(category, FeatureDisplayOrder.sort(category, members))
        }
    }
}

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
                text = "长按功能可定位至所属分类",
                modifier = Modifier.padding(start = 12.dp, top = 10.dp),
                color = WxPalette.textSecondary(),
                fontSize = 12.sp,
            )
        }
    }
    for ((category, features) in groups) {
        item(key = "feature-search-group:$category") {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { onOpenCategory(category, features.first().name) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val index = FEATURE_CATEGORIES.indexOfFirst { it.first == category }
                val accent = CATEGORY_COLORS[index % CATEGORY_COLORS.size]
                RoundIconBox(
                    icon = FEATURE_CATEGORIES[index].second,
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
                Text("${features.size} 项", fontSize = 12.sp, color = WxPalette.textSecondary())
                Icon(
                    imageVector = MaterialSymbols.Outlined.Chevron_right,
                    contentDescription = "打开$category",
                    modifier = Modifier.size(18.dp),
                    tint = WxPalette.textSecondary(),
                )
            }
        }
        itemsIndexed(features, key = { _, feature -> "feature-search-result:$category:${feature.name}" }) { index, feature ->
            Column(Modifier.groupedCardItem(index, features.size)) {
                CatRow(feature, feature.name in checked, query.trim()) {
                    onOpenCategory(category, feature.name)
                }
            }
        }
    }
}
