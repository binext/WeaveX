package com.binext.weavex.features.items.contacts

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.binext.weavex.ui.content.*
import com.binext.weavex.ui.utils.showSettingsDialog
import h.Hchat.hooks.items.groupleave.GroupLeaveMonitorSettings
import h.Hchat.hooks.items.membertitle.MemberTitleStore
import h.Hchat.hooks.items.payment.core.RedPacketRuleConfig
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.miuix.*

private sealed class GroupLeaveRoute {
    object Main : GroupLeaveRoute()
    object GroupManager : GroupLeaveRoute()
    object TemplateManager : GroupLeaveRoute()
    object BatchTemplateBinding : GroupLeaveRoute()
    data class TemplateEditor(val request: GroupLeaveTemplateEditorRequest) : GroupLeaveRoute()
    data class GroupEditor(val groupId: String, val label: String) : GroupLeaveRoute()
    data class ContactPicker(val request: ContactPickerRequest) : GroupLeaveRoute()
    data class FavoritePicker(val request: FavoritePickerRequest) : GroupLeaveRoute()
}

internal fun showGroupNoticeSettings(host: Context) {
    // 文件选择器需要宿主 Activity，不能把弹窗的主题包装 Context 当作宿主。
    showSettingsDialog(host) {
        val back = remember { SettingsBackHandlerRegistry() }
        DisposableEffect(back) {
            navigateBack = back::handle
            onDispose {
                navigateBack = null
                back.clear()
            }
        }
        CompositionLocalProvider(
            LocalSettingsBackHandlerRegistry provides back,
            LocalPanelPicker provides true,
            LocalWcxRuleStyle provides true,
        ) {
            HchatMiuixTheme(host) { GroupNoticeEditor(host, onDismiss) }
        }
    }
}

@Composable
private fun GroupNoticePreview(value: String, wxidColor: String, invite: Boolean) {
    val palette = com.binext.weavex.ui.style.WxPalette
    val color = Color(MemberTitleStore.parseColor(wxidColor.substringBefore(','))
        ?: android.graphics.Color.parseColor(GroupLeaveMonitorSettings.DEFAULT_WXID_COLOR))
    val links = if (invite) mapOf("%inviterWxid%" to "wxid_inviter", "%inviteeWxid%" to "wxid_invitee")
        else mapOf("%userWxid%" to "wxid_example")
    val examples = if (invite) mapOf(
        "%inviterName%" to "李四", "%inviterGroupNickname%" to "李四",
        "%inviteeName%" to "张三", "%inviteeGroupNickname%" to "张三", "%inviteCount%" to "3"
    ) else mapOf(
        "%displayName%" to "张三", "%groupNickname%" to "张三", "%userName%" to "张三",
        "%remarkName%" to "同事"
    )
    val values = examples + mapOf("%groupName%" to "示例群", "%time%" to "2026-12-26 19:30:00")
    // 与运行时相同：按完整变量一次替换，不对替换后的名称继续解释变量。
    val tokenPattern = Regex((values.keys + links.keys).sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) })
    val preview = buildAnnotatedString {
        var offset = 0
        tokenPattern.findAll(value).forEach { match ->
            append(value.substring(offset, match.range.first))
            val link = links[match.value]
            if (link != null) withStyle(SpanStyle(color = color)) { append(link) }
            else append(values[match.value].orEmpty())
            offset = match.range.last + 1
        }
        append(value.substring(offset))
    }
    SettingsPreview("本地预览") {
        Text(
            text = preview,
            modifier = Modifier.fillMaxWidth(),
            color = palette.textSecondary(),
            fontSize = 12.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun GroupNoticeEditor(context: Context, onBack: () -> Unit) {
    val sp = remember { HchatStorage.preferences(context, GroupLeaveMonitorSettings.PREFS_NAME) }
    var replyEnabled by remember { mutableStateOf(sp.getBoolean(GroupLeaveMonitorSettings.KEY_REPLY_ENABLE, GroupLeaveMonitorSettings.DEFAULT_REPLY_ENABLE)) }
    var details by remember { mutableStateOf(NoticeDetails.read(sp)) }
    var pages by remember { mutableStateOf(emptyList<NoticeEdit>()) }
    val current = pages.lastOrNull()
    val detailTitle = current?.page?.title
    fun openDetail(page: NoticePage) {
        pages = pages + NoticeEdit(page, details)
    }
    fun closeDetail(keep: Boolean) {
        val top = pages.lastOrNull() ?: return
        if (!keep) details = top.before
        pages = pages.dropLast(1)
    }
    fun cancelDetail() = closeDetail(keep = false)
    var groupPicker by remember { mutableStateOf<ContactPickerRequest?>(null) }
    var favoritePicker by remember { mutableStateOf<FavoritePickerRequest?>(null) }
    var showGroupManager by remember { mutableStateOf(false) }
    var showTemplateManager by remember { mutableStateOf(false) }
    var showBatchTemplateBinding by remember { mutableStateOf(false) }
    var managedGroupTemplateId by remember { mutableStateOf<String?>(null) }
    var groupEditor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var templateEditor by remember { mutableStateOf<GroupLeaveTemplateEditorRequest?>(null) }
    var replyTemplates by remember {
        mutableStateOf(GroupLeaveMonitorSettings.parseTemplates(sp.getString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATES, "").orEmpty()))
    }
    var replyTemplateBindings by remember {
        mutableStateOf(GroupLeaveMonitorSettings.parseBindings(sp.getString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATE_BINDINGS, "").orEmpty()))
    }
    var leaveNoticeEnabled by remember {
        mutableStateOf(sp.getBoolean(GroupLeaveMonitorSettings.KEY_ENABLE, GroupLeaveMonitorSettings.DEFAULT_ENABLE))
    }
    var inviteNoticeEnabled by remember {
        mutableStateOf(
            sp.getBoolean(
                GroupLeaveMonitorSettings.KEY_INVITE_DETAIL_ENABLE,
                GroupLeaveMonitorSettings.DEFAULT_INVITE_DETAIL_ENABLE
            )
        )
    }
    var noticeScope by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_NOTICE_SCOPE, GroupLeaveMonitorSettings.DEFAULT_NOTICE_SCOPE) ?: GroupLeaveMonitorSettings.DEFAULT_NOTICE_SCOPE)
    }
    var noticeGroups by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_NOTICE_GROUPS, "").orEmpty().replace(',', '|')) }
    var listenGroups by remember {
        mutableStateOf(readReplyGroups(sp))
    }
    var addedMediaType by remember(detailTitle) { mutableStateOf("") }
    val detailListStates = remember { mutableMapOf<String?, LazyListState>() }
    val groupEditorListStates = remember { mutableMapOf<String, LazyListState>() }
    // 监听群、模板和单群设置由各自的确认操作保存。
    fun draft() = mapOf<String, Any>(
        GroupLeaveMonitorSettings.KEY_REPLY_ENABLE to replyEnabled,
        GroupLeaveMonitorSettings.KEY_JOIN_REPLY_ENABLE to details.joinEnabled,
        GroupLeaveMonitorSettings.KEY_LEFT_REPLY_ENABLE to details.leftEnabled,
        GroupLeaveMonitorSettings.KEY_ENABLE to leaveNoticeEnabled,
        GroupLeaveMonitorSettings.KEY_LEAVE_NOTICE_TEXT to details.leaveNoticeText,
        GroupLeaveMonitorSettings.KEY_INVITE_DETAIL_ENABLE to inviteNoticeEnabled,
        GroupLeaveMonitorSettings.KEY_INVITE_NOTICE_TEXT to details.inviteNoticeText,
        GroupLeaveMonitorSettings.KEY_NOTICE_SCOPE to noticeScope,
        GroupLeaveMonitorSettings.KEY_NOTICE_GROUPS to noticeGroups,
        GroupLeaveMonitorSettings.KEY_WXID_COLOR to details.wxidColor,
        GroupLeaveMonitorSettings.KEY_DELAY_SECONDS to details.delaySeconds,
        GroupLeaveMonitorSettings.KEY_PROMPT_TYPE to details.promptType,
        GroupLeaveMonitorSettings.KEY_BOTH_ORDER to details.bothOrder,
        GroupLeaveMonitorSettings.KEY_JOIN_TEXT to details.joinText,
        GroupLeaveMonitorSettings.KEY_LEFT_TEXT to details.leftText,
        GroupLeaveMonitorSettings.KEY_JOIN_CARD_TITLE to details.joinCardTitle,
        GroupLeaveMonitorSettings.KEY_JOIN_CARD_DESC to details.joinCardDesc,
        GroupLeaveMonitorSettings.KEY_LEFT_CARD_TITLE to details.leftCardTitle,
        GroupLeaveMonitorSettings.KEY_LEFT_CARD_DESC to details.leftCardDesc,
        GroupLeaveMonitorSettings.KEY_MEDIA_ORDER to details.mediaOrder,
        GroupLeaveMonitorSettings.KEY_MEDIA_SEQUENCE to details.mediaSequence,
        GroupLeaveMonitorSettings.KEY_JOIN_IMAGE_PATHS to details.joinImages,
        GroupLeaveMonitorSettings.KEY_LEFT_IMAGE_PATHS to details.leftImages,
        GroupLeaveMonitorSettings.KEY_JOIN_VOICE_PATHS to details.joinVoices,
        GroupLeaveMonitorSettings.KEY_LEFT_VOICE_PATHS to details.leftVoices,
        GroupLeaveMonitorSettings.KEY_JOIN_EMOJI_PATHS to details.joinEmojis,
        GroupLeaveMonitorSettings.KEY_LEFT_EMOJI_PATHS to details.leftEmojis,
        GroupLeaveMonitorSettings.KEY_JOIN_VIDEO_PATHS to details.joinVideos,
        GroupLeaveMonitorSettings.KEY_LEFT_VIDEO_PATHS to details.leftVideos,
        GroupLeaveMonitorSettings.KEY_JOIN_FILE_PATHS to details.joinFiles,
        GroupLeaveMonitorSettings.KEY_LEFT_FILE_PATHS to details.leftFiles,
        GroupLeaveMonitorSettings.KEY_JOIN_FAVORITE_PATHS to details.joinFavorites,
        GroupLeaveMonitorSettings.KEY_LEFT_FAVORITE_PATHS to details.leftFavorites,
        GroupLeaveMonitorSettings.KEY_PROMPT_DELAY_MS to details.promptDelay,
        GroupLeaveMonitorSettings.KEY_IMAGE_DELAY_MS to details.imageDelay,
        GroupLeaveMonitorSettings.KEY_VOICE_DELAY_MS to details.voiceDelay,
        GroupLeaveMonitorSettings.KEY_EMOJI_DELAY_MS to details.emojiDelay,
        GroupLeaveMonitorSettings.KEY_VIDEO_DELAY_MS to details.videoDelay,
        GroupLeaveMonitorSettings.KEY_FILE_DELAY_MS to details.fileDelay,
        GroupLeaveMonitorSettings.KEY_FAVORITE_DELAY_MS to details.favoriteDelay,
    )
    val editor = remember { GroupNoticeDraft(sp, draft()) }
    var pendingGroups by remember { mutableStateOf<String?>(null) }
    val managerList = rememberLazyListState()
    val managerSearch = remember { mutableStateOf("") }
    val templatesList = rememberLazyListState()

    val route = when {
        templateEditor != null -> GroupLeaveRoute.TemplateEditor(templateEditor!!)
        groupEditor != null -> GroupLeaveRoute.GroupEditor(groupEditor!!.first, groupEditor!!.second)
        showBatchTemplateBinding -> GroupLeaveRoute.BatchTemplateBinding
        showTemplateManager -> GroupLeaveRoute.TemplateManager
        favoritePicker != null -> GroupLeaveRoute.FavoritePicker(favoritePicker!!)
        groupPicker != null -> GroupLeaveRoute.ContactPicker(groupPicker!!)
        showGroupManager -> GroupLeaveRoute.GroupManager
        else -> GroupLeaveRoute.Main
    }

    val innerBack: (() -> Unit)? = when {
        templateEditor != null -> ({ templateEditor = null })
        groupEditor != null -> ({ groupEditor = null })
        showBatchTemplateBinding -> ({ showBatchTemplateBinding = false; managedGroupTemplateId = null })
        showTemplateManager -> ({ showTemplateManager = false })
        favoritePicker != null -> ({ favoritePicker = null })
        groupPicker != null -> ({ groupPicker = null })
        showGroupManager -> ({ showGroupManager = false })
        detailTitle != null -> ::cancelDetail
        else -> null
    }
    RegisterSettingsBackHandler(innerBack)

    pendingGroups?.let { next ->
        val oldIds = parseIds(listenGroups)
        val newIds = parseIds(next)
        WcxRuleConfirmDialog(
            title = "更新监听群？",
            message = "新增 ${(newIds - oldIds).size} 个，移除 ${(oldIds - newIds).size} 个，更新后共 ${newIds.size} 个群。" +
                "确认后独立保存，取消主页面不会撤销。已开启自动回复时，新监听群可能收到消息。移出监听保留原有配置。",
            confirmText = "保存名单",
            onDismiss = { pendingGroups = null },
            onConfirm = {
                pendingGroups = null
                val result = saveReplyGroups(sp, listenGroups, next)
                if (result == null) listenGroups = next
                Toast.makeText(context, result ?: "监听群已保存", Toast.LENGTH_SHORT).show()
            },
        )
    }

    when (val currentRoute = route) {
        is GroupLeaveRoute.ContactPicker -> {
            val request = currentRoute.request
            ContactPickerPage(
                context = context,
                request = request,
                onBack = { groupPicker = null },
                onConfirm = { selected ->
                    request.onValue(formatIds(selected.map { it.id }))
                    groupPicker = null
                }
            )
        }
        is GroupLeaveRoute.FavoritePicker -> {
            FavoritePickerPage(
                request = currentRoute.request,
                onBack = { favoritePicker = null }
            )
        }
        GroupLeaveRoute.GroupManager -> {
            GroupMemberGroupManagerPage(
                listState = managerList,
                search = managerSearch,
                context = context,
                listenGroups = listenGroups,
                templates = replyTemplates,
                templateBindings = replyTemplateBindings,
                onBack = { showGroupManager = false },
                onOpenTemplates = { showTemplateManager = true },
                onBatchApplyTemplate = { showBatchTemplateBinding = true },
                onDeleteGroups = { targets ->
                    val targetIds = targets.mapTo(HashSet()) { it.id }
                    val nextListenGroups = formatIds(parseIds(listenGroups) - targetIds)
                    val nextBindings = replyTemplateBindings.filterNot { it.groupId in targetIds }
                    targetIds.forEach { groupId ->
                        deleteGroupMemberConfiguration(sp, groupId, nextListenGroups, nextBindings)
                        groupEditorListStates.remove(groupId)
                    }
                    listenGroups = nextListenGroups
                    replyTemplateBindings = nextBindings
                    Toast.makeText(context, "已删除 ${targets.size} 个监听群", Toast.LENGTH_SHORT).show()
                },
                onPickGroups = {
                    groupPicker = ContactPickerRequest(
                        title = "选择监听群",
                        mode = ContactPickerMode.GROUPS,
                        multiSelect = true,
                        existingValue = listenGroups,
                        onValue = { next ->
                            if (parseIds(next) != parseIds(listenGroups)) pendingGroups = next
                        }
                    )
                },
                onOpenGroup = { id, label -> groupEditor = id to label }
            )
        }
        is GroupLeaveRoute.GroupEditor -> {
            GroupMemberGroupEditorPage(
                context = context,
                sp = sp,
                groupId = currentRoute.groupId,
                groupLabel = currentRoute.label,
                templates = replyTemplates,
                templateBindings = replyTemplateBindings,
                listState = groupEditorListStates.getOrPut(currentRoute.groupId) { LazyListState() },
                onTemplateBindingsChanged = { next ->
                    replyTemplateBindings = next
                    sp.edit()
                        .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATE_BINDINGS, GroupLeaveMonitorSettings.encodeBindings(next))
                        .apply()
                },
                onDelete = {
                    val nextListenGroups = formatIds(parseIds(listenGroups) - currentRoute.groupId)
                    val nextBindings = replyTemplateBindings.filterNot { it.groupId == currentRoute.groupId }
                    deleteGroupMemberConfiguration(
                        sp,
                        currentRoute.groupId,
                        nextListenGroups,
                        nextBindings
                    )
                    listenGroups = nextListenGroups
                    replyTemplateBindings = nextBindings
                    groupEditorListStates.remove(currentRoute.groupId)
                    Toast.makeText(context, "群配置已删除", Toast.LENGTH_SHORT).show()
                    groupEditor = null
                },
                onBack = { groupEditor = null }
            )
        }
        GroupLeaveRoute.TemplateManager -> {
            GroupLeaveTemplateListPage(
                listState = templatesList,
                templates = replyTemplates,
                bindings = replyTemplateBindings,
                onManageGroups = { id -> managedGroupTemplateId = id; showBatchTemplateBinding = true },
                onBack = { showTemplateManager = false },
                onOpenTemplate = { index, template ->
                    templateEditor = GroupLeaveTemplateEditorRequest(index, template, canDelete = true)
                },
                onAddTemplate = {
                    templateEditor = GroupLeaveTemplateEditorRequest(
                        replyTemplates.size,
                        newGroupLeaveTemplate(replyTemplates.size + 1, sp),
                        canDelete = false
                    )
                }
            )
        }
        GroupLeaveRoute.BatchTemplateBinding -> {
            GroupLeaveBatchTemplateBindingPage(
                context = context,
                listenGroups = listenGroups,
                templates = replyTemplates,
                bindings = replyTemplateBindings,
                managedTemplateId = managedGroupTemplateId,
                onBack = { showBatchTemplateBinding = false; managedGroupTemplateId = null },
                onSave = { additions ->
                    val selected = additions.mapTo(hashSetOf()) { it.groupId }
                    val base = if (managedGroupTemplateId == null) replyTemplateBindings else
                        replyTemplateBindings.filterNot { it.templateId == managedGroupTemplateId && it.groupId in parseIds(listenGroups) && it.groupId !in selected }
                    val next = upsertGroupLeaveTemplateBindings(base, additions)
                    replyTemplateBindings = next
                    sp.edit()
                        .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATE_BINDINGS, GroupLeaveMonitorSettings.encodeBindings(next))
                        .apply()
                    Toast.makeText(context, "模板已套用到 ${additions.size} 个群", Toast.LENGTH_SHORT).show()
                    showBatchTemplateBinding = false
                    managedGroupTemplateId = null
                }
            )
        }
        is GroupLeaveRoute.TemplateEditor -> {
            val request = currentRoute.request
            GroupLeaveTemplateEditorPage(
                bindingCount = replyTemplateBindings.count { it.templateId == request.template.id },
                context = context,
                request = request,
                onBack = { templateEditor = null },
                onSave = { updated ->
                    val next = if (request.index in replyTemplates.indices) {
                        replyTemplates.toMutableList().also { it[request.index] = updated }
                    } else {
                        replyTemplates + updated
                    }
                    replyTemplates = next
                    sp.edit()
                        .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATES, GroupLeaveMonitorSettings.encodeTemplates(next))
                        .apply()
                    Toast.makeText(context, "模板已保存", Toast.LENGTH_SHORT).show()
                    templateEditor = null
                },
                onDelete = {
                    if (request.index in replyTemplates.indices) {
                        val deletedId = replyTemplates[request.index].id
                        val nextTemplates = replyTemplates.toMutableList().also { it.removeAt(request.index) }
                        val nextBindings = replyTemplateBindings.filterNot { it.templateId == deletedId }
                        replyTemplates = nextTemplates
                        replyTemplateBindings = nextBindings
                        sp.edit()
                            .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATES, GroupLeaveMonitorSettings.encodeTemplates(nextTemplates))
                            .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATE_BINDINGS, GroupLeaveMonitorSettings.encodeBindings(nextBindings))
                            .apply()
                        Toast.makeText(context, "模板已删除", Toast.LENGTH_SHORT).show()
                    }
                    templateEditor = null
                }
            )
        }
        GroupLeaveRoute.Main -> key(detailTitle) {
            val listState = detailListStates.getOrPut(detailTitle) { LazyListState() }
            SettingsListPanel(
                title = detailTitle ?: "群成员变动提醒",
                hint = if (detailTitle != null) "返回放弃本页修改，完成后需在主页面保存" else null,
                state = listState,
                actions = {
                    if (detailTitle == null) {
                        SettingsPanelActions("保存", {
                            val error = editor.save(draft())
                            if (error == null) onBack()
                            else Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                        }, "取消", onBack)
                    } else {
                        SettingsPanelActions("完成", {
                            if (current.page == NoticePage.Style && MemberTitleStore.cleanColor(details.wxidColor).isEmpty()) {
                                Toast.makeText(context, "请输入六位或八位十六进制颜色", Toast.LENGTH_SHORT).show()
                            } else closeDetail(keep = true)
                        }, "返回", ::cancelDetail,
                            reset = if (current.page == NoticePage.Style) {
                                SettingsReset("将恢复退群和邀请详情两份消息模板（含未开启的模板）及微信号链接颜色。") {
                                    details = details.copy(
                                        leaveNoticeText = GroupLeaveMonitorSettings.DEFAULT_LEAVE_NOTICE_TEXT,
                                        inviteNoticeText = GroupLeaveMonitorSettings.DEFAULT_INVITE_NOTICE_TEXT,
                                        wxidColor = GroupLeaveMonitorSettings.DEFAULT_WXID_COLOR,
                                    )
                                }
                            } else null,
                        )
                    }
                },
            ) {
                if (detailTitle == null) {
                    item {
                        AppearanceSettingsSection("本地系统消息") {
                            AppearanceSettingsSwitch("退群系统消息", leaveNoticeEnabled) { leaveNoticeEnabled = it }
                            AppearanceSettingsSwitch("进群邀请详情", inviteNoticeEnabled) { inviteNoticeEnabled = it }
                            SettingsHint("仅在本机显示，两项共用群范围。")
                            if (leaveNoticeEnabled || inviteNoticeEnabled) {
                                val all = GroupLeaveMonitorSettings.NOTICE_SCOPE_ALL
                                val specific = GroupLeaveMonitorSettings.NOTICE_SCOPE_SPECIFIC
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsChoice("全部群", noticeScope != specific, Modifier.weight(1f), singleChoice = true) { noticeScope = all }
                                    SettingsChoice("指定群", noticeScope == specific, Modifier.weight(1f), singleChoice = true) { noticeScope = specific }
                                }
                                if (noticeScope == specific) {
                                    SettingsValueEntry("适用群聊", systemNoticeGroupSummary(noticeGroups)) {
                                        groupPicker = ContactPickerRequest(
                                            title = "选择适用群聊",
                                            mode = ContactPickerMode.GROUPS,
                                            multiSelect = true,
                                            existingValue = noticeGroups,
                                            onValue = { noticeGroups = it },
                                        )
                                    }
                                }
                                SettingsValueEntry("提醒消息样式", "模板与颜色") { openDetail(NoticePage.Style) }
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(12.dp))
                        AppearanceSettingsSection("群内自动回复") {
                            AppearanceSettingsSwitch("启用自动回复", replyEnabled) { replyEnabled = it }
                            SettingsHint("保存开启后，会向监听群发送真实消息。监听群和模板单独保存。")
                            if (replyEnabled) {
                                SettingsValueEntry("监听群管理", groupSelectionSummary(listenGroups)) { showGroupManager = true }
                                SettingsValueEntry("个性化回复规则", "${replyTemplates.size} 个规则") { showTemplateManager = true }
                                SettingsValueEntry("默认进群回复", if (details.joinEnabled) "已启用" else "未启用") { openDetail(NoticePage.Join) }
                                SettingsValueEntry("默认退群回复", if (details.leftEnabled) "已启用" else "未启用") { openDetail(NoticePage.Leave) }
                                SettingsValueEntry("发送方式与延迟", null) { openDetail(NoticePage.Delivery) }
                            }
                        }
                    }
                }
                if (current?.page == NoticePage.Style) {
                    item {
                        AppearanceSettingsSection {
                            if (leaveNoticeEnabled) {
                                SettingsVariableField(
                                    "退群系统消息模板",
                                    "wxid变量会生成可点击资料链接",
                                    details.leaveNoticeText,
                                    groupLeaveNoticeVariables,
                                    minLines = 3,
                                    multipleFields = leaveNoticeEnabled && inviteNoticeEnabled,
                                ) { details = details.copy(leaveNoticeText = it) }
                                GroupNoticePreview(details.leaveNoticeText, details.wxidColor, invite = false)
                                SettingsDivider()
                            }
                            if (inviteNoticeEnabled) {
                                SettingsVariableField(
                                    "邀请详情系统消息模板",
                                    "邀请者和被邀请者wxid会生成可点击资料链接",
                                    details.inviteNoticeText,
                                    groupInviteNoticeVariables,
                                    minLines = 4,
                                    multipleFields = leaveNoticeEnabled && inviteNoticeEnabled,
                                ) { details = details.copy(inviteNoticeText = it) }
                                GroupNoticePreview(details.inviteNoticeText, details.wxidColor, invite = true)
                                SettingsDivider()
                            }
                            WeColorField("微信号链接颜色", details.wxidColor, { details = details.copy(wxidColor = it) }, Modifier.fillMaxWidth())
                        }
                    }
                }
                if (replyEnabled && current?.page == NoticePage.Join) {
                    item { SettingsSectionTitle(text = "进群回复内容") }
                    item {
                        AppearanceSettingsSection {
                            SettingsSwitch(details.joinEnabled, "启用进群回复", "仅影响默认策略；模板可覆盖") { details = details.copy(joinEnabled = it) }
                            SettingsDivider()
                            SettingsVariableField("进群文本", "多个模板用 || 分隔随机选择", details.joinText, groupMemberTemplateVariables, minLines = 4) { details = details.copy(joinText = it) }
                            SettingsDivider()
                            SettingsVariableField("进群卡片标题", "支持变量", details.joinCardTitle, groupMemberTemplateVariables) { details = details.copy(joinCardTitle = it) }
                            SettingsDivider()
                            SettingsVariableField("进群卡片描述", "支持变量", details.joinCardDesc, groupMemberTemplateVariables, minLines = 3) { details = details.copy(joinCardDesc = it) }
                            SettingsDivider()
                        }
                    }
                    item { SettingsSectionTitle(text = "媒体内容") }
                    item {
                        AppearanceSettingsSection {
                            SettingsMenu("添加媒体内容", "选择需要添加或修改的类型",
                                listOf(PopupChoice("图片", "image"), PopupChoice("语音", "voice"),
                                    PopupChoice("表情", "emoji"), PopupChoice("视频", "video"),
                                    PopupChoice("文件", "file"), PopupChoice("收藏", "favorite")),
                                addedMediaType, { addedMediaType = it })
                            if (addedMediaType == "image" || details.joinImages.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "进群图片", details.joinImages, RedPacketRuleConfig.REPLY_IMAGE) { details = details.copy(joinImages = it) }
                            }
                            if (addedMediaType == "voice" || details.joinVoices.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "进群语音", details.joinVoices, RedPacketRuleConfig.REPLY_VOICE) { details = details.copy(joinVoices = it) }
                            }
                            if (addedMediaType == "emoji" || details.joinEmojis.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "进群表情", details.joinEmojis, RedPacketRuleConfig.REPLY_EMOJI) { details = details.copy(joinEmojis = it) }
                            }
                            if (addedMediaType == "video" || details.joinVideos.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "进群视频", details.joinVideos, RedPacketRuleConfig.REPLY_VIDEO) { details = details.copy(joinVideos = it) }
                            }
                            if (addedMediaType == "file" || details.joinFiles.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "进群文件", details.joinFiles, RedPacketRuleConfig.REPLY_FILE) { details = details.copy(joinFiles = it) }
                            }
                            if (addedMediaType == "favorite" || details.joinFavorites.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "进群收藏", details.joinFavorites, RedPacketRuleConfig.REPLY_FAVORITE, onFavoritePicker = { favoritePicker = it }) { details = details.copy(joinFavorites = it) }
                            }
                            SettingsDivider()
                            SettingsEntry("发送顺序与延迟", groupMediaOrderLabel(details.mediaOrder)) {
                                openDetail(NoticePage.Delivery)
                            }
                        }
                    }
                }
                if (replyEnabled && current?.page == NoticePage.Leave) {
                    item { SettingsSectionTitle(text = "退群回复内容") }
                    item {
                        AppearanceSettingsSection {
                            SettingsSwitch(details.leftEnabled, "启用退群回复", "仅影响默认策略；模板可覆盖") { details = details.copy(leftEnabled = it) }
                            SettingsDivider()
                            SettingsVariableField("退群文本", "多个模板用 || 分隔随机选择", details.leftText, groupMemberTemplateVariables, minLines = 4) { details = details.copy(leftText = it) }
                            SettingsDivider()
                            SettingsVariableField("退群卡片标题", "支持变量", details.leftCardTitle, groupMemberTemplateVariables) { details = details.copy(leftCardTitle = it) }
                            SettingsDivider()
                            SettingsVariableField("退群卡片描述", "支持变量", details.leftCardDesc, groupMemberTemplateVariables, minLines = 3) { details = details.copy(leftCardDesc = it) }
                            SettingsDivider()
                        }
                    }
                    item { SettingsSectionTitle(text = "媒体内容") }
                    item {
                        AppearanceSettingsSection {
                            SettingsMenu("添加媒体内容", "选择需要添加或修改的类型",
                                listOf(PopupChoice("图片", "image"), PopupChoice("语音", "voice"),
                                    PopupChoice("表情", "emoji"), PopupChoice("视频", "video"),
                                    PopupChoice("文件", "file"), PopupChoice("收藏", "favorite")),
                                addedMediaType, { addedMediaType = it })
                            if (addedMediaType == "image" || details.leftImages.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "退群图片", details.leftImages, RedPacketRuleConfig.REPLY_IMAGE) { details = details.copy(leftImages = it) }
                            }
                            if (addedMediaType == "voice" || details.leftVoices.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "退群语音", details.leftVoices, RedPacketRuleConfig.REPLY_VOICE) { details = details.copy(leftVoices = it) }
                            }
                            if (addedMediaType == "emoji" || details.leftEmojis.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "退群表情", details.leftEmojis, RedPacketRuleConfig.REPLY_EMOJI) { details = details.copy(leftEmojis = it) }
                            }
                            if (addedMediaType == "video" || details.leftVideos.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "退群视频", details.leftVideos, RedPacketRuleConfig.REPLY_VIDEO) { details = details.copy(leftVideos = it) }
                            }
                            if (addedMediaType == "file" || details.leftFiles.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "退群文件", details.leftFiles, RedPacketRuleConfig.REPLY_FILE) { details = details.copy(leftFiles = it) }
                            }
                            if (addedMediaType == "favorite" || details.leftFavorites.isNotBlank()) {
                                SettingsDivider()
                                GroupMemberMediaRow(context, "退群收藏", details.leftFavorites, RedPacketRuleConfig.REPLY_FAVORITE, onFavoritePicker = { favoritePicker = it }) { details = details.copy(leftFavorites = it) }
                            }
                            SettingsDivider()
                            SettingsEntry("发送顺序与延迟", groupMediaOrderLabel(details.mediaOrder)) {
                                openDetail(NoticePage.Delivery)
                            }
                        }
                    }
                }
                if (replyEnabled && current?.page == NoticePage.Delivery) {
                    item { SettingsSectionTitle(text = "共享发送方式与延迟") }
                    item {
                        AppearanceSettingsSection {
                        SettingsMenu(
                            title = "提示类型",
                            summary = groupPromptTypeLabel(details.promptType),
                            options = groupPromptTypeChoices(),
                            currentValue = details.promptType,
                            onValueChanged = {
                                details = details.copy(promptType = it)
                            }
                        )
                        if (details.promptType == GroupLeaveMonitorSettings.PROMPT_BOTH) {
                            SettingsDivider()
                            SettingsMenu(
                                title = "文本+卡片顺序",
                                summary = groupBothOrderLabel(details.bothOrder),
                                options = groupBothOrderChoices(),
                                currentValue = details.bothOrder,
                                onValueChanged = {
                                    details = details.copy(bothOrder = it)
                                }
                            )
                        }
                        SettingsDivider()
                        SettingsNumber("整体延迟", "单位秒，0-600", details.delaySeconds) { details = details.copy(delaySeconds = it) }
                        SettingsDivider()
                        SettingsMenu(
                            title = "媒体顺序",
                            summary = groupMediaOrderLabel(details.mediaOrder),
                            options = groupMediaOrderChoices(),
                            currentValue = details.mediaOrder,
                            onValueChanged = {
                                details = details.copy(mediaOrder = it)
                            }
                        )
                        SettingsDivider()
                        GroupMediaSequenceRows(details.mediaSequence) { details = details.copy(mediaSequence = it) }
                        SettingsDivider()
                        SettingsNumber("提示延迟", "单位 ms", details.promptDelay) { details = details.copy(promptDelay = it) }
                        SettingsDivider()
                        SettingsNumber("图片延迟", "单位 ms", details.imageDelay) { details = details.copy(imageDelay = it) }
                        SettingsDivider()
                        SettingsNumber("语音延迟", "单位 ms", details.voiceDelay) { details = details.copy(voiceDelay = it) }
                        SettingsDivider()
                        SettingsNumber("表情延迟", "单位 ms", details.emojiDelay) { details = details.copy(emojiDelay = it) }
                        SettingsDivider()
                        SettingsNumber("视频延迟", "单位 ms", details.videoDelay) { details = details.copy(videoDelay = it) }
                        SettingsDivider()
                        SettingsNumber("文件延迟", "单位 ms", details.fileDelay) { details = details.copy(fileDelay = it) }
                        SettingsDivider()
                        SettingsNumber("收藏延迟", "单位 ms", details.favoriteDelay) { details = details.copy(favoriteDelay = it) }
                        }
                    }
                }
            }
        }
    }
}
