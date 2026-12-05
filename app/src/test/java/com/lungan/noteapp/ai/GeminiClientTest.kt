package com.lungan.noteapp.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GeminiClientTest {
    private class Fake(val code: Int, val reply: String) : Http {
        var url = ""; var headers = emptyMap<String, String>(); var body: String? = null
        override fun send(method: String, url: String, headers: Map<String, String>, body: String?): Pair<Int, String> {
            this.url = url; this.headers = headers; this.body = body
            return code to reply
        }
    }

    private fun reply(text: String) = """{"candidates":[{"content":{"parts":[{"text":${Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(text))}}]},"finishReason":"STOP"}]}"""

    @Test fun sendsKeyInHeaderAndImagesInline() {
        val http = Fake(200, reply("""{"reading":"3+4=","kind":"answer","answer":"7"}"""))
        val c = GeminiClient({ "KEY123" }, { "gemini-3.8-flash" }, http)
        val out = c.generate(listOf(Part.Text("hi"), Part.Png(byteArrayOf(1, 2, 3))), "sys", MathAi.schema)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent", http.url)
        assertEquals("KEY123", http.headers["x-goog-api-key"])
        assertTrue("key must not be in the URL", !http.url.contains("KEY123"))
        val body = Json.parseToJsonElement(http.body!!).jsonObject
        val parts = body["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals("AQID", parts[1].jsonObject["inline_data"]!!.jsonObject["data"]!!.jsonPrimitive.content)
        assertEquals("application/json", body["generationConfig"]!!.jsonObject["responseFormat"]!!.jsonObject["text"]!!.jsonObject["mimeType"]!!.jsonPrimitive.content)
        val r = MathAi.parse(out)
        assertEquals("7", r.answer); assertTrue(r.answered)
    }

    @Test fun codeFencesAreStripped() {
        val c = GeminiClient({ "k" }, { "m" }, Fake(200, reply("```json\n{\"reading\":\"x\",\"kind\":\"unreadable\",\"note\":\"blurry\"}\n```")))
        val r = MathAi.parse(c.generate(emptyList(), "s", MathAi.schema))
        assertEquals("blurry", r.note); assertTrue(!r.answered)
    }

    @Test fun friendlyErrors() {
        fun err(code: Int, body: String = "{}"): GeminiException = try {
            GeminiClient({ "k" }, { "m" }, Fake(code, body)).generate(emptyList(), "s"); fail(); throw IllegalStateException()
        } catch (e: GeminiException) { e }
        assertTrue(err(429).rateLimited)
        assertTrue(err(429).message!!.contains("rate limit"))
        assertTrue(err(400, """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key."}}""").message!!.contains("API key"))
        assertTrue(err(404).message!!.contains("not found"))
        try { GeminiClient({ null }, { "m" }, Fake(200, "")).generate(emptyList(), "s"); fail() } catch (e: GeminiException) { assertTrue(e.message!!.contains("Settings")) }
    }

    /** Answers 400 to every structured-output style except [accepts]; records what was tried. */
    private class Picky(val accepts: String?, val models: String = "") : Http {
        val tried = ArrayList<String>(); val urls = ArrayList<String>()
        override fun send(method: String, url: String, headers: Map<String, String>, body: String?): Pair<Int, String> {
            if (method == "GET") return 200 to models
            urls += url
            val cfg = Json.parseToJsonElement(body!!).jsonObject["generationConfig"]!!.jsonObject
            val style = listOf("responseFormat", "responseJsonSchema", "responseSchema").firstOrNull { it in cfg } ?: "prompt"
            tried += style
            if (url.contains("old-model")) return 404 to """{"error":{"code":404,"message":"models/old-model is not found"}}"""
            return if (accepts == null || style == accepts) 200 to """{"candidates":[{"content":{"parts":[{"text":"Sure! {\"reading\":\"3+2=\",\"kind\":\"answer\",\"answer\":\"5\"}"}]}}]}"""
            else 400 to """{"error":{"code":400,"message":"Invalid JSON payload received. Unknown name \"$style\""}}"""
        }
    }

    @Test fun fallsBackUntilAJsonStyleWorksAndRemembersIt() {
        for (style in listOf("responseFormat", "responseJsonSchema", "responseSchema", "prompt")) {
            val http = Picky(style)
            val c = GeminiClient({ "k" }, { "m" }, http)
            assertEquals("5", MathAi.parse(c.generate(emptyList(), "s", MathAi.schema)).answer)
            assertEquals(style, http.tried.last())
            http.tried.clear()
            c.generate(emptyList(), "s", MathAi.schema)
            assertEquals(listOf(style), http.tried) // remembered: no more failed attempts
        }
    }

    @Test fun unknownModelIsReplacedAutomatically() {
        val http = Picky(null, """{"models":[{"name":"models/gemini-9.1-flash-lite","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-9.1-flash","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-8.0-flash","supportedGenerationMethods":["generateContent"]}]}""")
        var replaced: String? = null
        val c = GeminiClient({ "k" }, { "old-model" }, http).also { it.onModelReplaced = { m -> replaced = m } }
        assertEquals("5", MathAi.parse(c.generate(emptyList(), "s", MathAi.schema)).answer)
        assertEquals("gemini-9.1-flash", replaced)
        assertTrue(http.urls.last().contains("gemini-9.1-flash:generateContent"))
    }

    @Test fun listsOnlyGenerativeGeminiModels() {
        val http = Fake(200, """{"models":[
            {"name":"models/gemini-3.8-flash","supportedGenerationMethods":["generateContent","countTokens"]},
            {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]},
            {"name":"models/gemini-3.1-pro-preview","supportedGenerationMethods":["generateContent"]}]}""")
        assertEquals(listOf("gemini-3.1-pro-preview", "gemini-3.8-flash"), GeminiClient({ "k" }, { "m" }, http).listModels())
    }

    @Test fun retryCanAskForTheAccurateModel() {
        val http = Fake(200, reply("""{"solved":true,"answer_text":"7"}"""))
        GeminiClient({ "k" }, { GeminiClient.DEFAULT_MODEL }, http).generate(emptyList(), "s", MathAi.liveSchema, modelId = GeminiClient.ACCURATE_MODEL)
        assertTrue(http.url.endsWith("/models/gemini-4-hydrogen:generateContent"))
        GeminiClient({ "k" }, { GeminiClient.DEFAULT_MODEL }, http).generate(emptyList(), "s", MathAi.liveSchema)
        assertTrue(http.url.endsWith("/models/gemini-3.5-flash-lite:generateContent"))
    }

    @Test fun thinkingLevelPerModelAndDroppedWhenRejected() {
        assertEquals("MINIMAL", GeminiClient.thinkingFor("gemini-3.5-flash-lite"))
        assertEquals("LOW", GeminiClient.thinkingFor("gemini-4-hydrogen"))
        val bodies = ArrayList<String>()
        val http = Http { _, _, _, body ->
            bodies += body!!
            if (body.contains("thinkingConfig")) 400 to """{"error":{"code":400,"message":"thinking_level MINIMAL is not supported for this model"}}"""
            else 200 to reply("""{"solved":true,"answer_text":"7"}""")
        }
        val r = GeminiClient({ "k" }, { "m" }, http).generate(emptyList(), "s", MathAi.liveSchema, thinking = "MINIMAL")
        assertEquals("7", MathAi.live(r).answerText)
        assertTrue(bodies.first().contains("\"thinkingLevel\":\"MINIMAL\""))
        assertTrue(!bodies.last().contains("thinkingConfig"))
    }
}
