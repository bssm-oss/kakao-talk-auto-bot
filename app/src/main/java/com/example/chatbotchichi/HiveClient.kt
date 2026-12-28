package com.example.kakaotalkautobot

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** OpenAI 형식 원격 공급자(NVIDIA·Hive) chat/completions HTTP 클라이언트. 키는 오류 문구나 로그에 남기지 않는다. */
object HiveClient {
    const val DEFAULT_ENDPOINT = "https://api-cdn.thehive.ai/api/v3/chat/completions"
    const val DEFAULT_MODEL = "deepseek-ai/deepseek-v4.1-flash-1017"

    data class Result(val text: String? = null, val error: String? = null)

    fun buildRequestBody(model: String, prompt: String, maxTokens: Int, temperature: Double? = null): String =
        JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            .put("reasoning_effort", "none")
            .put("max_completion_tokens", maxTokens)
            .apply { if (temperature != null) put("temperature", temperature) }
            .toString()

    fun parseResponse(body: String): String? = try {
        val content = JSONObject(body).optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.takeUnless { it.isNull("content") }
            ?.optString("content")
            ?.trim()
        content?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    fun complete(
        endpoint: String,
        apiKey: String,
        model: String,
        prompt: String,
        maxTokens: Int,
        connectTimeoutMs: Int = 15000,
        readTimeoutMs: Int = 30000,
        temperature: Double? = null,
    ): Result {
        if (apiKey.isBlank()) return Result(error = "missing api key")
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(endpoint)
            val loopback = url.host == "127.0.0.1" || url.host == "localhost"
            if (url.protocol != "https" && !loopback) return Result(error = "insecure endpoint")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            connection.outputStream.use { it.write(buildRequestBody(model, prompt, maxTokens, temperature).toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) return Result(error = "http $code")
            val body = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            parseResponse(body)?.let { Result(text = it) } ?: Result(error = "empty response")
        } catch (_: SocketTimeoutException) {
            Result(error = "timeout")
        } catch (e: Exception) {
            Result(error = "request failed: ${e.javaClass.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }
}
