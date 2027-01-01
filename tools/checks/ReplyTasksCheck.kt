package com.binext.weavex.ai

import com.binext.weavex.ai.ReplyTasks.Conversation
import com.binext.weavex.ai.ReplyTasks.Source
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

// 用阻塞闩模拟取消后仍能返回的 HTTP。只计数，不连接微信和模型。
fun main() = runBlocking {
    val sent = AtomicInteger()
    val key = Conversation("a", "sample")
    fun fakeSend(): Boolean { sent.incrementAndGet(); return true }

    suspend fun stale(change: (AtomicBoolean) -> Unit) {
        val permit = AtomicBoolean(true)
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val before = sent.get()
        val job = checkNotNull(ReplyTasks.schedule(key, Source.PROFILE, permit::get) {
            entered.countDown()
            resume.await(5, TimeUnit.SECONDS)
            send(::fakeSend)
        })
        check(entered.await(5, TimeUnit.SECONDS))
        change(permit)
        resume.countDown()
        withTimeout(5000) { job.join() }
        check(sent.get() == before)
    }
    stale { it.set(false) } // 发出前重新校验
    stale { ReplyTasks.cancel() } // 总开关或切号
    stale { ReplyTasks.cancel(Source.PROFILE, key.talker) }
    stale { ReplyTasks.cancel(talker = key.talker) } // 本人介入
    stale { ReplyTasks.schedule(key, Source.PROFILE, { true }) {} } // 更新一轮
    stale {
        check(ReplyTasks.schedule(key, Source.INDEPENDENT, { true }) { send(::fakeSend) } == null)
        ReplyTasks.cancel()
    }
    check(ReplyTasks.schedule(Conversation("", "x"), Source.PROFILE, { true }) {} == null)
    val waiting = CountDownLatch(1)
    val old = checkNotNull(ReplyTasks.schedule(key, Source.INDEPENDENT, { true }) {
        waiting.await(5, TimeUnit.SECONDS)
        send(::fakeSend)
    })
    val winner = checkNotNull(ReplyTasks.schedule(key, Source.PROFILE, { true }) {
        send(::fakeSend)
        send(::fakeSend)
    })
    waiting.countDown()
    old.join()
    winner.join()
    check(sent.get() == 1)
    checkNotNull(ReplyTasks.schedule(key.copy(account = "b"), Source.INDEPENDENT, { true }) {
        send(::fakeSend)
    }).join()
    check(sent.get() == 2)
    println("ReplyTasks OK")
}
