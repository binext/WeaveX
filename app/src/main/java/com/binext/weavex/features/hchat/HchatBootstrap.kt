package com.binext.weavex.features.hchat

import android.content.Context
import com.binext.weavex.constants.PackageNames
import com.binext.weavex.features.api.core.WeMessageApi
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.reflection.ClassLoaders
import h.Hchat.dexkit.DexBridgeHolder
import h.Hchat.dexkit.DexFinder
import h.Hchat.event.EventBus
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.Feature
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.core.WechatApiFeature
import h.Hchat.hooks.api.media.WeChatModernVideoSender
import h.Hchat.hooks.items.groupleave.GroupLeaveMonitorFeature
import h.Hchat.hooks.items.payment.core.AutoRedPacketFeature
import h.Hchat.hooks.items.grouprename.GroupRenameMonitorFeature
import h.Hchat.loader.utils.NativeLibraryLoader
import h.Hchat.preferences.ConfigStore
import h.Hchat.ui.UIRegistry
import de.robv.android.xposed.callbacks.XC_LoadPackage
import org.luckypray.dexkit.DexKitBridge

/** 主进程共享的微信 API、群监控和红包引擎。先注册设置提供者，再安装已启用功能。 */
object HchatBootstrap {

    private const val TAG = "[WeaveX:HchatBootstrap]"

    /** 已完成引导标记（供诊断页查询，只读）。 */
    @Volatile
    var bootstrapped: Boolean = false
        private set

    fun install(hostContext: Context) {
        if (!android.os.Process.is64Bit()) {
            WeLogger.i(TAG, "32 位进程，跳过 Hchat 共享服务引导")
            return
        }
        Thread({
            try {
                val moduleClassLoader: ClassLoader = HchatBootstrap::class.java.classLoader
                    ?: ClassLoaders.MODULE

                // 1. Native 库：dexkit 必需；silk 可选（语音编码，失败只影响相关语音能力）。
                val nll = NativeLibraryLoader()
                nll.loadDexKit(hostContext, moduleClassLoader)
                runCatching { nll.loadSilkCodec(hostContext, moduleClassLoader) }

                // 2. 模块自身 Context（上游用固定包名 h.Hchat；WCX 模块包名不同，用 PackageNames.MODULE）。
                val moduleContext: Context = runCatching {
                    hostContext.createPackageContext(
                        PackageNames.MODULE,
                        Context.CONTEXT_IGNORE_SECURITY or Context.CONTEXT_INCLUDE_CODE
                    )
                }.getOrNull() ?: hostContext

                val configStore = ConfigStore(hostContext)

                // 3. DexKit 解析在后台任务中完成（DexInstallScheduler 统一生成代保护）。
                //    宿主微信的 apk 路径与 ClassLoader 直接从 hostContext 获取
                //    （WCX 的 StartupAgent 加载链没有 XC_LoadPackage.LoadPackageParam，
                //    这里按上游 FeatureContext 的要求合成一个等价的 LoadPackageParam）。
                DexInstallScheduler.runDexKitTask {
                    try {
                        val apkPath = hostContext.applicationInfo.sourceDir
                        val hostClassLoader = hostContext.classLoader
                        // WCX 的 libxposed 加载链没有 LoadPackageParam；api-82 jar 里该类构造器均不可用
                        // （无参与 (String) 都不存在）。优先取 legacy 入口缓存的真实 lpparam，
                        // 取不到就传 null（hchat 内仅 LegacyChatInputFeature 用到，且不安装）。
                        val lpparam = runCatching {
                            com.binext.weavex.loader.entry.xp51.Xp51HookEntry.getLoadPackageParam()
                        }.getOrNull()
                        val dexKit = DexKitBridge.create(apkPath)
                        val finder = DexFinder(dexKit, hostClassLoader, hostContext)
                        val bridgeHolder = DexBridgeHolder(dexKit, finder, hostClassLoader, apkPath)
                        val context = FeatureContext(
                            hostContext,
                            moduleContext,
                            hostClassLoader,
                            lpparam,
                            dexKit,
                            finder,
                            EventBus.get(),
                            configStore,
                            bridgeHolder,
                            UIRegistry.get()
                        )

                        // 仅安装保留的共享服务，避免与主模块重复注册。
                        // 群成员变动提醒 = Hchat 的「进退群监控」（上游 groupleave 包完整实现：
                        // 退群/进群检测 + 用自己账号发文本/卡片/媒体 + 监听群名单 + 延迟 + @群成员）。
                        // 它自己的开关在设置页里（GroupLeaveMonitorSettings.KEY_ENABLE，默认关），
                        // 这里只负责把 Feature 装上，不改变默认行为。
                        // GroupRenameMonitorFeature = 群内昵称变更监控（同上，默认关）。
                        val features = listOf(
                            WechatApiFeature(),
                            GroupLeaveMonitorFeature(),
                            GroupRenameMonitorFeature(),
                            // 自动抢红包（模板引擎）：设置页即 h/Hchat 的 RedPacketMiuixPage
                            //（多模板/按群绑定/关键词/避让时段/通知/祝福/自动回复），
                            // 引擎开关由模板页「自动抢红包」控制（hb_auto_enable，默认关）。
                            AutoRedPacketFeature(),
                        )
                        val initialized = ArrayList<Feature>(features.size)
                        for (feature in features) {
                            try {
                                feature.onInit(context)
                                initialized.add(feature)
                            } catch (t: Throwable) {
                                WeLogger.e(TAG, "onInit 失败: ${feature.featureId()}", t)
                            }
                        }
                        for (feature in initialized) {
                            try {
                                val enabled = runCatching { feature.isEnabled(context) }.getOrDefault(true)
                                if (!enabled) {
                                    WeLogger.i(TAG, "feature 未启用，跳过: ${feature.featureId()}")
                                    continue
                                }
                                feature.install(context)
                                WeLogger.i(TAG, "feature 已安装: ${feature.featureId()}")
                            } catch (t: Throwable) {
                                WeLogger.e(TAG, "install 失败: ${feature.featureId()}", t)
                            }
                        }

                        WeChatApis.media()?.videos()?.let { videos ->
                            val sender by lazy { WeChatModernVideoSender(context, videos) }
                            WeMessageApi.sendModernVideo = { talker, path ->
                                if (sender.prepare()) sender.send(talker, path, cacheThumb = true) else null
                            }
                        }

                        // 5. 放行 BRIDGE 阶段的延迟任务（微信 API resolveAll / 数据库解析）。
                        DexInstallScheduler.markDexBridgeReady()
                        bootstrapped = true
                        WeLogger.i(TAG, "Hchat 共享服务引导完成")
                    } catch (t: Throwable) {
                        WeLogger.e(TAG, "DexKit 阶段引导失败: ${t.message}", t)
                    }
                }
            } catch (t: Throwable) {
                WeLogger.e(TAG, "引导失败: ${t.message}", t)
            }
        }, "WeaveX-HchatInit").apply { isDaemon = true }.start()
    }
}
