package com.binext.weavex.features.items.payment

import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.binext.weavex.preferences.observePreferences
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.SettingsMenu
import com.binext.weavex.ui.content.SettingsSwitch
import h.Hchat.ui.miuix.OptionItem
import h.Hchat.ui.miuix.PopupChoice

@Composable
internal fun PacketSection(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier) { AppearanceSettingsSection(content = content) }
}

@Composable
internal fun PacketChoice(
    title: String, summary: String, options: List<OptionItem>,
    currentValue: Int, onValueChanged: (Int) -> Unit,
) = SettingsMenu(title, summary, options.map { PopupChoice(it.label, it.value) }, currentValue, onValueChanged)

@Composable
internal fun InstantPacketSwitch(
    sp: SharedPreferences, key: String, title: String, summary: String, defaultValue: Boolean,
) {
    val context = LocalContext.current
    val read = remember(key, defaultValue) { { prefs: SharedPreferences -> prefs.getBoolean(key, defaultValue) } }
    SettingsSwitch(observePreferences(sp, read), title, summary) { next ->
        if (!runCatching { sp.edit().putBoolean(key, next).commit() && read(sp) == next }.getOrDefault(false)) {
            Toast.makeText(context, "请重新核对「$title」的状态", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
internal fun InstantPacketChoice(
    sp: SharedPreferences, key: String, title: String, options: List<OptionItem>, defaultValue: Int,
) {
    val context = LocalContext.current
    val read = remember(key, defaultValue) { { prefs: SharedPreferences -> prefs.getInt(key, defaultValue) } }
    val value = observePreferences(sp, read)
    val label = options.firstOrNull { it.value == value }?.label ?: "请重新选择"
    PacketChoice(title, label, options, value) { next ->
        if (!runCatching { sp.edit().putInt(key, next).commit() && read(sp) == next }.getOrDefault(false)) {
            Toast.makeText(context, "请重新核对「$title」的状态", Toast.LENGTH_SHORT).show()
        }
    }
}
