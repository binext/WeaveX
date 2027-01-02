package com.binext.weavex.features.items.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSwitch
import com.binext.weavex.ui.content.SettingsEditor
import com.binext.weavex.ui.content.SettingsNumberField
import com.binext.weavex.ui.content.SettingsSurfaces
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
    "时间" to $$"$time", "相对时间" to $$"$relativeTime", "类型" to $$"$type",
    "本地 ID" to $$"$msgId", "服务端 ID" to $$"$msgSvrId", "提及" to $$"$mentionedUsers",
).chunked(3)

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
        longForm = true,
        onCancel = onCancel,
        canSave = valid,
        onSave = {
            if (valid) onSave(draft.copy(template = template.text, size = size))
        },
    ) {
        AppearanceSettingsSection("显示方式") {
            Column {
                AppearanceSettingsSwitch("保留微信原生时间", draft.keep) { draft = draft.copy(keep = it) }
                AppearanceSettingsSwitch("显示每条消息时间", draft.every) { draft = draft.copy(every = it) }
                AppearanceSettingsSwitch("增强时间居中", draft.centered) { draft = draft.copy(centered = it) }
            }
            HorizontalDivider(color = SettingsSurfaces.divider())
            val placement = when {
                draft.keep && !draft.every -> "当前仅显示微信原生时间。"
                draft.keep -> "原生时间保持原位，增强时间另起一行。"
                draft.every -> "每条消息都显示增强时间。"
                else -> "仅替换微信原本显示的时间。"
            }
            val alignment = when {
                draft.keep && !draft.every -> ""
                draft.centered -> "增强时间居中。"
                else -> "接收靠左，发送靠右，系统消息居中。"
            }
            Text(
                placement + alignment,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = SettingsSurfaces.secondary(),
            )
        }
        AppearanceSettingsSection("格式与预览") {
            TextField(
                value = template,
                onValueChange = { template = it },
                label = { Text("显示格式模板") },
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            )
            TimeTokens { template = template.insertTimeToken(it, focused) }
            TextField(
                value = draft.pattern,
                onValueChange = { draft = draft.copy(pattern = it) },
                label = { Text("时间格式") },
                modifier = Modifier.fillMaxWidth(),
                isError = preview == null,
                singleLine = true,
                placeholder = { Text("例如 HH:mm:ss") },
                supportingText = when {
                    preview == null -> { { Text("格式无效，请试用 yyyy/MM/dd HH:mm:ss") } }
                    !template.text.contains($$"$time") -> { { Text($$"模板未使用 $time，时间格式暂不生效。") } }
                    else -> null
                },
            )
            if (preview != null) TimePreviewPanel(preview)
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
        "${mode}模式颜色无效，请输入 #RRGGBB 或 #AARRGGBB",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun TimeTokens(onInsert: (String) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("插入占位符", color = SettingsSurfaces.secondary(), fontSize = 12.sp, lineHeight = 16.sp)
        tokens.forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                group.forEach { (label, token) ->
                    Text(
                        text = label,
                        modifier = Modifier.weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(accent.copy(alpha = 0.08f))
                            .clickable(role = Role.Button, onClickLabel = "插入$label") { onInsert(token) }
                            .heightIn(min = 34.dp)
                            .padding(horizontal = 2.dp, vertical = 8.dp),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        color = accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimePreviewPanel(sample: String) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = SettingsSurfaces.card(),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.38f)),
    ) {
        Column(
            modifier = Modifier.background(accent.copy(alpha = 0.07f)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("格式预览", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = accent)
            Text(
                sample.ifBlank { "模板为空，增强时间将不显示文字" },
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
