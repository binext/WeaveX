package com.binext.weavex.ui.content

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.binext.weavex.ui.style.WxPalette
import com.binext.weavex.ui.utils.theme.ColorosCards

/** 统一设置输入框；保留原生编辑状态、选区、IME 和键盘行为。 */
@Composable
fun TextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current.copy(fontSize = 14.sp, lineHeight = 20.sp),
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape? = null,
    colors: TextFieldColors? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    fieldMinHeight: Dp = 48.dp,
) {
    // 显式指定颜色的专用编辑器仍使用原生 Material 组件，避免覆盖调用方的颜色语义。
    if (colors != null) {
        androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        enabled = enabled, readOnly = readOnly, textStyle = textStyle, label = label,
        placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        prefix = prefix, suffix = suffix, supportingText = supportingText, isError = isError,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions, singleLine = singleLine, maxLines = maxLines,
        minLines = minLines, interactionSource = interactionSource, shape = shape ?: RoundedCornerShape(12.dp),
            colors = colors,
        )
        return
    }
    val interactions = interactionSource ?: remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val style = settingsInputTextStyle(textStyle, enabled)
    Column(modifier = modifier) {
        SettingsInputCaption(label, if (isError) MaterialTheme.colorScheme.error else SettingsSurfaces.secondary())
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().then(
                if (isError) Modifier.semantics { error("输入有误") } else Modifier
            ),
            enabled = enabled,
            readOnly = readOnly,
            textStyle = style,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else minLines,
            maxLines = if (singleLine) 1 else maxLines,
            visualTransformation = visualTransformation,
            interactionSource = interactions,
            cursorBrush = SolidColor(accentColor),
            decorationBox = { inner ->
                SettingsInputFrame(
                    empty = value.isEmpty(), enabled = enabled, focused = focused,
                    isError = isError, accent = accentColor, shape = shape ?: RoundedCornerShape(12.dp),
                    style = style, placeholder = placeholder, leadingIcon = leadingIcon,
                    trailingIcon = trailingIcon, prefix = prefix, suffix = suffix,
                    singleLine = singleLine || (minLines == 1 && fieldMinHeight <= 48.dp), minHeight = fieldMinHeight, inner = inner,
                )
            },
        )
        SettingsInputCaption(supportingText, if (isError) MaterialTheme.colorScheme.error else SettingsSurfaces.secondary(), supporting = true)
    }
}

@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current.copy(fontSize = 14.sp, lineHeight = 20.sp),
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape? = null,
    colors: TextFieldColors? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    fieldMinHeight: Dp = 48.dp,
) = TextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        enabled = enabled, readOnly = readOnly, textStyle = textStyle, label = label,
        placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        prefix = prefix, suffix = suffix, supportingText = supportingText, isError = isError,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions, singleLine = singleLine, maxLines = maxLines,
        minLines = minLines, interactionSource = interactionSource, shape = shape,
        colors = colors, accentColor = accentColor, fieldMinHeight = fieldMinHeight,
    )

/** 统一设置输入框；保留原生编辑状态、选区、IME 和键盘行为。 */
@Composable
fun TextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current.copy(fontSize = 14.sp, lineHeight = 20.sp),
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape? = null,
    colors: TextFieldColors? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    fieldMinHeight: Dp = 48.dp,
) {
    // 显式指定颜色的专用编辑器仍使用原生 Material 组件，避免覆盖调用方的颜色语义。
    if (colors != null) {
        androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        enabled = enabled, readOnly = readOnly, textStyle = textStyle, label = label,
        placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        prefix = prefix, suffix = suffix, supportingText = supportingText, isError = isError,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions, singleLine = singleLine, maxLines = maxLines,
        minLines = minLines, interactionSource = interactionSource, shape = shape ?: RoundedCornerShape(12.dp),
            colors = colors,
        )
        return
    }
    val interactions = interactionSource ?: remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val style = settingsInputTextStyle(textStyle, enabled)
    Column(modifier = modifier) {
        SettingsInputCaption(label, if (isError) MaterialTheme.colorScheme.error else SettingsSurfaces.secondary())
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().then(
                if (isError) Modifier.semantics { error("输入有误") } else Modifier
            ),
            enabled = enabled,
            readOnly = readOnly,
            textStyle = style,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else minLines,
            maxLines = if (singleLine) 1 else maxLines,
            visualTransformation = visualTransformation,
            interactionSource = interactions,
            cursorBrush = SolidColor(accentColor),
            decorationBox = { inner ->
                SettingsInputFrame(
                    empty = value.text.isEmpty(), enabled = enabled, focused = focused,
                    isError = isError, accent = accentColor, shape = shape ?: RoundedCornerShape(12.dp),
                    style = style, placeholder = placeholder, leadingIcon = leadingIcon,
                    trailingIcon = trailingIcon, prefix = prefix, suffix = suffix,
                    singleLine = singleLine || (minLines == 1 && fieldMinHeight <= 48.dp), minHeight = fieldMinHeight, inner = inner,
                )
            },
        )
        SettingsInputCaption(supportingText, if (isError) MaterialTheme.colorScheme.error else SettingsSurfaces.secondary(), supporting = true)
    }
}

@Composable
fun OutlinedTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current.copy(fontSize = 14.sp, lineHeight = 20.sp),
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape? = null,
    colors: TextFieldColors? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    fieldMinHeight: Dp = 48.dp,
) = TextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        enabled = enabled, readOnly = readOnly, textStyle = textStyle, label = label,
        placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        prefix = prefix, suffix = suffix, supportingText = supportingText, isError = isError,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions, singleLine = singleLine, maxLines = maxLines,
        minLines = minLines, interactionSource = interactionSource, shape = shape,
        colors = colors, accentColor = accentColor, fieldMinHeight = fieldMinHeight,
    )

@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
) {
    ColorosCards.Switch(
        checked = checked,
        // null 必须原样透传：material3 只有收到 null 才把 Switch 当作「不可切换」，
        // 点击会穿透给外层行的 clickable。若在这里写成 { onCheckedChange?.invoke(it) }，
        // lambda 永远非空，Switch 吃掉点击却什么也不做 —— 表现就是
        // 「只有点文字能开关，点开关本身没反应」。
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
    )
}

/** 普通输入框使用浅色提升面和稳定边界，焦点只改变颜色，不改变布局。 */
@Composable
private fun settingsInputTextStyle(textStyle: TextStyle, enabled: Boolean): TextStyle {
    val fontSize = if (textStyle.fontSize == TextUnit.Unspecified) 14.sp else textStyle.fontSize
    val foreground = textStyle.color.takeOrElse { WxPalette.textPrimary() }
    return textStyle.copy(
        color = if (enabled) foreground else foreground.copy(alpha = .52f),
        fontSize = fontSize,
        lineHeight = if (textStyle.lineHeight == TextUnit.Unspecified) (fontSize.value * 1.45f).sp else textStyle.lineHeight,
    )
}

@Composable
private fun SettingsInputCaption(content: @Composable (() -> Unit)?, color: Color, supporting: Boolean = false) {
    if (content == null) return
    Box(Modifier.padding(start = 2.dp, top = if (supporting) 5.dp else 0.dp, bottom = if (supporting) 0.dp else 5.dp)) {
        CompositionLocalProvider(
            LocalContentColor provides color,
            LocalTextStyle provides LocalTextStyle.current.copy(fontSize = 12.sp, color = color),
            content = content,
        )
    }
}

@Composable
private fun SettingsInputFrame(
    empty: Boolean, enabled: Boolean, focused: Boolean, isError: Boolean,
    accent: Color, shape: Shape, style: TextStyle,
    placeholder: @Composable (() -> Unit)?,
    leadingIcon: @Composable (() -> Unit)?, trailingIcon: @Composable (() -> Unit)?,
    prefix: @Composable (() -> Unit)?, suffix: @Composable (() -> Unit)?,
    singleLine: Boolean, minHeight: Dp, inner: @Composable () -> Unit,
) {
    val error = MaterialTheme.colorScheme.error
    val base = if (enabled) SettingsSurfaces.card() else SettingsSurfaces.group()
    val border by animateColorAsState(
        when {
            !enabled -> SettingsSurfaces.divider()
            isError -> error
            focused -> accent
            else -> SettingsSurfaces.inputBorder()
        }, tween(150), label = "SettingsInputBorder",
    )
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight)
            .background(base, shape).border(1.dp, border, shape)
            .padding(start = 12.dp, end = if (trailingIcon == null) 12.dp else 4.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides SettingsSurfaces.secondary()) {
            leadingIcon?.invoke()
            prefix?.invoke()
        }
        Box(Modifier.weight(1f).padding(vertical = 9.dp), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
            if (empty && placeholder != null) {
                val color = SettingsSurfaces.secondary()
                CompositionLocalProvider(LocalContentColor provides color, LocalTextStyle provides style.copy(color = color)) {
                    placeholder()
                }
            }
            inner()
        }
        CompositionLocalProvider(LocalContentColor provides SettingsSurfaces.secondary()) {
            suffix?.invoke()
            trailingIcon?.invoke()
        }
    }
}
