package com.lungan.noteapp.ink

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Page coordinates: every page is [PAGE_W] × [PAGE_H] units, whatever the screen size,
 * so notes look the same in portrait, landscape and on other devices.
 */
const val PAGE_W = 1600f
const val PAGE_H = 2263f // A4 proportions

/** One pen sample. Field names match the v1 JSON so old notes still load. */
@Serializable
data class Point(
    val x: Float,
    val y: Float,
    val t: Long,
    val pressure: Float = 1f,
    val tiltRad: Float = 0f,
    val orientationRad: Float = 0f
)

@Serializable
data class Stroke(
    val points: List<Point> = emptyList(),
    val colorArgb: Long = 0xFF1F2933,
    val widthPx: Float = 6f,
    val isEraser: Boolean = false,
    /** "pen", "pencil", "highlighter", "fountain" */
    val tool: String = "pen",
    val id: Long = 0L
)

/** Typeset maths or text placed on the page in a handwriting font. */
@Serializable
data class PageItem(
    val id: Long,
    /** "math" or "text" */
    val kind: String,
    /** Plain-text source; maths is re-parsed with TextParser when the page loads. */
    val source: String,
    val latex: String = "",
    val x: Float,
    val y: Float,
    val size: Float,
    val colorArgb: Long = 0xFF1D2B44,
    val font: String = "caveat"
)

object InkCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    fun encodeStrokes(s: List<Stroke>): String = json.encodeToString(s)
    fun decodeStrokes(s: String): List<Stroke> =
        if (s.isBlank()) emptyList() else runCatching { json.decodeFromString<List<Stroke>>(s) }.getOrDefault(emptyList())
    fun encodeItems(s: List<PageItem>): String = json.encodeToString(s)
    fun decodeItems(s: String): List<PageItem> =
        if (s.isBlank()) emptyList() else runCatching { json.decodeFromString<List<PageItem>>(s) }.getOrDefault(emptyList())
}

/** Pen tools on the toolbar. */
enum class Tool { PEN, PENCIL, HIGHLIGHTER, ERASER, LASSO, SHAPE }

/** Actions a pen button, a pen gesture or a finger gesture can trigger. */
enum class PenAction(val label: String) {
    NONE("Do nothing"),
    TOGGLE_ERASER("Switch pen / eraser"),
    HOLD_ERASER("Eraser while held"),
    PREVIOUS_TOOL("Back to previous tool"),
    UNDO("Undo"),
    REDO("Redo"),
    LASSO("Lasso select"),
    RECOGNISE("Read the maths I just wrote"),
    NEXT_COLOR("Next colour"),
    THICKER("Thicker pen"),
    THINNER("Thinner pen")
}
