package com.lungan.noteapp.typeset

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The user's own handwriting / calligraphy fonts (.ttf, .otf), copied into the app's private storage
 * so notes keep rendering even if the original file is moved or deleted.
 */
class UserFonts(private val context: Context, private val painter: TypesetPainter) {

    @Serializable
    private data class Entry(val key: String, val name: String, val file: String, val math: Boolean)

    private val dir = File(context.filesDir, "fonts").apply { mkdirs() }
    private val index = File(dir, "fonts.json")
    private val json = Json { ignoreUnknownKeys = true }

    init { publish(read()) }

    private fun read(): List<Entry> = runCatching {
        json.decodeFromString(ListSerializer(Entry.serializer()), index.readText())
    }.getOrDefault(emptyList()).filter { File(dir, it.file).exists() }

    private fun write(list: List<Entry>) {
        index.writeText(json.encodeToString(ListSerializer(Entry.serializer()), list))
        publish(list)
    }

    private fun publish(list: List<Entry>) {
        FontCatalog.user.value = list.map {
            FontInfo(it.key, it.name, 0, it.math, if (it.math) "Your font · used for maths too" else "Your font", File(dir, it.file).absolutePath)
        }
    }

    /** The file's display name without extension, as a suggested font name. */
    fun suggestedName(uri: Uri): String {
        val raw = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: "My font"
        return raw.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().ifBlank { "My font" }
    }

    /** Copies the font in, checks Android can draw it, and adds it to the catalog. Returns its key. */
    fun add(uri: Uri, name: String, mathFriendly: Boolean): Result<String> = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not open the file")
        require(bytes.size in 1_000..30_000_000) { "That doesn't look like a font file" }
        val isFont = bytes.size > 4 && (
            (bytes[0] == 0.toByte() && bytes[1] == 1.toByte() && bytes[2] == 0.toByte() && bytes[3] == 0.toByte()) || // TrueType
                String(bytes, 0, 4, Charsets.ISO_8859_1) in setOf("OTTO", "true", "ttcf"))
        require(isFont) { "Only .ttf and .otf fonts can be added" }
        val key = "user_" + System.currentTimeMillis().toString(36)
        val ext = if (String(bytes, 0, 4, Charsets.ISO_8859_1) == "OTTO") "otf" else "ttf"
        val f = File(dir, "$key.$ext")
        f.writeBytes(bytes)
        val tf = runCatching { Typeface.createFromFile(f) }.getOrNull()
        if (tf == null || tf == Typeface.DEFAULT) { f.delete(); error("Android couldn't read this font") }
        write(read() + Entry(key, name.trim().ifBlank { "My font" }, f.name, mathFriendly))
        key
    }

    fun remove(key: String) {
        val list = read()
        list.firstOrNull { it.key == key }?.let { File(dir, it.file).delete() }
        write(list.filter { it.key != key })
        painter.forget(key)
    }

    fun setMath(key: String, math: Boolean) {
        write(read().map { if (it.key == key) it.copy(math = math) else it })
    }
}
