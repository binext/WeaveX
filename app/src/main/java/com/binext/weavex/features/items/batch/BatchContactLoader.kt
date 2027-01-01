package com.binext.weavex.features.items.batch

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 查询不可中断时也会在下一步之前复核。切号和取消都不得交付旧名单。 */
internal suspend fun <T> loadBatchContacts(
    account: String,
    currentAccount: () -> String,
    friends: () -> List<T>,
    groups: () -> List<T>,
    prepare: (List<T>) -> List<T>,
): List<T>? = withContext(Dispatchers.IO) {
    suspend fun valid(): Boolean {
        currentCoroutineContext().ensureActive()
        return account.isNotBlank() && account == currentAccount()
    }
    if (!valid()) return@withContext null
    val contacts = friends()
    if (!valid()) return@withContext null
    val rooms = groups()
    if (!valid()) return@withContext null
    val result = prepare(contacts + rooms)
    if (valid()) result else null
}
