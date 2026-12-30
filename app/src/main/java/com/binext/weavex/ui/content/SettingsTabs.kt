package com.binext.weavex.ui.content

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round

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
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = SettingsSurfaces.group()) {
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
                    val interactionPressed by interactions.collectIsPressedAsState()
                    var touchPressed by remember { mutableStateOf(false) }
                    val pressed = touchPressed || interactionPressed
                    val selectionAlpha by animateFloatAsState(
                        if (selected) 1f else 0f, tween(140), label = "TabSelection",
                    )
                    val accent = MaterialTheme.colorScheme.primary
                    val pressColor by animateColorAsState(
                        accent.copy(alpha = if (pressed) 0.12f else 0f),
                        tween(if (pressed) 45 else 100), label = "TabPress",
                    )
                    val textColor by animateColorAsState(
                        if (selected) accent else SettingsSurfaces.secondary(),
                        tween(140), label = "TabText",
                    )
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        Modifier.then(if (scrollable) Modifier.widthIn(min = 48.dp) else Modifier.weight(1f))
                            .heightIn(min = 48.dp)
                            .onPlaced { bounds[index] = IntRect(it.positionInParent().round(), it.size) }
                            // 直接观察触摸以统一按压反馈，点击和手势取消仍交给 selectable。
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(pass = PointerEventPass.Initial)
                                    touchPressed = true
                                    try {
                                        waitForUpOrCancellation()
                                    } finally {
                                        touchPressed = false
                                    }
                                }
                            }
                            .selectable(selected, interactionSource = interactions,
                                indication = null, role = Role.Tab) { if (!selected) onSelect(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            Modifier.matchParentSize().padding(vertical = 4.dp)
                                .graphicsLayer { alpha = selectionAlpha },
                            shape = shape, color = SettingsSurfaces.card(), shadowElevation = 1.dp,
                        ) {}
                        Box(
                            Modifier.matchParentSize().padding(vertical = 4.dp)
                                .background(pressColor, shape),
                        )
                        Text(
                            label,
                            modifier = Modifier.padding(horizontal = if (scrollable) 12.dp else 2.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = textColor,
                        )
                    }
                }
            }
        }
    }
}
