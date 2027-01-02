package com.binext.weavex.ui.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Info

@Composable
internal fun SettingsPanelHint(message: String) {
    val color = SettingsSurfaces.secondary()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(MaterialSymbols.Outlined.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = color)
        Text(message, color = color, fontSize = 12.sp, lineHeight = 17.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Normal)
    }
}

/** 长表单、选群和模板列表共用同一个窗口。每层由调用方保留自己的列表位置。 */
@Composable
internal fun SettingsListPanel(
    title: String,
    state: LazyListState,
    actions: @Composable () -> Unit,
    hint: String? = null,
    content: LazyListScope.() -> Unit,
) {
    AlertDialogContent(
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (hint != null) SettingsPanelHint(hint)
            }
        },
        modifier = Modifier.heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.75f),
        reserveFooter = true,
        text = {
            SettingsTokenScope {
                Box(Modifier.fillMaxWidth()) {
                    LazyColumn(Modifier.fillMaxWidth(), state = state, content = content)
                    SettingsScrollHint(state)
                }
            }
        },
        confirmButton = actions,
    )
}

/** 只恢复当前草稿，提交仍由所在面板负责。 */
internal class SettingsReset(val scope: String, val applyDefaults: () -> Unit)

@Composable
internal fun SettingsPanelActions(
    primaryText: String,
    onPrimaryClick: () -> Unit,
    secondaryText: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    middleText: String? = null,
    onMiddleClick: (() -> Unit)? = null,
    primaryEnabled: Boolean = true,
    reset: SettingsReset? = null,
) {
    if (reset != null) {
        var confirming by remember { mutableStateOf(false) }
        if (confirming) {
            Dialog(onDismissRequest = { confirming = false }) {
                AlertDialogContent(
                    title = { Text("恢复默认设置？") },
                    text = { Text(reset.scope + "仅修改草稿，保存后生效。") },
                    dismissButton = { TextButton(onClick = { confirming = false }) { Text("取消") } },
                    confirmButton = {
                        Button(onClick = {
                            confirming = false
                            reset.applyDefaults()
                        }) { Text("恢复默认") }
                    },
                )
            }
        }
        SettingsActionRow(primaryText, onPrimaryClick, secondaryText, onSecondaryClick,
            "恢复默认", { confirming = true }, primaryEnabled)
    } else {
        SettingsActionRow(primaryText, onPrimaryClick, secondaryText, onSecondaryClick,
            middleText, onMiddleClick, primaryEnabled)
    }
}

@Composable
private fun SettingsActionRow(
    primaryText: String, onPrimaryClick: () -> Unit,
    secondaryText: String?, onSecondaryClick: (() -> Unit)?,
    middleText: String?, onMiddleClick: (() -> Unit)?, primaryEnabled: Boolean,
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
        Button(onClick = onPrimaryClick, enabled = primaryEnabled, contentPadding = padding) { Text(primaryText) }
    }
}
