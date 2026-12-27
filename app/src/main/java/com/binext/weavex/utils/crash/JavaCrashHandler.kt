package com.binext.weavex.utils.crash

import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.crash.CrashInfoCollector.collectCrashInfo
import com.binext.weavex.utils.polyfills.getThreadId
import kotlin.system.exitProcess
import java.util.concurrent.atomic.AtomicBoolean

object JavaCrashHandler : Thread.UncaughtExceptionHandler {

    private const val TAG = "JavaCrashHandler"

    @Volatile
    private var defaultHandler: Thread.UncaughtExceptionHandler? = null

    private var installed = false
    private val isHandling = AtomicBoolean(false)
    private val delegating = ThreadLocal<Boolean>()

    @Synchronized
    fun install() {
        if (installed) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous === this) return
        defaultHandler = previous
        Thread.setDefaultUncaughtExceptionHandler(this)
        installed = true
    }

    @Synchronized
    fun uninstall() {
        if (!installed) return
        // 不覆盖宿主或其他框架之后安装的处理器。
        if (Thread.getDefaultUncaughtExceptionHandler() === this) {
            Thread.setDefaultUncaughtExceptionHandler(defaultHandler)
            installed = false
        }
    }

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        // 上游 handler 若回调当前 handler，必须停止递归。
        if (delegating.get() == true) exitProcess(1)
        if (!isHandling.compareAndSet(false, true)) {
            delegate(thread, throwable)
            return
        }

        try {
            WeLogger.e(TAG, "========================================")
            WeLogger.e(TAG, "Uncaught exception detected!")
            WeLogger.e(
                TAG,
                "Thread: " + thread.name + " (ID: " + thread.getThreadId() + ")"
            )
            WeLogger.e(TAG, "Exception: " + throwable.javaClass.name)
            WeLogger.e(TAG, "Message: " + throwable.message)
            runCatching {
                WeLogger.e(TAG, "Classification: " + CrashInfoCollector.classificationSummary(throwable))
            }
            WeLogger.e(TAG, "========================================")

            // 收集崩溃信息
            val crashInfo = collectCrashInfo(HostInfo.application, throwable, "JAVA")

            // 保存崩溃日志（标记为Java崩溃）
            val logPath = CrashLogsManager.saveCrashLog(crashInfo, true)
            if (logPath != null) {
                WeLogger.i(TAG, "java crash log saved to: $logPath")
            } else {
                WeLogger.e(TAG, "failed to save Java crash log")
            }

            WeLogger.e(TAG, "crash details", throwable)
        } catch (e: Throwable) {
            WeLogger.e(TAG, "error while handling crash", e)
        } finally {
            // 未捕获异常意味着该线程的执行已中断，日志不能证明已恢复。
            // 不根据异常消息或线程名称吞掉宿主异常，保留 Android 默认退出语义。
            try {
                runCatching { WeLogger.flush() }
                delegate(thread, throwable)
            } finally {
                isHandling.set(false)
            }
        }
    }

    private fun delegate(thread: Thread, throwable: Throwable) {
        delegating.set(true)
        try {
            val previous = defaultHandler
            if (previous != null && previous !== this) {
                previous.uncaughtException(thread, throwable)
            } else {
                exitProcess(1)
            }
        } finally {
            delegating.remove()
        }
    }
}
