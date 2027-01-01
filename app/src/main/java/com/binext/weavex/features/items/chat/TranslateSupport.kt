package com.binext.weavex.features.items.chat

import com.binext.weavex.features.ai.AiConfig as AiSettings

import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.utils.WeLogger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** AI 工具共用的配置和同步请求，调用方需在 IO 线程执行。 */
object TranslateSupport {

    private const val TAG = "WcxTranslate"

    /** 单次网络请求超时（毫秒）。规范要求 15s。 */
    const val TIMEOUT_MS = 15_000L

    // ─── 与 AIAutoReply 共享的配置键（禁止在这里写死任何 Key） ───────────────────
    private var aiApiUrl by prefOption("ai_reply_api_url", "https://api.deepseek.com/chat/completions")
    private var aiApiKey by prefOption("ai_reply_api_key", "")
    private var aiModel by prefOption("ai_reply_model", "deepseek-chat")

    /** 与 AIAutoReply.callAI() 相同的 Json 配置，忽略未知字段。 */
    private val json = Json { ignoreUnknownKeys = true }

    const val SYSTEM_SUMMARY_PROMPT =
        "你是一个聊天记录整理助手，擅长把零散的对话压缩成要点。只输出总结正文，不要复述原文。"

    // ─── AI 配置 ──────────────────────────────────────────────────────────────

    data class AiConfig(
        val apiUrl: String,
        val apiKey: String,
        val model: String,
        /** 图片请求用的模型；空 = 用 [model]。 */
        val visionModel: String = "",
    ) {
        val isUsable: Boolean get() = apiKey.isNotBlank() && apiUrl.isNotBlank()
    }

    /**
     * 读取 AI 接口配置。
     *
     * 全模块只有一处配置入口：「AI 助手 → 设置 → AI 接口」（[com.binext.weavex.features.ai.AiConfig]）。
     * 这里优先用它，用户只填一次，翻译 / 聊天总结 / 自动回复就都能用；
     * 没填过才回落到旧的 `ai_reply_*` 键，保证升级后老配置不会失效，也不产生第二份密钥。
     */
    fun aiConfig(): AiConfig {
        val unified = runCatching {
            if (AiSettings.isConfigured) {
                AiConfig(
                    apiUrl = AiSettings.chatUrl,
                    apiKey = AiSettings.apiKey,
                    model = AiSettings.model,
                    visionModel = AiSettings.visionModel,
                )
            } else {
                null
            }
        }.getOrNull()
        if (unified != null) return unified
        return AiConfig(
            apiUrl = runCatching { aiApiUrl }.getOrDefault(""),
            apiKey = runCatching { aiApiKey }.getOrDefault(""),
            model = runCatching { aiModel }.getOrDefault(""),
        )
    }

    /**
     * 把用户填的地址补全成 OpenAI 兼容的 /chat/completions 地址。
     * 与 AIAutoReply.normalizeApiUrl() 的规则一致：
     * `https://api.deepseek.com` → `https://api.deepseek.com/v1/chat/completions`；
     * 已经带 `/chat/completions` 或 `/completions` 的原样返回。
     */
    fun normalizeApiUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        // 与主链路（AiConfig）用同一套规则：用户填 base 地址（如 https://xxx/v1）即可，
        // 路径按 OpenAI 规范补全，不再各功能各写一套。
        runCatching { AiSettings.chatUrlCandidates(trimmed).firstOrNull() }
            .getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        val t = trimmed.trimEnd('/')
        return when {
            t.endsWith("/chat/completions", ignoreCase = true) -> t
            t.endsWith("/completions", ignoreCase = true) -> t
            else -> "$t/chat/completions"
        }
    }

    // ─── 对外：AI 对话 ────────────────────────────────────────────────────────

    /**
     * OpenAI 兼容 `chat/completions` 调用。
     * 复用 AIAutoReply 的接口地址 / Key / 模型，没有配置时返回可直接展示的失败文案。
     */
    fun chatCompletion(
        systemPrompt: String,
        userPrompt: String,
        config: AiConfig = aiConfig(),
        timeoutMs: Long = TIMEOUT_MS,
    ): Result<String> {
        if (!AiSettings.isMasterEnabled) {
            return Result.failure(IOException(AiSettings.MASTER_DISABLED_MESSAGE))
        }
        if (!config.isUsable) {
            return Result.failure(
                IOException("未配置 AI 接口，请先到「AI 助手 → 设置 → AI 接口」填写接口地址与 API Key")
            )
        }
        val url = normalizeApiUrl(config.apiUrl)
        if (url.isEmpty()) {
            return Result.failure(IOException("AI 接口地址为空，请到「AI 助手 → 设置 → AI 接口」重新填写"))
        }

        val body = runCatching {
            buildJsonObject {
                put("model", config.model.ifBlank { "deepseek-chat" })
                put("temperature", 0.3)
                put("messages", buildJsonArray {
                    if (systemPrompt.isNotBlank()) {
                        add(buildJsonObject {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                    }
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", userPrompt)
                    })
                })
            }.toString()
        }.getOrElse { return Result.failure(IOException("请求体构造失败", it)) }

        val headers = mapOf(
            "Content-Type" to "application/json; charset=utf-8",
            "Authorization" to "Bearer ${config.apiKey}",
        )

        return request(url, "POST", body, headers, timeoutMs).mapCatching { response ->
            val content = parseChatContent(response)
            if (content.isBlank()) throw IOException("AI 返回内容为空，请检查模型名是否正确")
            content
        }
    }

    /**
     * 多模态调用：把一张 JPEG 与提示词一起发过去（图片走 data URL）。
     *
     * 只有支持图片输入的模型能用（如 gpt-4o / qwen-vl / glm-4v）。不支持时接口会直接报错，
     * 错误文案会原样展示，用户能看出是模型不支持而不是模块坏了。
     */
    fun chatCompletionWithImage(
        systemPrompt: String,
        userPrompt: String,
        jpeg: ByteArray,
        config: AiConfig = aiConfig(),
        timeoutMs: Long = 60_000L,
    ): Result<String> {
        if (!AiSettings.isMasterEnabled) {
            return Result.failure(IOException(AiSettings.MASTER_DISABLED_MESSAGE))
        }
        if (!config.isUsable) {
            return Result.failure(IOException("未配置 AI 接口，请先到「AI 助手 → 设置 → AI 接口」填写"))
        }
        if (jpeg.isEmpty()) return Result.failure(IOException("图片内容为空"))
        val url = normalizeApiUrl(config.apiUrl)
        val base64 = android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)
        val body = runCatching {
            buildJsonObject {
                put("model", config.visionModel.ifBlank { config.model }.ifBlank { "gpt-4o" })
                put("temperature", 0.2)
                put("messages", buildJsonArray {
                    if (systemPrompt.isNotBlank()) {
                        add(buildJsonObject {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                    }
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            add(buildJsonObject {
                                put("type", "text")
                                put("text", userPrompt)
                            })
                            add(buildJsonObject {
                                put("type", "image_url")
                                put("image_url", buildJsonObject {
                                    put("url", "data:image/jpeg;base64,$base64")
                                })
                            })
                        })
                    })
                })
            }.toString()
        }.getOrElse { return Result.failure(IOException("请求体构造失败", it)) }

        val headers = mapOf(
            "Content-Type" to "application/json; charset=utf-8",
            "Authorization" to "Bearer ${config.apiKey}",
        )
        return request(url, "POST", body, headers, timeoutMs).mapCatching { response ->
            val content = parseChatContent(response)
            if (content.isBlank()) throw IOException("AI 返回内容为空，请确认模型支持图片输入")
            content
        }
    }

    private fun parseChatContent(body: String): String {
        val root = json.parseToJsonElement(body).jsonObject
        val choices = root["choices"]?.jsonArray
        val first = choices?.firstOrNull()?.jsonObject
        return first?.get("message")?.jsonObject?.get("content")
            ?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    }

    // ─── HTTP 基础 ────────────────────────────────────────────────────────────

    /**
     * 同步 HTTP 请求（阻塞，必须在 IO 线程）。2xx 返回响应体，其它情况返回中文失败文案。
     * 连接一定在 finally 里 disconnect，避免 fd 泄漏。
     */
    private fun request(
        url: String,
        method: String,
        body: String?,
        headers: Map<String, String>,
        timeoutMs: Long,
    ): Result<String> {
        val timeoutInt = timeoutMs.coerceIn(3_000L, 60_000L).toInt()
        val result = runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
                connection.connectTimeout = timeoutInt
                connection.readTimeout = timeoutInt
                if (body != null) {
                    connection.doOutput = true
                    connection.outputStream.use { stream ->
                        stream.write(body.toByteArray(Charsets.UTF_8))
                    }
                }
                val code = connection.responseCode
                val text = if (code in 200..299) {
                    connection.inputStream.bufferedReader().use { it.readText() }
                } else {
                    runCatching {
                        connection.errorStream?.bufferedReader()?.use { it.readText() }
                    }.getOrNull().orEmpty()
                }
                if (code !in 200..299) throw IOException(httpErrorMessage(code, text))
                text
            } finally {
                runCatching { connection.disconnect() }
            }
        }
        return result.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(friendlyError(it, timeoutInt)) },
        )
    }

    private fun httpErrorMessage(code: Int, body: String): String {
        val base = when (code) {
            400 -> "400 请求格式错误"
            401 -> "401 未授权 — API Key 无效或已过期"
            403 -> "403 无访问权限"
            404 -> "404 接口地址不存在"
            408 -> "408 请求超时"
            413 -> "413 请求内容过大"
            429 -> "429 请求过于频繁，请稍后再试"
            in 500..599 -> "$code 服务器错误"
            else -> "HTTP $code"
        }
        val snippet = body.trim().replace('\n', ' ').take(120)
        return if (snippet.isBlank()) base else "$base：$snippet"
    }

    /** 把底层异常翻译成用户能看懂的中文。 */
    private fun friendlyError(error: Throwable, timeoutMs: Int): Exception = when (error) {
        // 注意顺序：SocketTimeout / UnknownHost / ConnectException 都是 IOException 的子类，
        // 必须先判断，否则会被下面的 IOException 分支吃掉，用户看到的是英文的 "Read timed out"。
        is SocketTimeoutException -> IOException("请求超时（${timeoutMs / 1000}s），请检查网络后重试", error)
        is UnknownHostException -> IOException("DNS 解析失败，请检查网络", error)
        is java.net.ConnectException -> IOException("无法连接服务器，请检查网络或接口地址", error)
        is IOException -> if (error.message.isNullOrBlank()) IOException("网络异常，请稍后重试", error) else error
        else -> {
            WeLogger.e(TAG, "网络请求失败", error)
            IOException(error.message?.takeIf { it.isNotBlank() } ?: "未知错误（${error.javaClass.simpleName}）", error)
        }
    }
}
