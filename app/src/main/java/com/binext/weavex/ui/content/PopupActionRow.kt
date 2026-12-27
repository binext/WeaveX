package com.binext.weavex.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.binext.weavex.ui.style.WxPalette

@Composable
internal fun Modifier.popupActionPanel(): Modifier =
    fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(WxPalette.textPrimary().copy(alpha = 0.045f))

@Composable
internal fun PopupActionRow(
    label: String,
    icon: ImageVector,
    destructive: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val labelColor = if (destructive) MaterialTheme.colorScheme.error else WxPalette.textPrimary()
    Row(
        modifier = Modifier.fillMaxWidth()
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            icon, contentDescription = null, modifier = Modifier.size(20.dp),
            tint = if (destructive) labelColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(label, color = labelColor, style = MaterialTheme.typography.bodyMedium)
    }
}
