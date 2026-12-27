package com.binext.weavex.features.items.beautify

import android.app.Activity
import android.app.Dialog
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tencent.mm.ui.halfscreen.HalfScreenTransparentActivity
import dev.ujhhgtg.reflekt.reflekt
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexClass
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.AppearanceSettingsColumn
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSlider
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import java.lang.reflect.Modifier

@Feature(name = "对话框窗口级背景模糊", categories = ["界面美化"], description = "为模块与微信的对话框添加窗口级模糊处理 [需 SDK >= 31]")
object ApplyDialogBackgroundBlur : ClickableFeature(), IResolveDex {

    private const val TAG = "ApplyDialogBackgroundBlur"

    const val KEY_BLUR_RADIUS = "blur_radius"
    const val DEFAULT_BLUR_RADIUS = 20

    private val classMmAlertDialog by dexClass {
        matcher {
            usingEqStrings("MicroMsg.MMAlertDialog", "dialog dismiss error!")
        }
    }
    private val classMmProgressDialog by dexClass {
        matcher {
            // 8.0.80：MMProgressDialog$Builder 本身被混淆成 ui.widget.dialog.u3，
            // 类内已无 "show" 这条串；只保留类名字符串（仍被 u3.d(...) 引用）即唯一收敛。
            usingEqStrings($$"com/tencent/mm/ui/widget/dialog/MMProgressDialog$Builder")
        }
    }
    private val classMmQuickDialog by dexClass {
        matcher {
            superClass("android.app.Dialog")
            addField {
                type = "int"
                modifiers(Modifier.STATIC or Modifier.FINAL)
            }
            addFieldForType("android.widget.TextView")
            addFieldForType("com.tencent.mm.ui.widget.imageview.WeImageView")
            addFieldForType("android.widget.ProgressBar")
            addFieldForType("android.view.View")
            addFieldForType("int")
            addField {
                type = "boolean"
                modifiers(Modifier.FINAL)
            }
        }
    }

    override fun onEnable() {
        // 解析失败的委托（微信改版）直接跳过：对 placeholder 取 clazz 会抛异常，
        // 一旦抛在 listOf 里，后面几个对话框类的 hook 全部装不上。
        listOfNotNull(
            runCatching { classMmAlertDialog.clazz }.getOrNull(),
            runCatching { classMmProgressDialog.clazz }.getOrNull(),
            runCatching { classMmQuickDialog.clazz }.getOrNull(),
            HalfScreenTransparentActivity::class.java,
            Dialog::class.java
        ).forEach {
            it.reflekt()
                .firstMethod {
                    name = "onCreate"
                }
                .hookBefore {
                    val thiz = thisObject
                    if (thiz is Dialog) {
                        thiz.window?.let { w -> applyBlur(w) }
                    } else if (thiz is Activity) {
                        thiz.window?.let { w -> applyBlur(w) }
                    }
                }
        }
    }

    private fun applyBlur(window: Window) {
        window.apply {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                WeLogger.w(TAG, "sdk < 31, not applying blur behind dialog")
                return@apply
            }

            addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            attributes.blurBehindRadius = WePrefs.getIntOrDef(KEY_BLUR_RADIUS, DEFAULT_BLUR_RADIUS)
        }
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            AlertDialogContent(
                title = { Text("对话框窗口级背景模糊") },
                text = {
                    var blurRadius by remember {
                        mutableIntStateOf(
                            WePrefs.getIntOrDef(
                                KEY_BLUR_RADIUS, DEFAULT_BLUR_RADIUS
                            )
                        )
                    }

                    AppearanceSettingsColumn {
                        AppearanceSettingsSection("背景模糊") {
                            Text("需要 Android 12 或更新版本，并开启系统窗口模糊。")
                            AppearanceSettingsSlider("模糊半径", blurRadius, 5..30, suffix = "") {
                                blurRadius = it
                                WePrefs.putInt(KEY_BLUR_RADIUS, it)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    window.attributes.blurBehindRadius = it
                                    window.attributes = window.attributes
                                } else {
                                    WeLogger.w(TAG, "sdk < 31, not applying blur behind dialog")
                                }
                            }
                        }
                    }
                },
                confirmButton = { Button(onDismiss) { Text("关闭") } })
        }
    }
}
