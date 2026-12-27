package com.binext.weavex.features.items.moments

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import com.binext.weavex.ui.content.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.binext.weavex.features.api.core.WeApi
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.api.ui.WeMomentsApi
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.style.WxPalette
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.android.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class MomentsHistoryRow(
    val time: Long, val actor: String, val owner: String, val action: String, val status: String,
    val reason: String, val rawId: String, val summary: String, val legacy: String = ""
) {
    val id get() = WeMomentsApi.parseMomentId(rawId)
}

@OptIn(ExperimentalFoundationApi::class)
internal fun showMomentsHistory(context: ComponentActivity, title: String, account: String, interaction: Boolean,
    load: () -> List<MomentsHistoryRow>, clear: () -> Unit) {
    showSettingsDialog(context) {
        var rows by remember { mutableStateOf(emptyList<MomentsHistoryRow>()) }
        var names by remember { mutableStateOf(emptyMap<String, String>()) }
        var ready by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        var filter by remember { mutableStateOf("全部") }
        var revision by remember { mutableIntStateOf(0) }
        LaunchedEffect(revision) {
            val result = withContext(Dispatchers.IO) {
                val list = load()
                val nameMap = list.map { it.actor }.filter { it.isNotBlank() }.distinct().associateWith {
                    runCatching { WeDatabaseApi.getFriend(it)?.displayName.orEmpty() }.getOrDefault("").ifBlank { it }
                }
                list to nameMap
            }
            rows = result.first; names = result.second; ready = true
        }
        val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
        val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
        val filters = if (interaction) listOf("全部", "点赞", "评论", "跳过", "失败") else listOf("全部", "动态", "点赞", "评论", "未提醒")
        val shown = remember(rows, names, query, filter) {
            rows.filter { r ->
                val haystack = "${names[r.actor].orEmpty()} ${r.action} ${r.status} ${r.reason} ${r.summary} ${r.legacy}"
                val matched = when (filter) {
                    "全部" -> true
                    "跳过" -> r.status == "跳过"
                    "失败" -> r.status == "失败" || r.status == "结果未知"
                    "动态" -> "发布" in r.action
                    "未提醒" -> r.status !in setOf("已提交系统通知", "已请求铃声")
                    else -> filter in r.action
                }
                matched && (query.isBlank() || haystack.contains(query.trim(), ignoreCase = true))
            }
        }
        AlertDialogContent(title = { Text(title) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("搜索好友、内容或原因") })
                MomentsSingleChoice(filters, filters.indexOf(filter), compact = true) { filter = filters[it] }
                if (!ready) Text("正在加载记录…") else if (shown.isEmpty()) Text("暂无记录")
                LazyColumn(Modifier.heightIn(max = 310.dp).fillMaxWidth()) {
                    val groups = shown.groupBy { if (it.time > 0) dateFormat.format(Date(it.time)) else "历史记录" }
                    groups.forEach { (day, group) ->
                        item { Text(day, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 9.dp, bottom = 3.dp)) }
                        items(group) { r ->
                            if (r.legacy.isNotBlank()) {
                                Text(r.legacy, Modifier.padding(vertical = 8.dp))
                            } else {
                                val name = names[r.actor].orEmpty().ifBlank { "未知好友" }
                                val statusColor = if (r.status in setOf("失败", "结果未知", "跳过")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    Surface(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = r.actor.isNotBlank()) {
                                        if (WeApi.selfWxId == account) runCatching { WeApi.openContact(context, r.actor, WeApi.OpenContactDestination.HOMEPAGE) }
                                            .onFailure { showToast("无法打开好友资料") }
                                    }, color = MaterialTheme.colorScheme.primary.copy(alpha = .12f), shape = RoundedCornerShape(10.dp)) {
                                        Box(contentAlignment = Alignment.Center) { Text(name.take(1), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(name, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                                            Text(if (r.time > 0) timeFormat.format(Date(r.time)) else "", style = MaterialTheme.typography.labelSmall)
                                        }
                                        Text("${r.action} · ${r.status}", color = statusColor, style = MaterialTheme.typography.bodySmall)
                                        val summary = r.summary.ifBlank { if (r.id != null) "查看朋友圈详情" else "动态内容不可用" }
                                        Surface(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).combinedClickable(
                                            onClick = {
                                                if (WeApi.selfWxId != account || !WeMomentsApi.openMomentDetail(context, r.id, r.owner))
                                                    showToast("动态不可用或无法定位")
                                            }, onLongClick = {
                                                if (r.id != null) {
                                                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("动态 ID", r.id.toString()))
                                                    showToast("已复制动态 ID")
                                                }
                                            }),
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = .055f), shape = RoundedCornerShape(8.dp)) {
                                            Text(summary + if (r.id != null) "  ›" else "", modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (r.reason.isNotBlank()) Text(r.reason, style = MaterialTheme.typography.bodySmall, color = WxPalette.textPrimary().copy(alpha = .70f))
                                    }
                                }
                            }
                            HorizontalDivider(color = WxPalette.textPrimary().copy(alpha = .08f))
                        }
                    }
                }
            }
        }, dismissButton = { TextButton({ confirmMomentsClear(context, title) {
            if (WeApi.selfWxId == account) { clear(); rows = emptyList(); revision++ }
        } }) { Text("清空") } }, confirmButton = { Button(onDismiss) { Text("关闭") } })
    }
}
