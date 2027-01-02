package com.binext.weavex.features.items.contacts

import androidx.activity.ComponentActivity
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast

/**
 * 群成员变动提醒（入口）。
 *
 * 监控仍由原引擎注册，页面直接使用 WeaveX 设置弹窗。
 */
@Feature(
    name = "群成员变动提醒",
    categories = ["群聊"],
    description = "进群、退群提醒"
)
object GroupMemberChangeEntry : ClickableFeature() {

    // 旧的同名偏好不代表任何实际提醒，尤其不能作为群内发送授权。
    override val noSwitchWidget = true
    internal override val savedSelection: Boolean get() = false

    private const val TAG = "GroupMemberChangeEntry"

    override fun onClick(context: ComponentActivity) {
        val shown = runCatching {
            val ready = h.Hchat.ui.UIRegistry.get().getAllProviders().any {
                it.featureId() == h.Hchat.hooks.items.groupleave.GroupLeaveMonitorFeature.ID
            }
            if (ready) showGroupNoticeSettings(context)
            ready
        }.onFailure {
            WeLogger.e(TAG, "打开群成员变动提醒失败", it)
        }.getOrDefault(false)
        if (!shown) showToast("设置页未就绪，请稍后重试")
    }
}
