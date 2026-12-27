package com.binext.weavex.features.items.contacts

import androidx.activity.ComponentActivity
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.api.core.models.IWeContact
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.AppearanceSettingsColumn
import com.binext.weavex.ui.content.AppearanceSettingsEntry
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.ContactsSelector
import com.binext.weavex.ui.content.SingleContactSelector
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showComposeDialog
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 群协管：给群指定「协助管理者」，协管发的群管理指令同样生效。
 *
 * 对应微X 的 `FKZ_WX_ChatroomMod` 表（TYPE = 0 为协管）与 `unify_modlist`（跨群统一名单）。
 * 微X 把协管落到 sqlite；这里用 prefs 的 JSON 存「每群名单」，另有一份「统一名单」跨群共享。
 *
 * 与「群管理命令」联动：GroupAdminCommand 收到指令时会调 [isModerator] 判断发送者权限。
 */
@Feature(
    name = "群协管",
    categories = ["联系人与群组"],
    description = "给群指定协管成员，协管在群里发管理指令（#踢/#警告/#拉黑）同样生效，可设统一名单跨群共享"
)
object GroupModerators : ClickableFeature() {

    private const val TAG = "GroupModerators"

    private const val KEY_PER_GROUP = "group_moderators_per_group"
    private const val KEY_UNIFY = "group_moderators_unify"

    // ==================== 数据 ====================

    /** 统一名单（所有群都算协管） */
    fun unifiedModerators(): Set<String> =
        runCatching { WePrefs.getStringSetOrDef(KEY_UNIFY, emptySet()) }.getOrDefault(emptySet())

    /** 某群的协管（不含统一名单） */
    fun moderatorsOf(groupId: String): Set<String> = runCatching {
        val root = JSONObject(WePrefs.getStringOrDef(KEY_PER_GROUP, "{}"))
        val arr = root.optJSONArray(groupId) ?: return emptySet()
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
    }.getOrDefault(emptySet())

    /** 是否是协管（统一名单 ∪ 本群名单） */
    fun isModerator(groupId: String, wxId: String): Boolean {
        if (wxId.isBlank()) return false
        return wxId in unifiedModerators() || wxId in moderatorsOf(groupId)
    }

    private fun saveModerators(groupId: String, members: Set<String>) = synchronized(this) {
        runCatching {
            val root = JSONObject(WePrefs.getStringOrDef(KEY_PER_GROUP, "{}"))
            if (members.isEmpty()) {
                root.remove(groupId)
            } else {
                val arr = JSONArray()
                members.forEach { arr.put(it) }
                root.put(groupId, arr)
            }
            WePrefs.putString(KEY_PER_GROUP, root.toString())
        }.onFailure { WeLogger.e(TAG, "save failed", it) }
    }

    // ==================== 设置界面 ====================

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var unifyState by remember { mutableStateOf(unifiedModerators()) }
            var perGroupMap by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
            var groups by remember { mutableStateOf<List<IWeContact>>(emptyList()) }
            var friends by remember { mutableStateOf<List<IWeContact>>(emptyList()) }
            val scope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                val (loadedGroups, loadedFriends, configured) = withContext(Dispatchers.IO) {
                    val allGroups = runCatching { WeDatabaseApi.getGroups() }.getOrDefault(emptyList())
                    val allFriends = runCatching { WeDatabaseApi.getFriends() }.getOrDefault(emptyList())
                    Triple(allGroups, allFriends, allGroups.associate { it.wxId to moderatorsOf(it.wxId) })
                }
                groups = loadedGroups
                friends = loadedFriends
                perGroupMap = configured
            }

            fun openGroupPicker(candidates: List<IWeContact>) {
                if (candidates.isEmpty()) {
                    showToast(context, "暂无可选群聊")
                    return
                }
                showComposeDialog(context) {
                    SingleContactSelector(
                        title = "选择群聊",
                        contacts = candidates,
                        initialSelectedWxId = null,
                        onDismiss = onDismiss,
                        onConfirm = { groupId ->
                            val group = candidates.firstOrNull { it.wxId == groupId } ?: return@SingleContactSelector
                            onDismiss()
                            scope.launch {
                                val members = withContext(Dispatchers.IO) {
                                    runCatching { WeDatabaseApi.getGroupMembers(groupId) }.getOrDefault(emptyList())
                                }
                                if (members.isEmpty()) {
                                    showToast(context, "该群成员读取失败，请重试")
                                    return@launch
                                }
                                showComposeDialog(context) {
                                    ContactsSelector(
                                        title = "${group.displayName.ifBlank { groupId }} 的协管",
                                        contacts = members,
                                        initialSelectedWxIds = perGroupMap[groupId].orEmpty(),
                                        confirmLabel = "保存",
                                        onDismiss = onDismiss,
                                        onConfirm = { selected ->
                                            saveModerators(groupId, selected)
                                            perGroupMap = perGroupMap + (groupId to selected)
                                            onDismiss()
                                        },
                                    )
                                }
                            }
                        },
                    )
                }
            }

            AlertDialogContent(
                title = { Text("群协管") },
                text = {
                    AppearanceSettingsColumn {
                        Text("协管可以发 #踢 / #警告 / #拉黑 指令。本人需有相应群管理权限。")
                        AppearanceSettingsSection("协管名单") {
                            AppearanceSettingsEntry(
                                title = "统一名单",
                                description = "${unifyState.size} 人 · 对所有群生效",
                            ) {
                                if (friends.isEmpty()) {
                                    showToast(context, "暂无可选好友")
                                } else {
                                    showComposeDialog(context) {
                                        ContactsSelector(
                                            title = "统一名单（所有群生效）",
                                            contacts = friends,
                                            initialSelectedWxIds = unifyState,
                                            confirmLabel = "保存",
                                            onDismiss = onDismiss,
                                            onConfirm = { selected ->
                                                unifyState = selected
                                                WePrefs.putStringSet(KEY_UNIFY, selected)
                                                onDismiss()
                                            },
                                        )
                                    }
                                }
                            }
                            AppearanceSettingsEntry(
                                title = "按群设置",
                                description = "${groups.size} 个群聊 · 按群名或群 ID 搜索",
                            ) { openGroupPicker(groups) }
                            val configuredGroups = groups.filter { !perGroupMap[it.wxId].isNullOrEmpty() }
                            if (configuredGroups.isNotEmpty()) {
                                AppearanceSettingsEntry(
                                    title = "查看已配置的群",
                                    description = "${configuredGroups.size} 个群聊",
                                ) { openGroupPicker(configuredGroups) }
                            }
                        }
                        if (unifyState.isNotEmpty() || perGroupMap.values.any { it.isNotEmpty() }) {
                            AppearanceSettingsSection("名单管理") {
                                AppearanceSettingsEntry("清空协管名单", "同时移除统一名单和各群的协管") {
                                    showComposeDialog(context) {
                                        AlertDialogContent(
                                            title = { Text("清空全部协管名单？") },
                                            text = { Text("清空后，各群已配置的协管都会被移除。") },
                                            dismissButton = { TextButton(onDismiss) { Text("取消") } },
                                            confirmButton = {
                                                Button(
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = MaterialTheme.colorScheme.error,
                                                        contentColor = MaterialTheme.colorScheme.onError,
                                                    ),
                                                    onClick = {
                                                        runCatching {
                                                            WePrefs.putString(KEY_PER_GROUP, "{}")
                                                            WePrefs.putStringSet(KEY_UNIFY, emptySet())
                                                            perGroupMap = emptyMap()
                                                            unifyState = emptySet()
                                                            showToast(context, "已清空全部协管设置")
                                                            onDismiss()
                                                        }.onFailure { WeLogger.e(TAG, "clear failed", it) }
                                                    },
                                                ) { Text("清空全部") }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { Button(onDismiss) { Text("关闭") } },
            )
        }
    }
}
