package com.binext.weavex.features.items.beautify

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.AppearanceSettingsColumn
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSwitch
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.WeLogger
import java.lang.reflect.Method
import java.util.WeakHashMap

@Feature(
    name = "「发现」页面精简",
    categories = ["界面美化"],
    description = "仅隐藏发现页入口，不改变微信功能开关。适配微信 8.0.81（3240），首次开启请重启微信。"
)
object HideDiscoverTabPageItems : ClickableFeature() {
    private val entries = linkedMapOf(
        "朋友圈" to listOf("album_dyna_photo_ui_title"),
        "视频号" to listOf("find_friends_by_finder"),
        "直播" to listOf("find_friends_by_finder_live", "find_friends_by_finder_live_above_look"),
        "扫一扫" to listOf("find_friends_by_qrcode"),
        "听一听" to listOf("find_friends_by_ting", "find_friends_by_ting_play_state"),
        "看一看" to listOf("find_friends_by_look"),
        "搜一搜" to listOf("find_friends_by_search"),
        "附近" to listOf("find_friends_by_near"),
        "购物" to listOf("jd_market_entrance"),
        "游戏" to listOf("more_tab_game_recommend"),
        "小程序" to listOf("app_brand_entrance"),
    )
    private var hidden by prefOption("discover_hidden_entries", emptySet<String>())
    private val adapters = WeakHashMap<Any, MutableMap<String, Boolean>>()
    private var setHidden: Method? = null
    private var isHidden: Method? = null
    private var applying = false
    private val main = Handler(Looper.getMainLooper())

    override fun onEnable() {
        if (HostInfo.versionCode != 3240L) return
        val page = HostInfo.application.classLoader.loadClass("com.tencent.mm.ui.FindMoreFriendsUI")
        val adapter = page.getDeclaredField("x").apply { isAccessible = true }
        check(adapter.type.name == "com.tencent.mm.ui.base.preference.g0")
        isHidden = adapter.type.getDeclaredMethod("p", String::class.java).apply { isAccessible = true }
        val setter = adapter.type.getDeclaredMethod("l", String::class.java, Boolean::class.javaPrimitiveType)
        setter.isAccessible = true
        setHidden = setter
        // 仅处理发现页已接管的条目。保存微信最新的可见性请求，取消隐藏时还给宿主。
        setter.hookBefore {
            if (applying || Looper.myLooper() != Looper.getMainLooper()) return@hookBefore
            val state = adapters[thisObject] ?: return@hookBefore
            val key = args[0] as? String ?: return@hookBefore
            if (key in state) {
                state[key] = args[1] as Boolean
                args[1] = true
            }
        }
        page.getDeclaredMethod("M0", Bundle::class.java).hookAfter {
            val screen = adapter.get(thisObject) ?: return@hookAfter
            adapters.getOrPut(screen) { mutableMapOf() }
            refresh()
        }
    }

    private fun refresh(disable: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { refresh(disable) }
            return
        }
        val wanted = if (disable) emptySet() else entries.values.filter { it.first() in hidden }.flatten().toSet()
        applying = true
        try {
            adapters.forEach { (screen, state) ->
                for (key in state.keys.toSet() - wanted) {
                    setHidden?.invoke(screen, key, state.getValue(key))
                    state.remove(key)
                }
                for (key in wanted - state.keys) {
                    state[key] = isHidden?.invoke(screen, key) as? Boolean ?: continue
                    setHidden?.invoke(screen, key, true)
                }
            }
        } catch (e: Exception) {
            WeLogger.w("Discover", "更新发现页失败", e)
        } finally {
            applying = false
            if (disable) adapters.clear()
        }
    }

    override fun onDisable() = refresh(disable = true)

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var selected by remember { mutableStateOf(hidden) }
            AlertDialogContent(
                title = { Text("「发现」页面精简") },
                text = {
                    AppearanceSettingsColumn {
                        AppearanceSettingsSection("隐藏以下入口") {
                            entries.forEach { (label, keys) ->
                                val key = keys.first()
                                AppearanceSettingsSwitch(label, key in selected) {
                                    selected = if (it) selected + key else selected - key
                                }
                            }
                        }
                    }
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } },
                confirmButton = {
                    Button(onClick = {
                        hidden = selected
                        refresh()
                        onDismiss()
                    }) { Text("保存") }
                }
            )
        }
    }
}
