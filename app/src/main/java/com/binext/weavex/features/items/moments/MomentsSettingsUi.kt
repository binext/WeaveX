package com.binext.weavex.features.items.moments

import androidx.activity.ComponentActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.draw.clip
import com.binext.weavex.ui.content.SettingsSurfaces
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.AppearanceSettingsSwitch
import com.binext.weavex.ui.content.AppearanceSettingsColumn
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSegments
import com.binext.weavex.ui.content.SettingsGroupStyle
import com.binext.weavex.ui.content.SettingsChoice
import com.binext.weavex.ui.content.SettingsValueEntry
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.CompactTimePickerDialog
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.style.WxPalette
import com.binext.weavex.ui.utils.showSettingsDialog
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 朋友圈保留业务组合，基础设置视觉复用模块公共组件。 */
@Composable
internal fun MomentsSettingsColumn(content: @Composable ColumnScope.() -> Unit) =
    AppearanceSettingsColumn(content)

@Composable
internal fun MomentsSection(
    title: String, contentTopSpacing: Dp = 8.dp,
    style: SettingsGroupStyle = SettingsGroupStyle.Plain,
    content: @Composable ColumnScope.() -> Unit,
) = AppearanceSettingsSection(title, style, contentTopSpacing, content)

@Composable
internal fun MomentsEntry(title: String, value: String, description: String? = null, onClick: () -> Unit) =
    SettingsValueEntry(title, value, description, onClick)

@Composable
internal fun MomentsSwitch(title: String, checked: Boolean, enabled: Boolean = true, description: String? = null, change: (Boolean) -> Unit) =
    AppearanceSettingsSwitch(title, checked, description, enabled, change)

@Composable
internal fun MomentsTitle(title: String, records: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        TextButton(records) { Text("记录", style = MaterialTheme.typography.labelLarge) }
    }
}

/** 分栏只切换显示内容。草稿由上层持有，整页保存一次，切换时重置滚动位置。 */
@Composable
internal fun MomentsPages(labels: List<String>, content: @Composable ColumnScope.(Int) -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = RoundedCornerShape(14.dp), color = SettingsSurfaces.group()) {
            Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 4.dp)) {
                labels.forEachIndexed { i, label ->
                    val active = i == page
                    val interactions = remember { MutableInteractionSource() }
                    val pressed by interactions.collectIsPressedAsState()
                    val baseColor = if (active) SettingsSurfaces.card() else Color.Transparent
                    val accent = MaterialTheme.colorScheme.primary
                    val fill by animateColorAsState(
                        targetValue = if (pressed) accent.copy(alpha = .12f).compositeOver(baseColor) else baseColor,
                        animationSpec = tween(if (pressed) 85 else 150),
                        label = "MomentsPageTabFill",
                    )
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(11.dp))
                        .selectable(selected = active, role = Role.Tab, interactionSource = interactions, indication = null) {
                            page = i
                        }, contentAlignment = Alignment.Center) {
                        Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(10.dp),
                            color = fill,
                            shadowElevation = if (active) 1.dp else 0.dp) {
                            Text(label, modifier = Modifier.padding(vertical = 9.dp), textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelLarge, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) accent else SettingsSurfaces.secondary())
                        }
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            key(page) { MomentsSettingsColumn { content(page) } }
        }
    }
}

internal fun audienceHint(white: Boolean, count: Int): String? = when {
    count != 0 -> null
    white -> "白名单为空，暂不处理任何好友"
    else -> "黑名单为空，所有符合条件的好友都在范围内"
}

@Composable
internal fun MomentsTypes(context: ComponentActivity, selected: Set<String>, change: (Set<String>) -> Unit) {
    val options = MomentsInteractionRules.typeOptions
    val chosen = options.filter { it.name in selected }
    val summary = when (chosen.size) {
        0 -> "不限"
        1 -> chosen.first().label
        else -> "已选 ${chosen.size} 种"
    }
    val hint = if (chosen.size < 2) null else chosen.take(3).joinToString("、") { it.label } +
        if (chosen.size > 3) "等" else ""
    MomentsEntry("动态类型", summary, hint) {
        showSettingsDialog(context) {
            var draft by remember { mutableStateOf(selected) }
            val groups = listOf(
                "日常发布" to setOf("TEXT", "IMAGE", "LIVE_PHOTO", "VIDEO"),
                "分享与转发" to setOf("LINK", "ARTICLE", "SINGLE_PAGE", "VIDEO_LINK", "MUSIC", "AUDIO", "FINDER", "LIVE", "NOTE")
            )
            val other = options.map { it.name }.toSet() - groups.flatMap { it.second }.toSet()
            AlertDialogContent(title = { Text("动态类型") }, text = {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (draft.isEmpty()) "不限类型" else "已选 ${draft.size} 种", Modifier.weight(1f),
                            color = SettingsSurfaces.secondary(), style = MaterialTheme.typography.bodySmall)
                        TextButton({ draft = emptySet() }, enabled = draft.isNotEmpty()) { Text("不限") }
                        TextButton({ draft = options.map { it.name }.toSet() }) { Text("全选") }
                    }
                    Box(Modifier.weight(1f, fill = false)) {
                        MomentsSettingsColumn {
                            for ((label, names) in groups + listOf("其他" to other)) {
                                val items = options.filter { it.name in names }
                                if (items.isEmpty()) continue
                                MomentsSection(label) {
                                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                                        val minWidth = (104f * LocalDensity.current.fontScale).dp
                                        val columns = ((maxWidth + 6.dp) / (minWidth + 6.dp)).toInt().coerceIn(1, 3)
                                        Column {
                                            items.chunked(columns).forEach { row ->
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    row.forEach { kind ->
                                                        val checked = kind.name in draft
                                                        MomentsChoice(kind.label, checked, Modifier.weight(1f)) {
                                                            draft = if (checked) draft - kind.name else draft + kind.name
                                                        }
                                                    }
                                                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                Button({ change(draft); onDismiss() }) { Text(if (draft.isEmpty()) "确定不限" else "确定") }
            })
        }
    }
}

/** 选择态及热区由公共胶囊组件统一，保留朋友圈的调用约定。 */
@Composable
internal fun MomentsChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true,
    compact: Boolean = false, singleChoice: Boolean = false, click: () -> Unit) =
    SettingsChoice(label, selected, modifier, enabled, compact, singleChoice, click)

@Composable
internal fun MomentsSingleChoice(options: List<String>, selectedIndex: Int, compact: Boolean = false, onSelect: (Int) -> Unit) =
    AppearanceSettingsSegments(options, selectedIndex, compact = compact, onSelect = onSelect)

@Composable
internal fun MomentsTimeEntry(context: ComponentActivity, start: String, end: String, change: (String, String) -> Unit) =
    MomentsEntry("生效时段", if (start.isBlank() && end.isBlank()) "全天" else "$start – $end") {
        showSettingsDialog(context) {
            var a by remember { mutableStateOf(start.ifBlank { "08:00" }) }
            var b by remember { mutableStateOf(end.ifBlank { "22:00" }) }
            var all by remember { mutableStateOf(start.isBlank() && end.isBlank()) }
            fun pick(title: String, s: String, set: (String) -> Unit) {
                val clock = runCatching { LocalTime.parse(s) }.getOrDefault(LocalTime.NOON)
                showSettingsDialog(context) {
                    CompactTimePickerDialog(clock.hour, clock.minute, onDismiss, title = title) { h, m ->
                        set(LocalTime.of(h, m).format(DateTimeFormatter.ofPattern("HH:mm")))
                        onDismiss()
                    }
                }
            }
            AlertDialogContent(title = { Text("生效时段") }, text = {
                Column {
                    MomentsSwitch("全天生效", all) { all = it }
                    if (!all) {
                        MomentsEntry("开始时间", a) { pick("开始时间", a) { a = it } }
                        MomentsEntry("结束时间", b) { pick("结束时间", b) { b = it } }
                        Text("结束早于开始时跨午夜；相同时全天。", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                Button({ change(if (all) "" else a, if (all) "" else b); onDismiss() }) { Text("确定") }
            })
        }
    }

@Composable
internal fun MomentsNumberEntry(context: ComponentActivity, title: String, value: String, unit: String,
    max: Long, presets: List<Long>, change: (String) -> Unit, zero: String = "不限", minimum: Long = 0L) {
    val display = value.toLongOrNull()?.takeIf { it > 0 }?.let { "$it $unit" } ?: zero
    MomentsEntry(title, display) {
        showSettingsDialog(context) {
            var input by remember { mutableStateOf(value.ifBlank { "0" }) }
            val n = input.toLongOrNull()
            AlertDialogContent(title = { Text(title) }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    presets.chunked(3).forEach { group ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            group.forEach { p ->
                                MomentsChoice(if (p == 0L) zero else "$p $unit", n == p, Modifier.weight(1f), singleChoice = true) { input = p.toString() }
                            }
                            repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    OutlinedTextField(input, { input = it.filter(Char::isDigit).take(9) }, label = { Text("自定义（$unit）") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = n == null || n !in minimum..max)
                    Text(if (minimum == 0L) "0 表示${zero}，最大 $max $unit。" else "可设置 $minimum 到 $max $unit", style = MaterialTheme.typography.bodySmall)
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                Button({ if (n != null && n in minimum..max) { change(n.toString()); onDismiss() } }, enabled = n != null && n in minimum..max) { Text("确定") }
            })
        }
    }
}

@Composable
internal fun MomentsFrequency(context: ComponentActivity, start: String, end: String, changeTime: (String, String) -> Unit,
    age: String, changeAge: (String) -> Unit, limit: String, changeLimit: (String) -> Unit,
    delay: String, changeDelay: (String) -> Unit, milliseconds: Boolean,
    discovery: String, changeDiscovery: (String) -> Unit) {
    MomentsSection("时间与频率", style = SettingsGroupStyle.Grouped) {
        MomentsTimeEntry(context, start, end, changeTime)
        MomentsNumberEntry(context, "朋友圈有效期", age, "小时", 99999, listOf(0, 1, 6, 12, 24, 48), changeAge)
        MomentsNumberEntry(context, "单人每日上限", limit, "次", 99999, listOf(0, 1, 3, 5, 10), changeLimit)
        MomentsNumberEntry(context, "发现后延迟", discovery, "分钟", 1440, listOf(0, 1, 5, 10, 20, 30),
            changeDiscovery, "不延迟")
        val wait = discovery.toIntOrNull() ?: 0
        val schedule = if (wait == 0) "首条不延迟" else "每条动态分别等待 ${wait} 分钟"
        Text("$schedule，提醒不受影响。操作间隔只约束连续请求。", style = MaterialTheme.typography.bodySmall,
            color = SettingsSurfaces.secondary())
        MomentsNumberEntry(context, if (milliseconds) "点赞操作间隔" else "评论间隔", delay,
            if (milliseconds) "毫秒" else "秒", if (milliseconds) 300000 else 300,
            listOf(0L, 3L, 5L, 10L, 30L).map { if (milliseconds) it * 1000 else it }, changeDelay)
    }
}

@Composable
internal fun MomentsKeywordEntry(context: ComponentActivity, title: String, value: String, defaults: String? = null, change: (String) -> Unit) {
    val count = value.split(Regex("[\\r\\n,，;；]+")).count { it.isNotBlank() }
    MomentsEntry(title, if (count == 0) "未设置" else "$count 个关键词") {
        showSettingsDialog(context) {
            var input by remember { mutableStateOf(value) }
            AlertDialogContent(title = { Text(title) }, text = {
                Column {
                    OutlinedTextField(input, { input = it }, modifier = Modifier.fillMaxWidth(), label = { Text("逗号或换行分隔") }, minLines = 3)
                    if (defaults != null) TextButton({ input = defaults }) { Text("恢复默认关键词") }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                Button({ change(input); onDismiss() }) { Text("确定") }
            })
        }
    }
}
internal fun confirmMomentsClear(context: ComponentActivity, title: String, range: String, count: Int, clear: () -> Unit) {
    showSettingsDialog(context) {
        AlertDialogContent(title = { Text("清空$title") }, text = { Text("确定清空「$range」中的 $count 条记录？此操作不可恢复。清空记录不会取消排队任务，也不会重置去重信息和统计次数。") },
            dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                Button({ clear(); onDismiss() }) { Text("确认清空") }
            })
    }
}
