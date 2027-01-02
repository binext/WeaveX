package com.binext.weavex.features.items.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSwitch
import com.binext.weavex.ui.content.SettingsEditor
import com.binext.weavex.ui.content.SettingsNumberField
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.content.TextField
import com.binext.weavex.ui.content.WeColorField
import com.binext.weavex.ui.content.unsignedIntIn
import com.binext.weavex.utils.formatEpoch

internal data class MessageTimeSettings(
    val template: String,
    val pattern: String,
    val size: Int,
    val centered: Boolean,
    val keep: Boolean,
    val every: Boolean,
    val light: String,
    val dark: String,
)

private val tokens = listOf(
    $$"$time", $$"$relativeTime", $$"$type", $$"$msgId", $$"$msgSvrId", $$"$mentionedUsers"
)

internal fun timePreview(template: String, pattern: String): String? {
    val sample = if (template.contains($$"$time")) {
        runCatching { formatEpoch(1704067200000L, pattern) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
    } else ""
    return template.replace($$"$time", sample)
        .replace($$"$relativeTime", "5 分钟前")
        .replace($$"$type", "1")
        .replace($$"$msgId", "123")
        .replace($$"$msgSvrId", "456")
        .replace($$"$mentionedUsers", "@我")
}

internal fun TextFieldValue.insertTimeToken(token: String, focused: Boolean): TextFieldValue {
    val start = if (focused) selection.min else text.length
    val end = if (focused) selection.max else text.length
    return TextFieldValue(text.replaceRange(start, end, token), TextRange(start + token.length))
}

private fun validColor(value: String) = value.isNotBlank() && runCatching { value.toColorInt() }.isSuccess

@Composable
internal fun MessageTimeEditor(
    initial: MessageTimeSettings,
    onCancel: () -> Unit,
    onSave: (MessageTimeSettings) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var template by remember { mutableStateOf(TextFieldValue(initial.template)) }
    var focused by remember { mutableStateOf(false) }
    var sizeText by remember { mutableStateOf(initial.size.toString()) }
    val size = sizeText.unsignedIntIn(1..Int.MAX_VALUE)
    val preview = remember(template.text, draft.pattern) { timePreview(template.text, draft.pattern) }
    val lightOK = remember(draft.light) { validColor(draft.light) }
    val darkOK = remember(draft.dark) { validColor(draft.dark) }
    val valid = preview != null && size != null && lightOK && darkOK

    SettingsEditor(
        title = "消息时间增强",
        expanded = true,
        onCancel = onCancel,
        canSave = valid,
        onSave = {
            if (valid && size != null) onSave(draft.copy(template = template.text, size = size))
        },
    ) {
        AppearanceSettingsSection("显示方式") {
            AppearanceSettingsSwitch(
                title = "保留微信原生时间",
                checked = draft.keep,
                description = "保留原来的位置和样式。开启每条显示后，增强时间单独显示在下方。",
                onCheckedChange = { draft = draft.copy(keep = it) },
            )
            AppearanceSettingsSwitch(
                title = "显示每条消息时间",
                checked = draft.every,
                description = when {
                    draft.keep && !draft.every -> "当前只显示微信原生时间。"
                    draft.every -> "每条消息都显示增强时间。"
                    else -> "仅在微信原本显示时间的位置使用增强时间。"
                },
                onCheckedChange = { draft = draft.copy(every = it) },
            )
            AppearanceSettingsSwitch(
                title = "增强时间居中",
                checked = draft.centered,
                description = "关闭后，收到的消息靠左，发出的消息靠右。系统消息始终居中。",
                onCheckedChange = { draft = draft.copy(centered = it) },
            )
        }
        AppearanceSettingsSection("格式与预览") {
            TextField(
                value = template,
                onValueChange = { template = it },
                label = { Text("显示格式模板") },
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            )
            Text("点击插入占位符", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                tokens.forEach { token ->
                    TextButton(onClick = { template = template.insertTimeToken(token, focused) }) {
                        Text(token)
                    }
                }
            }
            TextField(
                value = draft.pattern,
                onValueChange = { draft = draft.copy(pattern = it) },
                label = { Text("时间格式") },
                modifier = Modifier.fillMaxWidth(),
                isError = preview == null,
                singleLine = true,
                supportingText = {
                    Text(when {
                        preview == null -> "格式无效，请试用 yyyy/MM/dd HH:mm:ss"
                        !template.text.contains($$"$time") -> $$"模板未使用 $time，时间格式暂不生效。"
                        else -> "例如 HH:mm:ss"
                    })
                },
            )
            if (preview != null) {
                Text("格式预览（示例消息）", style = MaterialTheme.typography.bodySmall)
                Text(preview.ifBlank { "模板为空，增强时间将不显示文字" })
            }
        }
        AppearanceSettingsSection("字号与颜色") {
            SettingsNumberField(
                label = "字号（sp）",
                value = sizeText,
                onChange = { sizeText = it },
                error = if (size == null) "请输入大于 0 的整数" else null,
            )
            WeColorField("浅色模式", draft.light, { draft = draft.copy(light = it) }, Modifier.fillMaxWidth())
            if (!lightOK) ColorError("浅色")
            WeColorField("深色模式", draft.dark, { draft = draft.copy(dark = it) }, Modifier.fillMaxWidth())
            if (!darkOK) ColorError("深色")
        }
    }
}

@Composable
private fun ColorError(mode: String) {
    Text(
        "${mode}模式颜色无效，请输入 gray、#RRGGBB 或 #AARRGGBB",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}
