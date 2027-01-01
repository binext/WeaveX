package com.binext.weavex.features.items.batch

import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import com.binext.weavex.features.api.core.models.IWeContact
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.PreparedContacts
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.utils.RuntimeConfig
import kotlinx.coroutines.CancellationException
import com.binext.weavex.features.api.core.WeConversationApi
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.ui.content.ContactsSelector
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.android.showToastSuspend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Feature(
    name = "批量标为已读",
    categories = ["批量操作"],
    description = "选择多个好友或群聊后, 将它们的对话一次性标记为已读"
)
object BatchMarkAsRead : ClickableFeature() {

    override val noSwitchWidget = true

    private fun account() = runCatching { RuntimeConfig.loggedInWxId }.getOrDefault("")

    override fun onClick(context: ComponentActivity) {
        val owner = account()
        if (owner.isBlank()) {
            showToast("账号未就绪，请稍后重试")
            return
        }
        showSettingsDialog(context) {
            var contacts by remember { mutableStateOf<List<IWeContact>?>(null) }
            var failure by remember { mutableStateOf<String?>(null) }
            var changed by remember { mutableStateOf(false) }
            var attempt by remember { mutableIntStateOf(0) }
            DisposableEffect(owner) {
                val prefs = RuntimeConfig.mmPrefs
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key == null || key == "login_weixin_username") changed = true
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            LaunchedEffect(attempt, changed) {
                if (changed) return@LaunchedEffect
                val loaded = try {
                    loadBatchContacts<IWeContact>(
                        owner, ::account, WeDatabaseApi::getFriends, WeDatabaseApi::getGroups, ::PreparedContacts,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (dialog.isShowing && !changed) failure = "读取名单失败，请稍后重试"
                    return@LaunchedEffect
                }
                if (!dialog.isShowing || context.isFinishing || context.isDestroyed) return@LaunchedEffect
                when {
                    loaded == null || owner != account() -> changed = true
                    loaded.isEmpty() -> failure = "暂时没有可选的好友或群聊"
                    else -> contacts = loaded
                }
            }

            val ready = contacts
            if (ready == null || changed) {
                AlertDialogContent(
                    title = { Text("批量标为已读") },
                    text = { Text(if (changed) "账号已切换，请重新打开" else failure ?: "正在加载好友和群聊…") },
                    confirmButton = {
                        if (failure != null && !changed) TextButton(onClick = {
                            failure = null
                            attempt++
                        }) { Text("重试") }
                    },
                    dismissButton = { TextButton(onDismiss) { Text("取消") } },
                )
            } else {
                ContactsSelector(
                    title = "选择要标为已读的对话",
                    contacts = ready,
                    initialSelectedWxIds = emptySet(),
                    onDismiss = onDismiss,
                    onConfirm = { selected ->
                        when {
                            owner != account() || changed -> changed = true
                            selected.isEmpty() -> showToast("请选择至少一个对话")
                            else -> {
                                onDismiss()
                                markAsRead(owner, selected)
                            }
                        }
                    },
                )
            }
        }
    }

    private fun markAsRead(owner: String, wxIds: Set<String>) {
        CoroutineScope(Dispatchers.IO).launch {
            var completed = 0
            for (id in wxIds) {
                if (owner != account()) {
                    showToastSuspend("账号已切换，已停止。已完成 $completed 个对话")
                    return@launch
                }
                if (WeConversationApi.markAsRead(id)) completed++
            }
            if (owner == account() && completed > 0) WeConversationApi.reloadConversations()
            showToastSuspend("已标为已读 $completed/${wxIds.size} 个对话")
        }
    }
}
