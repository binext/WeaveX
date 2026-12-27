package com.binext.weavex.features.items.batch

import com.binext.weavex.ui.content.AppearanceSettingsListItem
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.DefaultColumn
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 通讯录导出：把好友与群列表导出为 CSV。
 *
 * 纯本地读取，不联网、不改微信数据。
 */
@Feature(
    name = "通讯录导出",
    categories = ["批量操作"],
    description = "把好友与群列表导出为 CSV 文件"
)
object ContactExport : ClickableFeature() {

    private const val TAG = "ContactExport"

    /** 纯手动 / 空名单即不生效的功能，默认开启，避免用户以为没装。 */
    override val defaultEnabled: Boolean = true

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var withFriends by remember { mutableStateOf(true) }
            var withGroups by remember { mutableStateOf(true) }

            AlertDialogContent(
                title = { Text("通讯录导出") },
                text = {
                    DefaultColumn(scrollable = true) {
                        AppearanceSettingsListItem(
                            modifier = Modifier.clickable { withFriends = !withFriends },
                            headlineContent = { Text("好友") },
                            trailingContent = { Switch(checked = withFriends, onCheckedChange = null) }
                        )
                        AppearanceSettingsListItem(
                            modifier = Modifier.clickable { withGroups = !withGroups },
                            headlineContent = { Text("群聊") },
                            trailingContent = { Switch(checked = withGroups, onCheckedChange = null) }
                        )
                        Text("文件位置：Download/WeaveX")
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val f = withFriends
                        val g = withGroups
                        onDismiss()
                        if (!f && !g) {
                            showToast(context, "至少选一项")
                        } else {
                            exportAsync(context, f, g)
                        }
                    }) { Text("导出") }
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } }
            )
        }
    }

    private fun exportAsync(context: ComponentActivity, withFriends: Boolean, withGroups: Boolean) {
        showToast(context, "开始导出…")
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "WeaveX"
                )
                dir.mkdirs()
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val file = File(dir, "weavex_contacts_$stamp.csv")

                var friendCount = 0
                var groupCount = 0

                FileWriter(file, Charsets.UTF_8).use { writer ->
                    writer.write("\uFEFF")
                    writer.write("类型,微信ID,昵称,备注,微信号\n")
                    if (withFriends) {
                        val friends = WeDatabaseApi.getContacts()
                        friends.forEach { c ->
                            writer.write(
                                listOf(
                                    "好友",
                                    c.wxId,
                                    c.nickname,
                                    c.remarkName,
                                    c.customWxId,
                                ).joinToString(",") { csv(it) }
                            )
                            writer.write("\n")
                            friendCount++
                        }
                    }
                    if (withGroups) {
                        val groups = WeDatabaseApi.getGroups()
                        groups.forEach { g ->
                            writer.write(
                                listOf("群聊", g.wxId, g.nickname, g.remarkName, "").joinToString(",") { csv(it) }
                            )
                            writer.write("\n")
                            groupCount++
                        }
                    }
                }

                WeLogger.i(TAG, "exported friends=$friendCount groups=$groupCount -> ${file.absolutePath}")
                withContext(Dispatchers.Main) {
                    showToast(context, "已导出好友 $friendCount 个、群 $groupCount 个 → ${file.absolutePath}")
                }
            } catch (e: Exception) {
                WeLogger.e(TAG, "export failed", e)
                withContext(Dispatchers.Main) { showToast(context, "导出失败：" + e.message) }
            }
        }
    }

    private fun csv(value: String?): String {
        val v = value.orEmpty()
        return if (v.any { it == ',' || it == '"' || it == '\n' }) {
            "\"" + v.replace("\"", "\"\"") + "\""
        } else {
            v
        }
    }
}
