package com.binext.weavex.ui.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 长表单、选群和模板列表共用同一个窗口。每层由调用方保留自己的列表位置。 */
@Composable
internal fun SettingsListPanel(
    title: String,
    state: LazyListState,
    actions: @Composable () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    AlertDialogContent(
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier.heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.75f),
        reserveFooter = true,
        text = {
            Box(Modifier.fillMaxWidth()) {
                LazyColumn(Modifier.fillMaxWidth(), state = state, content = content)
                SettingsScrollHint(state)
            }
        },
        confirmButton = actions,
    )
}

@Composable
internal fun SettingsPanelActions(
    primaryText: String,
    onPrimaryClick: () -> Unit,
    secondaryText: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    middleText: String? = null,
    onMiddleClick: (() -> Unit)? = null,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
    ) {
        val compact = middleText != null && onMiddleClick != null
        val padding = PaddingValues(horizontal = if (compact) 10.dp else 16.dp, vertical = 8.dp)
        if (secondaryText != null && onSecondaryClick != null) {
            TextButton(onClick = onSecondaryClick, contentPadding = padding) { Text(secondaryText) }
        }
        if (middleText != null && onMiddleClick != null) {
            TextButton(onClick = onMiddleClick, contentPadding = padding) { Text(middleText) }
        }
        Button(onClick = onPrimaryClick, contentPadding = padding) { Text(primaryText) }
    }
}
