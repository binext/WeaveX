package com.binext.weavex.ui.content

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Keyboard_double_arrow_down
import kotlinx.coroutines.launch

/** 每次保留约两成上下文，最后一段直接到达底部。 */
internal fun nextSettingsOffset(current: Int, limit: Int, viewport: Int): Int {
    if (viewport <= 0 || current >= limit || limit == Int.MAX_VALUE) return current
    return current + minOf(limit - current, (viewport * 0.8f).toInt().coerceAtLeast(1))
}

/** 只覆盖正文，不参与测量。ScrollState 首次测量前的 maxValue 是 Int.MAX_VALUE。 */
@Composable
internal fun BoxScope.SettingsScrollHint(scroll: ScrollState) {
    val height = scroll.viewportSize
    val ready = height > 0 && scroll.maxValue != Int.MAX_VALUE
    ScrollHint(scroll, height, ready) {
        val target = nextSettingsOffset(scroll.value, scroll.maxValue, scroll.viewportSize)
        if (target > scroll.value) scroll.animateScrollTo(target, tween(300))
    }
}

@Composable
internal fun BoxScope.SettingsScrollHint(scroll: LazyListState) {
    val height by remember(scroll) { derivedStateOf { scroll.layoutInfo.viewportSize.height } }
    ScrollHint(scroll, height, height > 0) {
        scroll.animateScrollBy(height * 0.8f, tween(300))
    }
}

@Composable
private fun BoxScope.ScrollHint(
    scroll: ScrollableState,
    height: Int,
    ready: Boolean,
    advance: suspend () -> Unit,
) {
    val above = ready && scroll.canScrollBackward
    val below = ready && scroll.canScrollForward
    val moving = scroll.isScrollInProgress
    val density = LocalDensity.current
    // 输入时让出正文底边，避免覆盖光标、校验提示和选色按钮。
    val compact = height < with(density) { 96.dp.roundToPx() } || WindowInsets.ime.getBottom(density) > 0
    val showArrow = below && !moving && !compact
    val topAlpha = animateFloatAsState(if (above) 0.65f else 0f, tween(150))
    val bottomAlpha = animateFloatAsState(
        when {
            !below -> 0f
            moving || compact -> 0.5f
            else -> 1f
        },
        tween(150),
    )
    val arrowAlpha = animateFloatAsState(if (showArrow) 1f else 0f, tween(150))
    val scope = rememberCoroutineScope()
    val nudge = remember { Animatable(0f) }
    var hinted by remember { mutableStateOf(false) }
    LaunchedEffect(showArrow) {
        if (!showArrow) {
            nudge.snapTo(0f)
        } else if (!hinted) {
            hinted = true
            repeat(2) {
                nudge.animateTo(1f, tween(240))
                nudge.animateTo(0f, tween(240))
            }
        }
    }

    val surface = SettingsSurfaces.card()
    val clear = surface.copy(alpha = 0f)
    Box(Modifier.matchParentSize()) {
        Box(
            Modifier.fillMaxWidth().height(if (compact) 6.dp else 14.dp)
                .graphicsLayer { alpha = topAlpha.value }
                .background(Brush.verticalGradient(listOf(surface, clear)))
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (compact) 10.dp else 32.dp)
                .graphicsLayer { alpha = bottomAlpha.value }
                .background(Brush.verticalGradient(0f to clear, 0.65f to surface, 1f to surface))
        )
        // 从箭头起手的拖动由同一 ScrollState 接管，图标淡出时保留正在操作的手势。
        if ((!compact && (below || moving)) || arrowAlpha.value > 0f) {
            Box(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .size(width = 48.dp, height = 32.dp)
                    .scrollable(scroll, Orientation.Vertical, reverseDirection = true)
                    .clickable(enabled = showArrow, role = Role.Button) {
                        scope.launch { advance() }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MaterialSymbols.Outlined.Keyboard_double_arrow_down,
                    contentDescription = if (showArrow) "查看下方设置" else null,
                    tint = SettingsSurfaces.secondary(),
                    modifier = Modifier.size(20.dp).graphicsLayer {
                        alpha = arrowAlpha.value
                        translationY = (2f + 3f * nudge.value).dp.toPx()
                    },
                )
            }
        }
    }
}
