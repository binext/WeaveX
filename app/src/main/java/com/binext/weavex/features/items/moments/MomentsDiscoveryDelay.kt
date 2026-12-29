package com.binext.weavex.features.items.moments

import android.os.Handler
import android.os.Looper

/** 每种操作单独排队，只保存动态标识和回调。到时重新查库，不持有旧的微信对象。 */
internal class MomentsDiscoveryDelay {
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val tasks = mutableMapOf<String, Runnable>()
    enum class Result { QUEUED, FULL }

    @Synchronized
    fun schedule(key: String, minutes: Int, resume: () -> Unit): Result {
        // 重复入库既不能提前发送，也不能重置倒计时。
        if (tasks.containsKey(key)) return Result.QUEUED
        if (tasks.size >= 256) return Result.FULL
        val task = object : Runnable {
            override fun run() {
                if (synchronized(this@MomentsDiscoveryDelay) { tasks.remove(key, this) }) resume()
            }
        }
        tasks[key] = task
        if (handler.postDelayed(task, minutes.coerceIn(1, 1440) * 60000L)) return Result.QUEUED
        tasks.remove(key)
        return Result.FULL
    }

    @Synchronized
    fun cancelAll() {
        tasks.values.forEach { handler.removeCallbacks(it) }
        tasks.clear()
    }
}
