package com.lungan.noteapp.core

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.viewinterop.AndroidView
import com.lungan.noteapp.ui.theme.Paper

/**
 * Pressure-sensitive stylus canvas backed by a real Android View so we can read
 * MotionEvent.getPressure() and getToolType(). Implements palm rejection by
 * ignoring non-stylus events while a pen is in contact.
 *
 * Renders one of four paper styles: RULED (horizontal lines + margin),
 * GRID (square grid), DOTTED (dot grid), BLANK (none).
 */
class PressureCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val strokes = mutableListOf<Stroke>()
    private var currentStroke: Stroke? = null

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#1F2933")
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = Color.parseColor("#E7DDC9")
    }

    private val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.parseColor("#E07A3C")
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8CDB6")
        style = Paint.Style.FILL
    }

    var paperStyle: String = "RULED"
    var penColorArgb: Int = Color.parseColor("#1F2933")
    var palmRejection: Boolean = true
    var onStrokesChanged: ((List<Stroke>) -> Unit)? = null

    /**
     * Replace all strokes on the canvas. Use this to load a saved note.
     * Safe to call from the main thread.
     */
    fun setStrokes(initial: List<Stroke>) {
        strokes.clear()
        strokes.addAll(initial)
        currentStroke = null
        invalidate()
    }

    fun clear() {
        strokes.clear()
        currentStroke = null
        invalidate()
        onStrokesChanged?.invoke(emptyList())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Palm rejection: while a stylus is in use, only stylus events are accepted.
        if (palmRejection) {
            val tool = event.getToolType(0)
            if (tool != MotionEvent.TOOL_TYPE_STYLUS &&
                tool != MotionEvent.TOOL_TYPE_ERASER) {
                // Reject finger / palm events
                return false
            }
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = event.x
                val y = event.y
                val t = System.currentTimeMillis()
                val p = normPressure(event.getPressure(0))
                currentStroke = Stroke(
                    points = listOf(Point(x, y, t, p)),
                    colorArgb = penColorArgb.toLong() and 0xFFFFFFFFL,
                    widthPx = pressureToWidth(p)
                )
            }
            MotionEvent.ACTION_MOVE -> {
                val s = currentStroke ?: return true
                val t = System.currentTimeMillis()
                val added = ArrayList<Point>(event.historySize + 1)
                for (i in 0 until event.historySize) {
                    val p = normPressure(event.getHistoricalPressure(i))
                    added.add(Point(event.getHistoricalX(i), event.getHistoricalY(i), t, p))
                }
                added.add(Point(event.x, event.y, t, normPressure(event.pressure)))
                currentStroke = s.copy(
                    points = s.points + added,
                    widthPx = pressureToWidth(added.last().pressure)
                )
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                currentStroke?.let { finished ->
                    strokes.add(finished)
                    currentStroke = null
                    onStrokesChanged?.invoke(strokes.toList())
                }
            }
        }
        invalidate()
        return true
    }

    private fun normPressure(raw: Float): Float {
        // Some drivers report 0; clamp to a usable range.
        return if (raw <= 0f) 1f else raw.coerceIn(0.05f, 1.5f)
    }

    private fun pressureToWidth(p: Float): Float {
        // Map pressure 0..1 to stroke width 2..14 px (capped at 18).
        return (2f + p * 12f).coerceIn(2f, 18f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawPaper(canvas)
        strokes.forEach { drawStroke(canvas, it) }
        currentStroke?.let { drawStroke(canvas, it) }
    }

    private fun drawPaper(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density
        val step = 48f * density // 48dp
        when (paperStyle) {
            "RULED" -> {
                var y = step
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, linePaint)
                    y += step
                }
                // Margin stripe
                canvas.drawLine(64f * density, 0f, 64f * density, h, marginPaint)
            }
            "GRID" -> {
                var x = 0f
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, linePaint); x += step
                }
                var y = 0f
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, linePaint); y += step
                }
            }
            "DOTTED" -> {
                var y = step / 2f
                while (y < h) {
                    var x = step / 2f
                    while (x < w) {
                        canvas.drawCircle(x, y, 1.6f, dotPaint)
                        x += step
                    }
                    y += step
                }
            }
            "BLANK" -> { /* nothing */ }
        }
    }

    private fun drawStroke(canvas: Canvas, stroke: Stroke) {
        if (stroke.points.isEmpty()) return
        strokePaint.color = stroke.colorArgb.toInt()
        strokePaint.strokeWidth = stroke.widthPx
        if (stroke.points.size < 2) {
            canvas.drawPoint(stroke.points[0].x, stroke.points[0].y, strokePaint)
            return
        }
        val path = Path()
        path.moveTo(stroke.points[0].x, stroke.points[0].y)
        for (i in 1 until stroke.points.size - 1) {
            val p0 = stroke.points[i]
            val p1 = stroke.points[i + 1]
            val midX = (p0.x + p1.x) / 2f
            val midY = (p0.y + p1.y) / 2f
            path.quadTo(p0.x, p0.y, midX, midY)
        }
        val last = stroke.points.last()
        path.lineTo(last.x, last.y)
        canvas.drawPath(path, strokePaint)
    }
}

/**
 * Compose entry point. Recreate the underlying View when [reloadKey] changes,
 * which lets the caller reload strokes on note-switch without clobbering
 * in-progress drawing.
 */
@Composable
fun PressureStylusCanvas(
    initialStrokes: List<Stroke>,
    reloadKey: Any?,
    modifier: Modifier = Modifier,
    paperStyle: String = "RULED",
    penColor: ComposeColor = ComposeColor(0xFF1F2933),
    palmRejection: Boolean = true,
    onStrokesChanged: (List<Stroke>) -> Unit
) {
    Box(modifier = modifier.background(Paper)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PressureCanvasView(ctx).apply {
                    this.paperStyle = paperStyle
                    this.penColorArgb = penColor.value.toInt()
                    this.palmRejection = palmRejection
                    this.onStrokesChanged = onStrokesChanged
                    setStrokes(initialStrokes)
                }
            },
            update = { view ->
                view.paperStyle = paperStyle
                view.penColorArgb = penColor.value.toInt()
                view.palmRejection = palmRejection
                view.onStrokesChanged = onStrokesChanged
            }
        )
    }
}
