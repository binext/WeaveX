package com.binext.weavex.features.items.moments

import com.binext.weavex.features.api.core.WeApi
import com.binext.weavex.features.api.ui.MomentReceipts
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/** 回执排回发起操作的同一串行队列。即使回调先返回，也要等提交记录落盘后才能更新。 */
internal fun receiptRequest(account: String, owner: String, snsId: Long, type: Int, worker: Executor,
    rejected: (String) -> Unit = {}) =
    MomentReceipts.Request(account, owner, snsId, type) { request, errorType, errorCode ->
        try {
            worker.execute {
                if (WeApi.selfWxId == account) {
                    if (errorType == 4 && errorCode != 0) rejected(request)
                    MomentsInteractionLedger.receipt(account, request, errorType, errorCode)
                }
            }
        } catch (_: RejectedExecutionException) {
            // 队列已满时沿用入库回读，不重发请求。
        }
    }
