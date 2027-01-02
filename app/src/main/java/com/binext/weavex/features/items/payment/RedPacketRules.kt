package com.binext.weavex.features.items.payment

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.binext.weavex.ui.content.*
import h.Hchat.hooks.items.customnotify.CustomNotificationRuntime
import h.Hchat.hooks.items.payment.core.*
import h.Hchat.hooks.items.payment.core.RedPacketSettings as PacketPreferences
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.miuix.*
import java.util.Locale

@Composable
internal fun RedPacketTemplateListPage(
    listState: LazyListState,
    templates: List<RedPacketRuleTemplate>,
    bindings: List<RedPacketRuleBinding>,
    onManageChats: (String) -> Unit,
    onBack: () -> Unit,
    onOpenTemplate: (Int, RedPacketRuleTemplate) -> Unit,
    onAddTemplate: () -> Unit
) {
    SettingsListPanel(
        title = "个性化规则",
        state = listState,
        hint = "模板单独保存，主页面取消不会撤销",
        actions = {
            SettingsPanelActions(
                primaryText = "新增模板",
                onPrimaryClick = onAddTemplate,
                secondaryText = "返回",
                onSecondaryClick = onBack
            )
        }
    ) {
        item { SettingsSectionTitle(text = "模板") }
        if (templates.isEmpty()) item {
            PacketSection { SettingsHint("暂无模板。新增后可分配适用聊天。") }
        }
        items(templates, key = { it.id }) { template ->
            PacketSection(modifier = Modifier.padding(vertical = 4.dp)) {
                SettingsEntry(
                    title = template.name.ifBlank { "未命名模板" },
                    summary = describeRedPacketTemplate(template) + " · 直接绑定 " + bindings.count { it.templateId == template.id } + " 个聊天",
                    onClick = { onOpenTemplate(templates.indexOf(template), template) }
                )
                SettingsDivider()
                SettingsEntry("管理适用聊天", "查看、添加或移除绑定") { onManageChats(template.id) }
            }
        }
    }
}

internal class PacketChatListState {
    val list = LazyListState()
    val category = mutableStateOf(ConversationRuleCategory.ALL)
    val status = mutableStateOf("all")
    val query = mutableStateOf("")
    val batchMode = mutableStateOf(false)
    val selectedIds = mutableStateOf<Set<String>>(emptySet())
}

@Composable
internal fun RedPacketBindingListPage(
    state: PacketChatListState,
    bindings: List<RedPacketRuleBinding>,
    templates: List<RedPacketRuleTemplate>,
    defaultTemplateId: String,
    globalEnabled: Boolean,
    onBack: () -> Unit,
    onOpenBinding: (List<RedPacketRuleBinding>) -> Unit,
    onAddBinding: () -> Unit,
    filterTemplateId: String? = null
) {
    val context = LocalContext.current
    val listState = state.list
    var category by state.category
    var status by state.status
    var query by state.query
    var batchMode by state.batchMode
    var selectedIds by state.selectedIds
    var contacts by remember { mutableStateOf(emptyList<ContactOption>()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        loadContacts(context, ContactPickerMode.BOTH) { rows, throwable ->
            contacts = rows
            error = throwable?.message.orEmpty()
            loading = false
        }
    }
    RegisterSettingsBackHandler(if (batchMode) ({ batchMode = false; selectedIds = emptySet() }) else null)
    val allRows = remember(contacts, bindings) {
        val existing = bindings.associateBy { it.targetId }
        val rows = contacts.associateBy { it.id }.toMutableMap()
        bindings.forEach { b ->
            if (b.targetId !in rows) rows[b.targetId] = ContactOption(
                b.targetId, b.label.ifBlank { b.targetId },
                h.Hchat.hooks.items.payment.detect.RedPacketParser.isGroupTalker(b.targetId), "", ""
            )
        }
        rows.values.map { contact ->
            contact to (existing[contact.id] ?: RedPacketRuleBinding(
                id = RedPacketRuleConfig.bindingKey(contact.id),
                targetId = contact.id, label = contact.label, enabled = true, templateId = "",
                customRules = false, overrideRule = null
            ))
        }
    }
    val templateMap = remember(templates) { templates.associateBy { it.id } }
    fun stateOf(binding: RedPacketRuleBinding): String = when {
        !binding.enabled -> "off"
        binding.customRules && binding.overrideRule == null -> "invalid"
        binding.customRules -> if (binding.overrideRule?.enabled == true) "custom" else "off"
        binding.templateId.isBlank() -> "default"
        templateMap[binding.templateId] == null -> "invalid"
        templateMap[binding.templateId]?.enabled == false -> "off"
        else -> "custom"
    }
    fun summary(binding: RedPacketRuleBinding): String {
        val name = when {
            binding.customRules -> "原专属规则"
            binding.templateId.isBlank() -> "跟随默认设置"
            else -> templateMap[binding.templateId]?.name ?: "规则已丢失"
        }
        val reason = when {
            !binding.enabled -> "聊天已关闭"
            stateOf(binding) == "invalid" -> "异常 · 禁止领取"
            stateOf(binding) == "off" -> "规则已关闭"
            !globalEnabled -> "总开关关闭"
            stateOf(binding) == "default" && templateMap[defaultTemplateId]?.enabled == false -> "历史默认规则已关闭"
            else -> "按配置领取"
        }
        return "$name · $reason"
    }
    val lower = query.trim().lowercase(Locale.US)
    val scopedRows = allRows.filter { (_, b) -> filterTemplateId == null || b.templateId == filterTemplateId }
    val visible = scopedRows.filter { (contact, b) ->
        (category == ConversationRuleCategory.ALL || (category == ConversationRuleCategory.GROUP && contact.group) ||
            (category == ConversationRuleCategory.FRIEND && !contact.group)) &&
            (status == "all" || stateOf(b) == status) &&
            (contact.matchesSearch(lower) || summary(b).lowercase(Locale.US).contains(lower))
    }
    val selection = scopedRows.map { it.second }.filter { it.targetId in selectedIds }
    val visibleIds = visible.mapTo(hashSetOf()) { it.second.targetId }
    val allSelected = visibleIds.isNotEmpty() && selectedIds.containsAll(visibleIds)
    val title = templateMap[filterTemplateId]?.name ?: "聊天规则管理"
    SettingsListPanel(
        title = title,
        state = listState,
        hint = "聊天规则确认后单独生效",
        actions = {
            if (batchMode) SettingsPanelActions(
                primaryText = "设置规则（${selection.size}）",
                onPrimaryClick = {
                    if (selection.isEmpty()) Toast.makeText(context, "请先选择聊天", Toast.LENGTH_SHORT).show()
                    else onOpenBinding(selection)
                },
                secondaryText = "取消",
                onSecondaryClick = { batchMode = false; selectedIds = emptySet() },
                middleText = if (allSelected) "取消全选" else "全选",
                onMiddleClick = { selectedIds = if (allSelected) selectedIds - visibleIds else selectedIds + visibleIds }
            ) else SettingsPanelActions(
                primaryText = if (filterTemplateId == null) "批量管理" else "添加",
                onPrimaryClick = { if (filterTemplateId == null) batchMode = true else onAddBinding() },
                secondaryText = "返回", onSecondaryClick = onBack,
                middleText = if (filterTemplateId == null) null else "批量管理",
                onMiddleClick = if (filterTemplateId == null) null else ({ batchMode = true })
            )
        }
    ) {
        item {
            PacketSection {
                ConversationRuleCategoryTabs(category, { category = it }, includeOfficial = false)
                SettingsDivider()
                SettingsMenu("规则状态", "${visible.size} / ${scopedRows.size} 个聊天",
                    listOf(PopupChoice("全部", "all"), PopupChoice("跟随默认", "default"),
                        PopupChoice("个性化", "custom"), PopupChoice("已关闭", "off"), PopupChoice("异常", "invalid")),
                    status, { status = it })
                SettingsDivider()
                SettingsInputField("搜索聊天", "昵称、备注、ID 或规则名称", query) { query = it }
            }
        }
        if (loading) item { SettingsHint("正在读取联系人…") }
        if (error.isNotBlank()) item { SettingsHint("联系人读取失败：$error，仍显示已保存的规则") }
        if (!loading && visible.isEmpty()) item { SettingsHint("没有匹配的聊天") }
        items(visible, key = { it.second.targetId }) { (contact, binding) ->
            PacketSection(modifier = Modifier.padding(vertical = 2.dp)) {
                ContactRow(contact.copy(extraSummary = summary(binding)), binding.targetId in selectedIds, batchMode) {
                    if (batchMode) selectedIds = if (binding.targetId in selectedIds) selectedIds - binding.targetId else selectedIds + binding.targetId
                    else onOpenBinding(listOf(binding))
                }
            }
        }
    }
}

@Composable
internal fun RedPacketTemplatePage(
    affected: Int,
    context: Context,
    request: RedPacketTemplateEditorRequest,
    onBack: () -> Unit,
    onSave: (RedPacketRuleTemplate) -> Unit,
    onDelete: () -> Unit
) {
    val sp = remember { HchatStorage.preferences(context, PacketPreferences.PREFS_NAME) }
    var inheritFields by remember(request) { mutableStateOf(request.template.inheritFields) }
    var name by remember(request) { mutableStateOf(request.template.name) }
    var enabled by remember(request) { mutableStateOf(request.template.enabled) }
    var grabMode by remember(request) { mutableStateOf(request.template.grabMode) }
    var delayMode by remember(request) { mutableStateOf(normalizeRedPacketDelayModeForUi(request.template)) }
    var delayMs by remember(request) { mutableStateOf(request.template.delayMs.coerceAtLeast(0L).toString()) }
    var randomMinMs by remember(request) { mutableStateOf(request.template.randomMinMs.coerceAtLeast(0L).toString()) }
    var randomMaxMs by remember(request) { mutableStateOf(request.template.randomMaxMs.coerceAtLeast(0L).toString()) }
    var skipSelf by remember(request) { mutableStateOf(request.template.skipSelf) }
    var keywordMode by remember(request) { mutableStateOf(request.template.keywordMode) }
    var keywords by remember(request) { mutableStateOf(request.template.keywords) }
    var quietEnabled by remember(request) { mutableStateOf(request.template.quietEnabled) }
    var quietStart by remember(request) { mutableStateOf(formatRedPacketSecond(request.template.quietStartSecond)) }
    var quietEnd by remember(request) { mutableStateOf(formatRedPacketSecond(request.template.quietEndSecond)) }
    val initialPrivateReplySteps = remember(request) {
        normalizeRedPacketReplyStepsForUi(
            request.template.replySteps,
            request.template.replyMode,
            request.template.replyText,
            request.template.replyDelayMs,
            request.template.replyRandom
        )
    }
    var privateReplySteps by remember(request) {
        mutableStateOf(initialPrivateReplySteps)
    }
    var groupReplySteps by remember(request) {
        mutableStateOf(
            request.template.groupReplySteps
                ?.map(::normalizeRedPacketReplyStepForUi)
                ?: initialPrivateReplySteps
        )
    }
    var notifySystemEnabled by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifySystemEnabled
            } else {
                sp.getBoolean(PacketPreferences.KEY_NOTIFY_SYSTEM_ENABLE, false)
            }
        )
    }
    var notifyToastEnabled by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifyToastEnabled
            } else {
                sp.getBoolean(PacketPreferences.KEY_NOTIFY_TOAST_ENABLE, false)
            }
        )
    }
    var notifySoundEnabled by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifySoundEnabled
            } else {
                sp.getBoolean(PacketPreferences.KEY_NOTIFY_SOUND_ENABLE, false)
            }
        )
    }
    var notifySoundMode by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifySoundMode
            } else {
                sp.getInt(PacketPreferences.KEY_NOTIFY_SOUND_MODE, PacketPreferences.NOTIFY_SOUND_MODE_SYSTEM)
            }
        )
    }
    var notifyVibrateEnabled by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifyVibrateEnabled
            } else {
                sp.getBoolean(PacketPreferences.KEY_NOTIFY_VIBRATE_ENABLE, false)
            }
        )
    }
    var notifySoundUri by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifySoundUri
            } else {
                sp.getString(PacketPreferences.KEY_NOTIFY_SOUND_URI, "") ?: ""
            }
        )
    }
    var notifyText by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifyText
            } else {
                sp.getString(PacketPreferences.KEY_NOTIFY_TEXT, "抢到红包 {amount} 元") ?: "抢到红包 {amount} 元"
            }
        )
    }
    var notifyToastText by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifyToastText
            } else {
                sp.getString(
                    PacketPreferences.KEY_NOTIFY_TOAST_TEXT,
                    sp.getString(PacketPreferences.KEY_NOTIFY_TEXT, "抢到红包 {amount} 元") ?: "抢到红包 {amount} 元"
                ) ?: "抢到红包 {amount} 元"
            }
        )
    }
    var notifyFailedSystemEnabled by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifyFailedSystemEnabled
            } else {
                sp.getBoolean(PacketPreferences.KEY_NOTIFY_FAILED_SYSTEM_ENABLE, false)
            }
        )
    }
    var notifyFailedToastEnabled by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifyFailedToastEnabled
            } else {
                sp.getBoolean(PacketPreferences.KEY_NOTIFY_FAILED_TOAST_ENABLE, false)
            }
        )
    }
    var notifyFailedText by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifyFailedText
            } else {
                sp.getString(PacketPreferences.KEY_NOTIFY_FAILED_TEXT, "未抢到红包") ?: "未抢到红包"
            }
        )
    }
    var notifyFailedToastText by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.notifyFailedToastText
            } else {
                sp.getString(
                    PacketPreferences.KEY_NOTIFY_FAILED_TOAST_TEXT,
                    sp.getString(PacketPreferences.KEY_NOTIFY_FAILED_TEXT, "未抢到红包") ?: "未抢到红包"
                ) ?: "未抢到红包"
            }
        )
    }
    var announceEnabled by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.announceEnabled
            } else {
                sp.getBoolean(PacketPreferences.KEY_ANNOUNCE_ENABLE, false)
            }
        )
    }
    var announceText by remember(request) {
        mutableStateOf(
            if (request.template.notificationConfigured) {
                request.template.announceText
            } else {
                sp.getString(PacketPreferences.KEY_ANNOUNCE_TEXT, "抢到红包 {amount} 元") ?: "抢到红包 {amount} 元"
            }
        )
    }
    var editingReplyStepsForGroup by remember(request) { mutableStateOf<Boolean?>(null) }
    val multipleMessages = listOf(notifySystemEnabled, notifyToastEnabled, announceEnabled,
        notifyFailedSystemEnabled, notifyFailedToastEnabled).count { it } > 1
    var confirmDelete by remember(request) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    RegisterSettingsBackHandler(if (editingReplyStepsForGroup != null) ({ editingReplyStepsForGroup = null }) else null)
    key(editingReplyStepsForGroup) {
        val group = editingReplyStepsForGroup
        if (group != null) {
            RedPacketReplyStepsPage(
                context = context,
                title = if (group) "群红包回复" else "私聊红包回复",
                initialSteps = if (group) groupReplySteps else privateReplySteps,
                onBack = { editingReplyStepsForGroup = null },
                onSave = { steps ->
                    if (group) groupReplySteps = steps else privateReplySteps = steps
                    editingReplyStepsForGroup = null
                    Toast.makeText(context, "回复步骤已更新", Toast.LENGTH_SHORT).show()
                }
            )
        } else SettingsListPanel(
            title = if (request.editingDefault) "默认抢包设置" else name.ifBlank { "红包规则" },
            state = listState,
            hint = "规则单独保存，返回放弃本页修改",
            actions = {
                SettingsPanelActions(
                    primaryText = "保存",
                    onPrimaryClick = saveRule@{
                        val min = randomMinMs.toLongOrNull()
                        val max = randomMaxMs.toLongOrNull()
                        val valid = when (delayMode) {
                            RedPacketRuleConfig.DELAY_CUSTOM -> delayMs.toLongOrNull()?.let { it in 0L..600000L } == true
                            RedPacketRuleConfig.DELAY_RANDOM -> min != null && max != null && min in 0L..600000L && max in min..600000L
                            else -> true
                        }
                        if ((request.editingDefault || "delay" !in inheritFields) && !valid) {
                            Toast.makeText(context, "延迟应为 0 至 600000 ms，最大值不能小于最小值", Toast.LENGTH_LONG).show()
                            return@saveRule
                        }
                        val customDelay = if (delayMode == RedPacketRuleConfig.DELAY_CUSTOM) {
                            delayMs.toLongOrNull()?.coerceIn(0L, 600000L) ?: 0L
                        } else {
                            0L
                        }
                        val minDelay = randomMinMs.toLongOrNull()?.coerceIn(0L, 600000L) ?: 0L
                        val maxDelay = randomMaxMs.toLongOrNull()?.coerceIn(minDelay, 600000L) ?: minDelay
                        val cleanPrivateReplySteps = cleanRedPacketReplySteps(privateReplySteps)
                        val cleanGroupReplySteps = cleanRedPacketReplySteps(groupReplySteps)
                        val firstReply = cleanPrivateReplySteps.firstOrNull()
                        onSave(
                            RedPacketRuleTemplate(
                                id = request.template.id,
                                name = name.trim().ifBlank { "模板 ${request.index + 1}" },
                                enabled = enabled,
                                grabMode = grabMode,
                                delayMode = delayMode,
                                delayMs = customDelay,
                                randomMinMs = minDelay,
                                randomMaxMs = maxDelay,
                                skipSelf = skipSelf,
                                listMode = request.template.listMode,
                                whitelist = request.template.whitelist,
                                blacklist = request.template.blacklist,
                                keywordMode = keywordMode,
                                keywords = if (keywordMode == 0) "" else keywords.trim(),
                                quietEnabled = quietEnabled,
                                quietStartSecond = parseRedPacketSecond(quietStart, request.template.quietStartSecond),
                                quietEndSecond = parseRedPacketSecond(quietEnd, request.template.quietEndSecond),
                                replyMode = firstReply?.mode ?: RedPacketRuleConfig.REPLY_OFF,
                                replyText = firstReply?.content.orEmpty(),
                                replyDelayMs = firstReply?.delayMs ?: 0L,
                                replyRandom = firstReply?.random ?: false,
                                replySteps = cleanPrivateReplySteps,
                                groupReplySteps = cleanGroupReplySteps,
                                notificationConfigured = true,
                                notifySystemEnabled = notifySystemEnabled,
                                notifyToastEnabled = notifyToastEnabled,
                                notifySoundEnabled = notifySoundEnabled,
                                notifySoundMode = notifySoundMode,
                                notifyVibrateEnabled = notifyVibrateEnabled,
                                notifySoundUri = notifySoundUri.trim(),
                                notifyText = notifyText,
                                notifyToastText = notifyToastText,
                                notifyFailedSystemEnabled = notifyFailedSystemEnabled,
                                notifyFailedToastEnabled = notifyFailedToastEnabled,
                                notifyFailedText = notifyFailedText,
                                notifyFailedToastText = notifyFailedToastText,
                                announceEnabled = announceEnabled,
                                announceText = announceText,
                                inheritFields = inheritFields
                            )
                        )
                    },
                    secondaryText = "返回",
                    onSecondaryClick = onBack,
                    middleText = if (request.canDelete) "删除" else null,
                    onMiddleClick = if (request.canDelete) ({ confirmDelete = true }) else null
                )
            }
        ) {
            item { SettingsSectionTitle(text = "模板") }
            item {
                PacketSection {
                    if (!request.editingDefault) SettingsInputField("规则名称", "例如：慢抢红包群、只抢口令红包", name) { name = it }
                    SettingsDivider()
                    SettingsSwitch(
                        checked = enabled,
                        title = if (request.editingDefault) "启用默认策略" else "启用规则",
                        summary = "关闭后使用该模板的聊天不会自动抢",
                        onCheckedChange = { enabled = it }
                    )
                }
            }
            item { SettingsSectionTitle(text = "抢包") }
            item {
                PacketSection {
                    SettingsSwitch(
                        checked = "grab" in inheritFields,
                        title = "跟随默认设置",
                        summary = "开启时使用当前聊天默认策略；关闭后自定义",
                        onCheckedChange = { inheritFields = if (it) inheritFields + "grab" else inheritFields - "grab" }
                    )
                }
            }
            if ("grab" !in inheritFields) {
            item {
                PacketSection {
                    PacketChoice(
                        title = "抢包模式",
                        summary = if (grabMode == 1) "静默抢包" else "打开红包页面",
                        options = optionItems("打开红包页面" to 0, "静默抢包" to 1),
                        currentValue = grabMode,
                        onValueChanged = { grabMode = it }
                    )
                    SettingsDivider()
                    SettingsSwitch(
                        checked = skipSelf,
                        title = "跳过自己的红包",
                        summary = "自己发出的红包不会抢",
                        onCheckedChange = { skipSelf = it }
                    )
                }
            }
            }
            item { SettingsSectionTitle(text = "延迟") }
            item {
                PacketSection {
                    SettingsSwitch(
                        checked = "delay" in inheritFields,
                        title = "跟随默认设置",
                        summary = "开启时使用当前聊天默认策略；关闭后自定义",
                        onCheckedChange = { inheritFields = if (it) inheritFields + "delay" else inheritFields - "delay" }
                    )
                }
            }
            if ("delay" !in inheritFields) {
            item {
                PacketSection {
                    PacketChoice(
                        title = "抢包延迟",
                        summary = redPacketDelayModeLabel(delayMode),
                        options = redPacketDelayModeOptions(includeRandom = true),
                        currentValue = delayMode,
                        onValueChanged = { delayMode = it }
                    )
                    if (delayMode == RedPacketRuleConfig.DELAY_CUSTOM) {
                        SettingsDivider()
                        SettingsNumber("自定义延迟", "单位 ms，0 表示不延迟", delayMs) { delayMs = it }
                    } else if (delayMode == RedPacketRuleConfig.DELAY_RANDOM) {
                        SettingsDivider()
                        SettingsNumber("最小延迟", "单位 ms", randomMinMs) { randomMinMs = it }
                        SettingsDivider()
                        SettingsNumber("最大延迟", "单位 ms，不能小于最小延迟", randomMaxMs) { randomMaxMs = it }
                    }
                }
            }
            }
            item { SettingsSectionTitle(text = "过滤") }
            item {
                PacketSection {
                    SettingsSwitch(
                        checked = "filter" in inheritFields,
                        title = "跟随默认设置",
                        summary = "开启时使用当前聊天默认策略；关闭后自定义",
                        onCheckedChange = { inheritFields = if (it) inheritFields + "filter" else inheritFields - "filter" }
                    )
                }
            }
            if ("filter" !in inheritFields) {
            item {
                PacketSection {
                    PacketChoice(
                        title = "关键词过滤",
                        summary = when (keywordMode) {
                            1 -> "只抢含关键词"
                            2 -> "屏蔽含关键词"
                            else -> "不限关键词"
                        },
                        options = optionItems("不限关键词" to 0, "只抢含关键词" to 1, "屏蔽含关键词" to 2),
                        currentValue = keywordMode,
                        onValueChanged = {
                            if (it == 0) keywords = ""
                            keywordMode = it
                        }
                    )
                    if (keywordMode != 0) {
                        SettingsDivider()
                        SettingsInputField(
                            title = "关键词",
                            summary = "多个用 |、逗号或换行分隔",
                            value = keywords,
                            minLines = 2,
                            onValueChange = { keywords = it }
                        )
                    }
                    SettingsDivider()
                    SettingsSwitch(
                        checked = quietEnabled,
                        title = "禁抢时段",
                        summary = "在指定时间段内不抢红包",
                        onCheckedChange = { quietEnabled = it }
                    )
                    if (quietEnabled) {
                        SettingsDivider()
                        TimeOfDayPickerRow("开始时间", quietStart) { quietStart = it }
                        SettingsDivider()
                        TimeOfDayPickerRow("结束时间", quietEnd) { quietEnd = it }
                    }
                }
            }
            }
            item { SettingsSectionTitle(text = "抢后回复") }
            item {
                PacketSection {
                    SettingsSwitch(
                        checked = "reply" in inheritFields,
                        title = "跟随默认设置",
                        summary = "开启时使用当前聊天默认策略；关闭后自定义",
                        onCheckedChange = { inheritFields = if (it) inheritFields + "reply" else inheritFields - "reply" }
                    )
                }
            }
            if ("reply" !in inheritFields) {
            item {
                PacketSection {
                    SettingsEntry(
                        title = "私聊红包回复",
                        summary = describeRedPacketReplySteps(privateReplySteps),
                        onClick = { editingReplyStepsForGroup = false }
                    )
                    SettingsDivider()
                    SettingsEntry(
                        title = "群红包回复",
                        summary = describeRedPacketReplySteps(groupReplySteps),
                        onClick = { editingReplyStepsForGroup = true }
                    )
                }
            }
            }
            item { SettingsSectionTitle(text = "通知提醒") }
            item {
                PacketSection {
                    SettingsSwitch(
                        checked = "notify" in inheritFields,
                        title = "跟随默认设置",
                        summary = "开启时使用当前聊天默认策略；关闭后自定义",
                        onCheckedChange = { inheritFields = if (it) inheritFields + "notify" else inheritFields - "notify" }
                    )
                }
            }
            if ("notify" !in inheritFields) {
            item {
                PacketSection {
                    SettingsSwitch(
                        checked = notifySystemEnabled,
                        title = "通知栏提醒",
                        summary = "抢到红包时提醒",
                        onCheckedChange = { notifySystemEnabled = it }
                    )
                    if (notifySystemEnabled) {
                        SettingsDivider()
                        SettingsVariableField(
                            title = "通知栏文案",
                            summary = "支持下方变量",
                            value = notifyText,
                            variables = redPacketTemplateVariables,
                            multipleFields = multipleMessages,
                            onValueChange = { notifyText = it }
                        )
                    }
                    SettingsDivider()
                    SettingsSwitch(
                        checked = notifyToastEnabled,
                        title = "浮窗提醒",
                        summary = "抢到红包时短暂提示",
                        onCheckedChange = { notifyToastEnabled = it }
                    )
                    if (notifyToastEnabled) {
                        SettingsDivider()
                        SettingsVariableField(
                            title = "浮窗文案",
                            summary = "支持下方变量",
                            value = notifyToastText,
                            variables = redPacketTemplateVariables,
                            multipleFields = multipleMessages,
                            onValueChange = { notifyToastText = it }
                        )
                    }
                    SettingsDivider()
                    SettingsSwitch(
                        checked = notifySoundEnabled,
                        title = "通知铃声",
                        summary = "开启后播放通知铃声",
                        onCheckedChange = { notifySoundEnabled = it }
                    )
                    if (notifySoundEnabled) {
                        SettingsDivider()
                        PacketChoice(
                            title = "铃声模式",
                            summary = if (notifySoundMode == PacketPreferences.NOTIFY_SOUND_MODE_CUSTOM) "从文件选择铃声" else "选择系统铃声",
                            options = optionItems(
                                "选择系统铃声" to PacketPreferences.NOTIFY_SOUND_MODE_SYSTEM,
                                "从文件选择铃声" to PacketPreferences.NOTIFY_SOUND_MODE_CUSTOM
                            ),
                            currentValue = notifySoundMode,
                            onValueChanged = {
                                notifySoundMode = it
                                notifySoundUri = ""
                            }
                        )
                        SettingsDivider()
                        SettingsEntry("选择铃声", ringtoneDisplayName(context, notifySoundUri, notifySoundMode)) {
                            val activity = context as? Activity
                            if (activity == null) {
                                Toast.makeText(context, "当前页面无法打开铃声选择器", Toast.LENGTH_SHORT).show()
                            } else {
                                val onPicked: (String) -> Unit = { uri ->
                                    if (uri.isNotBlank()) {
                                        notifySoundUri = if (notifySoundMode == PacketPreferences.NOTIFY_SOUND_MODE_CUSTOM) {
                                            CustomNotificationRuntime.freezeRingtoneUri(context, uri)
                                        } else {
                                            uri
                                        }
                                    }
                                }
                                if (notifySoundMode == PacketPreferences.NOTIFY_SOUND_MODE_CUSTOM) {
                                    RingtonePickerBridge.launchFile(activity, onPicked)
                                } else {
                                    RingtonePickerBridge.launchSystem(activity, notifySoundUri, onPicked)
                                }
                            }
                        }
                    }
                    SettingsDivider()
                    SettingsSwitch(
                        checked = notifyVibrateEnabled,
                        title = "通知震动",
                        summary = "开启后触发通知震动",
                        onCheckedChange = { notifyVibrateEnabled = it }
                    )
                    SettingsDivider()
                    SettingsSwitch(
                        checked = announceEnabled,
                        title = "抢到红包播报",
                        summary = "抢到后用系统语音播报",
                        onCheckedChange = { announceEnabled = it }
                    )
                    if (announceEnabled) {
                        SettingsDivider()
                        SettingsVariableField(
                            title = "播报文案",
                            summary = "支持下方变量",
                            value = announceText,
                            variables = redPacketTemplateVariables,
                            multipleFields = multipleMessages,
                            onValueChange = { announceText = it }
                        )
                    }
                    SettingsDivider()
                    SettingsSwitch(
                        checked = notifyFailedSystemEnabled,
                        title = "未抢到提醒",
                        summary = "未抢到红包时通知",
                        onCheckedChange = { notifyFailedSystemEnabled = it }
                    )
                    if (notifyFailedSystemEnabled) {
                        SettingsDivider()
                        SettingsVariableField(
                            title = "未抢到通知栏文案",
                            summary = "支持下方变量",
                            value = notifyFailedText,
                            variables = redPacketTemplateVariables,
                            multipleFields = multipleMessages,
                            onValueChange = { notifyFailedText = it }
                        )
                    }
                    SettingsDivider()
                    SettingsSwitch(
                        checked = notifyFailedToastEnabled,
                        title = "未抢到浮窗",
                        summary = "未抢到红包时短暂提示",
                        onCheckedChange = { notifyFailedToastEnabled = it }
                    )
                    if (notifyFailedToastEnabled) {
                        SettingsDivider()
                        SettingsVariableField(
                            title = "未抢到浮窗文案",
                            summary = "支持下方变量",
                            value = notifyFailedToastText,
                            variables = redPacketTemplateVariables,
                            multipleFields = multipleMessages,
                            onValueChange = { notifyFailedToastText = it }
                        )
                    }
                }
            }
            }
        }
    }
    if (confirmDelete) {
        WcxRuleConfirmDialog(
            title = "删除规则",
            message = "删除将解除 $affected 个聊天的绑定。启用的聊天会恢复默认规则，已关闭的聊天仍保持关闭。",
            confirmText = "确认删除",
            onDismiss = { confirmDelete = false },
            onConfirm = { confirmDelete = false; onDelete() },
            destructive = true
        )
    }
}

@Composable
internal fun RedPacketBindingPage(
    context: Context,
    request: RedPacketBindingEditorRequest,
    templates: List<RedPacketRuleTemplate>,
    onBack: () -> Unit,
    onSave: (RedPacketRuleBinding) -> Unit
) {
    val batch = request.batch.size > 1
    val initial = when {
        batch -> null // 混合选择必须明确指定操作，不能使用第一条聊天的状态。
        !request.binding.enabled -> "off"
        request.binding.customRules -> "legacy"
        request.binding.templateId.isBlank() -> "default"
        else -> "template:" + request.binding.templateId
    }
    var choice by remember(request) { mutableStateOf(initial) }
    var confirm by remember(request) { mutableStateOf(false) }
    fun submit() {
        val value = choice ?: return
        val chosenId = value.removePrefix("template:")
        onSave(request.binding.copy(
            enabled = value != "off",
            templateId = if (value.startsWith("template:")) chosenId else if (value == "legacy" || value == "off") request.binding.templateId else "",
            customRules = value == "legacy" || (value == "off" && request.binding.customRules),
            overrideRule = if (value == "legacy" || value == "off") request.binding.overrideRule else null
        ))
    }
    val listState = rememberLazyListState()
    val isBatch = request.batch.size > 1
    val targetTitle = request.binding.label.ifBlank { request.binding.targetId }
    val pageTitle = if (isBatch) "批量添加（" + request.batch.size + " 个聊天）" else targetTitle

    SettingsListPanel(
        title = pageTitle,
        state = listState,
        hint = "确认后单独生效，主页面取消不会撤销",
        actions = {
            SettingsPanelActions(
                primaryText = if (isBatch) "保存并应用" else "保存聊天",
                onPrimaryClick = {
                    val selected = choice
                    when {
                        selected == null -> Toast.makeText(context, "请选择要应用的规则", Toast.LENGTH_SHORT).show()
                        selected.startsWith("template:") && templates.none { it.id == selected.removePrefix("template:") } ->
                            Toast.makeText(context, "原规则已失效，请重新选择", Toast.LENGTH_SHORT).show()
                        else -> confirm = true
                    }
                },
                secondaryText = "返回",
                onSecondaryClick = onBack
            )
        }
    ) {
        item { SettingsSectionTitle(text = if (isBatch) "聊天（" + request.batch.size + " 个）" else "聊天") }
        item {
            PacketSection {
                if (isBatch) {
                    request.batch.take(4).forEachIndexed { i, item ->
                        if (i > 0) SettingsDivider()
                        InfoRow("名称", item.label.ifBlank { item.targetId })
                    }
                    if (request.batch.size > 4) {
                        SettingsDivider()
                        InfoRow("其他", "还有 " + (request.batch.size - 4) + " 个聊天")
                    }
                } else {
                    InfoRow("名称", targetTitle)
                    SettingsDivider()
                    InfoRow("ID", request.binding.targetId)
                }
            }
        }
        item { SettingsSectionTitle(text = "生效规则") }
        item {
            PacketSection {
                OptionChoiceRow(
                    item = OptionItem("跟随默认设置", -1, "移除独立绑定，按私聊或群聊默认策略执行"),
                    selected = choice == "default",
                    onClick = { choice = "default" }
                )
                SettingsDivider()
                OptionChoiceRow(
                    item = OptionItem("禁止抢红包", -2, "明确关闭所选聊天，不影响其他聊天"),
                    selected = choice == "off",
                    onClick = { choice = "off" }
                )
                if (!isBatch && request.binding.customRules) {
                    SettingsDivider()
                    OptionChoiceRow(OptionItem("保留原专属设置", -3), choice == "legacy") { choice = "legacy" }
                }
                templates.forEachIndexed { index, template ->
                    SettingsDivider()
                    OptionChoiceRow(
                        item = OptionItem(template.name.ifBlank { "规则 ${index + 1}" }, index,
                            if (template.enabled) describeRedPacketTemplate(template) else "规则已停用 · 不会领取"),
                        selected = choice == "template:" + template.id,
                        onClick = { choice = "template:" + template.id }
                    )
                }
            }
        }
    }
    if (confirm) {
        WcxRuleConfirmDialog(
            title = "确认应用规则",
            message = if (choice == "default") "将恢复 ${request.batch.size.coerceAtLeast(1)} 个聊天的默认规则，原来关闭的聊天也可能重新领取红包。"
                else "将更改 ${request.batch.size.coerceAtLeast(1)} 个聊天的规则，请确认。",
            confirmText = "确认应用",
            onDismiss = { confirm = false },
            onConfirm = { confirm = false; submit() }
        )
    }
}
