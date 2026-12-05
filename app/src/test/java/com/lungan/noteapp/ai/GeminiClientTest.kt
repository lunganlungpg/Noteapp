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
        assertEquals("application/json", body["generationConfig"]!!.jsonObject["responseMimeType"]!!.jsonPrimitive.content)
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

    @Test fun listsOnlyGenerativeGeminiModels() {
        val http = Fake(200, """{"models":[
            {"name":"models/gemini-3.8-flash","supportedGenerationMethods":["generateContent","countTokens"]},
            {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]},
            {"name":"models/gemini-3.1-pro-preview","supportedGenerationMethods":["generateContent"]}]}""")
        assertEquals(listOf("gemini-3.1-pro-preview", "gemini-3.8-flash"), GeminiClient({ "k" }, { "m" }, http).listModels())
    }
}
