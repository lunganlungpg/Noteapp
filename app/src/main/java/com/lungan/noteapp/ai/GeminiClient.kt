package com.lungan.noteapp.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** One piece of a Gemini request: text or a PNG image. */
sealed class Part {
    data class Text(val text: String) : Part()
    class Png(val bytes: ByteArray) : Part()
}

class GeminiException(message: String, val code: Int = 0) : Exception(message) {
    val rateLimited get() = code == 429
    val badKey get() = code == 400 && (message ?: "").contains("API key", ignoreCase = true) || code == 401 || code == 403
}

/** Minimal HTTP so the client can be tested without a network. */
fun interface Http {
    /** Returns (status code, body). */
    fun send(method: String, url: String, headers: Map<String, String>, body: String?): Pair<Int, String>
}

object UrlHttp : Http {
    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        return code to text
    }
}

/**
 * Google Gemini REST client (generativelanguage.googleapis.com, v1beta).
 * The API key is sent in the x-goog-api-key header, never in the URL.
 */
class GeminiClient(
    private val apiKey: () -> String?,
    private val model: () -> String,
    private val http: Http = UrlHttp,
    private val base: String = "https://generativelanguage.googleapis.com/v1beta"
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun key(): String = apiKey()?.trim()?.takeIf { it.isNotEmpty() }
        ?: throw GeminiException("Add your Gemini API key in Settings → Gemini", 401)

    /** Sends [parts] and returns the model's reply parsed as JSON (when [schema] is given) or as {"text": …}. */
    fun generate(parts: List<Part>, system: String, schema: JsonObject? = null, temperature: Double = 0.1): JsonObject {
        val body = requestBody(parts, system, schema, temperature)
        val (code, text) = http.send("POST", "$base/models/${model().trim()}:generateContent",
            mapOf("x-goog-api-key" to key(), "Content-Type" to "application/json"), body.toString())
        if (code !in 200..299) throw error(code, text)
        val reply = replyText(text)
        if (schema == null) return buildJsonObject { put("text", reply) }
        return runCatching { json.parseToJsonElement(stripFences(reply)).jsonObject }
            .getOrElse { throw GeminiException("Gemini sent an answer I could not read") }
    }

    /** Models this key can use for generateContent, e.g. "gemini-3.8-flash". */
    fun listModels(): List<String> {
        val (code, text) = http.send("GET", "$base/models?pageSize=200", mapOf("x-goog-api-key" to key()), null)
        if (code !in 200..299) throw error(code, text)
        val models = json.parseToJsonElement(text).jsonObject["models"]?.jsonArray ?: return emptyList()
        return models.mapNotNull { m ->
            val o = m.jsonObject
            val methods = o["supportedGenerationMethods"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
            val name = o["name"]?.jsonPrimitive?.content?.removePrefix("models/") ?: return@mapNotNull null
            if ("generateContent" in methods && name.startsWith("gemini")) name else null
        }.sorted()
    }

    fun requestBody(parts: List<Part>, system: String, schema: JsonObject?, temperature: Double): JsonObject = buildJsonObject {
        put("systemInstruction", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject { put("text", system) }) }) })
        put("contents", buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    for (p in parts) when (p) {
                        is Part.Text -> add(buildJsonObject { put("text", p.text) })
                        is Part.Png -> add(buildJsonObject {
                            put("inline_data", buildJsonObject {
                                put("mime_type", "image/png")
                                put("data", Base64.getEncoder().encodeToString(p.bytes))
                            })
                        })
                    }
                })
            })
        })
        put("generationConfig", buildJsonObject {
            put("temperature", temperature)
            if (schema != null) {
                put("responseMimeType", "application/json")
                put("responseSchema", schema)
            }
        })
    }

    private fun replyText(body: String): String {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse { throw GeminiException("Unexpected reply from Gemini") }
        val cand = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
        if (cand == null) {
            val reason = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull
            throw GeminiException(if (reason != null) "Gemini declined this ($reason)" else "Gemini gave no answer")
        }
        val parts = cand["content"]?.jsonObject?.get("parts")?.jsonArray ?: JsonArray(emptyList())
        // skip thought summaries; join the visible text parts
        val text = parts.mapNotNull { p ->
            val o = p.jsonObject
            if (o["thought"]?.jsonPrimitive?.contentOrNull == "true") null else o["text"]?.jsonPrimitive?.contentOrNull
        }.joinToString("")
        if (text.isBlank()) throw GeminiException("Gemini gave an empty answer (${cand["finishReason"]?.jsonPrimitive?.contentOrNull ?: "no reason"})")
        return text
    }

    private fun error(code: Int, body: String): GeminiException {
        val msg = runCatching { json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content }.getOrNull()
        val friendly = when (code) {
            429 -> "Gemini rate limit reached. Wait a moment, then tap to retry."
            401, 403 -> "Gemini refused the API key. Check it in Settings → Gemini."
            404 -> "Model \"${model()}\" not found. Pick another in Settings → Gemini."
            in 500..599 -> "Gemini is busy right now. Tap to retry."
            else -> msg ?: "Gemini error $code"
        }
        return GeminiException(if (code == 400 && msg != null && msg.contains("API key", true)) "Gemini refused the API key. Check it in Settings → Gemini." else friendly, code)
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-3.8-flash"

        fun stripFences(s: String): String {
            val t = s.trim()
            if (!t.startsWith("```")) return t
            return t.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        }
    }
}

internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
