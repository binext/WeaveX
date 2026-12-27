package com.binext.weavex.ui.content

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Close
import com.composables.icons.materialsymbols.outlined.Search
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 搜索使用轻量圆角容器；保持 TextFieldState，避免清空或输入时重置选区。 */
@Composable
fun SearchField(
    state: TextFieldState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "搜索",
    closeDescription: String = "清除",
    showClose: Boolean = true,
) {
    val shape = RoundedCornerShape(24.dp)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val accent = MiuixTheme.colorScheme.primary
    val border by animateColorAsState(
        if (focused) accent else SettingsSurfaces.inputBorder(),
        tween(150), label = "SearchBorder",
    )
    BasicTextField(
        state = state,
        modifier = modifier.fillMaxWidth(),
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = TextStyle(color = MiuixTheme.colorScheme.onSurface, fontSize = 14.sp, lineHeight = 20.sp),
        cursorBrush = SolidColor(accent),
        interactionSource = interaction,
        decorator = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .background(SettingsSurfaces.card(), shape).border(1.dp, border, shape)
                    .padding(start = 14.dp, end = if (showClose) 3.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(MaterialSymbols.Outlined.Search, null, Modifier.size(20.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Box(Modifier.weight(1f).padding(start = 9.dp, top = 9.dp, bottom = 9.dp), contentAlignment = Alignment.CenterStart) {
                    if (state.text.isEmpty()) Text(label, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    inner()
                }
                if (showClose) IconButton(onClick = onClose) {
                    Icon(MaterialSymbols.Outlined.Close, closeDescription, tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        },
    )
}
