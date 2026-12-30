package com.binext.weavex.ui.content

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.binext.weavex.ui.style.isWxDark

/** 短标签等宽排列，较长的筛选栏可按文字宽度横向滚动。 */
@Composable
fun SettingsTabs(
    labels: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val scroll = rememberScrollState()
    val bounds = remember(labels, scrollable) { mutableStateMapOf<Int, IntRect>() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val accent = MaterialTheme.colorScheme.primary
    val dark = isWxDark()
    val group = SettingsSurfaces.group()
    val selectedFill = accent.copy(alpha = if (dark) 0.14f else 0.08f).compositeOver(SettingsSurfaces.card())
    val selectedBorder = accent.copy(alpha = if (dark) 0.36f else 0.25f)
    val wave = ripple(bounded = true, color = accent)
    Surface(modifier.fillMaxWidth(), shape = CircleShape, color = group) {
        Box(Modifier.then(if (scrollable) Modifier.horizontalScroll(scroll) else Modifier).padding(horizontal = 4.dp)) {
            bounds[selectedIndex]?.let { target ->
                if (scrollable) {
                    LaunchedEffect(target, scroll.viewportSize, rtl) {
                        val viewport = scroll.viewportSize
                        if (viewport <= 0) return@LaunchedEffect
                        val start = if (rtl) scroll.maxValue + viewport - target.right else target.left
                        val end = start + target.width
                        when {
                            start < scroll.value -> scroll.animateScrollTo(start, tween(200))
                            end > scroll.value + viewport -> scroll.animateScrollTo(end - viewport, tween(200))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                labels.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    val interactions = remember { MutableInteractionSource() }
                    val selectionAlpha by animateFloatAsState(
                        if (selected) 1f else 0f, tween(180), label = "TabSelection",
                    )
                    val textColor by animateColorAsState(
                        if (selected) accent else SettingsSurfaces.secondary(),
                        tween(180), label = "TabText",
                    )
                    Box(
                        Modifier.then(if (scrollable) Modifier.widthIn(min = 48.dp) else Modifier.weight(1f))
                            .heightIn(min = 48.dp)
                            .onPlaced { bounds[index] = IntRect(it.positionInParent().round(), it.size) }
                            .selectable(selected, interactionSource = interactions,
                                indication = null, role = Role.Tab) { if (!selected) onSelect(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        // 整个标签响应点击，水波纹仅在内侧胶囊中绘制，避免覆盖分组底槽。
                        Box(
                            Modifier.matchParentSize().padding(vertical = 5.dp)
                                .clip(CircleShape)
                                .indication(interactions, wave),
                        ) {
                            Box(
                                Modifier.matchParentSize()
                                    .graphicsLayer { alpha = selectionAlpha }
                                    .background(selectedFill)
                                    .border(1.dp, selectedBorder, CircleShape),
                            )
                        }
                        Text(
                            label,
                            modifier = Modifier.padding(horizontal = if (scrollable) 12.dp else 2.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                        )
                    }
                }
            }
        }
    }
}
