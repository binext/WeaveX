package com.binext.weavex.features.items.contacts

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.binext.weavex.ui.content.*
import h.Hchat.hooks.items.payment.core.RedPacketRuleConfig
import h.Hchat.ui.miuix.FavoritePickerRequest
import h.Hchat.ui.miuix.RedPacketReplyFilePickerBridge
import h.Hchat.ui.miuix.findHostActivity
import h.Hchat.ui.miuix.redPacketReplyContentSummary

/** 排序字段仍保留原来的六种媒体标识与分隔符。 */
@Composable
internal fun GroupMediaSequenceRows(value: String, onChange: (String) -> Unit) {
    val names = linkedMapOf("image" to "图片", "voice" to "语音", "emoji" to "表情",
        "video" to "视频", "file" to "文件", "favorite" to "收藏")
    val ordered = (value.split(',').map { it.trim() }.filter { it in names } + names.keys).distinct()
    SettingsHint("媒体发送顺序")
    ordered.forEachIndexed { index, id ->
        fun move(target: Int) {
            val next = ordered.toMutableList()
            next.add(target, next.removeAt(index))
            onChange(next.joinToString(","))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(names.getValue(id), modifier = Modifier.weight(1f))
            TextButton(onClick = { move(index - 1) }, enabled = index > 0) { Text("上移") }
            TextButton(onClick = { move(index + 1) }, enabled = index < ordered.lastIndex) { Text("下移") }
        }
    }
}

@Composable
internal fun GroupMemberMediaRow(
    context: Context,
    title: String,
    value: String,
    replyMode: Int,
    onFavoritePicker: ((FavoritePickerRequest) -> Unit)? = null,
    onValueChange: (String) -> Unit
) {
    SettingsEntry(title, redPacketReplyContentSummary(replyMode, value)) {
        if (replyMode == RedPacketRuleConfig.REPLY_FAVORITE) {
            onFavoritePicker?.invoke(
                FavoritePickerRequest(
                    title = title,
                    existingValue = value,
                    onValue = onValueChange,
                    multiSelect = true,
                    delimiter = "|"
                )
            )
            return@SettingsEntry
        }
        val activity = context.findHostActivity()
        if (activity == null) {
            Toast.makeText(context, "当前页面无法打开文件选择器", Toast.LENGTH_SHORT).show()
            return@SettingsEntry
        }
        RedPacketReplyFilePickerBridge.launch(activity, replyMode) { paths ->
            if (paths.isNotEmpty()) {
                onValueChange(paths.joinToString("|"))
                Toast.makeText(context, "已选择 ${paths.size} 个文件", Toast.LENGTH_SHORT).show()
            }
        }
    }
    if (value.isNotBlank()) {
        SettingsDivider()
        SettingsEntry(
            "清空$title",
            if (replyMode == RedPacketRuleConfig.REPLY_FAVORITE) "移除已选择收藏" else "移除已选择文件"
        ) {
            onValueChange("")
        }
    }
}
