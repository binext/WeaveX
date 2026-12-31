package com.binext.weavex.features.items.chat

import android.annotation.SuppressLint
import android.content.ContentValues
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import com.binext.weavex.ui.content.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.binext.weavex.features.api.core.WeApi
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.api.core.WeDatabaseListenerApi
import com.binext.weavex.features.api.core.WeMessageApi
import com.binext.weavex.features.api.core.models.IWeContact
import com.binext.weavex.features.api.core.models.MessageInfo
import com.binext.weavex.features.api.core.models.SelfProfileField
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.ContactsSelector
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showComposeDialog
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.strings.isGroupChatWxId
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Keyboard_arrow_up
import com.composables.icons.materialsymbols.outlined.Keyboard_arrow_down
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Surface
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@SuppressLint("SetTextI18n")
@Feature(
    name = "关键词自动回复",
    categories = ["聊天"],
    description = "独立关键词匹配自动回复，私聊和群聊规则独立，支持批量关键词配置与自定义回复文本"
)
object KeywordAutoReply : ClickableFeature(), WeDatabaseListenerApi.IInsertListener {

    private const val TAG = "KeywordAutoReply"

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    // ==================== 私聊规则 ====================
    private var privateEnabled by prefOption("kw_reply_private_enabled", false)
    private var privateRulesJson by prefOption("kw_reply_private_rules", "[]")

    // ==================== 群聊规则 ====================
    private var groupEnabled by prefOption("kw_reply_group_enabled", false)
    private var groupRulesJson by prefOption("kw_reply_group_rules", "[]")

    // ==================== 全局设置 ====================
    private var cooldownSeconds by prefOption("kw_reply_cooldown", 10)
    private var ignoreSelf by prefOption("kw_reply_ignore_self", true)
    private var replyDelaySeconds by prefOption("kw_reply_delay_seconds", 0)
    private var timeframeEnable by prefOption("kw_reply_timeframe_enable", false)
    private var timeframeStart by prefOption("kw_reply_timeframe_start", 8)
    private var timeframeEnd by prefOption("kw_reply_timeframe_end", 22)
    private var whitelist by prefOption("kw_reply_whitelist_mode", false)
    private var excludeWxIds by prefOption("kw_reply_exclude", emptySet<String>())
    private var dailyMax by prefOption("kw_reply_daily_max", 0)
    private var onlyAtMe by prefOption("kw_reply_only_at", false)

    @Serializable
    data class KeywordRule(
        val keywords: List<String> = emptyList(),
        val replyText: String = "",
        val matchMode: Int = 0 // 0 = exact match, 1 = contains
    )

    enum class MatchMode(val value: Int, val description: String) {
        EXACT(0, "精确匹配"),
        CONTAINS(1, "消息包含关键词")
    }

    // 冷却记录：talker -> 上次回复时间戳
    private val cooldownMap = mutableMapOf<String, Long>()

    private fun getPrivateRules(): List<KeywordRule> {
        return runCatching {
            json.decodeFromString<List<KeywordRule>>(privateRulesJson)
        }.getOrDefault(emptyList())
    }

    private fun getGroupRules(): List<KeywordRule> {
        return runCatching {
            json.decodeFromString<List<KeywordRule>>(groupRulesJson)
        }.getOrDefault(emptyList())
    }

    override fun onEnable() {
        WeDatabaseListenerApi.addListener(this)
    }

    override fun onDisable() {
        WeDatabaseListenerApi.removeListener(this)
        cooldownMap.clear()
    }

    override fun onInsert(table: String, values: ContentValues) {
        if (table != "message") return

        val msgInfo = runCatching { MessageInfo.fromContentValues(values) }.getOrNull() ?: return

        if (ignoreSelf && msgInfo.isSelfSender) return
        if (!inTimeframe()) return
        if ((msgInfo.talker in excludeWxIds) != whitelist) return
        if (msgInfo.type?.isText != true) return

        val talker = msgInfo.talker
        val content = msgInfo.content ?: return
        val isGroup = talker.isGroupChatWxId

        if (isGroup) {
            if (!groupEnabled) return
            if (onlyAtMe) {
                val nick = selfNickname()
                if (nick.isBlank() || !content.contains("@" + nick)) return
            }
            val rules = getGroupRules()
            if (rules.isEmpty()) return
            processRules(talker, msgInfo.actualContent, rules)
        } else {
            if (!privateEnabled) return
            val rules = getPrivateRules()
            if (rules.isEmpty()) return
            processRules(talker, content, rules)
        }
    }

    private fun selfNickname(): String =
        runCatching { WeDatabaseApi.getSelfProfileField(SelfProfileField.NAME) as? String }
            .getOrNull().orEmpty()

    private val dailyCount = HashMap<String, Pair<String, Int>>()

    private fun tryDailyQuota(talker: String): Boolean {
        val max = dailyMax
        if (max <= 0) return true
        val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
        synchronized(dailyCount) {
            val current = dailyCount[talker]
            val count = if (current?.first == today) current.second else 0
            if (count >= max) return false
            dailyCount[talker] = today to (count + 1)
            return true
        }
    }

    private fun inTimeframe(): Boolean {
        if (!timeframeEnable) return true
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val start = timeframeStart.coerceIn(0, 23)
        val end = timeframeEnd.coerceIn(0, 23)
        return if (start <= end) hour in start until end else (hour >= start || hour < end)
    }

    private fun processRules(talker: String, content: String, rules: List<KeywordRule>) {
        for (rule in rules) {
            val matched = rule.keywords.any { keyword ->
                if (keyword.isBlank()) return@any false
                when (rule.matchMode) {
                    MatchMode.EXACT.value -> content.trim() == keyword.trim()
                    MatchMode.CONTAINS.value -> content.contains(keyword, ignoreCase = true)
                    else -> false
                }
            }

            if (matched && rule.replyText.isNotBlank()) {
                if (!tryDailyQuota(talker)) {
                    WeLogger.d(TAG, "daily quota reached for $talker")
                    return
                }
                // 冷却检查
                val now = System.currentTimeMillis()
                val lastReply = cooldownMap[talker]
                if (lastReply != null && (now - lastReply) < cooldownSeconds * 1000L) {
                    WeLogger.d(TAG, "cooldown active for $talker, skipped")
                    return
                }
                cooldownMap[talker] = now
                // 清理过期冷却记录
                cooldownMap.entries.removeAll { (now - it.value) > 300_000L }

                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        val waitSeconds = replyDelaySeconds.coerceIn(0, 600)
                        if (waitSeconds > 0) delay(waitSeconds * 1000L)
                        if (!isActive || (talker in excludeWxIds) != whitelist ||
                            !(if (talker.isGroupChatWxId) groupEnabled else privateEnabled)) return@launch
                        WeMessageApi.sendText(talker, rule.replyText)
                        WeLogger.i(TAG, "keyword reply sent to $talker")
                    }.onFailure { e ->
                        WeLogger.e(TAG, "keyword reply failed", e)
                    }
                }
                return
            }
        }
    }

    // ==================== UI ====================

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var localPrivateEnabled by remember { mutableStateOf(privateEnabled) }
            var localGroupEnabled by remember { mutableStateOf(groupEnabled) }
            var localCooldown by remember { mutableStateOf(cooldownSeconds) }
            var localIgnoreSelf by remember { mutableStateOf(ignoreSelf) }
            var localDelay by remember { mutableStateOf(replyDelaySeconds) }
            var localTimeframe by remember { mutableStateOf(timeframeEnable) }
            var localStart by remember { mutableStateOf(timeframeStart) }
            var localEnd by remember { mutableStateOf(timeframeEnd) }
            var localDailyMax by remember { mutableStateOf(dailyMax.toString()) }
            var localOnlyAt by remember { mutableStateOf(onlyAtMe) }
            var allowOnly by remember { mutableStateOf(whitelist) }
            var localExclude by remember { mutableStateOf(excludeWxIds) }
            var contactList by remember { mutableStateOf<List<IWeContact>>(emptyList()) }

            LaunchedEffect(Unit) {
                contactList = withContext(Dispatchers.IO) {
                    runCatching {
                        val friends: List<IWeContact> = WeDatabaseApi.getContacts()
                        val groups: List<IWeContact> = WeDatabaseApi.getGroups()
                        friends + groups
                    }.getOrDefault(emptyList())
                }
            }

            val settingsScroll = rememberScrollState()
            val privateRules = remember { mutableStateListOf<KeywordRule>().also { it.addAll(getPrivateRules()) } }
            val groupRules = remember { mutableStateListOf<KeywordRule>().also { it.addAll(getGroupRules()) } }

            val density = LocalDensity.current
            var parentSize by remember { mutableStateOf<DpSize?>(null) }

            fun manage(title: String, target: MutableList<KeywordRule>) {
                val size = parentSize ?: return
                showSettingsDialog(context) {
                    RulesEditor(title, target, size) { updated ->
                        if (updated != null) {
                            target.clear()
                            target.addAll(updated)
                        }
                        onDismiss()
                    }
                }
            }

            AlertDialogContent(
                modifier = Modifier.onSizeChanged { size ->
                    parentSize = with(density) { DpSize(size.width.toDp(), size.height.toDp()) }
                },
                title = { Text("关键词自动回复设置") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(settingsScroll)
                    ) {
                        Text("全局设置", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                        OutlinedTextField(
                            value = localCooldown.toString(),
                            onValueChange = { v -> v.toIntOrNull()?.let { localCooldown = it.coerceIn(0, 3600) } },
                            label = { Text("冷却时间（秒）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = localDelay.toString(),
                            onValueChange = { v -> v.toIntOrNull()?.let { localDelay = it.coerceIn(0, 600) } },
                            label = { Text("回复延迟（秒）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = localDailyMax.toString(),
                            onValueChange = { v -> localDailyMax = v.filter { it.isDigit() }.take(3) },
                            label = { Text("每日上限（0 为不限）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        ListItem(
                            modifier = Modifier.clickable { localOnlyAt = !localOnlyAt },
                            trailingContent = {
                                Switch(checked = localOnlyAt, onCheckedChange = null)
                            },
                            headlineContent = { Text("群聊仅在 @我 时回复") }
                        )

                        ListItem(
                            modifier = Modifier.clickable { allowOnly = !allowOnly },
                            headlineContent = { Text(if (allowOnly) "白名单模式" else "黑名单模式") },
                            supportingContent = { Text(if (allowOnly) "仅回复选中会话，空名单不回复" else "黑名单内的会话不回复") },
                            trailingContent = { Switch(checked = allowOnly, onCheckedChange = null) }
                        )
                        ListItem(
                            modifier = Modifier.clickable {
                                // 有用户反馈点这里闪退：选择器依赖联系人全量数据 + 标签/分组，
                                // 任何一处抛异常都不该把整个设置页带走。包住并给出可见提示，
                                // 方便用户把错误发回来定位。
                                runCatching {
                                    showComposeDialog(context) {
                                        ContactsSelector(
                                            title = if (allowOnly) "白名单 · 仅回复选中会话" else "黑名单 · 排除选中会话",
                                            contacts = contactList,
                                            initialSelectedWxIds = localExclude,
                                            onDismiss = onDismiss,
                                            onConfirm = { selected ->
                                                localExclude = selected
                                                onDismiss()
                                            }
                                        )
                                    }
                                }.onFailure {
                                    WeLogger.e(TAG, "打开会话名单选择器失败", it)
                                    showToast("打开会话名单失败：" + it.message)
                                }
                            },
                            headlineContent = { Text(if (allowOnly) "会话白名单" else "会话黑名单") },
                            supportingContent = {
                                Text(if (localExclude.isEmpty()) "无" else "${localExclude.size} 个")
                            }
                        )

                        ListItem(
                            modifier = Modifier.clickable { localTimeframe = !localTimeframe },
                            trailingContent = {
                                Switch(checked = localTimeframe, onCheckedChange = null)
                            },
                            headlineContent = { Text("只在指定时段回复") }
                        )

                        if (localTimeframe) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = localStart.toString(),
                                    onValueChange = { v -> v.toIntOrNull()?.let { localStart = it.coerceIn(0, 23) } },
                                    label = { Text("开始（时）") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = localEnd.toString(),
                                    onValueChange = { v -> v.toIntOrNull()?.let { localEnd = it.coerceIn(0, 23) } },
                                    label = { Text("结束（时）") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        ListItem(
                            modifier = Modifier.clickable { localIgnoreSelf = !localIgnoreSelf },
                            trailingContent = {
                                Switch(checked = localIgnoreSelf, onCheckedChange = null)
                            },
                            headlineContent = { Text("忽略自己发送的消息") },
                            supportingContent = { Text("开启后不会回复自己发出的消息") }
                        )

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        // 私聊规则
                        Text("私聊规则", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                        ListItem(
                            modifier = Modifier.clickable { localPrivateEnabled = !localPrivateEnabled },
                            trailingContent = {
                                Switch(checked = localPrivateEnabled, onCheckedChange = null)
                            },
                            headlineContent = { Text("启用私聊自动回复") }
                        )

                        if (localPrivateEnabled) {
                            TextButton({ manage("私聊规则", privateRules) }, modifier = Modifier.fillMaxWidth()) {
                                Text("管理规则（${privateRules.size} 条）")
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        // 群聊规则
                        Text("群聊规则", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                        ListItem(
                            modifier = Modifier.clickable { localGroupEnabled = !localGroupEnabled },
                            trailingContent = {
                                Switch(checked = localGroupEnabled, onCheckedChange = null)
                            },
                            headlineContent = { Text("启用群聊自动回复") }
                        )

                        if (localGroupEnabled) {
                            TextButton({ manage("群聊规则", groupRules) }, modifier = Modifier.fillMaxWidth()) {
                                Text("管理规则（${groupRules.size} 条）")
                            }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("取消") }
                },
                confirmButton = {
                    Button(onClick = {
                        privateEnabled = localPrivateEnabled
                        groupEnabled = localGroupEnabled
                        cooldownSeconds = localCooldown
                        ignoreSelf = localIgnoreSelf
                        replyDelaySeconds = localDelay
                        timeframeEnable = localTimeframe
                        timeframeStart = localStart
                        timeframeEnd = localEnd
                        dailyMax = localDailyMax.toIntOrNull()?.coerceIn(0, 999) ?: 0
                        onlyAtMe = localOnlyAt
                        whitelist = allowOnly
                        excludeWxIds = localExclude
                        privateRulesJson = json.encodeToString(privateRules.toList())
                        groupRulesJson = json.encodeToString(groupRules.toList())
                        showToast("设置已保存")
                        onDismiss()
                    }) { Text("保存") }
                }
            )
        }
    }

    @Composable
    private fun RulesEditor(
        title: String,
        initial: List<KeywordRule>,
        parentSize: DpSize,
        close: (List<KeywordRule>?) -> Unit
    ) {
        val rules = remember { mutableStateListOf<KeywordRule>().apply { addAll(initial) } }
        val list = rememberLazyListState()
        val scope = rememberCoroutineScope()
        var search by remember { mutableStateOf("") }
        var editing by remember { mutableStateOf<Int?>(null) }
        val dialog = com.binext.weavex.ui.utils.LocalShowComposeDialogScope.current?.dialog
        androidx.compose.runtime.DisposableEffect(dialog) {
            dialog?.setOnKeyListener { _, key, event ->
                if (key == android.view.KeyEvent.KEYCODE_BACK && editing != null) {
                    if (event.action == android.view.KeyEvent.ACTION_UP) editing = null
                    true
                } else false
            }
            onDispose { dialog?.setOnKeyListener(null) }
        }
        var deleting by remember { mutableStateOf(false) }
        var keywords by remember { mutableStateOf("") }
        var reply by remember { mutableStateOf("") }
        var mode by remember { mutableStateOf(0) }
        val query = search.trim()
        val hits = rules.indices.filter { n ->
            query.isEmpty() || rules[n].replyText.contains(query, true) ||
                rules[n].keywords.any { it.contains(query, true) }
        }
        fun open(index: Int) {
            val rule = rules.getOrNull(index) ?: KeywordRule()
            keywords = rule.keywords.joinToString("\n")
            reply = rule.replyText
            mode = rule.matchMode
            deleting = false
            editing = index
        }
        fun move(from: Int, to: Int) {
            if (editing != null || query.isNotEmpty() || to !in rules.indices) return
            rules.add(to, rules.removeAt(from))
            val visible = list.layoutInfo.visibleItemsInfo
            if (visible.none { it.index == to && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }) {
                scope.launch { list.animateScrollToItem((to - 1).coerceAtLeast(0)) }
            }
        }
        val adding = editing == rules.size
        LaunchedEffect(editing) {
            val index = editing
            if (index != null) list.scrollToItem(if (adding) 0 else hits.indexOf(index).coerceAtLeast(0))
        }
        LaunchedEffect(query) {
            if (editing == null && hits.isNotEmpty()) list.scrollToItem(0)
        }

        AlertDialogContent(
            // 以父弹窗实际尺寸为上限，键盘弹出时优先压缩可滚动的列表。
            modifier = Modifier.imePadding().sizeIn(
                maxWidth = (parentSize.width - 16.dp).coerceAtLeast(0.dp),
                maxHeight = (parentSize.height - 32.dp).coerceAtLeast(0.dp)
            ),
            fillHeight = true,
            title = { Text("$title · ${rules.size} 条") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (editing == null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(search, { search = it }, modifier = Modifier.weight(1f),
                                label = { Text("搜索关键词或回复") }, singleLine = true,
                                trailingIcon = if (search.isEmpty()) null else {
                                    { TextButton({ search = "" }) { Text("清空") } }
                                })
                            TextButton({ search = ""; open(rules.size) }) { Text("＋ 添加") }
                        }
                        Text(if (query.isEmpty()) "从上到下匹配，只回复第一条命中的规则" else "找到 ${hits.size} 条，清空搜索后可排序",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hits.isEmpty() && !adding) item {
                            Text(if (rules.isEmpty()) "点击添加，设置关键词和回复内容" else "没有匹配的规则")
                        }
                        items(hits.size + if (adding) 1 else 0) { pos ->
                            val n = if (adding && pos == 0) rules.size else hits[if (adding) pos - 1 else pos]
                            val expanded = editing == n
                            Surface(shape = MaterialTheme.shapes.medium,
                                color = if (expanded) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow) {
                                if (expanded) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(if (adding) "添加规则 · 排在末尾" else "编辑第 ${n + 1} 条规则",
                                            style = MaterialTheme.typography.titleSmall)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            MatchMode.entries.forEach { option ->
                                                FilterChip(selected = mode == option.value, onClick = { mode = option.value },
                                                    label = { Text(option.description) })
                                            }
                                        }
                                        OutlinedTextField(keywords, { keywords = it }, label = { Text("关键词（每行一个）") },
                                            minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(reply, { reply = it }, label = { Text("回复内容") },
                                            minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                                        if (!adding) Row {
                                            TextButton({
                                                if (deleting) {
                                                    rules.removeAt(n)
                                                    editing = null
                                                } else deleting = true
                                            }) { Text(if (deleting) "确认删除" else "删除规则", color = MaterialTheme.colorScheme.error) }
                                            if (deleting) TextButton({ deleting = false }) { Text("保留") }
                                        }
                                    }
                                } else {
                                    val rule = rules[n]
                                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f).clickable(enabled = editing == null) { open(n) }.padding(4.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("${n + 1} · " + if (rule.matchMode == 0) "精确匹配" else "包含关键词",
                                                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                                            Text(rule.keywords.joinToString("、"), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.titleSmall)
                                            Text(rule.replyText, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (editing == null && query.isEmpty() && rules.size > 1) {
                                            IconButton({ move(n, n - 1) }, enabled = n > 0) {
                                                Icon(MaterialSymbols.Outlined.Keyboard_arrow_up, "上移第 ${n + 1} 条")
                                            }
                                            IconButton({ move(n, n + 1) }, enabled = n < rules.lastIndex) {
                                                Icon(MaterialSymbols.Outlined.Keyboard_arrow_down, "下移第 ${n + 1} 条")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Text("返回设置后点保存生效", style = MaterialTheme.typography.bodySmall)
                }
            },
            dismissButton = {
                TextButton({ if (editing == null) close(null) else editing = null }) {
                    Text(if (editing == null) "放弃更改" else "取消编辑")
                }
            },
            confirmButton = {
                Button({
                    val n = editing
                    if (n == null) {
                        close(rules.toList())
                    } else {
                        val words = keywords.lines().map { it.trim() }.filter { it.isNotBlank() }.distinct()
                        if (words.isEmpty() || reply.isBlank()) {
                            showToast("请填写关键词和回复")
                            return@Button
                        }
                        val value = KeywordRule(words, reply, mode)
                        if (adding) rules.add(value) else rules[n] = value
                        editing = null
                        search = ""
                        scope.launch { androidx.compose.runtime.withFrameNanos { }; list.scrollToItem(n) }
                    }
                }) { Text(if (editing == null) "完成" else if (adding) "添加规则" else "完成编辑") }
            }
        )
    }
}
