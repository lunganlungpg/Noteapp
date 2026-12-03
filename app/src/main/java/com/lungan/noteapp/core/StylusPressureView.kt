package com.lungan.noteapp.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.lungan.noteapp.ui.theme.Paper
import kotlin.math.hypot
import kotlin.math.sin

class PressureCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Committed ink strokes (persisted). */
    private val strokes = mutableListOf<Stroke>()
    /** Transient text-mode strokes (cleared after recognition). */
    private val transientStrokes = mutableListOf<Stroke>()
    private var currentStroke: Stroke? = null
    private val predictedPoints = mutableListOf<Point>()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#1F2933")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#1F2933")
    }
    private val predictedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#1F2933")
        alpha = 90
    }
    private val transientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#3B6FA5")
        alpha = 120
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1f
        color = Color.parseColor("#E7DDC9")
    }
    private val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f
        color = Color.parseColor("#E07A3C")
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8CDB6"); style = Paint.Style.FILL
    }
    private val hoverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f
        color = Color.parseColor("#3B6FA5")
    }
    private val eraserCursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f
        color = Color.parseColor("#B0413E")
    }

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
    var predictedInkEnabled: Boolean = true
    var beautifyEnabled: Boolean = true
    var strokeSmoothing: Float = 0.5f
    var onStrokesChanged: ((List<Stroke>) -> Unit)? = null

    var textMode: Boolean = false
    var textModeTimeoutMs: Long = 800L
    var eraserModeLocked: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                eraserActive = value
                invalidate()
            }
        }
    var systemPenState: SystemPenState = SystemPenState()
    var currentSettings: PenSettings = PenSettings()
    var onStylusKeyEvent: ((KeyEvent) -> Boolean)? = null
    var onStylusAction: ((StylusShortcutAction) -> Unit)? = null
    var onTextStroke: ((List<Stroke>) -> Unit)? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }
    private val textModeHandler = Handler(Looper.getMainLooper())
    private val textModeRunnable = Runnable {
        if (textMode && transientStrokes.isNotEmpty()) {
            onTextStroke?.invoke(transientStrokes.toList())
            transientStrokes.clear()
            currentStroke = null
            predictedPoints.clear()
            invalidate()
        }
    }

    private var hoverX: Float = Float.NaN
    private var hoverY: Float = Float.NaN
    private var hoverRadius: Float = 12f
    private var eraserActive: Boolean = false
    private val eraserRadiusPx: Float = 28f * resources.displayMetrics.density

    fun setStrokes(initial: List<Stroke>) {
        strokes.clear()
        strokes.addAll(initial)
        transientStrokes.clear()
        currentStroke = null
        predictedPoints.clear()
        textModeHandler.removeCallbacks(textModeRunnable)
        invalidate()
    }

    fun clear() {
        strokes.clear()
        transientStrokes.clear()
        currentStroke = null
        predictedPoints.clear()
        textModeHandler.removeCallbacks(textModeRunnable)
        invalidate()
        if (!textMode) onStrokesChanged?.invoke(emptyList())
    }

    /** Removes the most recent transient (textMode) or committed ink stroke. */
    fun undoLastStroke(): Boolean {
        if (textMode && transientStrokes.isNotEmpty()) {
            transientStrokes.removeAt(transientStrokes.lastIndex)
            if (transientStrokes.isEmpty()) {
                textModeHandler.removeCallbacks(textModeRunnable)
            }
            invalidate()
            return true
        }
        if (strokes.isNotEmpty()) {
            strokes.removeAt(strokes.lastIndex)
            invalidate()
            onStrokesChanged?.invoke(strokes.toList())
            return true
        }
        return false
    }

    /**
     * Converts a MotionEvent uptime timestamp to wall-clock ms. Previously every
     * batched (historical) point got the same timestamp, which hides writing
     * speed from ML Kit and hurts recognition.
     */
    private fun wallClock(eventUptimeMs: Long): Long =
        System.currentTimeMillis() - (android.os.SystemClock.uptimeMillis() - eventUptimeMs)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        applyGestureExclusion()
    }

    internal fun applyGestureExclusion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        systemGestureExclusionRects = if (gestureExclusionEnabled && width > 0 && height > 0) {
            listOf(Rect(0, 0, width, height))
        } else emptyList()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (palmRejection) {
            val tool = event.getToolType(0)
            if (tool != MotionEvent.TOOL_TYPE_STYLUS &&
                tool != MotionEvent.TOOL_TYPE_ERASER) {
                return false
            }
        }

        val buttonState = event.buttonState
        val sideButtonHeld =
            (buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 ||
            event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
        eraserActive = eraserModeLocked || (sideButtonEraser && sideButtonHeld)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!hasFocus()) requestFocus()
                predictedPoints.clear()
                if (textMode) textModeHandler.removeCallbacks(textModeRunnable)
                val x = event.x
                val y = event.y
                val t = wallClock(event.eventTime)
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
                    val added = ArrayList<Point>(event.historySize + 1)
                    for (i in 0 until event.historySize) {
                        val p = normPressure(event.getHistoricalPressure(i))
                        val tilt = if (tiltEnabled) axisValue(event, MotionEvent.AXIS_TILT, i, true) else 0f
                        val orient = if (tiltEnabled) axisValue(event, MotionEvent.AXIS_ORIENTATION, i, true) else 0f
                        added.add(Point(
                            event.getHistoricalX(i),
                            event.getHistoricalY(i),
                            wallClock(event.getHistoricalEventTime(i)), p, tilt, orient
                        ))
                    }
                    added.add(Point(
                        event.x, event.y, wallClock(event.eventTime),
                        normPressure(event.pressure),
                        if (tiltEnabled) axisValue(event, MotionEvent.AXIS_TILT, 0) else 0f,
                        if (tiltEnabled) axisValue(event, MotionEvent.AXIS_ORIENTATION, 0) else 0f
                    ))
                    currentStroke = s.copy(
                        points = s.points + added,
                        widthPx = pressureToWidth(added.last().pressure, added.last().tiltRad)
                    )
                    predictedPoints.clear()
                    updatePredictedPoints()
                } else if (eraserActive) {
                    val n = event.historySize
                    for (i in 0 until n) eraseAt(event.getHistoricalX(i), event.getHistoricalY(i))
                    eraseAt(event.x, event.y)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                // The system took the gesture (palm, edge swipe…): drop the
                // partial stroke instead of committing a stray mark.
                predictedPoints.clear()
                if (eraserActive) onStrokesChanged?.invoke(strokes.toList())
                currentStroke = null
                eraserActive = eraserModeLocked
            }
            MotionEvent.ACTION_UP -> {
                predictedPoints.clear()
                if (eraserActive) {
                    onStrokesChanged?.invoke(strokes.toList())
                } else {
                    currentStroke?.let { finished ->
                        if (textMode) {
                            // Transient: add to transientStrokes, schedule recognition.
                            // Ink strokes (in `strokes`) are NOT touched.
                            transientStrokes.add(finished)
                            textModeHandler.removeCallbacks(textModeRunnable)
                            textModeHandler.postDelayed(textModeRunnable, textModeTimeoutMs)
                        } else {
                            // Ink mode: beautify and commit
                            val final = if (beautifyEnabled) {
                                StrokeSmoother.beautify(finished, strokeSmoothing)
                            } else {
                                finished
                            }
                            strokes.add(final)
                            onStrokesChanged?.invoke(strokes.toList())
                        }
                    }
                }
                currentStroke = null
                eraserActive = eraserModeLocked
            }
        }
        invalidate()
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!showHoverCursor) {
            if (!hoverX.isNaN() || !hoverY.isNaN()) {
                hoverX = Float.NaN
                hoverY = Float.NaN
                invalidate()
            }
            return super.onGenericMotionEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE -> {
                if (!hasFocus()) requestFocus()
                val sideHeld =
                    (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 ||
                    event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
                eraserActive = eraserModeLocked || (sideButtonEraser && sideHeld)
                hoverX = event.x
                hoverY = event.y
                hoverRadius = if (eraserActive) {
                    eraserRadiusPx
                } else {
                    maxOf(5f * resources.displayMetrics.density, maxPenWidthPx * 0.55f)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                hoverX = Float.NaN
                hoverY = Float.NaN
                eraserActive = eraserModeLocked
                invalidate()
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val fromStylus = (Build.VERSION.SDK_INT >= 18 && event.isFromSource(InputDevice.SOURCE_STYLUS)) ||
            systemPenState.xiaomiStylusGen > 0
        if (keyCode == KeyEvent.KEYCODE_PAGE_DOWN && event.repeatCount == 0 && fromStylus) {
            event.startTracking()
        }
        if (dispatchStylusKey(keyCode, event)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (dispatchStylusKey(keyCode, event)) return true
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (dispatchStylusKey(keyCode, event)) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun dispatchStylusKey(keyCode: Int, event: KeyEvent): Boolean {
        val handler = onStylusKeyEvent
        if (handler != null) {
            return handler(event)
        }
        val resolution = SystemStylusBridge.resolveKeyAction(
            keyCode = keyCode,
            event = event,
            systemState = systemPenState,
            settings = currentSettings
        )
        resolution.action?.let { onStylusAction?.invoke(it) }
        return resolution.consumed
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

    private fun updatePredictedPoints() {
        if (!predictedInkEnabled) return
        val s = currentStroke ?: return
        if (s.points.size < 2) return
        val p1 = s.points[s.points.size - 2]
        val p2 = s.points.last()
        val dx = p2.x - p1.x
        val dy = p2.y - p1.y
        val speed = hypot(dx.toDouble(), dy.toDouble())
        if (speed < 1.0) return
        for (i in 1..2) {
            predictedPoints.add(Point(
                p2.x + dx * i,
                p2.y + dy * i,
                System.currentTimeMillis() + i * 8L,
                p2.pressure,
                p2.tiltRad,
                p2.orientationRad
            ))
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawPaper(canvas, width.toFloat(), height.toFloat(), resources.displayMetrics.density)
        // Committed ink strokes (normal paint)
        strokes.forEach { drawStroke(canvas, it, null) }
        // Transient text-mode strokes (faded paint)
        transientStrokes.forEach { drawStroke(canvas, it, transientPaint) }
        currentStroke?.let { drawStroke(canvas, it, null) }
        drawPredicted(canvas)
        if (showHoverCursor && !hoverX.isNaN() && !hoverY.isNaN()) {
            val paint = if (eraserActive) eraserCursorPaint else hoverPaint
            canvas.drawCircle(hoverX, hoverY, hoverRadius, paint)
        }
    }

    private fun drawPredicted(canvas: Canvas) {
        if (predictedPoints.isEmpty()) return
        val s = currentStroke ?: return
        if (s.points.isEmpty()) return
        val last = s.points.last()
        predictedPaint.color = s.colorArgb.toInt()
        predictedPaint.strokeWidth = s.widthPx
        val path = Path()
        path.moveTo(last.x, last.y)
        predictedPoints.forEach { path.lineTo(it.x, it.y) }
        canvas.drawPath(path, predictedPaint)
    }

    private fun drawPaper(canvas: Canvas, w: Float, h: Float, density: Float) {
        val step = 48f * density
        when (paperStyle) {
            "RULED" -> {
                var y = step
                while (y < h) { canvas.drawLine(0f, y, w, y, linePaint); y += step }
                canvas.drawLine(64f * density, 0f, 64f * density, h, marginPaint)
            }
            "GRID" -> {
                var x = 0f
                while (x < w) { canvas.drawLine(x, 0f, x, h, linePaint); x += step }
                var y = 0f
                while (y < h) { canvas.drawLine(0f, y, w, y, linePaint); y += step }
            }
            "DOTTED" -> {
                var y = step / 2f
                while (y < h) {
                    var x = step / 2f
                    while (x < w) { canvas.drawCircle(x, y, 1.6f, dotPaint); x += step }
                    y += step
                }
            }
            "BLANK" -> { /* nothing */ }
        }
    }

    private fun drawStroke(canvas: Canvas, stroke: Stroke, overridePaint: Paint?) {
        if (stroke.points.isEmpty()) return
        val hasTiltData = stroke.points.any { it.tiltRad > 0.01f || it.orientationRad != 0f }
        if (hasTiltData && tiltEnabled && overridePaint == null) {
            drawCalligraphicStroke(canvas, stroke)
        } else {
            drawPlainStroke(canvas, stroke, overridePaint)
        }
    }

    private fun drawCalligraphicStroke(canvas: Canvas, stroke: Stroke) {
        fillPaint.color = stroke.colorArgb.toInt()
        fillPaint.alpha = 235
        for (p in stroke.points) {
            val minor = stroke.widthPx / 2f
            val tiltSin = sin(p.tiltRad.toDouble()).toFloat()
            val major = minor * (1f + tiltSin * 2.5f)
            val angleDeg = Math.toDegrees(p.orientationRad.toDouble()).toFloat()
            val rect = RectF(-major, -minor, major, minor)
            canvas.save()
            canvas.translate(p.x, p.y)
            canvas.rotate(angleDeg)
            canvas.drawOval(rect, fillPaint)
            canvas.restore()
        }
        if (stroke.points.size >= 2) {
            strokePaint.color = stroke.colorArgb.toInt()
            strokePaint.strokeWidth = stroke.widthPx * 0.6f
            val path = Path()
            path.moveTo(stroke.points[0].x, stroke.points[0].y)
            for (i in 1 until stroke.points.size) {
                path.lineTo(stroke.points[i].x, stroke.points[i].y)
            }
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun drawPlainStroke(canvas: Canvas, stroke: Stroke, overridePaint: Paint?) {
        val paint = overridePaint ?: strokePaint
        paint.color = stroke.colorArgb.toInt()
        paint.strokeWidth = stroke.widthPx
        if (stroke.points.size < 2) {
            canvas.drawPoint(stroke.points[0].x, stroke.points[0].y, paint)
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
        canvas.drawPath(path, paint)
    }

    fun captureBitmap(): Bitmap {
        val w = if (width > 0) width else 1080
        val h = if (height > 0) height else 1500
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#FAF6F0"))
        drawPaper(canvas, w.toFloat(), h.toFloat(), resources.displayMetrics.density)
        strokes.forEach { drawStroke(canvas, it, null) }
        currentStroke?.let { drawStroke(canvas, it, null) }
        return bitmap
    }

    companion object {
        fun renderStrokesToBitmap(
            strokes: List<Stroke>,
            paperStyle: String,
            widthPx: Int,
            heightPx: Int,
            density: Float
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.parseColor("#FAF6F0"))
            val tmpLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 1f
                color = Color.parseColor("#E7DDC9")
            }
            val tmpMarginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 1.5f
                color = Color.parseColor("#E07A3C")
            }
            val tmpDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#D8CDB6"); style = Paint.Style.FILL
            }
            val step = 48f * density
            val w = widthPx.toFloat(); val h = heightPx.toFloat()
            when (paperStyle) {
                "RULED" -> {
                    var y = step
                    while (y < h) { canvas.drawLine(0f, y, w, y, tmpLinePaint); y += step }
                    canvas.drawLine(64f * density, 0f, 64f * density, h, tmpMarginPaint)
                }
                "GRID" -> {
                    var x = 0f
                    while (x < w) { canvas.drawLine(x, 0f, x, h, tmpLinePaint); x += step }
                    var y = 0f
                    while (y < h) { canvas.drawLine(0f, y, w, y, tmpLinePaint); y += step }
                }
                "DOTTED" -> {
                    var y = step / 2f
                    while (y < h) {
                        var x = step / 2f
                        while (x < w) { canvas.drawCircle(x, y, 1.6f, tmpDotPaint); x += step }
                        y += step
                    }
                }
            }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }
            for (stroke in strokes) {
                if (stroke.points.isEmpty()) continue
                val hasTilt = stroke.points.any { it.tiltRad > 0.01f || it.orientationRad != 0f }
                if (hasTilt) {
                    fillPaint.color = stroke.colorArgb.toInt()
                    fillPaint.alpha = 235
                    for (p in stroke.points) {
                        val minor = stroke.widthPx / 2f
                        val tiltSin = sin(p.tiltRad.toDouble()).toFloat()
                        val major = minor * (1f + tiltSin * 2.5f)
                        val angleDeg = Math.toDegrees(p.orientationRad.toDouble()).toFloat()
                        val rect = RectF(-major, -minor, major, minor)
                        canvas.save()
                        canvas.translate(p.x, p.y)
                        canvas.rotate(angleDeg)
                        canvas.drawOval(rect, fillPaint)
                        canvas.restore()
                    }
                } else {
                    strokePaint.color = stroke.colorArgb.toInt()
                    strokePaint.strokeWidth = stroke.widthPx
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
            return bitmap
        }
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
    textMode: Boolean = false,
    onStrokesChanged: (List<Stroke>) -> Unit,
    onTextStroke: ((List<Stroke>) -> Unit)? = null,
    systemPenState: SystemPenState = SystemPenState(),
    eraserMode: Boolean = false,
    onStylusKeyEvent: ((KeyEvent) -> Boolean)? = null,
    onStylusAction: ((StylusShortcutAction) -> Unit)? = null,
    onCanvasViewReady: ((PressureCanvasView) -> Unit)? = null
) {
    Box(modifier = modifier.background(Paper)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PressureCanvasView(ctx).apply {
                    this.paperStyle = paperStyle
                    this.penColorArgb = penColor.toArgb()
                    this.textMode = textMode
                    this.eraserModeLocked = eraserMode
                    this.systemPenState = systemPenState
                    applySettings(settings)
                    this.onStrokesChanged = onStrokesChanged
                    this.onTextStroke = onTextStroke
                    this.onStylusKeyEvent = onStylusKeyEvent
                    this.onStylusAction = onStylusAction
                    setStrokes(initialStrokes)
                    onCanvasViewReady?.invoke(this)
                }
            },
            update = { view ->
                view.paperStyle = paperStyle
                view.penColorArgb = penColor.toArgb()
                view.textMode = textMode
                view.eraserModeLocked = eraserMode
                view.systemPenState = systemPenState
                view.applySettings(settings)
                view.onStrokesChanged = onStrokesChanged
                view.onTextStroke = onTextStroke
                view.onStylusKeyEvent = onStylusKeyEvent
                view.onStylusAction = onStylusAction
                onCanvasViewReady?.invoke(view)
            }
        )
    }
}

private fun PressureCanvasView.applySettings(s: PenSettings) {
    currentSettings = s
    palmRejection = s.palmRejection
    showHoverCursor = s.showHoverCursor
    pressureMultiplier = s.pressureMultiplier
    tiltEnabled = s.tiltEnabled
    sideButtonEraser = s.sideButtonEraser
    gestureExclusionEnabled = s.systemGestureExclusion
    applyGestureExclusion()
    minPenWidthPx = s.minPenWidthPx
    maxPenWidthPx = s.maxPenWidthPx
    beautifyEnabled = s.beautifyEnabled
    strokeSmoothing = s.strokeSmoothing
    textModeTimeoutMs = s.textModeTimeoutMs
    requestLayout()
}
