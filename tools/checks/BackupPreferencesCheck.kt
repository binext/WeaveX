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
    // 1.2.0 的中文开关键保留原值和缺省状态，三次导入不得产生新 ID 键或串写另一个存储。
    val choices = mapOf("防撤回" to true, "主页会话隐藏" to false, "屏蔽铃声" to false,
        "chat_summary_count" to 100, "chat_summary_prompt" to "样本")
    val old = buildJsonObject {
        policy.encode(choices).forEach { (key, value) -> put(key, value) }
        for (key in listOf("script_plugin_run_on_start", "script_plugin_item_test", "脚本引擎 (Python)",
            "Hchat_script_plugin_market", "python.plugin.sample", "自动抢红包", "AI 自动回复（独立接口）")) {
            put(key, buildJsonObject { put("type", "bool"); put("value", true) })
        }
    }
    val imported = policy.decode(old, "-reserved")
    check(imported == choices)
    val main = mutableMapOf<String, Any>("防撤回" to false, "主页会话隐藏" to true)
    val clone = main.toMutableMap()
    repeat(3) {
        check(policy.restore(imported, main::get) { key, value -> main[key] = value } == choices.size)
        check(main == choices && "通讯录隐藏" !in main)
        check(clone == mapOf("防撤回" to false, "主页会话隐藏" to true))
    }
    val restored = policy.restore(imported, clone::get) { key, value ->
        if (key == "主页会话隐藏") error("synthetic write failure")
        clone[key] = value
    }
    check(restored == choices.size - 1 && clone["主页会话隐藏"] == true && clone["屏蔽铃声"] == false)
    println("BackupPreferences OK")
}
