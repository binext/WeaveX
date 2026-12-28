package com.binext.weavex.ui.content

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.binext.weavex.ui.style.WxPalette
import com.binext.weavex.ui.style.isWxDark
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Check
import com.composables.icons.materialsymbols.outlined.Chevron_right
import kotlin.math.roundToInt

/** 设置分组按内容选择；统一规范不等于所有分组都使用同一种背景。 */
internal enum class SettingsGroupStyle { Plain, Grouped, Card }

internal object SettingsSurfaces {
    @Composable fun page() = if (isWxDark()) Color(0xFF10141C) else Color(0xFFF1F4F9)
    @Composable fun card() = if (isWxDark()) Color(0xFF1A202B) else Color.White
    @Composable fun group() = if (isWxDark()) Color(0xFF222A37) else Color(0xFFF5F7FB)
    @Composable fun divider() = if (isWxDark()) Color(0xFF303B4B) else Color(0xFFE6EBF2)
    @Composable fun inputBorder() = if (isWxDark()) Color(0xFF465468) else Color(0xFFDCE4EF)
    @Composable fun secondary() = if (isWxDark()) Color(0xFFA7B4C5) else Color(0xFF59687A)
}

/** 列表行负责点击和无障碍选中语义；标记本身只绘制，不拦截整行点击。 */
@Composable
internal fun SettingsSelectionMark(
    selected: Boolean,
    modifier: Modifier = Modifier,
    multiSelect: Boolean = true,
    accent: Color = MaterialTheme.colorScheme.primary,
    onAccent: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val shape = if (multiSelect) RoundedCornerShape(5.dp) else CircleShape
    val outline = lerp(SettingsSurfaces.inputBorder(), SettingsSurfaces.secondary(), .55f)
    val fill by animateColorAsState(
        if (selected && multiSelect) accent else Color.Transparent,
        tween(130), label = "SettingsSelectionFill",
    )
    val edge by animateColorAsState(
        if (selected) accent else outline,
        tween(130), label = "SettingsSelectionEdge",
    )
    Box(modifier.size(22.dp).background(fill, shape).border(1.5.dp, edge, shape),
        contentAlignment = Alignment.Center) {
        if (selected) {
            if (multiSelect) {
                Icon(MaterialSymbols.Outlined.Check, contentDescription = null,
                    tint = onAccent, modifier = Modifier.size(16.dp))
            } else {
                Box(Modifier.size(10.dp).background(accent, CircleShape))
            }
        }
    }
}

private val LocalSettingsGroup = staticCompositionLocalOf { false }

@Composable
internal fun AppearanceSettingsColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

@Composable
internal fun AppearanceSettingsSection(
    title: String? = null,
    style: SettingsGroupStyle = SettingsGroupStyle.Grouped,
    contentTopSpacing: Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val foreground = WxPalette.textPrimary()
    val hasParentGroup = LocalSettingsGroup.current
    // 已处于分组内的普通子组不再叠加灰面；独立业务对象仍可显式使用 Card。
    val effectiveStyle = if (hasParentGroup && style == SettingsGroupStyle.Grouped) SettingsGroupStyle.Plain else style
    Column(Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                title, color = MaterialTheme.colorScheme.primary,
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 3.dp)
            )
            if (effectiveStyle == SettingsGroupStyle.Plain) {
                HorizontalDivider(color = SettingsSurfaces.divider())
            }
            Spacer(Modifier.height(contentTopSpacing.coerceAtLeast(8.dp)))
        }
        if (effectiveStyle == SettingsGroupStyle.Plain) {
            CompositionLocalProvider(LocalSettingsGroup provides hasParentGroup) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
            }
        } else {
            val isCard = effectiveStyle == SettingsGroupStyle.Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(if (isCard) 20.dp else 16.dp),
                color = if (isCard) SettingsSurfaces.card() else SettingsSurfaces.group(),
                contentColor = foreground,
                border = if (isCard) BorderStroke(1.dp, SettingsSurfaces.divider()) else null,
            ) {
                CompositionLocalProvider(LocalSettingsGroup provides true) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        content = content,
                    )
                }
            }
        }
    }
}

/** 独立胶囊统一选择语义；真实热区至少48dp，选中时不改变尺寸或文字宽度。 */
@Composable
internal fun SettingsChoice(
    label: String, selected: Boolean, modifier: Modifier = Modifier,
    enabled: Boolean = true, compact: Boolean = false, singleChoice: Boolean = false,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val foreground = WxPalette.textPrimary()
    val shape = RoundedCornerShape(50)
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    // 热区保持 48dp，但不在热区绘制默认灰色 Ripple；仅胶囊本体响应主题色。
    val action = if (singleChoice) Modifier.selectable(
        selected = selected, enabled = enabled, role = Role.RadioButton,
        interactionSource = interactions, indication = null, onClick = onClick,
    ) else Modifier.toggleable(
        value = selected, enabled = enabled, role = Role.Checkbox,
        interactionSource = interactions, indication = null, onValueChange = { onClick() },
    )
    val base = SettingsSurfaces.card()
    val background by animateColorAsState(
        lerp(base, accent, when {
            !enabled -> if (selected) .08f else 0f
            pressed -> if (selected) .21f else .10f
            selected -> .13f
            else -> 0f
        }),
        tween(if (pressed) 85 else 150), label = "SettingsChoiceBackground"
    )
    val border by animateColorAsState(
        if (enabled && (pressed || focused)) accent.copy(alpha = .90f)
        else if (selected) accent.copy(alpha = if (enabled) .70f else .35f)
        else SettingsSurfaces.divider(),
        tween(130), label = "SettingsChoiceBorder"
    )
    Box(
        modifier.heightIn(min = 48.dp).clip(shape).then(action),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 32.dp else 36.dp),
            shape = shape, color = background, border = BorderStroke(1.dp, border)
        ) {
            Box(Modifier.padding(horizontal = 6.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                Text(
                    label, style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = if (compact) 12.sp else 13.sp,
                        fontWeight = FontWeight.Medium, letterSpacing = 0.sp,
                    ),
                    color = (if (selected) accent else foreground).copy(alpha = if (enabled) 1f else .45f),
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun AppearanceSettingsSegments(
    options: List<String>,
    selectedIndex: Int,
    enabled: (Int) -> Boolean = { true },
    compact: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    if (options.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fontScale = LocalDensity.current.fontScale
        val gap = 6.dp
        val minWidth = (if (compact) 48f else 64f).times(fontScale).dp
        val columns = ((maxWidth + gap) / (minWidth + gap)).toInt().coerceIn(1, options.size)
        Column(Modifier.fillMaxWidth().selectableGroup()) {
            options.indices.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { index ->
                        SettingsChoice(options[index], index == selectedIndex, Modifier.weight(1f),
                            enabled = enabled(index), compact = compact, singleChoice = true) { onSelect(index) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun AppearanceSettingsSlider(
    title: String,
    value: Int,
    range: IntRange,
    suffix: String = " dp",
    step: Int = 1,
    enabled: Boolean = true,
    onValueChange: (Int) -> Unit,
) {
    val foreground = WxPalette.textPrimary()
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "$value$suffix",
                color = foreground.copy(alpha = if (enabled) 0.75f else 0.56f),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt()) },
            modifier = Modifier.fillMaxWidth(),
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = ((range.last - range.first) / step - 1).coerceAtLeast(0),
            enabled = enabled,
        )
    }
}

@Composable
internal fun AppearanceSettingsSwitch(
    title: String,
    checked: Boolean,
    description: String? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val foreground = WxPalette.textPrimary()
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) foreground else foreground.copy(alpha = 0.58f),
            )
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = SettingsSurfaces.secondary())
            }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun AppearanceSettingsEntry(
    title: String,
    description: String,
    onClick: () -> Unit,
) = SettingsValueEntry(title, value = null, description = description, onClick = onClick)

/** 普通入口和朋友圈右值行共用；长描述及右值保持独立布局。 */
@Composable
internal fun SettingsValueEntry(
    title: String,
    value: String?,
    description: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = WxPalette.textPrimary())
            if (!description.isNullOrBlank()) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = SettingsSurfaces.secondary())
            }
        }
        if (value != null) {
            Text(value, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 116.dp),
                style = MaterialTheme.typography.bodySmall, color = SettingsSurfaces.secondary())
        }
        Icon(MaterialSymbols.Outlined.Chevron_right, null, Modifier.size(18.dp), tint = SettingsSurfaces.secondary())
    }
}

/** 设置列表项保留原有开关或操作，子页入口可显示统一的方向提示。 */
@Composable
internal fun AppearanceSettingsListItem(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    opensPicker: Boolean = false,
) {
    val inGroup = LocalSettingsGroup.current
    val shape = RoundedCornerShape(12.dp)
    ListItem(
        modifier = Modifier.fillMaxWidth().clip(shape)
            .then(if (inGroup) Modifier else Modifier.border(1.dp, SettingsSurfaces.divider(), shape))
            .then(modifier),
        colors = ListItemDefaults.colors(containerColor = if (inGroup) Color.Transparent else SettingsSurfaces.group()),
        headlineContent = headlineContent,
        supportingContent = supportingContent,
        leadingContent = leadingContent,
        trailingContent = trailingContent ?: if (opensPicker) {
            { Icon(MaterialSymbols.Outlined.Chevron_right, contentDescription = null) }
        } else null,
    )
}
