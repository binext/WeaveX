package com.binext.weavex.loader.startup

import com.binext.weavex.ai.ReplyTasks
import android.app.ActivityManager
import android.content.Context
import android.content.res.Resources
import android.os.Process
import android.os.SystemClock
import com.tencent.mm.boot.BuildConfig
import com.binext.weavex.constants.PackageNames
import com.binext.weavex.constants.Preferences
import com.binext.weavex.dexkit.cache.DexCacheManager
import com.binext.weavex.features.core.FeaturesLoader
import com.binext.weavex.dynamic.SelfHealingMonitor
import com.binext.weavex.loader.utils.ActivityProxy
import com.binext.weavex.loader.utils.ParcelableFixer
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.MainThreadWatchdog
import com.binext.weavex.utils.RuntimeConfig
import com.binext.weavex.utils.TargetProcesses
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.ai.AiProfileInitializer
import com.binext.weavex.utils.crash.ExitReasonRecorder
import com.binext.weavex.utils.crash.JavaCrashHandler
import com.binext.weavex.utils.crash.NativeCrashHandler
import com.binext.weavex.utils.crash.ProcessTimeline
import com.binext.weavex.utils.hookBeforeDirectly
import com.binext.weavex.utils.invokeOriginal
import com.binext.weavex.utils.reflection.int

object WeLauncher {

    // SharedPreferences 对监听器持弱引用，须由主进程保留实例。
    private val accountListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "login_weixin_username") ReplyTasks.cancel()
    }

    fun init(context: Context) {
        WeLogger.d(TAG, "loading in process name=${TargetProcesses.currentName}, type=${TargetProcesses.currentType}")

        // 尽早接管未捕获异常：模块后台线程/协程抛异常时只记录、不结束宿主进程，
        // 否则 Android 会直接杀掉整个微信进程（用户感知就是「微信被强行停止」）。
        runCatching { JavaCrashHandler.install() }

        // 原生崩溃（SIGSEGV/SIGABRT/SIGBUS…）Java 层完全抓不到，而它正是「微信莫名其妙
        // 被杀、日志里什么都没有」最常见的成因。Rust 侧 crash_handler 早已实现（且会链式
        // 调用微信自己注册的旧 handler，不会吞掉宿主处理），只是一直没被安装 —— 这里补上。
        runCatching { NativeCrashHandler.install() }
            .onFailure { WeLogger.w(TAG, "native crash handler install failed: ${it.message}") }

        // 记录上次进程退出原因（内存回收 / 崩溃 / ANR / 用户强行停止），供诊断页区分责任方。
        runCatching {
            val appCtx = context.applicationContext ?: context
            Thread({
                // 启动时间线 + 上次退出原因：用于判断「后台被杀」是偶发还是周期性。
                runCatching { ProcessTimeline.recordStartup(appCtx) }
                runCatching { ExitReasonRecorder.recordOnStartup(appCtx) }
                // AI 档案的初始化是内存态：进程重启后还能读到 initializing 的档案，
                // 说明上一次被中断了，必须复位成失败态，否则档案弹窗会永远停在「准备中」。
                if (TargetProcesses.isInMain) {
                    runCatching { AiProfileInitializer.recoverInterrupted() }
                }
            }, "WeaveX-ExitReason").apply { isDaemon = true }.start()
        }

        ParcelableFixer.init()

        // 兜底：「资源表里有 ID、APK 里没有文件」的 res/raw/*.svg 会让微信自己 inflate 时闪退，
        // 这里只对该类资源做降级（其它资源零开销），详见 ResourceFallbackGuard 注释。
        com.binext.weavex.utils.fix.ResourceFallbackGuard.install()

        // dex 缓存 key 只跟「微信版本 / 微信客户端版本」，不跟随模块构建指纹：
        // 缓存里存的是微信侧的类与方法描述符（com.tencent.mm.*），与模块自身 R8 混淆结果无关，
        // 所以同版本号的多次 dev 构建应当直接复用缓存（没有改动功能就不该整轮重新适配）。
        // 单个功能是否需要重新解析由 DexCacheManager 的 methodHash 决定：构建期生成器按
        // resolveDex 源码算哈希，只有该功能的定位实现变了、或缓存缺 key 时才重新解析。
        DexCacheManager.init(
            if (!Preferences.resetDexCacheOnHotUpdate) "${HostInfo.versionName}${HostInfo.versionCode}"
            else "${BuildConfig.VERSION_NAME}${BuildConfig.VERSION_CODE}${BuildConfig.CLIENT_VERSION_ARM64}"
        )

        if (TargetProcesses.isInMain) {
            val appContext = context.applicationContext ?: context
            ActivityProxy.init(appContext)
            // DEX 适配由 FeaturesLoader 按缓存状态发起确认窗口。
            // 不再启动没有 UI 确认回调的旧引擎，避免重复等待确认、重复全量扫描。
            SelfHealingMonitor.init()

            // 主线程卡死取证：心跳停摆 3 秒即抓主线程堆栈落盘（同时写 WCX 运行日志与
            // SharedPreferences，进程被杀后仍能在「模块自检」里看到）。此前这个看门狗
            // 只有实现、从未被安装，所以「点会话整个微信卡死」这种故障现场毫无证据。
            runCatching { MainThreadWatchdog.install() }
                .onFailure { WeLogger.w(TAG, "main thread watchdog install failed: ${it.message}") }

            val prefs =
                context.getSharedPreferences("${PackageNames.WECHAT}_preferences", Context.MODE_PRIVATE)
            RuntimeConfig.mmPrefs = prefs
            prefs.registerOnSharedPreferenceChangeListener(accountListener)

            // fix up Jetpack Compose
            // fuck you google
            Resources::class.java.getDeclaredMethod("getString", int).hookBeforeDirectly {
                result = runCatching { invokeOriginal() }.getOrNull() ?: "null"
            }
        }

        runCatching {
            FeaturesLoader.loadFeatures()
        }.onFailure { WeLogger.e(TAG, "failed to load hooks", it) }

        // 群提醒、红包及共享媒体 API 仅在主进程初始化。
        if (TargetProcesses.isInMain) {
            runCatching {
                com.binext.weavex.features.hchat.HchatBootstrap.install(context)
            }.onFailure { WeLogger.e(TAG, "hchat bootstrap failed", it) }
        }

    }

    /**
     * 等宿主进程进入可见状态（importance <= IMPORTANCE_VISIBLE），最多 [timeoutMs]。
     * 后台冷启动（被 push 拉起）时不会干等：超时后照常继续，只是晚一点解析。
     */
    private fun awaitVisibleOrTimeout(context: Context, timeoutMs: Long) {
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            val selfPid = Process.myPid()
            val deadline = SystemClock.uptimeMillis() + timeoutMs
            while (SystemClock.uptimeMillis() < deadline) {
                val importance = am.runningAppProcesses
                    ?.firstOrNull { it.pid == selfPid }?.importance ?: return
                if (importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) return
                Thread.sleep(500L)
            }
        }
    }

    /** 等主线程消息队列出现一次空闲（说明首屏已渲染完），最多 [timeoutMs]。 */
    private fun awaitMainLooperIdle(timeoutMs: Long) {
        runCatching {
            val latch = java.util.concurrent.CountDownLatch(1)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                runCatching {
                    android.os.Looper.myQueue().addIdleHandler {
                        latch.countDown()
                        false
                    }
                }.onFailure { latch.countDown() }
            }
            latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    private const val TAG = "WeLauncher"
}
