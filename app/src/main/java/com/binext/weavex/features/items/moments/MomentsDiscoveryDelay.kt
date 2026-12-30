package com.binext.weavex.features.items.moments

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** 同一账号的后台互动共享首次发现时间。队列与等待记录都仅在当前进程有效。 */
internal class MomentsDiscoveryDelay {
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private class Task(val ticket: String, val linked: Boolean, val callback: Runnable)
    private val tasks = mutableMapOf<String, Task>()
    private var enabledAt = SystemClock.elapsedRealtime()
    enum class Result { QUEUED, FULL }

    companion object {
        private val seen = android.util.LruCache<Pair<String, Long>, Long>(4096)
        private val waiting = mutableMapOf<String, Pair<String, MomentsHistoryRow>>()
        val changes = MutableStateFlow(0L)
        fun changed() = changes.update { it + 1 }

        @Synchronized
        private fun first(account: String, id: Long): Long {
            val key = account to id
            return seen.get(key) ?: SystemClock.elapsedRealtime().also { seen.put(key, it) }
        }

        fun rows(account: String) = synchronized(waiting) {
            waiting.values.filter { it.first == account }.map { it.second }
        }

        fun hide(tickets: Collection<String>) = synchronized(waiting) {
            if (waiting.keys.removeAll(tickets.toSet())) changed()
        }
    }

    @Synchronized
    fun markEnabled() { enabledAt = SystemClock.elapsedRealtime() }

    @Synchronized
    fun isQueued(key: String) = tasks.containsKey(key)

    fun observe(account: String, id: Long) {
        first(account, id)
    }

    @Synchronized
    fun schedule(key: String, minutes: Int, account: String, id: Long, owner: String,
        action: String, source: String, summary: String, shared: Boolean, resume: (() -> Unit) -> Unit): Result {
        if (tasks.containsKey(key)) return Result.QUEUED
        if (tasks.size >= 256) return Result.FULL
        // 刷到时、评论联动各自从触发时起算，后台任务不追溯至启用或修改配置之前。
        val now = SystemClock.elapsedRealtime()
        val start = if (shared) maxOf(first(account, id), enabledAt) else now
        val delay = (start + minutes.coerceIn(1, 1440) * 60_000L - now).coerceAtLeast(0L)
        val ticket = "waiting:" + UUID.randomUUID()
        val time = System.currentTimeMillis()
        val eta = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(time + delay))
        val row = MomentsHistoryRow(time, owner, owner, action, "等待执行", "预计 $eta 执行",
            id.toString(), summary.take(120), snapshots = listOf(ticket))
        val task = Task(ticket, source == "linked", Runnable {
            if (synchronized(this) { tasks[key]?.ticket == ticket }) {
                resume { finish(key, ticket) }
            }
        })
        tasks[key] = task
        synchronized(waiting) { waiting[ticket] = account to row }
        if (!handler.postDelayed(task.callback, delay)) {
            finish(key, ticket)
            return Result.FULL
        }
        changed()
        return Result.QUEUED
    }

    @Synchronized
    private fun finish(key: String, ticket: String) {
        if (tasks[key]?.ticket == ticket) tasks.remove(key)
        hide(listOf(ticket))
    }

    @Synchronized
    fun cancelAll(linkedOnly: Boolean = false) {
        if (!linkedOnly) enabledAt = SystemClock.elapsedRealtime()
        val removed = tasks.filterValues { !linkedOnly || it.linked }
        removed.values.forEach { handler.removeCallbacks(it.callback) }
        hide(removed.values.map { it.ticket })
        tasks.keys.removeAll(removed.keys)
    }
}
