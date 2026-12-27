package com.binext.weavex.features.items.debug

import android.view.View
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.tencent.mm.plugin.setting.ui.setting.SettingsAboutMMHeaderPreference
import dev.ujhhgtg.reflekt.reflekt
import dev.ujhhgtg.reflekt.utils.createInstance
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.utils.android.copyToClipboard
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.hookBeforeDirectly

@Feature(name = "复制调试信息", categories = ["调试"], description = "在报告模块问题时, 请附上本功能的结果")
object CopyWeChatDebugInfo : ClickableFeature(), IResolveDex {

    override val noSwitchWidget = true

    override fun onClick(context: ComponentActivity) {
        val unhook = TextView::class.reflekt()
            .firstMethod {
                name = "setText"
                parameters(CharSequence::class)
            }.hookBeforeDirectly {
                val debugText = (args[0] as? StringBuilder)?.toString() ?: return@hookBeforeDirectly
                copyToClipboard(context, debugText)
                showToast(context, "已复制")
                throwable = RuntimeException("halt method")
            }

        try {
            val onClickListener = methodOnClick.method.declaringClass
                .createInstance(SettingsAboutMMHeaderPreference(context))
            // WeChat has a check:
            // long jCurrentTimeMillis = System.currentTimeMillis();
            //        long j16 = this.f158935d;
            //        if (j16 > jCurrentTimeMillis || jCurrentTimeMillis - j16 > 300) {
            //            this.f158935d = jCurrentTimeMillis;
            //            return;
            //        }
            onClickListener.reflekt()
                .firstField {
                    type = Long::class
                }.set(System.currentTimeMillis())

            runCatching {
                methodOnClick.method.invoke(onClickListener, View(context))
            }
        } finally {
            unhook.unhook()
        }
    }

    private val methodOnClick by dexMethod {
        searchPackages("com.tencent.mm.plugin.setting.ui.setting")
        matcher {
            name = "onClick"
            usingEqStrings("com/tencent/mm/plugin/setting/ui/setting/SettingsAboutMMHeaderPreference$1")
        }
    }
}
