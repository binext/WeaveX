package com.binext.weavex.features.items.contacts

import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.binext.weavex.ui.content.*
import h.Hchat.hooks.items.groupleave.GroupLeaveMonitorSettings
import h.Hchat.hooks.items.groupleave.GroupLeaveReplyTemplate
import h.Hchat.hooks.items.groupleave.GroupLeaveReplyTemplateBinding
import h.Hchat.hooks.items.payment.core.RedPacketRuleConfig
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.miuix.*
import java.util.Locale
import kotlin.random.Random

@Composable
internal fun GroupMemberGroupManagerPage(
    search: MutableState<String>,
    listState: LazyListState,
    context: Context,
    listenGroups: String,
    templates: List<GroupLeaveReplyTemplate>,
    templateBindings: List<GroupLeaveReplyTemplateBinding>,
    onBack: () -> Unit,
    onOpenTemplates: () -> Unit,
    onBatchApplyTemplate: () -> Unit,
    onDeleteGroups: (List<ContactOption>) -> Unit,
    onPickGroups: () -> Unit,
    onOpenGroup: (String, String) -> Unit
) {
    var loading by remember(listenGroups) { mutableStateOf(true) }
    var error by remember(listenGroups) { mutableStateOf("") }
    var groups by remember(listenGroups) { mutableStateOf(emptyList<ContactOption>()) }
    var query by search
    var batchDeleteMode by remember { mutableStateOf(false) }
    var selectedForDelete by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val prefs = remember { HchatStorage.preferences(context, GroupLeaveMonitorSettings.PREFS_NAME) }
    val selectedIds = remember(listenGroups) { parseIds(listenGroups).toList() }

    LaunchedEffect(listenGroups) {
        loadContacts(context, ContactPickerMode.GROUPS) { result, throwable ->
            loading = false
            if (throwable != null) {
                error = throwable.message ?: "读取群聊失败"
            } else {
                val byId = result.associateBy { it.id }
                groups = selectedIds.map { id ->
                    byId[id] ?: ContactOption(id, id, group = true, avatarUrl = "", avatarBackupUrl = "")
                }
            }
        }
    }

    RegisterSettingsBackHandler(if (batchDeleteMode) ({
        batchDeleteMode = false
        selectedForDelete = emptySet()
    }) else null)
    val lower = query.trim().lowercase(Locale.US)
    val visible = groups.filter { it.matchesSearch(lower) }
    val visibleIds = visible.mapTo(LinkedHashSet()) { it.id }
    val allVisibleSelected = visibleIds.isNotEmpty() && visibleIds.all { it in selectedForDelete }
    val selectedGroups = groups.filter { it.id in selectedForDelete }
    SettingsListPanel(
        title = "监听群",
        state = listState,
        actions = {
            if (batchDeleteMode) {
                SettingsPanelActions(
                    primaryText = "删除 (${selectedGroups.size})",
                    onPrimaryClick = {
                        if (selectedGroups.isEmpty()) {
                            Toast.makeText(context, "请先选择监听群", Toast.LENGTH_SHORT).show()
                        } else {
                            showDeleteConfirm = true
                        }
                    },
                    secondaryText = "取消",
                    onSecondaryClick = {
                        batchDeleteMode = false
                        selectedForDelete = emptySet()
                    },
                    middleText = if (visibleIds.isEmpty()) null else if (allVisibleSelected) "取消全选" else "全选",
                    onMiddleClick = if (visibleIds.isEmpty()) null else {
                        {
                            selectedForDelete = if (allVisibleSelected) {
                                selectedForDelete - visibleIds
                            } else {
                                selectedForDelete + visibleIds
                            }
                        }
                    }
                )
            } else {
                SettingsPanelActions(
                    primaryText = "选择群",
                    onPrimaryClick = onPickGroups,
                    secondaryText = "返回",
                    onSecondaryClick = onBack,
                    middleText = if (selectedIds.isEmpty()) null else "批量删除",
                    onMiddleClick = if (selectedIds.isEmpty()) null else {
                        {
                            batchDeleteMode = true
                            selectedForDelete = emptySet()
                        }
                    }
                )
            }
        }
    ) {
        item {
            AppearanceSettingsSection {
                NoticeInput("搜索监听群", "群名称 / 群聊备注 / 群号", query) { query = it }
            }
        }
        if (!batchDeleteMode) {
            item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "模板") }
            item {
                AppearanceSettingsSection {
                    NoticeEntry(
                        "回复模板管理",
                        if (templates.isEmpty()) "暂无模板，进入后添加" else "${templates.size} 个模板"
                    ) {
                        onOpenTemplates()
                    }
                    NoticeDivider()
                    NoticeEntry(
                        "批量套用模板",
                        if (templates.isEmpty()) "先新增模板，再批量绑定监听群" else groupLeaveTemplateBindingSummary(templateBindings, templates)
                    ) {
                        onBatchApplyTemplate()
                    }
                }
            }
        }
        item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "已监听群 · ${selectedIds.size} 项") }
        item {
            AppearanceSettingsSection {
                when {
                    loading -> EmptyText("正在载入监听群...")
                    error.isNotEmpty() -> EmptyText(error)
                    selectedIds.isEmpty() -> EmptyText("暂无监听群。点击底部“选择监听群”添加。")
                    visible.isEmpty() -> EmptyText("没有匹配结果")
                    else -> visible.forEachIndexed { index, option ->
                        if (batchDeleteMode) {
                            OptionChoiceRow(
                                item = OptionItem(
                                    label = option.label.ifBlank { option.id },
                                    value = index,
                                    summary = groupLeaveGroupBindingSummary(option.id, option.id, templateBindings, templates, prefs)
                                ),
                                selected = option.id in selectedForDelete,
                                onClick = {
                                    selectedForDelete = if (option.id in selectedForDelete) {
                                        selectedForDelete - option.id
                                    } else {
                                        selectedForDelete + option.id
                                    }
                                }
                            )
                        } else {
                            NoticeEntry(
                                title = option.label.ifBlank { option.id },
                                summary = groupLeaveGroupBindingSummary(option.id, option.id, templateBindings, templates, prefs),
                                onClick = { onOpenGroup(option.id, option.label.ifBlank { option.id }) }
                            )
                        }
                        if (index < visible.lastIndex) NoticeDivider()
                    }
                }
            }
        }
    }
    BatchDeleteConfirmDialog(
        show = showDeleteConfirm,
        message = "将删除已选的 ${selectedGroups.size} 个进退群监听群及其专属配置，此操作不可撤销。",
        labels = selectedGroups.map { it.label.ifBlank { it.id } },
        onDismiss = { showDeleteConfirm = false },
        onConfirm = {
            val targets = selectedGroups
            showDeleteConfirm = false
            batchDeleteMode = false
            selectedForDelete = emptySet()
            onDeleteGroups(targets)
        }
    )
}

@Composable
internal fun GroupLeaveTemplateListPage(
    listState: LazyListState,
    templates: List<GroupLeaveReplyTemplate>,
    bindings: List<GroupLeaveReplyTemplateBinding>,
    onManageGroups: (String) -> Unit,
    onBack: () -> Unit,
    onOpenTemplate: (Int, GroupLeaveReplyTemplate) -> Unit,
    onAddTemplate: () -> Unit
) {
    SettingsListPanel(
        title = "回复模板",
        state = listState,
        actions = {
            SettingsPanelActions(
                primaryText = "新增模板",
                onPrimaryClick = onAddTemplate,
                secondaryText = "返回",
                onSecondaryClick = onBack
            )
        }
    ) {
        item { NoticeTitle(text = "模板") }
        if (templates.isEmpty()) item {
            AppearanceSettingsSection { EmptyText("暂无模板。新增后可分配适用群聊。") }
        }
        items(templates, key = { it.id }) { template ->
            Spacer(Modifier.height(8.dp))
            AppearanceSettingsSection {
                NoticeEntry(
                    title = template.name.ifBlank { "未命名模板" },
                    summary = "${describeGroupLeaveTemplate(template)} · 已绑定 ${bindings.count { it.templateId == template.id }} 个群",
                    onClick = { onOpenTemplate(templates.indexOf(template), template) }
                )
                NoticeDivider()
                NoticeEntry("管理适用群聊", "查看及修改此规则的监听群") { onManageGroups(template.id) }
            }
        }
    }
}

@Composable
internal fun GroupLeaveBatchTemplateBindingPage(
    context: Context,
    listenGroups: String,
    templates: List<GroupLeaveReplyTemplate>,
    bindings: List<GroupLeaveReplyTemplateBinding>,
    onBack: () -> Unit,
    onSave: (List<GroupLeaveReplyTemplateBinding>) -> Unit,
    managedTemplateId: String? = null
) {
    var loading by remember(listenGroups) { mutableStateOf(true) }
    var error by remember(listenGroups) { mutableStateOf("") }
    var groups by remember(listenGroups) { mutableStateOf(emptyList<ContactOption>()) }
    var query by remember { mutableStateOf("") }
    var selectedTemplateId by remember(templates, managedTemplateId) { mutableStateOf(managedTemplateId ?: templates.firstOrNull()?.id.orEmpty()) }
    var selectedGroups by remember(listenGroups, managedTemplateId) {
        mutableStateOf(if (managedTemplateId == null) emptySet() else
            bindings.filter { it.templateId == managedTemplateId }.mapTo(linkedSetOf()) { it.groupId }.intersect(parseIds(listenGroups)))
    }
    val selectedIds = remember(listenGroups) { parseIds(listenGroups).toList() }
    val prefs = remember { HchatStorage.preferences(context, GroupLeaveMonitorSettings.PREFS_NAME) }
    var confirm by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(listenGroups) {
        loadContacts(context, ContactPickerMode.GROUPS) { result, throwable ->
            loading = false
            if (throwable != null) {
                error = throwable.message ?: "读取群聊失败"
            } else {
                val byId = result.associateBy { it.id }
                groups = selectedIds.map { id ->
                    byId[id] ?: ContactOption(id, id, group = true, avatarUrl = "", avatarBackupUrl = "")
                }
            }
        }
    }

    val templateOptions = templates.map { template ->
        PopupChoice(template.name.ifBlank { template.id }, template.id)
    }
    val lower = query.trim().lowercase(Locale.US)
    val visible = groups.filter { it.matchesSearch(lower) }
    val visibleIds = visible.map { it.id }.toSet()
    val visibleAllSelected = visibleIds.isNotEmpty() && visibleIds.all { selectedGroups.contains(it) }
    SettingsListPanel(
        title = if (managedTemplateId == null) "批量套用模板" else "管理适用群聊",
        state = listState,
        actions = {
            SettingsPanelActions(
                primaryText = if (managedTemplateId == null) "套用模板" else "保存绑定",
                onPrimaryClick = {
                    if (templates.isEmpty()) {
                        Toast.makeText(context, "请先新增模板", Toast.LENGTH_SHORT).show()
                    } else if (selectedTemplateId.isBlank()) {
                        Toast.makeText(context, "请先选择模板", Toast.LENGTH_SHORT).show()
                    } else if (selectedGroups.isEmpty() && managedTemplateId == null) {
                        Toast.makeText(context, "请先选择群", Toast.LENGTH_SHORT).show()
                    } else {
                        confirm = true
                    }
                },
                secondaryText = "返回",
                onSecondaryClick = onBack,
                middleText = if (visibleIds.isNotEmpty()) {
                    if (visibleAllSelected) "取消全选" else "全选"
                } else {
                    null
                },
                onMiddleClick = if (visibleIds.isNotEmpty()) {
                    {
                        selectedGroups = if (visibleAllSelected) {
                            selectedGroups - visibleIds
                        } else {
                            selectedGroups + visibleIds
                        }
                    }
                } else {
                    null
                }
            )
        }
    ) {
        item { NoticeTitle(text = "模板") }
        item {
            AppearanceSettingsSection {
                if (templates.isEmpty()) {
                    EmptyText("暂无模板。先进入“回复模板管理”新增模板。")
                } else if (managedTemplateId != null) {
                    InfoRow("当前规则", templates.firstOrNull { it.id == managedTemplateId }?.name ?: managedTemplateId)
                    InfoRow("已选监听群", "${selectedGroups.size} 个；取消选中将恢复群专属/默认回复")
                } else {
                    NoticeChoice(
                        title = "选择模板",
                        summary = templates.firstOrNull { it.id == selectedTemplateId }?.let { describeGroupLeaveTemplate(it) } ?: "未选择",
                        options = templateOptions,
                        currentValue = selectedTemplateId,
                        onValueChanged = { selectedTemplateId = it }
                    )
                }
            }
        }
        item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "监听群") }
        item {
            AppearanceSettingsSection {
                NoticeInput("搜索监听群", "群名称 / 群聊备注 / 群号", query) { query = it }
            }
        }
        item {
            AppearanceSettingsSection {
                when {
                    loading -> EmptyText("正在载入监听群...")
                    error.isNotEmpty() -> EmptyText(error)
                    selectedIds.isEmpty() -> EmptyText("暂无监听群。先选择需要监听的群。")
                    visible.isEmpty() -> EmptyText("没有匹配结果")
                    else -> visible.forEachIndexed { index, option ->
                        NoticeSwitch(
                            checked = selectedGroups.contains(option.id),
                            title = option.label.ifBlank { option.id },
                            summary = groupLeaveGroupBindingSummary(option.id, option.id, bindings, templates, prefs),
                            onCheckedChange = { checked ->
                                selectedGroups = if (checked) selectedGroups + option.id else selectedGroups - option.id
                            }
                        )
                        if (index < visible.lastIndex) NoticeDivider()
                    }
                }
            }
        }
    }
    if (confirm) {
        WcxRuleConfirmDialog(
            title = "确认应用回复规则",
            message = "将为选中的 ${selectedGroups.size} 个监听群分配规则。已有规则可能被覆盖；取消此规则的绑定后会恢复原专属或默认回复。",
            confirmText = "确认",
            onDismiss = { confirm = false },
            onConfirm = {
                confirm = false
                val labels = groups.associate { it.id to it.label.ifBlank { it.id } }
                onSave(selectedGroups.map { groupId ->
                    GroupLeaveReplyTemplateBinding(
                        groupId = groupId,
                        label = labels[groupId] ?: bindings.firstOrNull { it.groupId == groupId }?.label ?: groupId,
                        templateId = selectedTemplateId
                    )
                })
            }
        )
    }

}

@Composable
internal fun GroupLeaveTemplateEditorPage(
    bindingCount: Int,
    context: Context,
    request: GroupLeaveTemplateEditorRequest,
    onBack: () -> Unit,
    onSave: (GroupLeaveReplyTemplate) -> Unit,
    onDelete: () -> Unit
) {
    var favoritePicker by remember { mutableStateOf<FavoritePickerRequest?>(null) }
    var name by remember(request) { mutableStateOf(request.template.name) }
    var enabled by remember(request) { mutableStateOf(request.template.enabled) }
    var joinEnabled by remember(request) { mutableStateOf(request.template.joinEnabled) }
    var leftEnabled by remember(request) { mutableStateOf(request.template.leftEnabled) }
    var promptType by remember(request) { mutableStateOf(request.template.promptType) }
    var bothOrder by remember(request) { mutableStateOf(request.template.bothOrder) }
    var joinText by remember(request) { mutableStateOf(request.template.joinText) }
    var leftText by remember(request) { mutableStateOf(request.template.leftText) }
    var joinCardTitle by remember(request) { mutableStateOf(request.template.joinCardTitle) }
    var joinCardDesc by remember(request) { mutableStateOf(request.template.joinCardDesc) }
    var leftCardTitle by remember(request) { mutableStateOf(request.template.leftCardTitle) }
    var leftCardDesc by remember(request) { mutableStateOf(request.template.leftCardDesc) }
    var mediaMode by remember(request) { mutableStateOf(request.template.mediaMode) }
    var mediaOrder by remember(request) { mutableStateOf(request.template.mediaOrder) }
    var mediaSequence by remember(request) { mutableStateOf(request.template.mediaSequence) }
    var joinImages by remember(request) { mutableStateOf(request.template.joinImages) }
    var leftImages by remember(request) { mutableStateOf(request.template.leftImages) }
    var joinVoices by remember(request) { mutableStateOf(request.template.joinVoices) }
    var leftVoices by remember(request) { mutableStateOf(request.template.leftVoices) }
    var joinEmojis by remember(request) { mutableStateOf(request.template.joinEmojis) }
    var leftEmojis by remember(request) { mutableStateOf(request.template.leftEmojis) }
    var joinVideos by remember(request) { mutableStateOf(request.template.joinVideos) }
    var leftVideos by remember(request) { mutableStateOf(request.template.leftVideos) }
    var joinFiles by remember(request) { mutableStateOf(request.template.joinFiles) }
    var leftFiles by remember(request) { mutableStateOf(request.template.leftFiles) }
    var joinFavorites by remember(request) { mutableStateOf(request.template.joinFavorites) }
    var leftFavorites by remember(request) { mutableStateOf(request.template.leftFavorites) }
    var delayMode by remember(request) { mutableStateOf(request.template.delayMode) }
    var promptDelay by remember(request) { mutableStateOf(request.template.promptDelayMs.coerceAtLeast(0).toString()) }
    var imageDelay by remember(request) { mutableStateOf(request.template.imageDelayMs.coerceAtLeast(0).toString()) }
    var voiceDelay by remember(request) { mutableStateOf(request.template.voiceDelayMs.coerceAtLeast(0).toString()) }
    var emojiDelay by remember(request) { mutableStateOf(request.template.emojiDelayMs.coerceAtLeast(0).toString()) }
    var videoDelay by remember(request) { mutableStateOf(request.template.videoDelayMs.coerceAtLeast(0).toString()) }
    var fileDelay by remember(request) { mutableStateOf(request.template.fileDelayMs.coerceAtLeast(0).toString()) }
    var favoriteDelay by remember(request) { mutableStateOf(request.template.favoriteDelayMs.coerceAtLeast(0).toString()) }
    var confirmDelete by remember(request) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val picker = favoritePicker
    if (picker != null) {
        RegisterSettingsBackHandler { favoritePicker = null }
        FavoritePickerPage(picker) { favoritePicker = null }
        return
    }
    SettingsListPanel(
        title = if (request.canDelete) "编辑回复模板" else "新增回复模板",
        state = listState,
        actions = {
            SettingsPanelActions(
                primaryText = "保存",
                onPrimaryClick = {
                    onSave(
                        GroupLeaveReplyTemplate(
                            id = request.template.id,
                            name = name.trim().ifBlank { "模板 ${request.index + 1}" },
                            enabled = enabled,
                            joinEnabled = joinEnabled,
                            leftEnabled = leftEnabled,
                            promptType = GroupLeaveMonitorSettings.normalizePromptType(promptType),
                            bothOrder = GroupLeaveMonitorSettings.normalizeBothOrder(bothOrder),
                            joinText = joinText,
                            leftText = leftText,
                            joinCardTitle = joinCardTitle,
                            joinCardDesc = joinCardDesc,
                            leftCardTitle = leftCardTitle,
                            leftCardDesc = leftCardDesc,
                            mediaMode = GroupLeaveMonitorSettings.normalizeMediaMode(mediaMode),
                            mediaOrder = GroupLeaveMonitorSettings.normalizeMediaOrder(mediaOrder),
                            mediaSequence = mediaSequence,
                            joinImages = joinImages,
                            leftImages = leftImages,
                            joinVoices = joinVoices,
                            leftVoices = leftVoices,
                            joinEmojis = joinEmojis,
                            leftEmojis = leftEmojis,
                            joinVideos = joinVideos,
                            leftVideos = leftVideos,
                            joinFiles = joinFiles,
                            leftFiles = leftFiles,
                            joinFavorites = joinFavorites,
                            leftFavorites = leftFavorites,
                            delayMode = GroupLeaveMonitorSettings.normalizeMode(delayMode),
                            promptDelayMs = promptDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_PROMPT_DELAY_MS,
                            imageDelayMs = imageDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
                            voiceDelayMs = voiceDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
                            emojiDelayMs = emojiDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
                            videoDelayMs = videoDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
                            fileDelayMs = fileDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
                            favoriteDelayMs = favoriteDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS
                        )
                    )
                },
                secondaryText = "返回",
                onSecondaryClick = onBack,
                middleText = if (request.canDelete) "删除" else null,
                onMiddleClick = if (request.canDelete) ({ confirmDelete = true }) else null
            )
        },
    ) {
        item { NoticeHint("模板单独保存，主页面取消不会撤销。") }
        item {
            AppearanceSettingsSection {
                NoticeInput("模板名称", "用于区分不同群回复配置", name) { name = it }
                NoticeDivider()
                NoticeSwitch(enabled, "启用模板", "关闭后绑定此模板的群不会按模板回复", onCheckedChange = { enabled = it })
            }
        }
        item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "事件") }
        item {
            AppearanceSettingsSection {
                NoticeSwitch(joinEnabled, "进群回复", "绑定群检测到成员进群时发送", onCheckedChange = { joinEnabled = it })
                NoticeDivider()
                NoticeSwitch(leftEnabled, "退群回复", "绑定群检测到成员退群时发送", onCheckedChange = { leftEnabled = it })
            }
        }
        item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "提示模板") }
        item {
            AppearanceSettingsSection {
                NoticeChoice(
                    title = "提示设置",
                    summary = groupPromptTypeWithGlobalLabel(promptType),
                    options = groupPromptTypeWithGlobalChoices(),
                    currentValue = promptType,
                    onValueChanged = { promptType = it }
                )
                if (promptType != GroupLeaveMonitorSettings.MODE_GLOBAL) {
                    if (promptType == GroupLeaveMonitorSettings.PROMPT_BOTH) {
                        NoticeDivider()
                        NoticeChoice(
                            title = "文本+卡片顺序",
                            summary = groupBothOrderLabel(bothOrder),
                            options = groupBothOrderChoices(),
                            currentValue = bothOrder,
                            onValueChanged = { bothOrder = it }
                        )
                    }
                    NoticeDivider()
                    NoticeVariableField("进群文本", "多个模板用 || 分隔随机选择", joinText, groupMemberTemplateVariables, minLines = 4) { joinText = it }
                    NoticeDivider()
                    NoticeVariableField("退群文本", "多个模板用 || 分隔随机选择", leftText, groupMemberTemplateVariables, minLines = 4) { leftText = it }
                    NoticeDivider()
                    NoticeVariableField("进群卡片标题", "支持变量", joinCardTitle, groupMemberTemplateVariables) { joinCardTitle = it }
                    NoticeDivider()
                    NoticeVariableField("进群卡片描述", "支持变量", joinCardDesc, groupMemberTemplateVariables, minLines = 3) { joinCardDesc = it }
                    NoticeDivider()
                    NoticeVariableField("退群卡片标题", "支持变量", leftCardTitle, groupMemberTemplateVariables) { leftCardTitle = it }
                    NoticeDivider()
                    NoticeVariableField("退群卡片描述", "支持变量", leftCardDesc, groupMemberTemplateVariables, minLines = 3) { leftCardDesc = it }
                }
            }
        }
        item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "媒体") }
        item {
            AppearanceSettingsSection {
                NoticeChoice(
                    title = "媒体设置",
                    summary = groupMediaModeLabel(mediaMode),
                    options = groupMediaModeChoices(),
                    currentValue = mediaMode,
                    onValueChanged = { mediaMode = it }
                )
                if (mediaMode == GroupLeaveMonitorSettings.MODE_CUSTOM) {
                    NoticeDivider()
                    NoticeChoice(
                        title = "媒体顺序",
                        summary = groupMediaOrderLabel(mediaOrder),
                        options = groupMediaOrderChoices(),
                        currentValue = mediaOrder,
                        onValueChanged = { mediaOrder = it }
                    )
                    NoticeDivider()
                    GroupMediaSequenceRows(mediaSequence) { mediaSequence = it }
                }
            }
        }
        if (mediaMode == GroupLeaveMonitorSettings.MODE_CUSTOM) {
            item { NoticeTitle(text = "进群媒体") }
            item {
                AppearanceSettingsSection {
                    GroupMemberMediaRow(context, "图片", joinImages, RedPacketRuleConfig.REPLY_IMAGE) { joinImages = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "语音", joinVoices, RedPacketRuleConfig.REPLY_VOICE) { joinVoices = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "表情", joinEmojis, RedPacketRuleConfig.REPLY_EMOJI) { joinEmojis = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "视频", joinVideos, RedPacketRuleConfig.REPLY_VIDEO) { joinVideos = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "文件", joinFiles, RedPacketRuleConfig.REPLY_FILE) { joinFiles = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "收藏", joinFavorites, RedPacketRuleConfig.REPLY_FAVORITE, onFavoritePicker = { favoritePicker = it }) { joinFavorites = it }
                }
            }
        }
        if (mediaMode == GroupLeaveMonitorSettings.MODE_CUSTOM) {
            item { NoticeTitle(text = "退群媒体") }
            item {
                AppearanceSettingsSection {
                    GroupMemberMediaRow(context, "图片", leftImages, RedPacketRuleConfig.REPLY_IMAGE) { leftImages = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "语音", leftVoices, RedPacketRuleConfig.REPLY_VOICE) { leftVoices = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "表情", leftEmojis, RedPacketRuleConfig.REPLY_EMOJI) { leftEmojis = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "视频", leftVideos, RedPacketRuleConfig.REPLY_VIDEO) { leftVideos = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "文件", leftFiles, RedPacketRuleConfig.REPLY_FILE) { leftFiles = it }
                    NoticeDivider()
                    GroupMemberMediaRow(context, "收藏", leftFavorites, RedPacketRuleConfig.REPLY_FAVORITE, onFavoritePicker = { favoritePicker = it }) { leftFavorites = it }
                }
            }
        }
        item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "延迟") }
        item {
            AppearanceSettingsSection {
                NoticeChoice(
                    title = "精细延迟",
                    summary = groupModeLabel(delayMode),
                    options = groupModeChoices(),
                    currentValue = delayMode,
                    onValueChanged = { delayMode = it }
                )
                if (delayMode == GroupLeaveMonitorSettings.MODE_CUSTOM) {
                    NoticeDivider()
                    NoticeNumber("提示延迟", "单位 ms", promptDelay) { promptDelay = it }
                    NoticeDivider()
                    NoticeNumber("图片延迟", "单位 ms", imageDelay) { imageDelay = it }
                    NoticeDivider()
                    NoticeNumber("语音延迟", "单位 ms", voiceDelay) { voiceDelay = it }
                    NoticeDivider()
                    NoticeNumber("表情延迟", "单位 ms", emojiDelay) { emojiDelay = it }
                    NoticeDivider()
                    NoticeNumber("视频延迟", "单位 ms", videoDelay) { videoDelay = it }
                    NoticeDivider()
                    NoticeNumber("文件延迟", "单位 ms", fileDelay) { fileDelay = it }
                    NoticeDivider()
                    NoticeNumber("收藏延迟", "单位 ms", favoriteDelay) { favoriteDelay = it }
                }
            }
        }
    }
    if (confirmDelete) {
        WcxRuleConfirmDialog(
            title = "删除模板",
            message = "将解除 ${bindingCount} 个群的绑定，恢复群专属或默认回复。监听群本身不会被删除。",
            confirmText = "确认删除",
            onDismiss = { confirmDelete = false },
            onConfirm = { confirmDelete = false; onDelete() },
            destructive = true
        )
    }
}

@Composable
internal fun GroupMemberGroupEditorPage(
    context: Context,
    sp: SharedPreferences,
    groupId: String,
    groupLabel: String,
    templates: List<GroupLeaveReplyTemplate>,
    templateBindings: List<GroupLeaveReplyTemplateBinding>,
    listState: LazyListState,
    onTemplateBindingsChanged: (List<GroupLeaveReplyTemplateBinding>) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    var confirmDelete by remember(groupId) { mutableStateOf(false) }
    val title = groupLabel.ifBlank { groupId }
    val boundBinding = templateBindings.firstOrNull { it.groupId == groupId }
    val boundTemplate = templates.firstOrNull { it.id == boundBinding?.templateId }
    val templateOptions = listOf(PopupChoice("不使用模板", "")) + templates.map { template ->
        PopupChoice(template.name.ifBlank { template.id }, template.id)
    }
    var favoritePicker by remember { mutableStateOf<FavoritePickerRequest?>(null) }
    var joinEnabled by rememberSaveable(groupId) {
        mutableStateOf(!parseIds(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_DISABLED_GROUPS, "").orEmpty()).contains(groupId))
    }
    var leftEnabled by rememberSaveable(groupId) {
        mutableStateOf(!parseIds(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_DISABLED_GROUPS, "").orEmpty()).contains(groupId))
    }
    val globalJoinText = groupMemberGlobalString(sp, GroupLeaveMonitorSettings.KEY_JOIN_TEXT, GroupLeaveMonitorSettings.DEFAULT_JOIN_TEXT)
    val globalLeftText = groupMemberGlobalString(sp, GroupLeaveMonitorSettings.KEY_LEFT_TEXT, GroupLeaveMonitorSettings.DEFAULT_LEFT_TEXT)
    val globalJoinCardTitle = groupMemberGlobalString(sp, GroupLeaveMonitorSettings.KEY_JOIN_CARD_TITLE, GroupLeaveMonitorSettings.DEFAULT_JOIN_CARD_TITLE)
    val globalJoinCardDesc = groupMemberGlobalString(sp, GroupLeaveMonitorSettings.KEY_JOIN_CARD_DESC, GroupLeaveMonitorSettings.DEFAULT_JOIN_CARD_DESC)
    val globalLeftCardTitle = groupMemberGlobalString(sp, GroupLeaveMonitorSettings.KEY_LEFT_CARD_TITLE, GroupLeaveMonitorSettings.DEFAULT_LEFT_CARD_TITLE)
    val globalLeftCardDesc = groupMemberGlobalString(sp, GroupLeaveMonitorSettings.KEY_LEFT_CARD_DESC, GroupLeaveMonitorSettings.DEFAULT_LEFT_CARD_DESC)
    var promptType by rememberSaveable(groupId) {
        mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_PROMPT_TYPE, groupId), GroupLeaveMonitorSettings.MODE_GLOBAL) ?: GroupLeaveMonitorSettings.MODE_GLOBAL)
    }
    var bothOrder by rememberSaveable(groupId) {
        mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_BOTH_ORDER, groupId), groupBothOrderGlobal(sp)) ?: groupBothOrderGlobal(sp))
    }
    var joinText by rememberSaveable(groupId) {
        mutableStateOf(groupMemberString(sp, GroupLeaveMonitorSettings.KEY_JOIN_TEXT, groupId, globalJoinText))
    }
    var leftText by rememberSaveable(groupId) {
        mutableStateOf(groupMemberString(sp, GroupLeaveMonitorSettings.KEY_LEFT_TEXT, groupId, globalLeftText))
    }
    var joinCardTitle by rememberSaveable(groupId) {
        mutableStateOf(groupMemberString(sp, GroupLeaveMonitorSettings.KEY_JOIN_CARD_TITLE, groupId, globalJoinCardTitle))
    }
    var joinCardDesc by rememberSaveable(groupId) {
        mutableStateOf(groupMemberString(sp, GroupLeaveMonitorSettings.KEY_JOIN_CARD_DESC, groupId, globalJoinCardDesc))
    }
    var leftCardTitle by rememberSaveable(groupId) {
        mutableStateOf(groupMemberString(sp, GroupLeaveMonitorSettings.KEY_LEFT_CARD_TITLE, groupId, globalLeftCardTitle))
    }
    var leftCardDesc by rememberSaveable(groupId) {
        mutableStateOf(groupMemberString(sp, GroupLeaveMonitorSettings.KEY_LEFT_CARD_DESC, groupId, globalLeftCardDesc))
    }
    var mediaMode by rememberSaveable(groupId) {
        mutableStateOf(sp.getString(groupMemberMediaModeKey(groupId), GroupLeaveMonitorSettings.MODE_GLOBAL) ?: GroupLeaveMonitorSettings.MODE_GLOBAL)
    }
    var mediaOrder by rememberSaveable(groupId) {
        mutableStateOf(groupMemberString(sp, GroupLeaveMonitorSettings.KEY_MEDIA_ORDER, groupId, sp.getString(GroupLeaveMonitorSettings.KEY_MEDIA_ORDER, GroupLeaveMonitorSettings.DEFAULT_MEDIA_ORDER) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_ORDER))
    }
    var mediaSequence by rememberSaveable(groupId) {
        mutableStateOf(groupMemberString(sp, GroupLeaveMonitorSettings.KEY_MEDIA_SEQUENCE, groupId, sp.getString(GroupLeaveMonitorSettings.KEY_MEDIA_SEQUENCE, GroupLeaveMonitorSettings.DEFAULT_MEDIA_SEQUENCE) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_SEQUENCE))
    }
    var joinImages by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_IMAGE_PATHS, groupId), "").orEmpty()) }
    var leftImages by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_IMAGE_PATHS, groupId), "").orEmpty()) }
    var joinVoices by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_VOICE_PATHS, groupId), "").orEmpty()) }
    var leftVoices by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_VOICE_PATHS, groupId), "").orEmpty()) }
    var joinEmojis by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_EMOJI_PATHS, groupId), "").orEmpty()) }
    var leftEmojis by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_EMOJI_PATHS, groupId), "").orEmpty()) }
    var joinVideos by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_VIDEO_PATHS, groupId), "").orEmpty()) }
    var leftVideos by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_VIDEO_PATHS, groupId), "").orEmpty()) }
    var joinFiles by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_FILE_PATHS, groupId), "").orEmpty()) }
    var leftFiles by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_FILE_PATHS, groupId), "").orEmpty()) }
    var joinFavorites by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_FAVORITE_PATHS, groupId), "").orEmpty()) }
    var leftFavorites by rememberSaveable(groupId) { mutableStateOf(sp.getString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_FAVORITE_PATHS, groupId), "").orEmpty()) }
    var delayMode by rememberSaveable(groupId) {
        mutableStateOf(sp.getString(groupMemberDelayModeKey(groupId), GroupLeaveMonitorSettings.MODE_GLOBAL) ?: GroupLeaveMonitorSettings.MODE_GLOBAL)
    }
    var promptDelay by rememberSaveable(groupId) { mutableStateOf(groupMemberIntString(sp, GroupLeaveMonitorSettings.KEY_PROMPT_DELAY_MS, groupId, GroupLeaveMonitorSettings.DEFAULT_PROMPT_DELAY_MS)) }
    var imageDelay by rememberSaveable(groupId) { mutableStateOf(groupMemberIntString(sp, GroupLeaveMonitorSettings.KEY_IMAGE_DELAY_MS, groupId, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)) }
    var voiceDelay by rememberSaveable(groupId) { mutableStateOf(groupMemberIntString(sp, GroupLeaveMonitorSettings.KEY_VOICE_DELAY_MS, groupId, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)) }
    var emojiDelay by rememberSaveable(groupId) { mutableStateOf(groupMemberIntString(sp, GroupLeaveMonitorSettings.KEY_EMOJI_DELAY_MS, groupId, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)) }
    var videoDelay by rememberSaveable(groupId) { mutableStateOf(groupMemberIntString(sp, GroupLeaveMonitorSettings.KEY_VIDEO_DELAY_MS, groupId, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)) }
    var fileDelay by rememberSaveable(groupId) { mutableStateOf(groupMemberIntString(sp, GroupLeaveMonitorSettings.KEY_FILE_DELAY_MS, groupId, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)) }
    var favoriteDelay by rememberSaveable(groupId) { mutableStateOf(groupMemberIntString(sp, GroupLeaveMonitorSettings.KEY_FAVORITE_DELAY_MS, groupId, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)) }
    val picker = favoritePicker
    if (picker != null) {
        RegisterSettingsBackHandler { favoritePicker = null }
        FavoritePickerPage(picker) { favoritePicker = null }
        return
    }
    SettingsListPanel(
        title = title,
        state = listState,
        actions = {
            if (boundTemplate != null) {
                SettingsPanelActions("返回", onBack)
            } else {
                SettingsPanelActions(
                    primaryText = "保存设置",
                    onPrimaryClick = {
                        sp.edit()
                            .putString(GroupLeaveMonitorSettings.KEY_JOIN_DISABLED_GROUPS, formatIds(updateGroupToggle(sp, GroupLeaveMonitorSettings.KEY_JOIN_DISABLED_GROUPS, groupId, joinEnabled)))
                            .putString(GroupLeaveMonitorSettings.KEY_LEFT_DISABLED_GROUPS, formatIds(updateGroupToggle(sp, GroupLeaveMonitorSettings.KEY_LEFT_DISABLED_GROUPS, groupId, leftEnabled)))
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_PROMPT_TYPE, groupId), promptType)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_BOTH_ORDER, groupId), bothOrder)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_TEXT, groupId), joinText)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_TEXT, groupId), leftText)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_CARD_TITLE, groupId), joinCardTitle)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_CARD_DESC, groupId), joinCardDesc)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_CARD_TITLE, groupId), leftCardTitle)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_CARD_DESC, groupId), leftCardDesc)
                            .putString(groupMemberMediaModeKey(groupId), mediaMode)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_MEDIA_ORDER, groupId), mediaOrder)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_MEDIA_SEQUENCE, groupId), mediaSequence)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_IMAGE_PATHS, groupId), joinImages)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_IMAGE_PATHS, groupId), leftImages)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_VOICE_PATHS, groupId), joinVoices)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_VOICE_PATHS, groupId), leftVoices)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_EMOJI_PATHS, groupId), joinEmojis)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_EMOJI_PATHS, groupId), leftEmojis)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_VIDEO_PATHS, groupId), joinVideos)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_VIDEO_PATHS, groupId), leftVideos)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_FILE_PATHS, groupId), joinFiles)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_FILE_PATHS, groupId), leftFiles)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_JOIN_FAVORITE_PATHS, groupId), joinFavorites)
                            .putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_LEFT_FAVORITE_PATHS, groupId), leftFavorites)
                            .putString(groupMemberDelayModeKey(groupId), delayMode)
                            .putInt(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_PROMPT_DELAY_MS, groupId), promptDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_PROMPT_DELAY_MS)
                            .putInt(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_IMAGE_DELAY_MS, groupId), imageDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                            .putInt(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_VOICE_DELAY_MS, groupId), voiceDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                            .putInt(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_EMOJI_DELAY_MS, groupId), emojiDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                            .putInt(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_VIDEO_DELAY_MS, groupId), videoDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                            .putInt(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_FILE_DELAY_MS, groupId), fileDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                            .putInt(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_FAVORITE_DELAY_MS, groupId), favoriteDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                            .apply()
                        Toast.makeText(context, "群专属设置已保存", Toast.LENGTH_SHORT).show()
                    },
                    secondaryText = "返回",
                    onSecondaryClick = onBack
                )
            }
        },
    ) {
        item { NoticeHint("模板绑定和方式选项立即生效，其他群专属参数需单独保存。") }
        item {
            AppearanceSettingsSection {
                if (templates.isEmpty()) {
                    EmptyText("暂无模板。先返回回复模板管理新增模板。")
                } else {
                    NoticeChoice(
                        title = "选择模板",
                        summary = boundTemplate?.let { describeGroupLeaveTemplate(it) }
                            ?: "不使用模板，配置本群专属设置",
                        options = templateOptions,
                        currentValue = boundTemplate?.id.orEmpty(),
                        onValueChanged = { templateId ->
                            val next = if (templateId.isBlank()) {
                                templateBindings.filterNot { it.groupId == groupId }
                            } else {
                                upsertGroupLeaveTemplateBindings(
                                    templateBindings,
                                    listOf(GroupLeaveReplyTemplateBinding(groupId, title, templateId))
                                )
                            }
                            onTemplateBindingsChanged(next)
                            Toast.makeText(
                                context,
                                if (templateId.isBlank()) "已取消模板绑定" else "模板已绑定",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    )
                }
            }
        }
        if (boundTemplate != null) {
            item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "群号") }
            item {
                AppearanceSettingsSection {
                    NoticeHint("$title · $groupId")
                }
            }
        } else {
            item { NoticeTitle(text = "事件") }
            item {
                AppearanceSettingsSection {
                    NoticeSwitch(joinEnabled, "进群回复", "该群检测到成员进群时发送", onCheckedChange = { joinEnabled = it })
                    NoticeDivider()
                    NoticeSwitch(leftEnabled, "退群回复", "该群检测到成员退群时发送", onCheckedChange = { leftEnabled = it })
                }
            }
            item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "提示模板") }
            item {
                AppearanceSettingsSection {
                    NoticeChoice(
                        title = "提示设置",
                        summary = groupPromptTypeWithGlobalLabel(promptType),
                        options = groupPromptTypeWithGlobalChoices(),
                        currentValue = promptType,
                        onValueChanged = {
                            promptType = it
                            sp.edit().putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_PROMPT_TYPE, groupId), it).apply()
                        }
                    )
                    if (promptType != GroupLeaveMonitorSettings.MODE_GLOBAL) {
                        if (promptType == GroupLeaveMonitorSettings.PROMPT_BOTH) {
                            NoticeDivider()
                            NoticeChoice(
                                title = "文本+卡片顺序",
                                summary = groupBothOrderLabel(bothOrder),
                                options = groupBothOrderChoices(),
                                currentValue = bothOrder,
                                onValueChanged = {
                                    bothOrder = it
                                    sp.edit().putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_BOTH_ORDER, groupId), it).apply()
                                }
                            )
                        }
                        NoticeDivider()
                        NoticeVariableField("进群文本", "多个模板用 || 分隔随机选择", joinText, groupMemberTemplateVariables, minLines = 4) { joinText = it }
                        NoticeDivider()
                        NoticeVariableField("退群文本", "多个模板用 || 分隔随机选择", leftText, groupMemberTemplateVariables, minLines = 4) { leftText = it }
                        NoticeDivider()
                        NoticeEntry("随机填充文本", "随机生成本群进群和退群文本") {
                            joinText = groupRandomJoinTexts[Random.nextInt(groupRandomJoinTexts.size)]
                            leftText = groupRandomLeftTexts[Random.nextInt(groupRandomLeftTexts.size)]
                            Toast.makeText(context, "已随机填充本群文本", Toast.LENGTH_SHORT).show()
                        }
                        NoticeDivider()
                        NoticeEntry("恢复全局文本", "用当前全局文本覆盖本群文本") {
                            joinText = globalJoinText
                            leftText = globalLeftText
                            Toast.makeText(context, "已恢复为全局文本", Toast.LENGTH_SHORT).show()
                        }
                        NoticeDivider()
                        NoticeVariableField("进群卡片标题", "支持变量", joinCardTitle, groupMemberTemplateVariables) { joinCardTitle = it }
                        NoticeDivider()
                        NoticeVariableField("进群卡片描述", "支持变量", joinCardDesc, groupMemberTemplateVariables, minLines = 3) { joinCardDesc = it }
                        NoticeDivider()
                        NoticeVariableField("退群卡片标题", "支持变量", leftCardTitle, groupMemberTemplateVariables) { leftCardTitle = it }
                        NoticeDivider()
                        NoticeVariableField("退群卡片描述", "支持变量", leftCardDesc, groupMemberTemplateVariables, minLines = 3) { leftCardDesc = it }
                        NoticeDivider()
                        NoticeEntry("随机填充卡片", "随机生成本群进群和退群卡片") {
                            joinCardTitle = groupRandomJoinCardTitles[Random.nextInt(groupRandomJoinCardTitles.size)]
                            joinCardDesc = groupRandomJoinCardDescs[Random.nextInt(groupRandomJoinCardDescs.size)]
                            leftCardTitle = groupRandomLeftCardTitles[Random.nextInt(groupRandomLeftCardTitles.size)]
                            leftCardDesc = groupRandomLeftCardDescs[Random.nextInt(groupRandomLeftCardDescs.size)]
                            Toast.makeText(context, "已随机填充本群卡片", Toast.LENGTH_SHORT).show()
                        }
                        NoticeDivider()
                        NoticeEntry("恢复全局卡片", "用当前全局卡片覆盖本群卡片") {
                            joinCardTitle = globalJoinCardTitle
                            joinCardDesc = globalJoinCardDesc
                            leftCardTitle = globalLeftCardTitle
                            leftCardDesc = globalLeftCardDesc
                            Toast.makeText(context, "已恢复为全局卡片", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "媒体") }
            item {
                AppearanceSettingsSection {
                    NoticeChoice(
                        title = "媒体设置",
                        summary = groupMediaModeLabel(mediaMode),
                        options = groupMediaModeChoices(),
                        currentValue = mediaMode,
                        onValueChanged = {
                            mediaMode = it
                            sp.edit().putString(groupMemberMediaModeKey(groupId), it).apply()
                        }
                    )
                    if (mediaMode == GroupLeaveMonitorSettings.MODE_CUSTOM) {
                        NoticeDivider()
                        NoticeChoice(
                            title = "媒体顺序",
                            summary = groupMediaOrderLabel(mediaOrder),
                            options = groupMediaOrderChoices(),
                            currentValue = mediaOrder,
                            onValueChanged = {
                                mediaOrder = it
                                sp.edit().putString(groupMemberGroupKey(GroupLeaveMonitorSettings.KEY_MEDIA_ORDER, groupId), it).apply()
                            }
                        )
                        NoticeDivider()
                        GroupMediaSequenceRows(mediaSequence) { mediaSequence = it }
                    }
                }
            }
            if (mediaMode == GroupLeaveMonitorSettings.MODE_CUSTOM) {
                item { NoticeTitle(text = "进群媒体") }
                item {
                    AppearanceSettingsSection {
                        GroupMemberMediaRow(context, "图片", joinImages, RedPacketRuleConfig.REPLY_IMAGE) { joinImages = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "语音", joinVoices, RedPacketRuleConfig.REPLY_VOICE) { joinVoices = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "表情", joinEmojis, RedPacketRuleConfig.REPLY_EMOJI) { joinEmojis = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "视频", joinVideos, RedPacketRuleConfig.REPLY_VIDEO) { joinVideos = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "文件", joinFiles, RedPacketRuleConfig.REPLY_FILE) { joinFiles = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "收藏", joinFavorites, RedPacketRuleConfig.REPLY_FAVORITE, onFavoritePicker = { favoritePicker = it }) { joinFavorites = it }
                    }
                }
            }
            if (mediaMode == GroupLeaveMonitorSettings.MODE_CUSTOM) {
                item { NoticeTitle(text = "退群媒体") }
                item {
                    AppearanceSettingsSection {
                        GroupMemberMediaRow(context, "图片", leftImages, RedPacketRuleConfig.REPLY_IMAGE) { leftImages = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "语音", leftVoices, RedPacketRuleConfig.REPLY_VOICE) { leftVoices = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "表情", leftEmojis, RedPacketRuleConfig.REPLY_EMOJI) { leftEmojis = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "视频", leftVideos, RedPacketRuleConfig.REPLY_VIDEO) { leftVideos = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "文件", leftFiles, RedPacketRuleConfig.REPLY_FILE) { leftFiles = it }
                        NoticeDivider()
                        GroupMemberMediaRow(context, "收藏", leftFavorites, RedPacketRuleConfig.REPLY_FAVORITE, onFavoritePicker = { favoritePicker = it }) { leftFavorites = it }
                    }
                }
            }
            item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "延迟") }
            item {
                AppearanceSettingsSection {
                    NoticeChoice(
                        title = "精细延迟",
                        summary = groupModeLabel(delayMode),
                        options = groupModeChoices(),
                        currentValue = delayMode,
                        onValueChanged = {
                            delayMode = it
                            sp.edit().putString(groupMemberDelayModeKey(groupId), it).apply()
                        }
                    )
                    if (delayMode == GroupLeaveMonitorSettings.MODE_CUSTOM) {
                        NoticeDivider()
                        NoticeNumber("提示延迟", "单位 ms", promptDelay) { promptDelay = it }
                        NoticeDivider()
                        NoticeNumber("图片延迟", "单位 ms", imageDelay) { imageDelay = it }
                        NoticeDivider()
                        NoticeNumber("语音延迟", "单位 ms", voiceDelay) { voiceDelay = it }
                        NoticeDivider()
                        NoticeNumber("表情延迟", "单位 ms", emojiDelay) { emojiDelay = it }
                        NoticeDivider()
                        NoticeNumber("视频延迟", "单位 ms", videoDelay) { videoDelay = it }
                        NoticeDivider()
                        NoticeNumber("文件延迟", "单位 ms", fileDelay) { fileDelay = it }
                        NoticeDivider()
                        NoticeNumber("收藏延迟", "单位 ms", favoriteDelay) { favoriteDelay = it }
                    }
                }
            }
        }
        item { NoticeTitle(modifier = Modifier.padding(top = 10.dp), text = "操作") }
        item {
            AppearanceSettingsSection {
                NoticeEntry("删除当前群", "移除监听、模板绑定和本群专属设置") {
                    confirmDelete = true
                }
            }
        }
    }
    if (confirmDelete) {
        WcxRuleConfirmDialog(
            title = "删除当前群？",
            message = "立即移除监听、模板绑定和本群专属设置。此操作不可撤销。",
            confirmText = "确认删除",
            onDismiss = { confirmDelete = false },
            onConfirm = { confirmDelete = false; onDelete() },
            destructive = true,
        )
    }
}
