package com.binext.weavex.ui.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** 编辑器只负责窗口内的布局。调用方保管草稿，确认写入后再关闭。 */
@Composable
internal fun SettingsEditor(
    title: String,
    onCancel: () -> Unit,
    canSave: Boolean,
    onSave: () -> Unit,
    longForm: Boolean = false,
    reset: SettingsReset? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialogContent(
        title = { Text(title) },
        modifier = if (longForm) {
            Modifier.heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.75f)
        } else Modifier,
        reserveFooter = true,
        text = {
            val scroll = rememberScrollState()
            SettingsTokenScope {
                Box(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(scroll),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = content,
                    )
                    SettingsScrollHint(scroll)
                }
            }
        },
        confirmButton = {
            SettingsPanelActions("保存", onSave, "取消", onCancel, primaryEnabled = canSave, reset = reset)
        },
    )
}

internal fun String.unsignedIntIn(range: IntRange): Int? =
    takeIf { raw -> raw.all { it in '0'..'9' } }?.toIntOrNull()?.takeIf { it in range }

@Composable
internal fun SettingsNumberField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = error != null,
        supportingText = error?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
    )
}
