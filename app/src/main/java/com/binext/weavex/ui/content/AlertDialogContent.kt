package com.binext.weavex.ui.content

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.binext.weavex.ui.style.WxPalette

internal val LocalDialogFooter = staticCompositionLocalOf { false }

@Composable
fun AlertDialogContent(
    modifier: Modifier = Modifier,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)?,
    text: @Composable (() -> Unit)?,
    confirmButton: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null,
    /** true 时卡片铺满整屏、内容区不再限制 400dp 高（联系人选择器等长列表场景）。 */
    fillHeight: Boolean = false,
    reserveFooter: Boolean = false,
) {
    val dividerColor = SettingsSurfaces.divider()
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = SettingsSurfaces.card(),
        border = BorderStroke(1.dp, dividerColor),
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(if (fillHeight) Modifier.fillMaxSize() else Modifier.wrapContentHeight())
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .then(if (fillHeight) Modifier.fillMaxSize() else Modifier),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (icon != null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
                        icon()
                    }
                }
            }

            if (title != null) {
                CompositionLocalProvider(
                    LocalTextStyle provides MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    LocalContentColor provides WxPalette.textPrimary(),
                ) {
                    Box(Modifier.fillMaxWidth()) { title() }
                }
            }
            if (text != null && (title != null || icon != null)) {
                HorizontalDivider(color = dividerColor)
            }

            text?.let {
                val bodyStyle = MaterialTheme.typography.bodyMedium
                val bodyColor = WxPalette.textPrimary()

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            when {
                                fillHeight -> Modifier.weight(1f)
                                reserveFooter -> Modifier.weight(1f, fill = false).heightIn(max = 400.dp)
                                else -> Modifier.heightIn(max = 400.dp)
                            }
                        )
                ) {
                    CompositionLocalProvider(
                        LocalTextStyle provides bodyStyle,
                        LocalContentColor provides bodyColor
                    ) {
                        it()
                    }
                }
            }

            if (confirmButton != null || dismissButton != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompositionLocalProvider(
                        LocalTextStyle provides MaterialTheme.typography.labelLarge,
                        LocalDialogFooter provides true,
                    ) {
                        dismissButton?.invoke()
                        confirmButton?.invoke()
                    }
                }
            }
        }
    }
}
