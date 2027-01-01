package com.binext.weavex.activity.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import com.binext.weavex.constants.Preferences
import com.binext.weavex.features.core.BaseFeature
import com.binext.weavex.features.core.SwitchFeature
import com.binext.weavex.utils.HostInfo

internal val LocalFeatureStatistics = compositionLocalOf<FeatureStatistics> { error("Missing feature statistics") }

// 开关确认可能异步完成。回调只更新版本，不持有页面或 Activity。
private val revision = mutableIntStateOf(0)

internal fun refreshFeatureStatistics() {
    revision.intValue++
}

internal fun setHiddenContactsMaster(next: Boolean) {
    Preferences.hiddenContactsMasterEnabled = next
    check(Preferences.hiddenContactsMasterEnabled == next)
    VisibleHookItems.filterIsInstance<SwitchFeature>().forEach { feature ->
        if (SwitchFeature.CATEGORY_WITH_MASTER_SWITCH in feature.categories && feature.unavailableReason == null) {
            feature.isEnabled = next && feature.savedSelection
        }
    }
    refreshFeatureStatistics()
}

internal class FeatureStatistics(
    val available: List<BaseFeature>,
    val masterEnabled: Boolean,
    inHost: Boolean,
) {
    private val categories = FEATURE_CATEGORIES.map { it.first }
    private val members = categories.associateWith { category ->
        available.filter { category in it.categories }
    }
    // 跨分类入口保留在各自分类里，全局清单按第一个正式分类归属去重。
    val all = categories.flatMap { FeatureDisplayOrder.sort(it, members.getValue(it)) }.distinctBy { it.name }
    fun categoryOf(item: BaseFeature) = categories.first { it in item.categories }

    private fun blocked(item: BaseFeature) =
        !masterEnabled && SwitchFeature.CATEGORY_WITH_MASTER_SWITCH in item.categories

    val checked = all.filterIsInstance<SwitchFeature>().filter {
        if (inHost && !blocked(it)) it.isEnabled else it.savedSelection
    }.mapTo(mutableSetOf()) { it.name }

    val enabled = all.filter {
        it.name in checked && !blocked(it) && (!inHost || it.isActive)
    }.mapTo(mutableSetOf()) { it.name }

    val counts = members.mapValues { (_, rows) -> rows.count { it.name in enabled } to rows.size }
}

@Composable
internal fun rememberFeatureStatistics() = remember(revision.intValue) {
    FeatureStatistics(
        VisibleHookItems.filter { it.unavailableReason == null },
        Preferences.hiddenContactsMasterEnabled,
        runCatching { HostInfo.isHost }.getOrDefault(false),
    )
}
