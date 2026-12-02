package com.lungan.noteapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * A single stylus point with full pen metadata.
 *
 * @param pressure     0..1 normalized (Focus Pen Pro reports up to 8192 levels).
 * @param tiltRad      Tilt in radians from screen normal. 0 = perpendicular,
 *                     π/2 = flat. Reported via MotionEvent.AXIS_TILT.
 * @param orientationRad  Pen azimuth in radians. 0 = pointing right, π/2 = down.
 *                     Reported via MotionEvent.AXIS_ORIENTATION.
 */
@Serializable
data class Point(
    val x: Float,
    val y: Float,
    val t: Long,
    val pressure: Float = 1f,
    val tiltRad: Float = 0f,
    val orientationRad: Float = 0f
)

/**
 * A continuous stroke.
 *
 * @param isEraser Marks strokes that should erase underlying ink rather than
 *                 leave ink. Currently used only transiently; committed strokes
 *                 never have isEraser = true (they are applied as deletions
 *                 on ACTION_UP).
 */
@Serializable
data class Stroke(
    val points: List<Point> = emptyList(),
    val colorArgb: Long = 0xFF1F2933,
    val widthPx: Float = 6f,
    val isEraser: Boolean = false
)

/** Serialize / deserialize stroke lists for storage. */
object StrokeCodec {
    private val json = Json { ignoreUnknownKeys = true }
    fun encode(strokes: List<Stroke>): String = json.encodeToString(strokes)
    fun decode(s: String): List<Stroke> =
        if (s.isBlank()) emptyList()
        else runCatching { json.decodeFromString<List<Stroke>>(s) }.getOrDefault(emptyList())
}
