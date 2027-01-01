package com.binext.weavex.features.items.chat

fun main() {
    var saved = SummaryDraft.fromSaved(100, "原提示词")
    var writes = 0
    fun write(count: Int, prompt: String) {
        writes++
        saved = SummaryDraft.fromSaved(count, prompt)
    }
    val start = saved
    var draft = saved.copy(prompt = "未确认")
    for (input in listOf("5", "50", "501")) draft = draft.copy(countText = input)
    check(draft.save(::write) { saved } == null)
    for (text in listOf("9", "", "1.5", "-10", "99999999999")) {
        check(draft.copy(countText = text).save(::write) { saved } == null)
    }
    draft = saved
    check(draft == start && writes == 0)
    for (text in listOf("10", "100", "500")) {
        val next = draft.copy(countText = text, prompt = if (text == "500") "" else "已确认")
        check(next.save(::write) { saved } == next && saved == next)
    }
    check(writes == 3)
    check(start.save({ _, _ -> error("write failed") }) { saved } == null)
    check(start.save({ _, _ -> }) { saved } == null)
    check(start.save({ _, _ -> }) { start.copy(prompt = "部分写入") } == null)
    println("SummaryDraft OK")
}
