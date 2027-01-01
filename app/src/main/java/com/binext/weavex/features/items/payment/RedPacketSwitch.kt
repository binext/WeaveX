package com.binext.weavex.features.items.payment

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.material3.Text
import com.binext.weavex.activity.settings.refreshFeatureStatistics
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showComposeDialog
import com.binext.weavex.utils.android.showToast
import h.Hchat.hooks.items.payment.core.RedPacketSettings as Engine
import h.Hchat.preferences.HchatStorage

/** 唯一运行开关为模板引擎的 KEY_ENABLE。未确认的旧值只在内外一致开启时沿用。 */
internal object RedPacketSwitch {
    const val CONFIRMED = "hb_local_switch_confirmed_v1"

    fun preferences(context: Context): SharedPreferences =
        HchatStorage.preferences(context, Engine.PREFS_NAME)

    fun enabled(prefs: SharedPreferences): Boolean =
        resolve(prefs) { WePrefs.getBoolOrFalse("自动抢红包") }

    internal fun resolve(prefs: SharedPreferences, legacy: () -> Boolean): Boolean = runCatching {
        prefs.getBoolean(Engine.KEY_ENABLE, false) &&
            (if (prefs.contains(CONFIRMED)) prefs.getBoolean(CONFIRMED, false)
            else legacy())
    }.getOrDefault(false)

    @Synchronized
    internal fun save(prefs: SharedPreferences, requested: Boolean): Boolean {
        fun persist(value: Boolean): Boolean =
            prefs.edit().putBoolean(Engine.KEY_ENABLE, value).putBoolean(CONFIRMED, value).commit() &&
                prefs.contains(CONFIRMED) && prefs.getBoolean(CONFIRMED, !value) == value &&
                prefs.getBoolean(Engine.KEY_ENABLE, !value) == value && enabled(prefs) == value

        val success = runCatching { persist(requested) }.getOrDefault(false)
        // 写入返回失败时，部分存储仍会更新内存镜像。开启失败后尝试关闭并重新读取。
        if (!success && requested) runCatching { persist(false) }
        return success
    }

    fun request(context: Context, requested: Boolean) {
        val prefs = runCatching { preferences(context) }.getOrNull()
        if (prefs == null) {
            showToast(context, "无法读取红包配置，未更改开关")
            return
        }
        fun submit() {
            val success = save(prefs, requested)
            val actual = enabled(prefs)
            AutoOpenRedPackets.isEnabled = actual
            refreshFeatureStatistics()
            if (!success || requested != actual) {
                showToast(context, "红包开关保存失败，请重新检查当前状态")
            }
        }
        if (!requested) {
            submit()
            return
        }
        showComposeDialog(context) {
            AlertDialogContent(
                title = { Text("开启自动抢红包？") },
                text = { Text("将按当前模板自动领取红包，可能导致账号异常。") },
                confirmButton = {
                    Button(onClick = {
                        submit()
                        onDismiss()
                    }) { Text("确认开启") }
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } },
            )
        }
    }
}
