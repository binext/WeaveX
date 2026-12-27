package com.binext.weavex.features.items.chat

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.binext.weavex.features.api.ui.WeConversationContextMenuApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.items.chat.ConversationAggregation.FolderChoice
import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.FolderAddIcon
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.android.showToast

@Feature(
    name = "添加对话至归拢文件夹",
    categories = ["聊天"],
    description = "在首页对话列表长按菜单添加菜单项, 可将该对话加入「对话归拢」的手动文件夹\n需启用「对话归拢」"
)
object AddToAggregationFolder : ClickableFeature(), WeConversationContextMenuApi.IMenuItemsProvider {

    private var showConfigDialog by prefOption("add_to_folder_show_config_dialog", false)

    override fun onEnable() {
        WeConversationContextMenuApi.addProvider(this)
    }

    override fun onDisable() {
        WeConversationContextMenuApi.removeProvider(this)
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var showConfigInput by remember { mutableStateOf(showConfigDialog) }
            AlertDialogContent(
                title = { Text("添加对话至归拢文件夹") },
                text = {
                    ListItem(
                        modifier = Modifier.clickable { showConfigInput = !showConfigInput },
                        trailingContent = {
                            Switch(checked = showConfigInput, onCheckedChange = null)
                        },
                        supportingContent = { Text("将对话加入文件夹后, 自动打开该文件夹的编辑对话框") },
                        headlineContent = { Text("添加后打开配置对话框") },
                    )
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } },
                confirmButton = {
                    Button({
                        showConfigDialog = showConfigInput
                        onDismiss()
                    }) { Text("确定") }
                }
            )
        }
    }

    override fun getMenuItems(): List<WeConversationContextMenuApi.MenuItem> {
        return listOf(
            WeConversationContextMenuApi.MenuItem(
                id = 777019,
                text = "加入文件夹",
                drawable = FolderAddIcon,
                shouldShow = { context, _ ->
                    val talker = context.talker
                    talker.isNotEmpty() && !ConversationAggregation.isAggregationFolderId(talker)
                },
            ) { context ->
                onMenuClick(context.activity, context.talker)
            }
        )
    }

    private fun onMenuClick(context: Context, talker: String) {
        if (!ConversationAggregation.isEnabled) {
            showToast(context, "请先启用「对话归拢」!")
            return
        }

        val folders = ConversationAggregation.aggregationFolders()
        if (folders.none { !it.isAuto }) {
            ConversationAggregation.showCreateFolderForConversation(context, talker)
            return
        }

        showFolderPicker(context, folders, talker)
    }

    private fun showFolderPicker(context: Context, folders: List<FolderChoice>, talker: String) {
        showAggregationFolderPicker(
            context, "加入文件夹", folders,
            onCreate = { ConversationAggregation.showCreateFolderForConversation(context, talker) },
        ) { folder -> addToFolder(context, folder, talker) }
    }

    private fun addToFolder(context: Context, folder: FolderChoice, talker: String) {
        if (!ConversationAggregation.addToFolder(folder.id, talker)) {
            showToast(context, "「${folder.name}」无法手动添加对话")
            return
        }
        showToast(context, "已加入「${folder.name}」")
        if (showConfigDialog) {
            ConversationAggregation.showAddToFolderDialog(context, folder.id, talker)
        }
    }

}
