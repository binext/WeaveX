package com.binext.weavex.activity.settings

import kotlinx.serialization.json.*

// 与 BackupPreferences.kt 一起编译，在普通 JVM 执行。全部数据为合成值。
fun main() {
    val policy = BackupPreferences
    val secret = "SYNTHETIC-CREDENTIAL"
    val local = """[{"id":"one","apiKey":"local","extraHeaders":"keep","url":"local-gateway"}]"""
    val incoming = """[{"id":"one","apiKey":"$secret"},{"id":"two","model":"small","url":"$secret",
        "apiKey":"$secret","extraHeaders":"$secret","newField":{"secret":"$secret"},"favoriteModels":["small"]}]"""
    val protected = listOf("ai_global_api_key", "ai_global_extra_headers", "ai_global_api_url",
        "ai_global_status_detail", "ai_reply_api_key", "smart_reply_api_key", "api_auth_token",
        "hsp_daily_quote_api_key", "sticker_panel_telegram_bot_token", "hide_search_command",
        "ai_config_active_profile_v1", "ai_master_enabled", "AI 自动回复（独立接口）", "自动抢红包", "群成员变动提醒", "script_plugin_enable", "Hchat_script_plugin_v2",
        "python.plugin.sample", "python.trust_warning.accepted", "python_editor_soft_wrap",
        "脚本引擎 (Python)", "脚本引擎 (Java)")
    val control = mapOf("b" to false, "i" to 3, "l" to Long.MAX_VALUE, "f" to 0.125f,
        "s" to "分组", "set" to setOf("一","二"), "bytes" to byteArrayOf(1,2))
    val raw = control + protected.associateWith { secret } + (policy.PROFILES to incoming)
    val clean = policy.encode(raw)
    check(secret !in clean.toString() && clean.size == control.size + 1)
    val legacy = buildJsonObject {
        clean.forEach { (key, value) -> put(key, value) }
        for (key in protected + policy.PROFILES) put(key, buildJsonObject {
            put("type", "string")
            put("value", if (key == policy.PROFILES) incoming else secret)
        })
    }
    val decoded = policy.decode(legacy, "-reserved")
    check(policy.encode(decoded) == clean)
    val store = protected.associateWith<String, Any> { "local" }.toMutableMap()
    store[policy.PROFILES] = local
    repeat(2) {
        check(policy.restore(decoded, store::get) { k, v -> store[k] = v } == decoded.size)
        check(protected.all { store[it] == "local" })
        val result = Json.parseToJsonElement(store[policy.PROFILES] as String).jsonArray
        check(result.size == 2 && result[0] == Json.parseToJsonElement(local).jsonArray.first())
        check(secret !in result.toString() && result[1].jsonObject["model"] == JsonPrimitive("small"))
    }
    check(policy.restore(control, { null }) { _, _ -> } == 0)
    check(policy.restore(control, store::get) { _, _ -> error("write failed") } == 0)
    check(runCatching { policy.encode(mapOf(policy.PROFILES to "broken")) }.isFailure)
    check(runCatching { policy.decode(policy.encode(mapOf("x-reserved" to true)), "-reserved") }.isFailure)
    check(runCatching { policy.mergeProfiles("bad", incoming) }.isFailure)
    println("BackupPreferences OK")
}
