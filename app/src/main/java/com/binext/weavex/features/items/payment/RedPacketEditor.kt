package com.binext.weavex.features.items.payment

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import com.binext.weavex.preferences.observePreferences
import com.binext.weavex.ui.content.*
import h.Hchat.hooks.items.customnotify.CustomNotificationRuntime
import h.Hchat.hooks.items.payment.core.*
import h.Hchat.hooks.items.payment.core.RedPacketSettings as PacketPreferences
import h.Hchat.ui.miuix.*

private sealed class RedPacketRoute {
    object Main : RedPacketRoute()
    object TemplateManager : RedPacketRoute()
    object ListManager : RedPacketRoute()
    object ReplySteps : RedPacketRoute()
    data class TemplateEditor(val request: RedPacketTemplateEditorRequest) : RedPacketRoute()
    data class BindingEditor(val request: RedPacketBindingEditorRequest) : RedPacketRoute()
    data class ContactPicker(val request: ContactPickerRequest) : RedPacketRoute()
    data class RuleContactPicker(val request: MessageBlockContactPickerRequest) : RedPacketRoute()
}

private enum class PacketDetail(val title: String, val hint: String) {
    Filters("过滤与限制", "返回放弃本页修改，完成后需在主页面保存"),
    Replies("领取后回复", "随机祝福语立即生效，其他修改需完成后在主页面保存"),
    Notifications("通知与播报", "铃声选择、震动立即生效，其他修改需完成后在主页面保存"),
    Other("其他高级设置", "此页开关立即生效，取消主页面不会撤销"),
}

internal fun showRedPacketSettings(context: Context) {
    showRuleSettings(context) { close -> RedPacketEditor(context, close) }
}

@Composable
private fun ScopedDelayRows(title: String, draft: ScopedDelayDraft, update: (ScopedDelayDraft) -> Unit) {
    PacketChoice(
        title = title,
        summary = when (if (draft.mode == -1) draft.inheritedMode else draft.mode) {
            RedPacketRuleConfig.DELAY_RANDOM -> "${draft.min}～${draft.max} ms"
            RedPacketRuleConfig.DELAY_CUSTOM -> "${draft.fixed} ms"
            else -> "无额外延迟"
        },
        options = listOf(OptionItem("保留当前默认值", -1)) + redPacketDelayModeOptions(true),
        currentValue = draft.mode,
        onValueChanged = { update(draft.copy(mode = it)) }
    )
    if (draft.mode == RedPacketRuleConfig.DELAY_CUSTOM) {
        SettingsDivider()
        SettingsNumber("固定延迟", "单位 ms", draft.fixed) { update(draft.copy(fixed = it)) }
    } else if (draft.mode == RedPacketRuleConfig.DELAY_RANDOM) {
        SettingsDivider()
        SettingsNumber("最小延迟", "单位 ms", draft.min) { update(draft.copy(min = it)) }
        SettingsDivider()
        SettingsNumber("最大延迟", "单位 ms，不小于最小值", draft.max) { update(draft.copy(max = it)) }
    }
}

@Composable
private fun RedPacketEditor(
    context: Context,
    onBack: () -> Unit
) {
    val sp = remember(context) { RedPacketSwitch.preferences(context) }
    val engineEnabled = observePreferences(sp, RedPacketSwitch::enabled)
    var templateSource by remember(sp) {
        mutableStateOf(sp.getString(RedPacketRuleConfig.KEY_TEMPLATES, "").orEmpty())
    }
    var templates by remember(sp) { mutableStateOf(RedPacketRuleConfig.parseTemplates(templateSource)) }
    var bindings by remember(sp) {
        mutableStateOf(RedPacketRuleConfig.parseBindings(sp.getString(RedPacketRuleConfig.KEY_BINDINGS, "").orEmpty()))
    }
    var defaultTemplateId by remember(sp) {
        mutableStateOf(sp.getString(RedPacketRuleConfig.KEY_DEFAULT_TEMPLATE_ID, "").orEmpty())
    }
    var draft by remember { mutableStateOf(RedPacketDraft.read(sp)) }
    var notifySoundUri by remember { mutableStateOf(sp.getString(PacketPreferences.KEY_NOTIFY_SOUND_URI, "") ?: "") }
    var notifySoundMode by remember {
        mutableStateOf(sp.getInt(
            PacketPreferences.KEY_NOTIFY_SOUND_MODE,
            PacketPreferences.NOTIFY_SOUND_MODE_SYSTEM
        ))
    }
    val compatibilityTemplate = templates.firstOrNull { it.id == defaultTemplateId }
    val effectiveDefault = h.Hchat.hooks.items.payment.core.RedPacketRuleResolver.defaultRule(
        PacketPreferences(context.classLoader, context), templates
    )
    val delayFallback = ScopedDelayDraft(-1, effectiveDefault.delayMs.toString(), effectiveDefault.randomMinMs.toString(), effectiveDefault.randomMaxMs.toString(), effectiveDefault.delayMode)
    var privateDelay by remember { mutableStateOf(scopedDelayDraft(sp.getString(RedPacketDefaultDelay.PRIVATE_KEY, "").orEmpty(), delayFallback)) }
    var groupDelay by remember { mutableStateOf(scopedDelayDraft(sp.getString(RedPacketDefaultDelay.GROUP_KEY, "").orEmpty(), delayFallback)) }
    val store = remember(sp) { RedPacketDraftStore(sp, draft.values(privateDelay, groupDelay)) }
    var picker by remember { mutableStateOf<ContactPickerRequest?>(null) }
    var bindingPicker by remember { mutableStateOf<MessageBlockContactPickerRequest?>(null) }
    var templateEditor by remember { mutableStateOf<RedPacketTemplateEditorRequest?>(null) }
    var bindingEditor by remember { mutableStateOf<RedPacketBindingEditorRequest?>(null) }
    var showTemplateManager by remember { mutableStateOf(false) }
    var showListManager by remember { mutableStateOf(false) }
    var editingReplyStepsForGroup by remember { mutableStateOf<Boolean?>(null) }
    var detail by remember { mutableStateOf<PacketDetail?>(null) }
    var checkpoint by remember { mutableStateOf<RedPacketDraft?>(null) }
    fun openDetail(next: PacketDetail) {
        checkpoint = draft
        detail = next
    }
    fun closeAdvanced(keep: Boolean = false) {
        if (!keep) checkpoint?.let { draft = it }
        checkpoint = null
        detail = null
    }
    var managedTemplateId by remember { mutableStateOf<String?>(null) }
    val detailListStates = remember { mutableMapOf<PacketDetail?, LazyListState>() }
    val templateList = rememberLazyListState()
    val chatList = remember(managedTemplateId) { PacketChatListState() }
    fun persistRules(
        nextTemplates: List<RedPacketRuleTemplate> = templates,
        nextBindings: List<RedPacketRuleBinding> = bindings,
        nextDefaultTemplateId: String = defaultTemplateId,
        deletedTemplateId: String? = null,
        selectedIds: Set<String> = emptySet(),
    ): Boolean {
        return synchronized(RedPacketRuleConfig.RULE_WRITE_LOCK) {
            val before = bindings.associateBy { it.targetId }
            val after = nextBindings.associateBy { it.targetId }
            val changed = (before.keys + after.keys).filter { before[it] != after[it] }
            val latest = RedPacketRuleConfig.parseBindings(sp.getString(RedPacketRuleConfig.KEY_BINDINGS, "").orEmpty())
                .associateByTo(linkedMapOf()) { it.targetId }
            // 只允许合并未选中的聊天变化。新群保护或其他入口修改了本次目标时需重新确认。
            val affectedIds = (changed + selectedIds).toMutableSet()
            if (deletedTemplateId != null) {
                for (binding in before.values + latest.values) {
                    if (!binding.customRules && binding.templateId == deletedTemplateId) affectedIds += binding.targetId
                }
            }
            if (affectedIds.any { before[it] != latest[it] } ||
                sp.getString(RedPacketRuleConfig.KEY_TEMPLATES, "").orEmpty() != templateSource ||
                sp.getString(RedPacketRuleConfig.KEY_DEFAULT_TEMPLATE_ID, "").orEmpty() != defaultTemplateId
            ) {
                Toast.makeText(context, "规则已变化，请重新打开核对", Toast.LENGTH_LONG).show()
                return@synchronized false
            }
            changed.forEach { id ->
                val replacement = after[id]
                if (replacement == null) latest.remove(id) else latest[id] = replacement
            }
            // 仅主动删除时解除绑定。保留禁用状态和无关的失效模板，避免误启用。
            val merged = latest.values.map {
                if (deletedTemplateId != null && !it.customRules && it.templateId == deletedTemplateId)
                    it.copy(templateId = "") else it
            }
            val writes = mutableMapOf<String, String>()
            if (nextTemplates != templates) {
                writes[RedPacketRuleConfig.KEY_TEMPLATES] = RedPacketRuleConfig.encodeTemplates(nextTemplates)
            }
            if (changed.isNotEmpty() || merged != latest.values.toList()) {
                writes[RedPacketRuleConfig.KEY_BINDINGS] = RedPacketRuleConfig.encodeBindings(merged)
            }
            if (nextDefaultTemplateId != defaultTemplateId) {
                writes[RedPacketRuleConfig.KEY_DEFAULT_TEMPLATE_ID] = nextDefaultTemplateId
            }
            val ok = writes.isEmpty() || runCatching {
                val editor = sp.edit()
                writes.forEach { (key, value) -> editor.putString(key, value) }
                editor.commit() && writes.all { (key, value) -> sp.getString(key, null) == value }
            }.getOrDefault(false)
            if (ok) {
                bindings = merged
                writes[RedPacketRuleConfig.KEY_TEMPLATES]?.let { templateSource = it }
                templates = nextTemplates
                defaultTemplateId = nextDefaultTemplateId
            } else Toast.makeText(context, "规则保存失败，请重新打开并核对", Toast.LENGTH_LONG).show()
            ok
        }
    }

    val route = when {
        templateEditor != null -> RedPacketRoute.TemplateEditor(templateEditor!!)
        bindingEditor != null -> RedPacketRoute.BindingEditor(bindingEditor!!)
        bindingPicker != null -> RedPacketRoute.RuleContactPicker(bindingPicker!!)
        picker != null -> RedPacketRoute.ContactPicker(picker!!)
        editingReplyStepsForGroup != null -> RedPacketRoute.ReplySteps
        showListManager -> RedPacketRoute.ListManager
        showTemplateManager -> RedPacketRoute.TemplateManager
        else -> RedPacketRoute.Main
    }

    // 手势返回和点击外部都只退出当前编辑层。
    val innerRouteBack: (() -> Unit)? = when {
        templateEditor != null -> ({ templateEditor = null })
        bindingEditor != null -> ({ bindingEditor = null })
        bindingPicker != null -> ({ bindingPicker = null })
        picker != null -> ({ picker = null })
        editingReplyStepsForGroup != null -> ({ editingReplyStepsForGroup = null })
        showListManager -> ({ showListManager = false; managedTemplateId = null })
        showTemplateManager -> ({ showTemplateManager = false })
        detail != null -> ({ closeAdvanced() })
        else -> null
    }
    RegisterSettingsBackHandler(innerRouteBack)

    key(route, detail) {
        val currentRoute = route
        val listState = detailListStates.getOrPut(detail) { LazyListState() }
        when (currentRoute) {
            is RedPacketRoute.TemplateEditor -> {
                val request = currentRoute.request
                RedPacketTemplatePage(
                    affected = bindings.count { !it.customRules && it.templateId == request.template.id },
                    context = context,
                    request = request,
                    onBack = { templateEditor = null },
                    onSave = { updated ->
                        val next = if (request.index in templates.indices) {
                            templates.toMutableList().also { it[request.index] = updated }
                        } else {
                            templates + updated
                        }
                        val nextDefault = if (request.editingDefault) updated.id else defaultTemplateId
                            .takeIf { id -> next.any { it.id == id } }
                            ?: ""
                        if (persistRules(nextTemplates = next, nextDefaultTemplateId = nextDefault)) {
                            val updatedDefault = h.Hchat.hooks.items.payment.core.RedPacketRuleResolver.defaultRule(
                                PacketPreferences(context.classLoader, context), next
                            )
                            val fallback = ScopedDelayDraft(-1, updatedDefault.delayMs.toString(),
                                updatedDefault.randomMinMs.toString(), updatedDefault.randomMaxMs.toString(), updatedDefault.delayMode)
                            if (privateDelay.mode == -1) privateDelay = fallback
                            if (groupDelay.mode == -1) groupDelay = fallback
                            Toast.makeText(context, "规则已保存", Toast.LENGTH_SHORT).show()
                            templateEditor = null
                        }
                    },
                    onDelete = deleteTemplate@{
                        if (request.index in templates.indices) {
                            val deletedId = templates[request.index].id
                            val next = templates.toMutableList().also { it.removeAt(request.index) }
                            // 历史默认策略可能仍引用普通模板；保留策略快照，不改变其他默认聊天的行为。
                            val nextDefault = if (deletedId == defaultTemplateId) {
                                val snapshot = templates[request.index].copy(
                                    id = "weavex_default_snapshot_" + System.currentTimeMillis(),
                                    name = "默认抢包设置"
                                )
                                next.add(snapshot)
                                snapshot.id
                            } else defaultTemplateId
                            if (!persistRules(nextTemplates = next, nextDefaultTemplateId = nextDefault,
                                    deletedTemplateId = deletedId)) return@deleteTemplate
                            Toast.makeText(context, "规则已删除，原已关闭的聊天仍保持关闭", Toast.LENGTH_SHORT).show()
                        }
                        templateEditor = null
                    }
                )
            }
            is RedPacketRoute.BindingEditor -> {
                val request = currentRoute.request
                RedPacketBindingPage(
                    context = context,
                    request = request,
                    templates = templates.filterNot { it.id.startsWith("weavex_default_snapshot_") },
                    onBack = { bindingEditor = null },
                    onSave = { updated ->
                        val targets = request.batch.ifEmpty { listOf(request.binding) }
                        // 明确的“恢复默认”不需要写入绑定；关闭/指定规则则直接按选择覆盖。
                        val replacements = targets.map { item ->
                            normalizedRedPacketBinding(item).copy(
                                enabled = updated.enabled,
                                templateId = if (!updated.enabled) item.templateId else updated.templateId,
                                customRules = if (!updated.enabled) item.customRules else if (request.batch.isEmpty()) updated.customRules else false,
                                overrideRule = if (!updated.enabled) item.overrideRule else if (request.batch.isEmpty()) updated.overrideRule else null
                            )
                        }
                        val changedIds = replacements.mapTo(hashSetOf()) { it.targetId }
                        val explicit = replacements.filter { !it.enabled || it.templateId.isNotBlank() || it.customRules }
                        val next = upsertRedPacketBindings(bindings.filterNot { it.targetId in changedIds }, explicit)
                        if (persistRules(nextBindings = next, selectedIds = changedIds)) {
                            chatList.selectedIds.value = emptySet()
                            chatList.batchMode.value = false
                            Toast.makeText(context, "已更新 ${targets.size} 个聊天规则", Toast.LENGTH_SHORT).show()
                            bindingEditor = null
                        }
                    }
                )
            }
            is RedPacketRoute.RuleContactPicker -> {
                val request = currentRoute.request
                MessageBlockContactPickerPage(
                    context = context,
                    request = request,
                    onBack = { bindingPicker = null },
                    onConfirm = { selected ->
                        val additions = selected.map {
                            redPacketBindingFromContact(
                                row = it,
                                templates = templates,
                                existing = findRedPacketBinding(bindings, it.contact.id)
                            ).let { binding ->
                                managedTemplateId?.let { binding.copy(templateId = it, customRules = false, overrideRule = null) } ?: binding
                            }
                        }
                        if (additions.size == 1) {
                            val binding = additions.first()
                            val existingIndex = bindings.indexOfFirst { it.targetId == binding.targetId }
                            bindingEditor = RedPacketBindingEditorRequest(
                                index = existingIndex.takeIf { it >= 0 } ?: bindings.size,
                                binding = binding,
                                canDelete = existingIndex >= 0
                            )
                        } else if (additions.isNotEmpty()) {
                            // 多选批量添加：与单选一致，先进「启用/模板选择」页统一设置，保存时整批生效
                            bindingEditor = RedPacketBindingEditorRequest(
                                index = bindings.size,
                                binding = additions.first(),
                                canDelete = false,
                                batch = additions
                            )
                        }
                        bindingPicker = null
                    }
                )
            }
            RedPacketRoute.TemplateManager -> {
                RedPacketTemplateListPage(
                    listState = templateList,
                    templates = templates.filterNot { it.id.startsWith("weavex_default_snapshot_") },
                    bindings = bindings,
                    onManageChats = { id ->
                        managedTemplateId = id
                        showListManager = true
                    },
                    onBack = { showTemplateManager = false },
                    onOpenTemplate = { _, template ->
                        templateEditor = RedPacketTemplateEditorRequest(templates.indexOfFirst { it.id == template.id }, template, canDelete = true)
                    },
                    onAddTemplate = {
                        templateEditor = RedPacketTemplateEditorRequest(
                            templates.size,
                            newRedPacketTemplate(templates.size + 1, sp).copy(inheritFields = RedPacketRuleConfig.INHERIT_FIELDS),
                            canDelete = false
                        )
                    }
                )
            }
            RedPacketRoute.ListManager -> {
                RedPacketBindingListPage(
                    state = chatList,
                    bindings = bindings,
                    templates = templates,
                    defaultTemplateId = defaultTemplateId,
                    globalEnabled = engineEnabled,
                    filterTemplateId = managedTemplateId,
                    onBack = { showListManager = false; managedTemplateId = null },
                    onOpenBinding = { selection ->
                        val first = selection.first()
                        bindingEditor = RedPacketBindingEditorRequest(
                            bindings.indexOfFirst { it.targetId == first.targetId },
                            first, canDelete = false, batch = if (selection.size > 1) selection else emptyList()
                        )
                    },
                    onAddBinding = {
                        bindingPicker = MessageBlockContactPickerRequest(
                            title = "选择适用聊天",
                            existingValue = "",
                            onValue = {},
                            allowOfficialAccounts = false
                        )
                    }
                )
            }
            is RedPacketRoute.ContactPicker -> {
                val request = currentRoute.request
                ContactPickerPage(
                    context = context,
                    request = request,
                    onBack = { picker = null },
                    onConfirm = { selected ->
                        request.onValue(formatIds(selected.map { it.id }))
                        picker = null
                    }
                )
            }
            RedPacketRoute.ReplySteps -> {
                val group = editingReplyStepsForGroup == true
                RedPacketReplyStepsPage(
                    context = context,
                    title = if (group) "群红包回复" else "私聊红包回复",
                    initialSteps = if (group) draft.groupReplySteps else draft.privateReplySteps,
                    onBack = { editingReplyStepsForGroup = null },
                    onSave = { steps ->
                        if (group) draft = draft.copy(groupReplySteps = steps) else draft = draft.copy(privateReplySteps = steps)
                        editingReplyStepsForGroup = null
                        Toast.makeText(context, "回复步骤已更新", Toast.LENGTH_SHORT).show()
                    }
                )
            }
            RedPacketRoute.Main -> SettingsListPanel(
                title = detail?.title ?: "自动抢红包",
                state = listState,
                hint = detail?.hint ?: "基础开关、抢包方式和跳过自己立即生效，其他参数需保存",
                actions = {
                    SettingsPanelActions(
                        primaryText = if (detail == null) "保存" else "完成",
                        reset = when (detail) {
                            PacketDetail.Notifications -> SettingsReset("将恢复五份通知、浮窗和播报文案，包含未开启的项目。开关和铃声保持不变。") {
                                draft = draft.copy(
                                    notifyText = "抢到红包 {amount} 元", notifyToastText = "抢到红包 {amount} 元",
                                    failText = "未抢到红包", failToastText = "未抢到红包", announceText = "抢到红包 {amount} 元",
                                )
                            }
                            PacketDetail.Replies -> SettingsReset("将恢复祝福语和时间格式，保留回复步骤与开关。") {
                                draft = draft.copy(wishText = "谢谢老板", timeFormat = PacketPreferences.DEFAULT_TIME_FORMAT)
                            }
                            else -> null
                        },
                        onPrimaryClick = save@{
                            if (detail != null) {
                                if (detail == PacketDetail.Replies && !PaymentTemplateTimeFormatter.isValidPattern(draft.timeFormat)) {
                                    Toast.makeText(context, "时间格式无效", Toast.LENGTH_SHORT).show()
                                    return@save
                                }
                                closeAdvanced(keep = true)
                                return@save
                            }
                            if (!privateDelay.valid() || !groupDelay.valid()) {
                                Toast.makeText(context, "请检查私聊或群聊延迟范围", Toast.LENGTH_SHORT).show()
                                return@save
                            }
                            if (!PaymentTemplateTimeFormatter.isValidPattern(draft.timeFormat)) {
                                Toast.makeText(context, "时间格式无效", Toast.LENGTH_SHORT).show()
                                return@save
                            }
                            val error = store.save(draft.values(privateDelay, groupDelay))
                            if (error == null) onBack()
                            else Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                        },
                        secondaryText = when (detail) {
                            null -> "取消"
                            PacketDetail.Other -> null
                            else -> "返回"
                        },
                        onSecondaryClick = { if (detail != null) closeAdvanced() else onBack() }
                    )
                }
            ) {
                if (detail == null) {
                    item { StatsCard(sp) }
                    item { SettingsSectionTitle(text = "基础设置 · 即时生效") }
                    item {
                        PacketSection {
                            SettingsSwitch(engineEnabled, "自动抢红包", "开启需确认，关闭立即生效。模板修改须另行保存") {
                                RedPacketSwitch.request(context, it)
                            }
                            SettingsDivider()
                            InstantPacketSwitch(sp, PacketPreferences.KEY_BLOCK_NEW_GROUP_ENABLE, "新群保护", "新进群明确关闭领取，恢复默认需手动选择", false)
                            SettingsDivider()
                            InstantPacketSwitch(sp, PacketPreferences.KEY_AUTO_CLOSE, "自动关闭页面", "抢完或失败后自动收起红包页", false)
                        }
                    }
                    item { SettingsSectionTitle(text = "默认抢包设置") }
                    item {
                        PacketSection {
                            if (compatibilityTemplate == null) {
                                InstantPacketChoice(sp, PacketPreferences.KEY_GRAB_MODE, "抢包方式",
                                    optionItems("打开红包页面" to 0, "静默抢包（后台）" to 1), PacketPreferences.DEFAULT_GRAB_MODE)
                                SettingsDivider()
                                InstantPacketSwitch(sp, PacketPreferences.KEY_SKIP_SELF, "跳过自己的红包", "不会抢自己发出的红包", false)
                            } else {
                                SettingsEntry("默认策略配置", "单独保存，原个性化规则不变") {
                                    val original = compatibilityTemplate
                                    val isSnapshot = original.id.startsWith("weavex_default_snapshot_")
                                    val templateDraft = if (isSnapshot) original else original.copy(
                                        id = "weavex_default_snapshot_" + System.currentTimeMillis(), name = "默认抢包设置"
                                    )
                                    templateEditor = RedPacketTemplateEditorRequest(
                                        if (isSnapshot) templates.indexOfFirst { it.id == original.id } else templates.size,
                                        templateDraft, canDelete = false, editingDefault = true
                                    )
                                }
                            }
                            SettingsDivider()
                            ScopedDelayRows("私聊红包延迟", privateDelay) { privateDelay = it }
                            SettingsDivider()
                            ScopedDelayRows("群聊红包延迟", groupDelay) { groupDelay = it }
                            SettingsDivider()
                            SettingsEntry("过滤与限制", when (draft.listMode) { 1 -> "白名单"; 2 -> "黑名单"; else -> "全部聊天" }) { openDetail(PacketDetail.Filters) }
                            SettingsDivider()
                            SettingsEntry("领取后回复", if (effectiveDefault.replyMode != RedPacketRuleConfig.REPLY_OFF || draft.replyEnabled) "已配置" else "未配置") { openDetail(PacketDetail.Replies) }
                            SettingsDivider()
                            SettingsEntry("通知与播报", "领取结果、铃声与播报") { openDetail(PacketDetail.Notifications) }
                        }
                    }
                    item { SettingsSectionTitle(text = "个性化设置") }
                    item {
                        PacketSection {
                            SettingsEntry("个性化规则", "${templates.count { !it.id.startsWith("weavex_default_snapshot_") }} 条规则") { showTemplateManager = true }
                            SettingsDivider()
                            SettingsEntry("聊天规则管理", "查看全部好友、群聊及有效规则") { showListManager = true }
                            SettingsDivider()
                            SettingsEntry("其他高级设置", "兼容选项") { openDetail(PacketDetail.Other) }
                        }
                    }
                }
                if (detail == PacketDetail.Filters) {
                    if (compatibilityTemplate != null) item { SettingsHint("名单是全局限制；默认策略中覆盖的关键词以默认策略配置为准。") }
                    item { SettingsSectionTitle(text = "过滤规则") }
                    item {
                        PacketSection {
                            PacketChoice(
                                title = "过滤模式",
                                summary = when (draft.listMode) { 1 -> "白名单"; 2 -> "黑名单"; else -> "全部抢" },
                                options = optionItems("全部抢" to 0, "白名单（只抢指定人）" to 1, "黑名单（不抢指定人）" to 2),
                                currentValue = draft.listMode,
                                onValueChanged = { draft = draft.copy(listMode = it) }
                            )
                            SettingsDivider()
                            PacketChoice(
                                title = "关键词过滤",
                                summary = when (draft.keywordMode) { 1 -> "只抢关键词"; 2 -> "屏蔽关键词"; else -> "无限制" },
                                options = optionItems("无限制" to 0, "只抢含关键词的" to 1, "屏蔽含关键词的" to 2),
                                currentValue = draft.keywordMode,
                                onValueChanged = {
                                    draft = draft.copy(keywordMode = it)
                                    if (it == 0) draft = draft.copy(keywords = "")
                                }
                            )
                            if (draft.keywordMode != 0) {
                                SettingsDivider()
                                SettingsInputField("关键词列表", "多个关键词用 | 分隔", draft.keywords) { draft = draft.copy(keywords = it) }
                            }
                            if (draft.listMode == 1) {
                                SettingsDivider()
                                SettingsEntry("白名单", autoReplySelectedIdSummary(draft.whitelist)) {
                                    picker = ContactPickerRequest(
                                        title = "选择白名单",
                                        mode = ContactPickerMode.BOTH,
                                        multiSelect = true,
                                        existingValue = draft.whitelist,
                                        onValue = { draft = draft.copy(whitelist = it) },
                                        enableLabels = true
                                    )
                                }
                            } else if (draft.listMode == 2) {
                                SettingsDivider()
                                SettingsEntry("黑名单", autoReplySelectedIdSummary(draft.blacklist)) {
                                    picker = ContactPickerRequest(
                                        title = "选择黑名单",
                                        mode = ContactPickerMode.BOTH,
                                        multiSelect = true,
                                        existingValue = draft.blacklist,
                                        onValue = { draft = draft.copy(blacklist = it) },
                                        enableLabels = true
                                    )
                                }
                            }
                        }
                    }
                }
                if (detail == PacketDetail.Replies) {
                    if (compatibilityTemplate != null) item { SettingsHint("此处为共享回复基础值，默认策略若已覆盖回复，请在默认策略配置中修改。") }
                    item { SettingsSectionTitle(text = "模板变量") }
                    item {
                        PacketSection {
                            SettingsInputField(
                                "时间变量格式",
                                "用于 {time}，例如 yyyy-MM-dd HH:mm:ss",
                                draft.timeFormat
                            ) { draft = draft.copy(timeFormat = it) }
                        }
                    }
                    item { SettingsSectionTitle(text = "自动祝福") }
                    item {
                        PacketSection {
                            SettingsSwitch(draft.wishEnabled, "自动发送祝福语", "抢到红包后发送祝福语") {
                                draft = draft.copy(wishEnabled = it)
                            }
                            if (draft.wishEnabled) {
                                SettingsDivider()
                                SettingsInputField("祝福语内容", "抢到红包后发送的文字", draft.wishText) { draft = draft.copy(wishText = it) }
                                SettingsDivider()
                                InstantPacketSwitch(sp, PacketPreferences.KEY_WISH_RANDOM, "随机祝福语", "从模板中随机选择", false)
                            }
                        }
                    }
                    item { SettingsSectionTitle(text = "自动回复") }
                    item {
                        PacketSection {
                            SettingsSwitch(draft.replyEnabled, "抢到后自动回复", "发送到红包所在会话") {
                                draft = draft.copy(replyEnabled = it)
                            }
                            if (draft.replyEnabled) {
                                SettingsDivider()
                                SettingsEntry(
                                    title = "私聊红包回复",
                                    summary = describeRedPacketReplySteps(draft.privateReplySteps),
                                    onClick = { editingReplyStepsForGroup = false }
                                )
                                SettingsDivider()
                                SettingsEntry(
                                    title = "群红包回复",
                                    summary = describeRedPacketReplySteps(draft.groupReplySteps),
                                    onClick = { editingReplyStepsForGroup = true }
                                )
                            }
                        }
                    }
                }
                if (detail == PacketDetail.Notifications) {
                    val multipleMessages = listOf(draft.notifySystemEnabled, draft.notifyToastEnabled,
                        draft.announceEnabled, draft.notifyFailedSystemEnabled, draft.notifyFailedToastEnabled).count { it } > 1
                    if (compatibilityTemplate != null) item { SettingsHint("此处为共享通知基础值，默认策略已覆盖的通知请在默认策略配置中修改。") }
                    item { SettingsSectionTitle(text = "通知提醒") }
                    item {
                        PacketSection {
                            SettingsSwitch(draft.notifySystemEnabled, "通知栏提醒", "抢到红包时提醒") {
                                draft = draft.copy(notifySystemEnabled = it)
                            }
                            if (draft.notifySystemEnabled) {
                                SettingsDivider()
                                SettingsVariableField(
                                    title = "通知栏文案",
                                    summary = "支持下方变量",
                                    value = draft.notifyText,
                                    variables = redPacketTemplateVariables,
                                    multipleFields = multipleMessages,
                                    onValueChange = { draft = draft.copy(notifyText = it) }
                                )
                            }
                            SettingsDivider()
                            SettingsSwitch(draft.notifyToastEnabled, "浮窗提醒", "抢到红包时短暂提示") {
                                draft = draft.copy(notifyToastEnabled = it)
                            }
                            if (draft.notifyToastEnabled) {
                                SettingsDivider()
                                SettingsVariableField(
                                    title = "浮窗文案",
                                    summary = "支持下方变量",
                                    value = draft.notifyToastText,
                                    variables = redPacketTemplateVariables,
                                    multipleFields = multipleMessages,
                                    onValueChange = { draft = draft.copy(notifyToastText = it) }
                                )
                            }
                            SettingsDivider()
                            SettingsSwitch(draft.notifySoundEnabled, "通知铃声", "开启后播放通知铃声") {
                                draft = draft.copy(notifySoundEnabled = it)
                            }
                            if (draft.notifySoundEnabled) {
                                SettingsDivider()
                                PacketChoice(
                                    title = "铃声模式",
                                    summary = if (notifySoundMode == PacketPreferences.NOTIFY_SOUND_MODE_CUSTOM) "从文件选择铃声" else "选择系统铃声",
                                    options = optionItems(
                                        "选择系统铃声" to PacketPreferences.NOTIFY_SOUND_MODE_SYSTEM,
                                        "从文件选择铃声" to PacketPreferences.NOTIFY_SOUND_MODE_CUSTOM
                                    ),
                                    currentValue = notifySoundMode,
                                    onValueChanged = { mode ->
                                        val activity = context as? Activity
                                        if (activity == null) {
                                            Toast.makeText(context, "当前页面无法打开铃声选择器", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val onPicked: (String) -> Unit = { uri ->
                                                if (uri.isNotBlank()) {
                                                    val storedUri = if (mode == PacketPreferences.NOTIFY_SOUND_MODE_CUSTOM) {
                                                        CustomNotificationRuntime.freezeRingtoneUri(context, uri)
                                                    } else {
                                                        uri
                                                    }
                                                    val saved = sp.edit()
                                                        .putInt(PacketPreferences.KEY_NOTIFY_SOUND_MODE, mode)
                                                        .putString(PacketPreferences.KEY_NOTIFY_SOUND_URI, storedUri)
                                                        .commit()
                                                    if (saved) {
                                                        notifySoundMode = mode
                                                        notifySoundUri = storedUri
                                                    } else Toast.makeText(context, "铃声保存失败", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                            if (mode == PacketPreferences.NOTIFY_SOUND_MODE_CUSTOM) {
                                                RingtonePickerBridge.launchFile(activity, onPicked)
                                            } else {
                                                RingtonePickerBridge.launchSystem(activity, notifySoundUri, onPicked)
                                            }
                                        }
                                    }
                                )
                                SettingsDivider()
                                InfoRow("当前铃声", ringtoneDisplayName(context, notifySoundUri, notifySoundMode))
                            }
                            SettingsDivider()
                            InstantPacketSwitch(sp, PacketPreferences.KEY_NOTIFY_VIBRATE_ENABLE, "通知震动", "开启后触发通知震动", false)
                            SettingsDivider()
                            SettingsSwitch(draft.announceEnabled, "抢到红包播报", "抢到后用系统语音播报") {
                                draft = draft.copy(announceEnabled = it)
                            }
                            if (draft.announceEnabled) {
                                SettingsDivider()
                                SettingsVariableField(
                                    title = "播报文案",
                                    summary = "支持下方变量",
                                    value = draft.announceText,
                                    variables = redPacketTemplateVariables,
                                    multipleFields = multipleMessages,
                                    onValueChange = { draft = draft.copy(announceText = it) }
                                )
                            }
                            SettingsDivider()
                            SettingsSwitch(draft.notifyFailedSystemEnabled, "未抢到提醒", "未抢到红包时通知") {
                                draft = draft.copy(notifyFailedSystemEnabled = it)
                            }
                            if (draft.notifyFailedSystemEnabled) {
                                SettingsDivider()
                                SettingsVariableField(
                                    title = "未抢到通知栏文案",
                                    summary = "支持下方变量",
                                    value = draft.failText,
                                    variables = redPacketTemplateVariables,
                                    multipleFields = multipleMessages,
                                    onValueChange = { draft = draft.copy(failText = it) }
                                )
                            }
                            SettingsDivider()
                            SettingsSwitch(draft.notifyFailedToastEnabled, "未抢到浮窗", "未抢到红包时短暂提示") {
                                draft = draft.copy(notifyFailedToastEnabled = it)
                            }
                            if (draft.notifyFailedToastEnabled) {
                                SettingsDivider()
                                SettingsVariableField(
                                    title = "未抢到浮窗文案",
                                    summary = "支持下方变量",
                                    value = draft.failToastText,
                                    variables = redPacketTemplateVariables,
                                    multipleFields = multipleMessages,
                                    onValueChange = { draft = draft.copy(failToastText = it) }
                                )
                            }
                        }
                    }
                }
                if (detail == PacketDetail.Other) {
                    item { SettingsSectionTitle(text = "假红包兼容") }
                    item {
                        PacketSection {
                            InstantPacketSwitch(sp, PacketPreferences.KEY_FAKE_PACKET_ENABLE, "开启假红包", "发送假红包时修正请求和响应", false)
                            SettingsDivider()
                            InstantPacketSwitch(sp, PacketPreferences.KEY_FAKE_PACKET_RECEIVE_ENABLE, "领取假红包", "收到异常群 ID 红包时尝试修正", false)
                        }
                    }
                }
            }
        }
    }
}
