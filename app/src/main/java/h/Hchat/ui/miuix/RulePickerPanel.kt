package h.Hchat.ui.miuix

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.binext.weavex.ui.content.SettingsListPanel
import com.binext.weavex.ui.content.SettingsPanelActions
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior

// 仅从多层设置弹窗进入时切换承载方式，查询与筛选仍由原选择器维护。
internal val LocalPanelPicker = staticCompositionLocalOf { false }

@Composable
internal fun RulePickerPanel(
    title: String,
    state: LazyListState,
    actions: @Composable () -> Unit,
    hint: String? = null,
    content: LazyListScope.() -> Unit,
) {
    if (LocalPanelPicker.current) {
        SettingsListPanel(title, state, actions, hint = hint, content = content)
        return
    }
    val scroll = MiuixScrollBehavior()
    PageScaffold(
        title = title, largeTitle = title, scrollBehavior = scroll,
        bottomBar = { actions() },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
            state = state,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 84.dp,
            ),
            content = content,
        )
    }
}

@Composable
internal fun RulePickerActions(
    primaryText: String,
    onPrimaryClick: () -> Unit,
    secondaryText: String?,
    onSecondaryClick: () -> Unit,
    middleText: String? = null,
    onMiddleClick: (() -> Unit)? = null,
) {
    if (LocalPanelPicker.current) {
        SettingsPanelActions(primaryText, onPrimaryClick, secondaryText, onSecondaryClick, middleText, onMiddleClick)
    } else {
        BottomActionBar(primaryText, onPrimaryClick, secondaryText, onSecondaryClick, middleText, onMiddleClick)
    }
}
