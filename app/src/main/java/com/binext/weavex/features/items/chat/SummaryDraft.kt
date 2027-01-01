package com.binext.weavex.features.items.chat

/** 条数和提示词共用一次确认。编辑时保留原始输入，避免将 501 的中间值 50 写入偏好。 */
internal data class SummaryDraft(val countText: String, val prompt: String) {
    companion object {
        const val MIN_COUNT = 10
        const val MAX_COUNT = 500
        fun fromSaved(count: Int, prompt: String) =
            SummaryDraft(count.coerceIn(MIN_COUNT, MAX_COUNT).toString(), prompt)
    }

    val count: Int? get() = countText.toIntOrNull()?.takeIf { it in MIN_COUNT..MAX_COUNT }

    fun save(write: (Int, String) -> Unit, read: () -> SummaryDraft): SummaryDraft? {
        val valid = count ?: return null
        return try {
            write(valid, prompt)
            read().takeIf { it.count == valid && it.prompt == prompt }
        } catch (_: Exception) {
            null
        }
    }
}
