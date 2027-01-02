package com.binext.weavex.features.items.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.ui.content.SettingsEditor
import com.binext.weavex.ui.content.SettingsNumberField
import com.binext.weavex.ui.content.unsignedIntIn
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.android.showToast

@Feature(name = "伪装语音时长", categories = ["媒体与文件"], description = "预设定伪装发送语音显示的时长")
object FakeVoiceDuration : ClickableFeature(), IResolveDex {

    private val methodVoiceRecorderGetLength by dexMethod {
        matcher {
            declaredClass {
                usingEqStrings("MicroMsg.SceneVoice.Recorder", "Stop file success: ")
            }
            returnType = "long"
        }
    }
    private const val KEY_DURATION = "fake_voice_duration_seconds"

    private const val DEFAULT_DURATION_SEC = 1
    private const val MAX_DURATION_SEC = 60

    override fun onEnable() {
        methodVoiceRecorderGetLength.hookBefore {
            result = getFakeDurationMs()
        }
    }

    /**
     * Returns the faked voice duration in milliseconds.
     * Public so other features (e.g. ForwardFavoriteVoices) that send voice via
     * WeMessageApi.sendVoice — which bypasses the recorder hook — can apply the
     * same fake duration for consistency.
     */
    fun getFakeDurationMs(): Long {
        val durationSec = WePrefs.getIntOrDef(KEY_DURATION, DEFAULT_DURATION_SEC)
            .coerceIn(0, MAX_DURATION_SEC)
        return durationSec * 1000L
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var durationInput by remember {
                mutableStateOf(WePrefs.getIntOrDef(KEY_DURATION, DEFAULT_DURATION_SEC).toString())
            }
            val duration = durationInput.unsignedIntIn(0..MAX_DURATION_SEC)
            SettingsEditor(
                title = "伪装语音时长",
                onCancel = onDismiss,
                canSave = duration != null,
                onSave = {
                    if (duration != null) {
                        val saved = runCatching {
                            WePrefs.putInt(KEY_DURATION, duration)
                            WePrefs.getIntOrDef(KEY_DURATION, -1) == duration
                        }.getOrDefault(false)
                        if (saved) onDismiss() else showToast("时长保存失败，请重试")
                    }
                },
            ) {
                SettingsNumberField(
                    label = "语音时长（0 至 60 秒）",
                    value = durationInput,
                    onChange = { durationInput = it },
                    error = when {
                        durationInput.isEmpty() -> "请输入语音时长"
                        duration == null -> "请输入 0 至 60 之间的整数"
                        else -> null
                    },
                )
            }
        }
    }
}
