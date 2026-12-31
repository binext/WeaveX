package com.binext.weavex.features.items.chat

import android.annotation.SuppressLint
import android.content.ContentValues
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.binext.weavex.ui.content.DefaultColumn
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showComposeDialog
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.strings.isGroupChatWxId
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Delete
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

            var privateEditing by remember { mutableStateOf<Int?>(null) }
            var groupEditing by remember { mutableStateOf<Int?>(null) }
            val privateRules = remember { mutableStateListOf<KeywordRule>().also { it.addAll(getPrivateRules()) } }
            val groupRules = remember { mutableStateListOf<KeywordRule>().also { it.addAll(getGroupRules()) } }

            AlertDialogContent(
                title = { Text("关键词自动回复设置") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState())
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
                            modifier = Modifier.clickable { privateEditing = null; localPrivateEnabled = !localPrivateEnabled },
                            trailingContent = {
                                Switch(checked = localPrivateEnabled, onCheckedChange = null)
                            },
                            headlineContent = { Text("启用私聊自动回复") }
                        )

                        if (localPrivateEnabled) {
                            RulesEditor(privateRules, privateEditing) { privateEditing = it }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        // 群聊规则
                        Text("群聊规则", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                        ListItem(
                            modifier = Modifier.clickable { groupEditing = null; localGroupEnabled = !localGroupEnabled },
                            trailingContent = {
                                Switch(checked = localGroupEnabled, onCheckedChange = null)
                            },
                            headlineContent = { Text("启用群聊自动回复") }
                        )

                        if (localGroupEnabled) {
                            RulesEditor(groupRules, groupEditing) { groupEditing = it }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("取消") }
                },
                confirmButton = {
                    Button(onClick = {
                        if ((localPrivateEnabled && privateEditing != null) || (localGroupEnabled && groupEditing != null)) {
                            showToast("请先完成编辑或返回规则列表")
                            return@Button
                        }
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

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun RulesEditor(rules: MutableList<KeywordRule>, editing: Int?, edit: (Int?) -> Unit) {
        var keywords by remember { mutableStateOf("") }
        var reply by remember { mutableStateOf("") }
        var mode by remember { mutableStateOf(0) }
        var search by remember { mutableStateOf("") }
        fun open(index: Int) {
            val rule = rules.getOrNull(index) ?: KeywordRule()
            keywords = rule.keywords.joinToString("\n")
            reply = rule.replyText
            mode = rule.matchMode
            edit(index)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val index = editing
            if (index == null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("共 ${rules.size} 条 · 按顺序匹配", style = MaterialTheme.typography.bodySmall)
                    TextButton({ open(rules.size) }) { Text("＋ 添加规则") }
                }
                if (rules.size > 4) {
                    OutlinedTextField(value = search, onValueChange = { search = it },
                        label = { Text("搜索关键词或回复") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                val hits = rules.indices.filter { n ->
                    rules.size <= 4 || search.isBlank() || rules[n].replyText.contains(search, true) ||
                        rules[n].keywords.any { it.contains(search, true) }
                }
                if (hits.isEmpty()) Text(if (rules.isEmpty()) "添加第一条关键词和回复" else "没有匹配的规则")
                if (hits.isNotEmpty()) androidx.compose.foundation.lazy.LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(hits.size) { pos ->
                        val n = hits[pos]
                        val rule = rules[n]
                        androidx.compose.material3.Surface(shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(Modifier.fillMaxWidth().clickable { open(n) }.padding(12.dp)) {
                                Text("${n + 1} · " + rule.keywords.joinToString("、"), maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleSmall)
                                Text(rule.replyText, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            } else {
                Text(if (index == rules.size) "新规则" else "编辑规则 ${index + 1}")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MatchMode.entries.forEach { option ->
                        FilterChip(selected = mode == option.value, onClick = { mode = option.value },
                            label = { Text(option.description) })
                    }
                }
                OutlinedTextField(value = keywords, onValueChange = { keywords = it },
                    label = { Text("关键词（每行一个）") }, maxLines = 5, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = reply, onValueChange = { reply = it },
                    label = { Text("回复文本") }, maxLines = 5, modifier = Modifier.fillMaxWidth())
                if (index < rules.size) Row {
                    if (index > 0) TextButton({
                        rules.add(index - 1, rules.removeAt(index))
                        edit(index - 1)
                    }) { Text("上移") }
                    if (index < rules.lastIndex) TextButton({
                        rules.add(index + 1, rules.removeAt(index))
                        edit(index + 1)
                    }) { Text("下移") }
                    TextButton({ rules.removeAt(index); edit(null) }) { Text("删除") }
                }
                Row {
                    TextButton({ edit(null) }) { Text("返回") }
                    TextButton({
                        val words = keywords.lines().map { it.trim() }.filter { it.isNotBlank() }.distinct()
                        if (words.isEmpty() || reply.isBlank()) {
                            showToast("请填写关键词和回复")
                        } else {
                            val value = KeywordRule(words, reply, mode)
                            if (index == rules.size) rules.add(value) else rules[index] = value
                            edit(null)
                            search = ""
                        }
                    }) { Text("完成编辑") }
                }
                Text("完成编辑后，点下方保存使设置生效", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
