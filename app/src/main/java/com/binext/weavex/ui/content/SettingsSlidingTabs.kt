package com.binext.weavex.ui.content

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round

/** 短标签等宽排列，较长的筛选栏可按文字宽度横向滚动。 */
@Composable
fun SettingsSlidingTabs(
    labels: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val scroll = rememberScrollState()
    val bounds = remember(labels, scrollable) { mutableStateMapOf<Int, IntRect>() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = SettingsSurfaces.group()) {
        Box(Modifier.then(if (scrollable) Modifier.horizontalScroll(scroll) else Modifier).padding(horizontal = 4.dp)) {
            bounds[selectedIndex]?.let { target ->
                val left by animateFloatAsState(
                    target.left.toFloat(), spring(dampingRatio = 0.88f, stiffness = 420f), label = "TabLeft",
                )
                val width by animateFloatAsState(
                    target.width.toFloat(), spring(dampingRatio = 1f, stiffness = 500f), label = "TabWidth",
                )
                // 坐标相对整行，手动滚动时滑块跟随内容，不重新触发选中动画。
                Box(Modifier.matchParentSize(), contentAlignment = androidx.compose.ui.AbsoluteAlignment.CenterLeft) {
                    Surface(
                        Modifier.graphicsLayer { translationX = left }
                            .width(with(LocalDensity.current) { width.toDp() })
                            .fillMaxHeight().padding(vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp), color = SettingsSurfaces.card(), shadowElevation = 1.dp,
                    ) {}
                }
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
                    val pressed by interactions.collectIsPressedAsState()
                    val scale by animateFloatAsState(
                        if (pressed) 0.96f else 1f,
                        if (pressed) tween(65) else spring(dampingRatio = 0.85f, stiffness = 550f),
                        label = "TabPress",
                    )
                    val color by animateColorAsState(
                        if (selected) MaterialTheme.colorScheme.primary else SettingsSurfaces.secondary(),
                        tween(150), label = "TabText",
                    )
                    Box(
                        Modifier.then(if (scrollable) Modifier.widthIn(min = 48.dp) else Modifier.weight(1f))
                            .heightIn(min = 48.dp)
                            .onPlaced { bounds[index] = IntRect(it.positionInParent().round(), it.size) }
                            .selectable(selected, interactionSource = interactions,
                                indication = null, role = Role.Tab) { if (!selected) onSelect(index) }
                            .padding(horizontal = if (scrollable) 12.dp else 2.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label, modifier = Modifier.graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            },
                            style = MaterialTheme.typography.labelLarge, color = color,
                        )
                    }
                }
            }
        }
    }
}
