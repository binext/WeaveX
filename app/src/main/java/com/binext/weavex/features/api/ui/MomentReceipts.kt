package com.binext.weavex.features.api.ui

import java.lang.ref.WeakReference
import java.util.UUID

/**
 * 仅关联模块调用期间在同一线程构造、且与回调是同一实例的普通互动请求。
 * 不用文案、时间或动态 ID 单独推断网络结果，不持有微信请求或原始响应正文。
 */
internal object MomentReceipts {
    class Request(
        val account: String, val owner: String, val snsId: Long, val type: Int,
        val complete: (String, Int, Int) -> Unit,
    ) {
        val id = UUID.randomUUID().toString()
        var bound = false
    }

    private data class Pending(val scene: WeakReference<Any>, val created: Long, val request: Request)
    private val pending = mutableListOf<Pending>()
    private val current = ThreadLocal<Request>()
    private const val MAX_AGE_NS = 300_000_000_000L

    fun <T> submit(request: Request, send: () -> T): T {
        val previous = current.get()
        current.set(request)
        return try {
            send()
        } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

    fun capturing() = current.get() != null

    @Synchronized
    fun bind(scene: Any, account: String, owner: String, snsId: Long, type: Int) {
        val request = current.get() ?: return
        if (request.bound || account != request.account || owner != request.owner ||
            snsId != request.snsId || type != request.type) return
        val now = System.nanoTime()
        pending.removeAll { it.scene.get() == null || now - it.created > MAX_AGE_NS }
        if (pending.size >= 128) return
        request.bound = true
        pending.add(Pending(WeakReference(scene), now, request))
    }

    fun finish(scene: Any, errorType: Int, errorCode: Int) {
        val match = synchronized(this) {
            val index = pending.indexOfFirst { it.scene.get() === scene }
            if (index < 0) return
            pending.removeAt(index)
        }
        if (System.nanoTime() - match.created > MAX_AGE_NS) return
        match.request.complete(match.request.id, errorType, errorCode)
    }
}
