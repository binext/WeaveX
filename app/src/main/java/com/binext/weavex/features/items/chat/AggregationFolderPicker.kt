package com.binext.weavex.features.items.chat

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.binext.weavex.features.items.chat.ConversationAggregation.FolderChoice
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showComposeDialog

/** All aggregation-folder destinations share the same list, rows and buttons. */
internal fun showAggregationFolderPicker(
    context: Context,
    title: String,
    folders: List<FolderChoice>,
    onCreate: (() -> Unit)? = null,
    onSelect: (FolderChoice) -> Unit,
) {
    showComposeDialog(context) {
        val dismiss = onDismiss
        val createButton: (@Composable () -> Unit)? = if (onCreate != null) {
            { Button(onClick = { dismiss(); onCreate() }) { Text("新建文件夹") } }
        } else null
        AlertDialogContent(
            title = { Text(title) },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(folders, key = { it.id }) { folder ->
                        AggregationFolderRow(folder) {
                            dismiss()
                            onSelect(folder)
                        }
                    }
                }
            },
            dismissButton = { TextButton(dismiss) { Text("取消") } },
            confirmButton = createButton,
        )
    }
}

@Composable
private fun AggregationFolderRow(folder: FolderChoice, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val enabled = !folder.isAuto
    val foreground = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.45f)
    val secondary = if (enabled) colors.onSurfaceVariant else colors.onSurfaceVariant.copy(alpha = 0.55f)
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier.fillMaxWidth().clip(shape)
            .background(colors.surfaceVariant.copy(alpha = if (enabled) 0.5f else 0.25f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp))
                .background(colors.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            val tint = colors.primary.copy(alpha = if (enabled) 1f else 0.45f)
            Canvas(Modifier.size(25.dp)) {
                val w = size.width
                val h = size.height
                val path = Path().apply {
                    moveTo(w * .1f, h * .22f)
                    lineTo(w * .42f, h * .22f)
                    lineTo(w * .53f, h * .33f)
                    lineTo(w * .9f, h * .33f)
                    lineTo(w * .9f, h * .82f)
                    lineTo(w * .1f, h * .82f)
                    close()
                }
                drawPath(path, tint)
            }
            folder.avatarUri?.let {
                AsyncImage(
                    model = Uri.parse(it),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(42.dp),
                    alpha = if (enabled) 1f else 0.5f,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(folder.name, style = MaterialTheme.typography.bodyLarge, color = foreground,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (folder.isAuto) "自动归拢 · 不可手动添加" else "${folder.memberCount ?: 0} 个对话",
                style = MaterialTheme.typography.bodySmall, color = secondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (enabled) {
            Canvas(Modifier.size(16.dp)) {
                val w = size.width
                val h = size.height
                drawLine(secondary, Offset(w * .35f, h * .2f), Offset(w * .65f, h * .5f),
                    strokeWidth = 1.7.dp.toPx(), cap = StrokeCap.Round)
                drawLine(secondary, Offset(w * .65f, h * .5f), Offset(w * .35f, h * .8f),
                    strokeWidth = 1.7.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}
