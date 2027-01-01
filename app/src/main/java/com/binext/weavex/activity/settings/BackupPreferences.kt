package com.binext.weavex.activity.settings

import java.util.Base64
import kotlinx.serialization.json.*

/** v1 只传递设置。连接地址也可能内嵌密钥，且不能把本机凭据带到导入的地址。 */
internal object BackupPreferences {
    const val PROFILES = "ai_config_profiles_v1"

    private val localOnly = setOf(
        "ai_global_extra_headers", "ai_global_api_endpoint", "ai_global_api_style",
        "ai_global_model", "ai_global_active", "ai_global_checked_at", "ai_global_status_detail",
        "ai_global_migrated", "ai_config_active_profile_v1", "api_auth_token", "api_port",
        "ai_master_enabled", "AI 自动回复（独立接口）", "自动抢红包", "群成员变动提醒", "API + MCP 服务器", "virtual_voip_stream_url", "hide_search_command",
    )

    private fun excluded(key: String) = key in localOnly ||
        key.endsWith("_api_key") || key.endsWith("_api_url") || key.endsWith("_bot_token") ||
        key == "脚本引擎 (Python)" || key == "脚本引擎 (Java)" ||
        key.startsWith("python.plugin.") || key == "python.trust_warning.accepted" ||
        key == "python_editor_soft_wrap" || key.startsWith("script_plugin_") ||
        key.startsWith("Hchat_script_plugin_")

    // 仅允许档案的已知非连接字段。新字段、未知对象、URL、请求头和密钥均不透传。
    private val fields = setOf(
        "id", "name", "provider", "apiStyle", "model", "temperature", "maxTokens",
        "thinkMode", "stream", "timeoutSeconds", "systemPrompt", "imageRecognition",
        "retryCount", "topP", "seed", "stop", "jsonMode", "presencePenalty", "frequencyPenalty",
    )

    private fun JsonElement.stringValue() = jsonPrimitive.also { require(it.isString) }.content

    private fun profiles(raw: String): List<JsonObject> {
        if (raw.isBlank()) return emptyList()
        val ids = mutableSetOf<String>()
        return Json.parseToJsonElement(raw).jsonArray.map {
            val item = it.jsonObject
            val id = item.getValue("id").stringValue()
            require(id.isNotBlank() && ids.add(id))
            item
        }
    }

    private fun portableProfiles(raw: String) = JsonArray(profiles(raw).map { profile ->
        buildJsonObject {
            for ((field, value) in profile) {
                if (field in fields) put(field, value.jsonPrimitive)
                if (field == "favoriteModels") {
                    value.jsonArray.forEach { it.stringValue() }
                    put(field, value)
                }
            }
        }
    }).toString()

    /** 保留本机完整档案，包括当前选择及仅本机存在的档案。仅追加新 ID。 */
    fun mergeProfiles(local: String?, incoming: String): String {
        val existing = profiles(local.orEmpty())
        val ids = existing.mapTo(mutableSetOf()) { it["id"] }
        val added = profiles(portableProfiles(incoming)).filter { it["id"] !in ids }
        return if (added.isEmpty() && local != null) local else JsonArray(existing + added).toString()
    }

    fun encode(values: Map<String, *>) = buildJsonObject {
        for ((key, raw) in values) {
            if (excluded(key)) continue
            val value = if (key == PROFILES) portableProfiles(raw as String) else raw
            val typed = when (value) {
                is Boolean -> "bool" to JsonPrimitive(value)
                is Int -> "int" to JsonPrimitive(value)
                is Long -> "long" to JsonPrimitive(value)
                is Float -> "float" to JsonPrimitive(value.also { require(it.isFinite()) })
                is String -> "string" to JsonPrimitive(value)
                is Set<*> -> "stringSet" to JsonArray(value.map { JsonPrimitive(it as String) })
                is ByteArray -> "bytes" to JsonPrimitive(Base64.getEncoder().encodeToString(value))
                else -> continue
            }
            put(key, buildJsonObject {
                put("type", typed.first)
                put("value", typed.second)
            })
        }
    }

    fun decode(original: JsonObject, reservedSuffix: String): Map<String, Any> =
        original.filterKeys { !excluded(it) }.mapValues { (key, element) ->
            require(key.isNotBlank() && !key.endsWith(reservedSuffix) && '\u0000' !in key)
            val entry = element.jsonObject
            val value = entry.getValue("value")
            val type = entry.getValue("type").stringValue()
            if (key == PROFILES) {
                require(type == "string")
                return@mapValues portableProfiles(value.stringValue())
            }
            when (type) {
                "bool" -> value.jsonPrimitive.boolean
                "int" -> value.jsonPrimitive.int
                "long" -> value.jsonPrimitive.long
                "float" -> value.jsonPrimitive.float.also { require(it.isFinite()) }
                "string" -> value.stringValue()
                "stringSet" -> value.jsonArray.mapTo(HashSet()) { it.stringValue() }
                "bytes" -> Base64.getDecoder().decode(value.stringValue())
                else -> error("不支持的配置类型")
            }
        }

    /** MMKV 的 putObject 返回自身，用回读结果统计恢复数。 */
    fun restore(values: Map<String, Any>, read: (String) -> Any?, write: (String, Any) -> Unit): Int =
        values.count { (key, incoming) ->
            runCatching {
                val value = if (key == PROFILES) mergeProfiles(read(key) as String?, incoming as String) else incoming
                write(key, value)
                val saved = read(key)
                if (value is ByteArray) value.contentEquals(saved as? ByteArray) else saved == value
            }.getOrDefault(false)
        }
}
