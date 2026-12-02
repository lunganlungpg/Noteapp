package com.lungan.noteapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A single stylus point with pressure. */
@Serializable
data class Point(val x: Float, val y: Float, val t: Long, val pressure: Float = 1f)

/** A continuous stroke. */
@Serializable
data class Stroke(
    val points: List<Point> = emptyList(),
    val colorArgb: Long = 0xFF1F2933,
    val widthPx: Float = 6f
)

/** Serialize / deserialize stroke lists for storage. */
object StrokeCodec {
    private val json = Json { ignoreUnknownKeys = true }
    fun encode(strokes: List<Stroke>): String = json.encodeToString(strokes)
    fun decode(s: String): List<Stroke> =
        if (s.isBlank()) emptyList()
        else runCatching { json.decodeFromString<List<Stroke>>(s) }.getOrDefault(emptyList())
}
