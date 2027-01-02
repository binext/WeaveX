package com.binext.weavex.features.items.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.binext.weavex.ui.content.SettingsReset
import com.binext.weavex.ui.style.WxPalette
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSwitch
import com.binext.weavex.ui.content.SettingsEditor
import com.binext.weavex.ui.content.SettingsNumberField
import com.binext.weavex.ui.content.SettingsPreview
import com.binext.weavex.ui.content.SettingsSurfaces
import com.binext.weavex.ui.content.SettingsTokenPicker
import com.binext.weavex.ui.content.insertSettingsToken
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

internal val MessageTimeDefaults = MessageTimeSettings(
    template = $$"$time | $type", pattern = "yyyy/MM/dd HH:mm:ss", size = 11,
    centered = false, keep = false, every = false, light = "gray", dark = "gray",
)

private val tokens = listOf(
    "时间" to $$"$time", "相对时间" to $$"$relativeTime", "类型" to $$"$type",
    "本地 ID" to $$"$msgId", "服务端 ID" to $$"$msgSvrId", "提及" to $$"$mentionedUsers",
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

private fun previewColor(value: String) = runCatching { Color(value.toColorInt()) }.getOrNull()

@Composable
internal fun MessageTimeEditor(
    initial: MessageTimeSettings,
    onCancel: () -> Unit,
    onSave: (MessageTimeSettings) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var template by remember { mutableStateOf(TextFieldValue(initial.template, TextRange(initial.template.length))) }
    var sizeText by remember { mutableStateOf(initial.size.toString()) }
    val size = sizeText.unsignedIntIn(1..Int.MAX_VALUE)
    val preview = remember(template.text, draft.pattern) { timePreview(template.text, draft.pattern) }
    val light = remember(draft.light) { previewColor(draft.light) }
    val dark = remember(draft.dark) { previewColor(draft.dark) }
    val valid = preview != null && size != null && light != null && dark != null

    SettingsEditor(
        title = "消息时间增强",
        longForm = true,
        onCancel = onCancel,
        canSave = valid,
        reset = SettingsReset("将恢复显示方式、显示模板、时间格式、字号和浅色与深色模式的文字颜色。") {
            draft = MessageTimeDefaults
            template = TextFieldValue(draft.template, TextRange(draft.template.length))
            sizeText = draft.size.toString()
        },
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
                modifier = Modifier.fillMaxWidth(),
            )
            SettingsTokenPicker(tokens) { template = template.insertSettingsToken(it) }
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
            if (preview != null) TimePreviewPanel(preview, size, light, dark)
        }
        AppearanceSettingsSection("字号与颜色") {
            SettingsNumberField(
                label = "字号（sp）",
                value = sizeText,
                onChange = { sizeText = it },
                error = if (size == null) "请输入大于 0 的整数" else null,
            )
            WeColorField("浅色模式", draft.light, { draft = draft.copy(light = it) }, Modifier.fillMaxWidth())
            if (light == null) ColorError("浅色")
            WeColorField("深色模式", draft.dark, { draft = draft.copy(dark = it) }, Modifier.fillMaxWidth())
            if (dark == null) ColorError("深色")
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
private fun TimePreviewPanel(sample: String, size: Int?, light: Color?, dark: Color?) {
    SettingsPreview("格式预览") {
        when {
            sample.isBlank() -> Text("模板为空，增强时间将不显示文字")
            size == null -> Text("请输入有效字号以预览")
            // 不让异常旧值或尚未输入完的超大数值撑爆布局，不改变原保存范围。
            size > 128 -> Text("字号超过 128 sp，暂不预览")
            else -> {
                TimeSample("浅色", sample, size, light, WxPalette.Background, WxPalette.TextPrimary)
                TimeSample("深色", sample, size, dark, WxPalette.DarkBackground, WxPalette.TextPrimaryDark)
            }
        }
    }
}

@Composable
private fun TimeSample(label: String, sample: String, size: Int, tint: Color?, bg: Color, ink: Color) {
    Row(
        Modifier.fillMaxWidth().background(bg, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = ink.copy(alpha = 0.72f), fontSize = 11.sp,
            lineHeight = 16.sp, modifier = Modifier.padding(end = 8.dp))
        if (tint == null) {
            Text("颜色无效", color = ink, fontSize = 12.sp)
        } else {
            Text(sample, color = tint, fontSize = size.sp, lineHeight = (size * 1.4f).sp,
                modifier = Modifier.weight(1f), maxLines = 6,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}
