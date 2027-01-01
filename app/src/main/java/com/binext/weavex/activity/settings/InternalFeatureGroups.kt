package com.binext.weavex.activity.settings

import com.binext.weavex.features.core.FeatureIds as Id
import com.binext.weavex.features.core.FeaturesProvider
import com.binext.weavex.features.core.BaseFeature

/** AI 子项由专属页面管理，保留原始注册和执行顺序。 */
internal object InternalFeatureGroups {
    val ai = setOf(
        Id.AiWorkbenchMenuEntry,
        Id.AiAutoReplyFeature,
        Id.AiSuggestGesture,
        Id.AiGroupDigestFeature,
        Id.AiProfileContactEntries,
        Id.ChatAiSummary,
        Id.AiTodoExtract,
        Id.AiReplyDraft,
        Id.AiChatQa,
        Id.AiGroupAnnounce,
        Id.AiMomentsCopy,
        Id.AiMessagePolish,
        Id.AiUnreadDigest,
        Id.AiTodayDigest,
        Id.AiContactRemark,
        Id.AiImageTranslate,
        Id.AiWeeklyReport,
        Id.AiSearchChat,
        Id.AiGroupMinutes,
        Id.AiNeedReply,
        Id.AiLongMessageDigest,
        Id.AiMomentsComment,
        Id.DailyReportFeature,
        Id.AutoIncrementalFeature,
    )
}

internal val VisibleHookItems: List<BaseFeature>
    get() = FeaturesProvider.ALL_HOOK_ITEMS.filterNot { it.technicalId in InternalFeatureGroups.ai }

/** 仅投影显示归属，执行层仍使用登记时的原分类。 */
internal fun BaseFeature.belongsTo(category: FeatureCategory) =
    categories.any { FeatureCategory.resolve(it) == category }
