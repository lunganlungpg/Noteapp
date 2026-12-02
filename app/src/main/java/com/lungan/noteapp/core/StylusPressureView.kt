package com.lungan.noteapp.core

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.viewinterop.AndroidView
import com.lungan.noteapp.ui.theme.Paper

/**
 * Pressure + tilt + side-button aware stylus canvas. Honours user settings from
 * [PenSettingsRepository] (palm rejection, hover cursor, pressure multiplier,
 * tilt toggle, side-button eraser, gesture exclusion).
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
    private val hoverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.parseColor("#3B6FA5")
    }
    private val eraserCursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.parseColor("#B0413E")
    }

    // User-tunable settings
    var paperStyle: String = "RULED"
    var penColorArgb: Int = Color.parseColor("#1F2933")
    var palmRejection: Boolean = true
    var showHoverCursor: Boolean = false
    var pressureMultiplier: Float = 1.0f
    var tiltEnabled: Boolean = true
    var sideButtonEraser: Boolean = true
    var gestureExclusionEnabled: Boolean = true
    var minPenWidthPx: Float = 2f
    var maxPenWidthPx: Float = 18f
    var onStrokesChanged: ((List<Stroke>) -> Unit)? = null

    // Hover state
    private var hoverX: Float = Float.NaN
    private var hoverY: Float = Float.NaN
    private var hoverRadius: Float = 12f

    // Eraser state
    private var eraserActive: Boolean = false
    private val eraserRadiusPx: Float = 28f * resources.displayMetrics.density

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

    // Request system to NOT intercept back-gestures inside our canvas so the
    // user can draw to the very edge of the screen without leaving the app.
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        applyGestureExclusion()
    }

    private fun applyGestureExclusion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        systemGestureExclusionRects = if (gestureExclusionEnabled && width > 0 && height > 0) {
            listOf(Rect(0, 0, width, height))
        } else emptyList()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Palm rejection: while a stylus is in use, only stylus events accepted.
        if (palmRejection) {
            val tool = event.getToolType(0)
            if (tool != MotionEvent.TOOL_TYPE_STYLUS &&
                tool != MotionEvent.TOOL_TYPE_ERASER) {
                return false
            }
        }

        // Detect side-button press → temporary eraser mode (if user has it enabled)
        val buttonState = event.buttonState
        val sideButtonHeld =
            (buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 ||
            event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
        eraserActive = sideButtonEraser && sideButtonHeld

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = event.x
                val y = event.y
                val t = System.currentTimeMillis()
                val p = normPressure(event.getPressure(0))
                val tilt = if (tiltEnabled) axisValue(event, MotionEvent.AXIS_TILT, 0) else 0f
                val orient = if (tiltEnabled) axisValue(event, MotionEvent.AXIS_ORIENTATION, 0) else 0f
                if (eraserActive) {
                    eraseAt(x, y)
                } else {
                    currentStroke = Stroke(
                        points = listOf(Point(x, y, t, p, tilt, orient)),
                        colorArgb = penColorArgb.toLong() and 0xFFFFFFFFL,
                        widthPx = pressureToWidth(p, tilt)
                    )
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val s = currentStroke
                if (s != null && !eraserActive) {
                    val t = System.currentTimeMillis()
                    val added = ArrayList<Point>(event.historySize + 1)
                    for (i in 0 until event.historySize) {
                        val p = normPressure(event.getHistoricalPressure(i))
                        val tilt = if (tiltEnabled) axisValue(event, MotionEvent.AXIS_TILT, i, true) else 0f
                        val orient = if (tiltEnabled) axisValue(event, MotionEvent.AXIS_ORIENTATION, i, true) else 0f
                        added.add(Point(
                            event.getHistoricalX(i),
                            event.getHistoricalY(i),
                            t, p, tilt, orient
                        ))
                    }
                    added.add(Point(
                        event.x, event.y, t,
                        normPressure(event.pressure),
                        if (tiltEnabled) axisValue(event, MotionEvent.AXIS_TILT, 0) else 0f,
                        if (tiltEnabled) axisValue(event, MotionEvent.AXIS_ORIENTATION, 0) else 0f
                    ))
                    currentStroke = s.copy(
                        points = s.points + added,
                        widthPx = pressureToWidth(added.last().pressure, added.last().tiltRad)
                    )
                } else if (eraserActive) {
                    val n = event.historySize
                    for (i in 0 until n) eraseAt(event.getHistoricalX(i), event.getHistoricalY(i))
                    eraseAt(event.x, event.y)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (eraserActive) {
                    onStrokesChanged?.invoke(strokes.toList())
                } else {
                    currentStroke?.let { finished ->
                        strokes.add(finished)
                        onStrokesChanged?.invoke(strokes.toList())
                    }
                }
                currentStroke = null
                eraserActive = false
            }
        }
        invalidate()
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!showHoverCursor) return super.onGenericMotionEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
            hoverX = event.x
            hoverY = event.y
            hoverRadius = if (eraserActive) eraserRadiusPx else 8f * resources.displayMetrics.density
            invalidate()
            return true
        } else if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
            hoverX = Float.NaN
            hoverY = Float.NaN
            invalidate()
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun eraseAt(x: Float, y: Float) {
        val r = eraserRadiusPx
        val before = strokes.size
        strokes.removeAll { stroke ->
            stroke.points.any {
                (it.x - x) * (it.x - x) + (it.y - y) * (it.y - y) <= r * r
            }
        }
        if (strokes.size != before) invalidate()
    }

    private fun normPressure(raw: Float): Float {
        val clamped = if (raw <= 0f) 1f else raw.coerceIn(0.05f, 1.5f)
        return (clamped * pressureMultiplier).coerceIn(0.05f, 1.5f)
    }

    private fun pressureToWidth(p: Float, tiltRad: Float): Float {
        val base = (minPenWidthPx + (p / 1.5f) * (maxPenWidthPx - minPenWidthPx))
        val tiltFactor = if (tiltEnabled) {
            (tiltRad / (Math.PI / 2.0)).toFloat().coerceIn(0f, 1f)
        } else 0f
        val tiltBoost = tiltFactor * 4f
        return (base + tiltBoost).coerceIn(minPenWidthPx, maxPenWidthPx + 4f)
    }

    private fun axisValue(
        event: MotionEvent,
        axis: Int,
        historyIndex: Int,
        historical: Boolean = false
    ): Float = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
        runCatching {
            if (historical) event.getHistoricalAxisValue(axis, historyIndex)
            else event.getAxisValue(axis, 0)
        }.getOrDefault(0f)
    } else 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawPaper(canvas)
        strokes.forEach { drawStroke(canvas, it) }
        currentStroke?.let { drawStroke(canvas, it) }
        if (showHoverCursor && !hoverX.isNaN() && !hoverY.isNaN()) {
            val paint = if (eraserActive) eraserCursorPaint else hoverPaint
            canvas.drawCircle(hoverX, hoverY, hoverRadius, paint)
        }
    }

    private fun drawPaper(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density
        val step = 48f * density
        when (paperStyle) {
            "RULED" -> {
                var y = step
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, linePaint); y += step
                }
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
                        canvas.drawCircle(x, y, 1.6f, dotPaint); x += step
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

@Composable
fun PressureStylusCanvas(
    initialStrokes: List<Stroke>,
    reloadKey: Any?,
    settings: PenSettings,
    modifier: Modifier = Modifier,
    paperStyle: String = "RULED",
    penColor: ComposeColor = ComposeColor(0xFF1F2933),
    onStrokesChanged: (List<Stroke>) -> Unit
) {
    Box(modifier = modifier.background(Paper)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PressureCanvasView(ctx).apply {
                    this.paperStyle = paperStyle
                    this.penColorArgb = penColor.value.toInt()
                    applySettings(settings)
                    this.onStrokesChanged = onStrokesChanged
                    setStrokes(initialStrokes)
                }
            },
            update = { view ->
                view.paperStyle = paperStyle
                view.penColorArgb = penColor.value.toInt()
                view.applySettings(settings)
                view.onStrokesChanged = onStrokesChanged
            }
        )
    }
}

/** Bulk-apply all settings to the view in one call (avoids 8 invalidations). */
private fun PressureCanvasView.applySettings(s: PenSettings) {
    palmRejection = s.palmRejection
    showHoverCursor = s.showHoverCursor
    pressureMultiplier = s.pressureMultiplier
    tiltEnabled = s.tiltEnabled
    sideButtonEraser = s.sideButtonEraser
    gestureExclusionEnabled = s.systemGestureExclusion
    minPenWidthPx = s.minPenWidthPx
    maxPenWidthPx = s.maxPenWidthPx
    // Re-apply gesture exclusion rect since the flag may have changed
    requestLayout()
}
