package com.binext.weavex.features.items.system

import android.util.DisplayMetrics
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import com.binext.weavex.ui.content.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import dev.ujhhgtg.reflekt.utils.isStatic
import dev.ujhhgtg.reflekt.utils.makeAccessible
import dev.ujhhgtg.reflekt.utils.toClass
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.reflection.BBool
import com.binext.weavex.utils.reflection.BFloat
import com.binext.weavex.utils.reflection.BInt
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier as ReflectModifier

@Feature(
    name = "DPI 修改", categories = ["界面美化"],
    description = "自定义微信屏幕密度"
)
object CustomDpi : ClickableFeature(), IResolveDex {

    private val methodGetDisplayMetrics by dexMethod {
        matcher {
            declaredClass {
                usingEqStrings("MicroMsg.MMDensityManager", "screenResolution_target_field")
            }

            modifiers = ReflectModifier.PUBLIC
            returnType = DisplayMetrics::class.java.name
            paramCount = 0

            addInvoke {
                returnType = "boolean"
            }
        }
    }

    private var tabIconScaleField: Field? = null
    private var tabIconInitMethod: Method? = null

    private var customDpi by prefOption("custom_dpi", 360)

    override fun onEnable() {
        methodGetDisplayMetrics.hookAfter {
            val metrics = result as? DisplayMetrics ?: return@hookAfter
            applyCustomDpi(metrics)
        }

        hookTabIconScale()
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var value by remember { mutableStateOf(customDpi.toString()) }

            AlertDialogContent(
                title = { Text("DPI 修改") },
                text = {
                    AppearanceSettingsSection("显示尺寸") {
                        OutlinedTextField(
                            value = value,
                            onValueChange = { value = it.filter { ch -> ch.isDigit() } },
                            label = { Text("显示宽度") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                dismissButton = {
                    TextButton(onDismiss) { Text("取消") }
                },
                confirmButton = {
                    Button(onClick = {
                        val dpiInput = value.toIntOrNull()
                        if (dpiInput == null || dpiInput <= 0) {
                            showToast("数字格式不正确!")
                            return@Button
                        }
                        customDpi = dpiInput
                        onDismiss()
                    }) { Text("保存") }
                }
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun applyCustomDpi(metrics: DisplayMetrics) {
        val dpi = customDpi
        val fontScale = metrics.scaledDensity / metrics.density
        metrics.density = dpi / 160.0f
        metrics.densityDpi = dpi
        metrics.scaledDensity = dpi / 160.0f * fontScale
    }

    private fun hookTabIconScale() {
        val tabIconView = "com.tencent.mm.ui.TabIconView".toClass()
        val method = tabIconInitMethod ?: tabIconView.declaredMethods.firstOrNull {
            it.parameterTypes.contentEquals(arrayOf(BInt, BInt, BInt, BBool))
        }?.also {
            tabIconInitMethod = it
        } ?: return

        method.hookBefore {
            val view = thisObject ?: return@hookBefore
            val field = tabIconScaleField ?: view.javaClass.declaredFields.firstOrNull {
                it.type == BFloat && !it.isStatic
            }?.makeAccessible()?.also {
                tabIconScaleField = it
            } ?: return@hookBefore

            field.setFloat(view, customDpi * 1.1666666f / 400.0f)
        }
    }
}

