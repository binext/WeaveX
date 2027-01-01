package com.binext.weavex.ai

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 两个入口共享同一会话的待发位置。取消 Job 不能中断阻塞式 HTTP，故提交前再次核验。 */
internal object ReplyTasks {
    data class Conversation(val account: String, val talker: String)
    enum class Source { PROFILE, INDEPENDENT }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val pending = mutableMapOf<Conversation, Ticket>()

    class Ticket internal constructor(
        val key: Conversation,
        val source: Source,
        private val authorized: () -> Boolean,
    ) {
        internal lateinit var job: Job

        // authorized 可能读取档案。禁止持有队列锁时调用它，避免与档案写入相互等待。
        fun valid(): Boolean = job.isActive && runCatching(authorized).getOrDefault(false) &&
            synchronized(pending) { pending[key] === this && job.isActive }

        fun send(action: () -> Boolean): Boolean {
            if (!valid()) return false
            synchronized(pending) {
                if (pending[key] !== this || !job.isActive) return false
                pending.remove(key)
            }
            return action()
        }
    }

    fun schedule(
        key: Conversation,
        source: Source,
        authorized: () -> Boolean,
        work: suspend Ticket.() -> Unit,
    ): Job? {
        if (key.account.isBlank() || key.talker.isBlank()) return null
        val ticket = Ticket(key, source, authorized)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (ticket.valid()) ticket.work()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 不记录网络响应或会话正文。任务结束即移除，不自动重发。
            }
        }
        ticket.job = job
        job.invokeOnCompletion {
            synchronized(pending) { pending.remove(key, ticket) }
        }
        val prior = synchronized(pending) {
            if (source == Source.INDEPENDENT && pending[key]?.source == Source.PROFILE) {
                job.cancel()
                return null
            }
            pending.put(key, ticket)
        }
        prior?.job?.cancel()
        job.start()
        return job
    }

    fun cancel(source: Source? = null, talker: String? = null) {
        val removed = synchronized(pending) {
            pending.values.filter { (source == null || source == it.source) &&
                (talker == null || talker == it.key.talker) }
                .also { tasks -> tasks.forEach { pending.remove(it.key) } }
        }
        removed.forEach { it.job.cancel() }
    }
}
