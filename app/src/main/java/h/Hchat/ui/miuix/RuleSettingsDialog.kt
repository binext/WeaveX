package h.Hchat.ui.miuix

import android.content.Context
import androidx.compose.runtime.*
import com.binext.weavex.ui.utils.showSettingsDialog

internal fun showRuleSettings(host: Context, content: @Composable (() -> Unit) -> Unit) {
    // 文件选择器需要宿主 Activity，不能把弹窗的主题包装 Context 当作宿主。
    showSettingsDialog(host) {
        val back = remember { SettingsBackHandlerRegistry() }
        DisposableEffect(back) {
            navigateBack = back::handle
            onDispose {
                navigateBack = null
                back.clear()
            }
        }
        CompositionLocalProvider(
            LocalSettingsBackHandlerRegistry provides back,
            LocalPanelPicker provides true,
            LocalWcxRuleStyle provides true,
        ) {
            HchatMiuixTheme(host) { content(onDismiss) }
        }
    }
}
