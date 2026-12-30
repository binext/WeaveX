package com.binext.weavex.features.items.moments

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.binext.weavex.features.api.core.WeApi
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.api.ui.WeMomentsApi
import com.binext.weavex.features.items.contacts.HideContacts
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.GlobalImageLoader
import com.binext.weavex.ui.content.OutlinedTextField
import com.binext.weavex.ui.content.SettingsSurfaces
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.style.WxPalette
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.android.showToast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class MomentsHistoryRow(
    val time: Long, val actor: String, val owner: String, val action: String, val status: String,
    val reason: String, val rawId: String, val summary: String, val legacy: String = "", val snapshots: List<String> = emptyList()
) {
    val id get() = WeMomentsApi.parseMomentId(rawId)
}

private data class HistoryContact(val name: String, val avatar: String?)

@OptIn(ExperimentalFoundationApi::class)
internal fun showMomentsHistory(context: ComponentActivity, title: String, account: String, interaction: Boolean,
    load: () -> List<MomentsHistoryRow>, clear: (List<String>) -> Boolean) {
    showSettingsDialog(context) {
        var rows by remember { mutableStateOf(emptyList<MomentsHistoryRow>()) }
        var contacts by remember { mutableStateOf(emptyMap<String, HistoryContact>()) }
        val changes = if (interaction) MomentsDiscoveryDelay.changes.collectAsState().value else 0L
        var ready by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        var filter by remember { mutableStateOf("全部") }
        val scope = rememberCoroutineScope()
        var revision by remember { mutableIntStateOf(0) }
        LaunchedEffect(revision, changes) {
            if (ready) kotlinx.coroutines.delay(100)
            val cached = contacts
            val result = withContext(Dispatchers.IO) {
                val list = if (WeApi.selfWxId == account) load() else emptyList()
                val people = list.map { it.actor }.filter { it.isNotBlank() }.distinct().associateWith { actor ->
                    if (runCatching { HideContacts.isHiddenNow(actor) }.getOrDefault(true)) {
                        HistoryContact("隐藏联系人", null)
                    } else cached[actor] ?: runCatching {
                        val friend = WeDatabaseApi.getFriend(actor)
                        HistoryContact(friend?.displayName.orEmpty().ifBlank { actor }, friend?.avatarUrl)
                    }.getOrDefault(HistoryContact(actor, null))
                }
                list to people
            }
            if (WeApi.selfWxId != account) {
                rows = emptyList()
                contacts = emptyMap()
            } else {
                rows = result.first
                contacts = result.second
            }
            ready = true
        }
        val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
        val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
        val filters = if (interaction) MomentsHistoryFilter.interactionTabs else MomentsHistoryFilter.notificationTabs
        val shown = remember(rows, contacts, query, filter) {
            rows.filter { r ->
                val haystack = "${contacts[r.actor]?.name.orEmpty()} ${r.action} ${r.status} ${MomentsHistoryFilter.display(r.status)} ${r.reason} ${r.summary} ${r.legacy}"
                val matched = MomentsHistoryFilter.matches(filter, r.action, r.status, interaction)
                matched && (query.isBlank() || haystack.contains(query.trim(), ignoreCase = true))
            }
        }
        AlertDialogContent(title = { Text(title) }, fillHeight = true, text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("搜索好友、内容或原因") })
                Surface(shape = RoundedCornerShape(12.dp), color = SettingsSurfaces.group()) {
                    LazyRow(Modifier.fillMaxWidth().selectableGroup(), contentPadding = PaddingValues(horizontal = 3.dp)) {
                        items(filters, key = { it }) { label ->
                            val active = filter == label
                            val interactions = remember { MutableInteractionSource() }
                            val pressed by interactions.collectIsPressedAsState()
                            val accent = MaterialTheme.colorScheme.primary
                            val fill by animateColorAsState(when {
                                active && pressed -> accent.copy(alpha = .80f)
                                active -> accent
                                pressed -> accent.copy(alpha = .12f)
                                else -> Color.Transparent
                            }, tween(if (pressed) 85 else 150), label = "HistoryFilterFill")
                            Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .selectable(selected = active, role = Role.Tab, interactionSource = interactions, indication = null) { filter = label },
                                contentAlignment = Alignment.Center) {
                                Text(label, modifier = Modifier.padding(horizontal = 1.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(fill)
                                    .padding(horizontal = 11.dp, vertical = 7.dp),
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else SettingsSurfaces.secondary(),
                                    style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                    }
                }
                if (!ready) Text("正在加载记录…")
                else if (shown.isEmpty()) Text(if (query.isNotBlank()) "没有匹配的记录" else "暂无记录")
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = key(filter, query) { androidx.compose.foundation.lazy.rememberLazyListState() }) {
                    val groups = shown.groupBy { if (it.time > 0) dateFormat.format(Date(it.time)) else "历史记录" }
                    groups.forEach { (day, group) ->
                        item { Text(day, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 9.dp, bottom = 3.dp)) }
                        items(group) { r ->
                            if (r.legacy.isNotBlank()) {
                                Text(r.legacy, Modifier.padding(vertical = 8.dp))
                            } else {
                                val name = contacts[r.actor]?.name.orEmpty().ifBlank { "未知好友" }
                                val statusColor = when (r.status) {
                                    "失败", "通知发送失败" -> MaterialTheme.colorScheme.error
                                    "跳过", "结果未知", "已提交", "等待执行" -> com.binext.weavex.ui.content.SettingsSurfaces.secondary()
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    Surface(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = r.actor.isNotBlank()) {
                                        if (WeApi.selfWxId == account && !HideContacts.isHiddenNow(r.actor)) runCatching { WeApi.openContact(context, r.actor, WeApi.OpenContactDestination.HOMEPAGE) }
                                            .onFailure { showToast("无法打开好友资料") }
                                    }, color = MaterialTheme.colorScheme.primary.copy(alpha = .12f), shape = RoundedCornerShape(10.dp)) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(name.take(1), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                            contacts[r.actor]?.avatar?.takeIf { it.isNotBlank() }?.let { url ->
                                                AsyncImage(model = url, imageLoader = GlobalImageLoader, contentDescription = null,
                                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            }
                                        }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(name, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                                            Text(if (r.time > 0) timeFormat.format(Date(r.time)) else "", style = MaterialTheme.typography.labelSmall)
                                        }
                                        Surface(color = statusColor.copy(alpha = .09f), shape = RoundedCornerShape(6.dp)) {
                                            Text("${r.action} · ${MomentsHistoryFilter.display(r.status)}",
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                                color = statusColor, style = MaterialTheme.typography.labelMedium)
                                        }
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
        }, dismissButton = {
            val label = if (query.isNotBlank()) "清空搜索结果" else "清空$filter"
            TextButton({
                val selected = shown.flatMap { it.snapshots }
                val range = if (query.isBlank()) filter else "$filter · 当前搜索结果"
                confirmMomentsClear(context, title, range, shown.size) {
                    scope.launch {
                        ready = false
                        val ok = withContext(Dispatchers.IO) {
                            account.isNotBlank() && WeApi.selfWxId == account && clear(selected)
                        }
                        if (!ok) showToast("账号已变化或记录未能清空")
                        revision++
                    }
                }
            }, enabled = ready && shown.isNotEmpty()) { Text(label) }
        }, confirmButton = { Button(onDismiss) { Text("关闭") } })
    }
}
