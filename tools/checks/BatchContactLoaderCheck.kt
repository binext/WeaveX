package com.binext.weavex.features.items.batch

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

fun main() = runBlocking {
    val caller = Thread.currentThread()
    var account = "one"
    fun verifyWorker() = check(Thread.currentThread() !== caller)
    suspend fun read() = loadBatchContacts("one", { account }, { verifyWorker(); listOf(2) },
        { verifyWorker(); listOf(1) }, { verifyWorker(); it.sorted() })
    check(read() == listOf(1, 2))
    check(loadBatchContacts<Int>("", { "" }, { error("unexpected") }, { error("unexpected") }, { it }) == null)
    check(loadBatchContacts("one", { account }, { account = "two"; listOf(2) },
        { error("stale group query") }, { it }) == null)
    account = "one"
    check(loadBatchContacts("one", { account }, { listOf(2) }, { listOf(1) },
        { account = "two"; it }) == null)
    account = "one"
    val entered = CountDownLatch(1)
    val resume = CountDownLatch(1)
    var delivered = false
    val job = launch(start = CoroutineStart.UNDISPATCHED) {
        loadBatchContacts("one", { account }, {
            entered.countDown()
            resume.await(5, TimeUnit.SECONDS)
            listOf(1)
        }, { error("query after cancel") }, { it })
        delivered = true
    }
    check(entered.await(5, TimeUnit.SECONDS))
    job.cancel()
    resume.countDown()
    job.join()
    check(!delivered && read() == listOf(1, 2))
    println("BatchContactLoader OK")
}
