package com.binext.weavex.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Expand_less
import com.composables.icons.materialsymbols.outlined.Expand_more

/** 初次载入将光标放在末尾。点标签时使用最近的选区，允许连续插入。 */
internal fun TextFieldValue.insertSettingsToken(token: String): TextFieldValue {
    val start = selection.min
    return TextFieldValue(text.replaceRange(start, selection.max, token), TextRange(start + token.length))
}

internal class SettingsTokenGroup {
    var active by mutableStateOf<String?>(null)
        private set

    fun toggle(key: String) {
        active = if (active == key) null else key
    }

    fun focus(key: String) {
        if (active != key) active = null
    }
}

internal val LocalSettingsTokenGroup = staticCompositionLocalOf<SettingsTokenGroup?> { null }

@Composable
internal fun SettingsTokenScope(content: @Composable () -> Unit) {
    val group = remember { SettingsTokenGroup() }
    CompositionLocalProvider(LocalSettingsTokenGroup provides group, content = content)
}

internal fun visibleTokenCount(size: Int, columns: Int, multi: Boolean, expanded: Boolean): Int = when {
    expanded -> size
    multi -> 0
    size <= 6 -> size
    else -> minOf(size, columns * 2)
}

/** 同页有多个输入框时传入各自的唯一字段名。标签只控制显示，插入值由调用方提供。 */
@Composable
internal fun SettingsTokenPicker(
    tokens: List<Pair<String, String>>,
    fieldKey: String? = null,
    onInsert: (String) -> Unit,
) {
    if (tokens.isEmpty()) return
    val group = LocalSettingsTokenGroup.current ?: remember { SettingsTokenGroup() }
    var showAll by remember { mutableStateOf(false) }
    val multi = fieldKey != null
    val expanded = if (multi) group.active == fieldKey else showAll
    val collapsible = multi || tokens.size > 6
    val accent = MaterialTheme.colorScheme.primary
    val secondary = SettingsSurfaces.secondary()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (collapsible) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 34.dp)
                    .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                    .clickable(role = Role.Button) {
                        if (fieldKey != null) group.toggle(fieldKey) else showAll = !showAll
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("插入占位符", Modifier.weight(1f), color = secondary, fontSize = 12.sp)
                Text(if (expanded) "收起" else if (multi) "展开" else "展开全部", color = accent, fontSize = 12.sp)
                Icon(
                    if (expanded) MaterialSymbols.Outlined.Expand_less else MaterialSymbols.Outlined.Expand_more,
                    contentDescription = null, modifier = Modifier.size(18.dp), tint = accent,
                )
            }
        } else {
            Text("插入占位符", color = secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (!multi || expanded) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // 普通屏优先三列，窄屏或大字号时减少列数。长标签允许自然换行。
                val unit = with(LocalDensity.current) { 12.sp.toDp() }
                val minWidth = unit * tokens.maxOf { it.first.length }.coerceIn(4, 6) + 10.dp
                val columns = ((maxWidth + 4.dp) / (minWidth + 4.dp)).toInt().coerceIn(1, 3)
                val count = visibleTokenCount(tokens.size, columns, multi, expanded)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    tokens.take(count).chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.forEach { (label, token) ->
                                Box(
                                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                        .background(accent.copy(alpha = 0.08f))
                                        .clickable(role = Role.Button, onClickLabel = "插入$label") { onInsert(token) }
                                        .heightIn(min = 34.dp).padding(horizontal = 2.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(label, fontSize = 12.sp, lineHeight = 18.sp,
                                        fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, color = accent)
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}
