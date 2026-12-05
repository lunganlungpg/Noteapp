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
    val badKey get() = (code == 400 && (message ?: "").contains("API key", ignoreCase = true)) || code == 401 || code == 403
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
        c.readTimeout = headers[GeminiClient.TIMEOUT_HEADER]?.toIntOrNull() ?: 60_000
        headers.forEach { (k, v) -> if (k != GeminiClient.TIMEOUT_HEADER) c.setRequestProperty(k, v) }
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

    /** How structured output is requested; the API has changed its field names, so the client finds the one that works. */
    enum class Format { RESPONSE_FORMAT, JSON_SCHEMA, LEGACY_SCHEMA, PROMPT_ONLY }

    /** The first format that worked with this key and model (remembered for later requests). */
    @Volatile var format: Format? = null
        private set

    /** Called when the chosen model does not exist and another one was picked automatically. */
    var onModelReplaced: ((String) -> Unit)? = null
    @Volatile private var modelOverride: String? = null

    private fun currentModel() = modelOverride?.takeIf { it.isNotBlank() } ?: model().trim()

    /** Clears an automatic model choice (after the user picks one in Settings). */
    fun useChosenModel() { modelOverride = null }

    /** Sends [parts] and returns the model's reply parsed as JSON (when [schema] is given) or as {"text": …}. */
    /**
     * [thinking] sets generationConfig.thinkingConfig.thinkingLevel ("MINIMAL", "LOW", …); dropped automatically if the
     * model rejects it. [timeoutMs] limits the wait for this request.
     */
    fun generate(parts: List<Part>, system: String, schema: JsonObject? = null, temperature: Double = 0.1, modelId: String? = null,
                 thinking: String? = null, timeoutMs: Int = 60_000): JsonObject {
        var think = thinking
        val formats = if (schema == null) listOf(Format.PROMPT_ONLY) else (listOfNotNull(format) + Format.entries).distinct()
        var last: GeminiException? = null
        var swappedModel = false
        var i = 0
        while (i < formats.size) {
            val f = formats[i]
            val sys = if (schema != null && f == Format.PROMPT_ONLY) system + "\n\nReply with ONE JSON object only, no prose, matching this JSON schema:\n" + schema else system
            val body = requestBody(parts, sys, if (f == Format.PROMPT_ONLY) null else schema, temperature, f, think)
            val target = modelId?.takeIf { it.isNotBlank() } ?: currentModel()
            val (code, text) = http.send("POST", "$base/models/$target:generateContent",
                mapOf("x-goog-api-key" to key(), "Content-Type" to "application/json", TIMEOUT_HEADER to timeoutMs.toString()), body.toString())
            if (code in 200..299) {
                val reply = replyText(text)
                if (schema == null) return buildJsonObject { put("text", reply) }
                val obj = extractJson(reply)
                if (obj != null) { format = f; return obj }
                last = GeminiException("Gemini sent an answer I could not read"); i++; continue
            }
            val err = error(code, text)
            // a model that doesn't exist (or was retired): switch to the best available one, once
            if (code == 404 && modelId != null) throw GeminiException("Model \"$modelId\" isn't available for this key. Choose another in Settings → Gemini.", 404)
            if (code == 404 && !swappedModel) {
                swappedModel = true
                val better = runCatching { pickModel(listModels()) }.getOrNull()
                if (better != null && better != currentModel()) { modelOverride = better; onModelReplaced?.invoke(better); continue }
            }
            // a model that refuses the thinking setting: ask again without it
            if (code == 400 && think != null && (err.message ?: "").contains("think", ignoreCase = true)) { think = null; continue }
            // 400 here usually means this way of asking for JSON isn't accepted: try the next one
            if (code == 400 && schema != null && !err.badKey && i < formats.size - 1) { last = err; i++; continue }
            throw err
        }
        throw last ?: GeminiException("Gemini gave no usable answer")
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

    fun requestBody(parts: List<Part>, system: String, schema: JsonObject?, temperature: Double, f: Format = Format.RESPONSE_FORMAT, thinking: String? = null): JsonObject = buildJsonObject {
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
            if (thinking != null) put("thinkingConfig", buildJsonObject { put("thinkingLevel", thinking) })
            if (schema != null) when (f) {
                Format.RESPONSE_FORMAT -> put("responseFormat", buildJsonObject {
                    put("text", buildJsonObject { put("mimeType", "application/json"); put("schema", schema) })
                })
                Format.JSON_SCHEMA -> { put("responseMimeType", "application/json"); put("responseJsonSchema", schema) }
                Format.LEGACY_SCHEMA -> { put("responseMimeType", "application/json"); put("responseSchema", upperTypes(schema)) }
                Format.PROMPT_ONLY -> {}
            }
        })
    }

    /** Old-style schemas spell types in capitals (OBJECT, STRING). */
    private fun upperTypes(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { (k, v) -> if (k == "type" && v is JsonPrimitive) JsonPrimitive(v.content.uppercase()) else upperTypes(v) })
        is JsonArray -> JsonArray(e.map { upperTypes(it) })
        else -> e
    }

    /** The JSON object in a reply, even if it came wrapped in prose or code fences. */
    private fun extractJson(reply: String): JsonObject? {
        val t = stripFences(reply)
        runCatching { return json.parseToJsonElement(t).jsonObject }
        val a = t.indexOf('{'); val b = t.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return runCatching { json.parseToJsonElement(t.substring(a, b + 1)).jsonObject }.getOrNull()
    }

    /** Best general model in a list: a stable Flash (not Lite), newest version first. */
    fun pickModel(models: List<String>): String? {
        fun version(m: String) = Regex("""gemini-(\d+(?:\.\d+)?)""").find(m)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        fun score(m: String) = (if ("flash" in m) 4 else 0) + (if ("lite" in m) -2 else 0) +
            (if ("preview" in m || "exp" in m) -1 else 0) + (if ("image" in m || "tts" in m || "audio" in m || "live" in m || "embedding" in m) -10 else 0)
        return models.filter { score(it) > -5 }.sortedWith(compareByDescending<String> { score(it) }.thenByDescending { version(it) }).firstOrNull()
    }

    /** A real round trip: checks the model exists and asks a tiny question. Returns a short report or throws. */
    fun selfTest(): String {
        val models = runCatching { listModels() }.getOrDefault(emptyList())
        if (models.isNotEmpty() && currentModel() !in models) pickModel(models)?.let { modelOverride = it; onModelReplaced?.invoke(it) }
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject { put("answer", buildJsonObject { put("type", "string") }) })
            put("required", buildJsonArray { add(JsonPrimitive("answer")) })
        }
        val r = generate(listOf(Part.Text("What is 3 + 4? Put just the number in the answer field.")), "You are a calculator.", schema)
        return "Connected to ${currentModel()} · test: 3 + 4 = ${r["answer"].str() ?: "?"}"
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
            404 -> "Model \"${currentModel()}\" not found. Pick another in Settings → Gemini."
            in 500..599 -> "Gemini is busy right now. Tap to retry."
            400 -> "Gemini rejected the request: ${msg ?: "bad request"}"
            else -> msg ?: "Gemini error $code"
        }
        return GeminiException(if (code == 400 && msg != null && msg.contains("API key", true)) "Gemini refused the API key. Check it in Settings → Gemini." else friendly, code)
    }

    companion object {
        /** Fastest; the default for live maths. */
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        /** Higher accuracy for calculus and matrices; used for retries. */
        const val ACCURATE_MODEL = "gemini-4-hydrogen"

        /** Internal: carries the per-request timeout to [UrlHttp]; never sent. */
        const val TIMEOUT_HEADER = "x-noteapp-timeout-ms"

        /** Flash-Lite answers fastest with minimal thinking; Hydrogen rejects MINIMAL and needs LOW or more. */
        fun thinkingFor(model: String): String = if ("hydrogen" in model || "carbon" in model || "argon" in model || "pro" in model) "LOW" else "MINIMAL"

        fun stripFences(s: String): String {
            val t = s.trim()
            if (!t.startsWith("```")) return t
            return t.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        }
    }
}

internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
