package com.binext.weavex.activity.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import com.binext.weavex.constants.Preferences
import com.binext.weavex.features.core.BaseFeature
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.ai.AiConfig
import com.binext.weavex.utils.TargetProcesses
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

internal val BaseFeature.hasSettingsSwitch: Boolean
    get() = this is SwitchFeature && !(this is ClickableFeature && noSwitchWidget)

internal class FeatureStatistics(
    available: List<BaseFeature>,
    val masterEnabled: Boolean,
    inHost: Boolean,
) {
    val members = FEATURE_CATEGORIES.associate { category ->
        category.title to available.filter { it.belongsTo(category) }
    }
    val all = members.flatMap { (category, rows) -> FeatureDisplayOrder.sort(category, rows) }
        .distinctBy { it.technicalId }
    fun categoryOf(item: BaseFeature) = FEATURE_CATEGORIES.first { item.belongsTo(it) }.title

    val switches = all.filterIsInstance<SwitchFeature>().filter { it.hasSettingsSwitch }
    val checked = switches.filter { it.savedSelection }.mapTo(mutableSetOf()) { it.technicalId }
    // isActive 只代表本进程已加载。进程外不凭历史开关推断是否运行。
    val loaded = if (inHost) switches.filter { it.isActive }.mapTo(mutableSetOf()) { it.technicalId } else null

    val counts = members.mapValues { (_, rows) ->
        rows.count { it.technicalId in checked } to rows.count { it.hasSettingsSwitch }
    }

    val aiStatus = when {
        !AiConfig.isMasterEnabled -> "未开启"
        !AiConfig.isConfigured -> "待配置"
        else -> "已配置"
    }

    fun status(item: BaseFeature): String = when {
        !item.hasSettingsSwitch -> "入口"
        item.technicalId !in checked -> "未选"
        !masterEnabled && item.belongsTo(FeatureCategory.HIDDEN) -> "已选 · 暂停"
        else -> "已选"
    }

    companion object {
        fun snapshot() = FeatureStatistics(
            VisibleHookItems.filter { it.unavailableReason == null },
            Preferences.hiddenContactsMasterEnabled,
            runCatching { HostInfo.isHost && TargetProcesses.isInMain }.getOrDefault(false),
        )
    }
}

@Composable
internal fun rememberFeatureStatistics() = remember(revision.intValue) { FeatureStatistics.snapshot() }
