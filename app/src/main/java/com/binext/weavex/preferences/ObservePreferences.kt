package com.binext.weavex.preferences

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/** 设置浮层不一定触发 Activity.onResume，随可见行订阅读回值。 */
@Composable
internal fun <T> observePreferences(prefs: SharedPreferences, read: (SharedPreferences) -> T): T {
    val state = remember(prefs) { mutableStateOf(read(prefs)) }
    DisposableEffect(prefs, read) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            state.value = read(prefs)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        state.value = read(prefs)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state.value
}
