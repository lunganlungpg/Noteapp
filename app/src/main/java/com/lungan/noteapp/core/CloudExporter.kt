package com.lungan.noteapp.core

import android.content.Context
import com.lungan.noteapp.data.NoteEntity
import com.lungan.noteapp.data.PageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Uploads a note (with all its pages) as a secret GitHub Gist.
 *
 * The user must supply a Personal Access Token with the `gist` scope:
 *   https://github.com/settings/tokens/new?scopes=gist
 *
 * The token is stored locally via [GithubTokenStore] and sent only to
 * api.github.com in the Authorization header.
 */
class CloudExporter(private val context: Context) {

    /** Result of an upload — either the Gist HTML URL or an error message. */
    sealed class Result {
        data class Success(val gistUrl: String) : Result()
        data class Failure(val message: String) : Result()
    }

    suspend fun exportToGist(
        note: NoteEntity,
        pages: List<PageEntity>,
        token: String
    ): Result = withContext(Dispatchers.IO) {
        if (token.isBlank()) {
            return@withContext Result.Failure("No GitHub token set. Open Settings to add one.")
        }
        if (note.id == 0L && note.title.isBlank()) {
            return@withContext Result.Failure("Save the note first.")
        }
        val markdown = buildMarkdown(note, pages)
        val safeName = note.title.replace("[^A-Za-z0-9._-]".toRegex(), "_")
            .ifBlank { "note" } + ".md"
        val jsonBody = JSONObject().apply {
            put("description", "Noteapp: ${note.title}")
            put("public", false)
            val files = JSONObject()
            files.put(safeName, JSONObject().put("content", markdown))
            put("files", files)
        }.toString()

        try {
            val url = URL("https://api.github.com/gists")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
            }
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()
            if (code in 200..299) {
                val htmlUrl = JSONObject(body).optString("html_url", "")
                if (htmlUrl.isNotBlank()) Result.Success(htmlUrl)
                else Result.Failure("GitHub returned no gist URL.")
            } else {
                val msg = runCatching {
                    JSONObject(body).optString("message", "HTTP $code")
                }.getOrDefault("HTTP $code")
                Result.Failure("GitHub API error $code: $msg")
            }
        } catch (e: Exception) {
            Result.Failure(e.message ?: e.toString())
        }
    }

    private fun buildMarkdown(note: NoteEntity, pages: List<PageEntity>): String = buildString {
        appendLine("# ${note.title}")
        appendLine()
        appendLine("_Exported from Noteapp._")
        appendLine()
        pages.forEachIndexed { i, page ->
            if (pages.size > 1) {
                appendLine("## Page ${i + 1}")
                appendLine()
            }
            val text = if (page.mathText.isNotBlank()) page.mathText else page.rawText
            appendLine(text.ifBlank { "_(blank)_" })
            page.lastResult?.let {
                appendLine()
                appendLine("**Result:** `$it`")
            }
            appendLine()
        }
    }
}
