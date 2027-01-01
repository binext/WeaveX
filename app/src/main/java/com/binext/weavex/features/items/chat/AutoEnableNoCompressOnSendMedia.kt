package com.binext.weavex.features.items.chat

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Checkable
import java.util.WeakHashMap
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.core.SwitchFeature
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.WeLogger
import dev.ujhhgtg.reflekt.utils.toClass

@Feature(
    name = "自动启用发送原图",
    categories = ["媒体与文件"],
    description = "聊天选图时默认勾选「原图」，可手动取消",
)
object AutoEnableNoCompressOnSendMedia : SwitchFeature() {

    /** 装上即生效：这个功能的语义就是「默认帮我勾上原图」，不需要用户再手动开一次。 */
    override val defaultEnabled: Boolean = true

    private const val TAG = "AutoEnableNoCompress"

    private const val PREVIEW_CLASS_ALBUM = "com.tencent.mm.plugin.gallery.ui.AlbumPreviewUI"
    private const val PREVIEW_CLASS_IMAGE = "com.tencent.mm.plugin.gallery.ui.ImagePreviewUI"
    private const val PREVIEW_CLASS_GALLERY_ENTRY = "com.tencent.mm.plugin.gallery.ui.GalleryEntryUI"

    private val handledPickerActions = WeakHashMap<View, Boolean>()

    override fun onEnable() {
        // 新半屏选择器不经过 AlbumPreviewUI。3240 的聊天状态和发送栏都从此参数初始化，
        // 后续勾选由微信管理，不在重绘或返回预览时再次点击。
        when (HostInfo.versionCode) {
            3240L -> {
                val getter = runCatching {
                    "com.tencent.mm.plugin.picker.scene.chatting.ChattingLocalMediaPickerFeatureArguments"
                        .toClass().getDeclaredMethod("getInitialSendOriginal")
                }.onFailure { WeLogger.w(TAG, "无法定位聊天选图原图初始状态", it) }.getOrNull()
                getter?.hookBefore { result = true }
            }
            3220L -> installPickerOriginalAction()
        }

        // 旧相册与朋友圈、头像等入口共用。只设聊天初始值，让微信决定是否显示控件。
        for (name in listOf(PREVIEW_CLASS_GALLERY_ENTRY, PREVIEW_CLASS_ALBUM, PREVIEW_CLASS_IMAGE)) {
            val onCreate = runCatching {
                name.toClass().getDeclaredMethod("onCreate", Bundle::class.java)
            }.onFailure { WeLogger.w(TAG, "无法定位 $name.onCreate", it) }.getOrNull() ?: continue
            onCreate.hookBefore {
                val activity = thisObject as? Activity ?: return@hookBefore
                if (activity.javaClass.name != name) return@hookBefore
                val intent = activity.intent ?: return@hookBefore
                if (!intent.isChatGallerySource()) return@hookBefore
                if (intent.getBooleanExtra("key_is_raw_image_button_disable", false)) return@hookBefore
                // AlbumPreviewUI 会把用户当前的选择传给预览页，包括手动取消的 false。
                if (name == PREVIEW_CLASS_IMAGE && intent.hasExtra("send_raw_img")) return@hookBefore
                intent.putExtra("key_send_raw_image", true)
                intent.putExtra("send_raw_img", true)
            }
        }
    }

    override fun onDisable() {
        handledPickerActions.clear()
    }

    private fun installPickerOriginalAction() {
        val renderer = runCatching { "tx3.p1".toClass() }
            .onFailure { WeLogger.w(TAG, "无法定位媒体选择器的原图状态渲染", it) }
            .getOrNull() ?: return
        val render: java.lang.reflect.Method
        val binding: java.lang.reflect.Field
        val actionField: java.lang.reflect.Field
        val checkboxField: java.lang.reflect.Field
        try {
            render = renderer.getDeclaredMethod("invoke", Any::class.java)
            binding = renderer.getDeclaredField("f")
            actionField = binding.type.getDeclaredField("a")
            checkboxField = binding.type.getDeclaredField("b")
        } catch (error: ReflectiveOperationException) {
            WeLogger.w(TAG, "无法定位媒体选择器的原图控件", error)
            return
        }
        render.hookAfter {
            val controls = binding.get(thisObject) ?: return@hookAfter
            val action = actionField.get(controls) as? View ?: return@hookAfter
            val checkbox = checkboxField.get(controls) as? Checkable ?: return@hookAfter
            // 微信每次渲染都会回写勾选状态。首次可操作时点击原生入口，后续交给用户。
            action.post {
                if (!isEnabled || !action.isShown || !action.isEnabled || !action.isClickable ||
                    !action.hasOnClickListeners() || handledPickerActions.containsKey(action)
                ) return@post
                handledPickerActions[action] = true
                if (!checkbox.isChecked) {
                    val handled = action.performClick()
                    if (!handled) handledPickerActions.remove(action)
                }
            }
        }
    }
}
