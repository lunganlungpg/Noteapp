package com.lungan.noteapp.core

import android.content.Context
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.lungan.noteapp.ui.theme.GridLine
import com.lungan.noteapp.ui.theme.Paper
import com.lungan.noteapp.ui.theme.PaperLine
import kotlin.math.hypot

/**
 * Pressure-sensitive stylus drawing surface.
 * - Captures raw stylus / finger strokes into [Stroke] objects.
 * - Renders a paper-like background (light paper colour + faint ruled lines).
 * - Calls [onStrokesChanged] whenever the user lifts the pen so the caller can
 *   run recognition and persist the strokes.
 */
@Composable
fun StylusCanvas(
    initialStrokes: List<Stroke>,
    modifier: Modifier = Modifier,
    showGrid: Boolean = true,
    penColor: Color = MaterialTheme.colorScheme.onBackground,
    onStrokesChanged: (List<Stroke>) -> Unit
) {
    val strokes = remember { mutableStateListOf<Stroke>().apply { addAll(initialStrokes) } }
    var current by remember { mutableStateOf<Stroke?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Paper)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Paper ruled lines
            val lineHeight = 48.dp.toPx()
            if (showGrid) {
                var y = lineHeight
                while (y < size.height) {
                    drawLine(
                        color = PaperLine.copy(alpha = 0.5f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                    y += lineHeight
                }
                // Margin line
                drawLine(
                    color = AccentOrange.copy(alpha = 0.4f),
                    start = Offset(64.dp.toPx(), 0f),
                    end = Offset(64.dp.toPx(), size.height),
                    strokeWidth = 1.5f
                )
            }

            strokes.forEach { stroke -> drawStroke(stroke) }
            current?.let { drawStroke(it) }
        }

        // Pointer input — note: Compose PointerInputEvent currently does not expose pressure
        // uniformly, so we fall back to 1f. To get true pressure, host this canvas inside
        // a custom AndroidView that reads MotionEvent.getPressure() (see StylusPressureView.kt).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            current = Stroke(
                                points = listOf(Point(offset.x, offset.y, System.currentTimeMillis())),
                                colorArgb = penColor.toArgb().toLong() and 0xFFFFFFFFL,
                                widthPx = 6f
                            )
                        },
                        onDragEnd = {
                            current?.let { finished ->
                                strokes.add(finished)
                                current = null
                                onStrokesChanged(strokes.toList())
                            }
                        },
                        onDragCancel = { current = null },
                        onDrag = { change, _ ->
                            current = current?.copy(
                                points = current!!.points + Point(
                                    change.position.x,
                                    change.position.y,
                                    System.currentTimeMillis()
                                )
                            )
                            change.consume()
                        }
                    )
                }
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStroke(stroke: Stroke) {
    if (stroke.points.size < 2) return
    val path = Path().apply {
        moveTo(stroke.points[0].x, stroke.points[0].y)
        for (i in 1 until stroke.points.size) {
            val p0 = stroke.points[i - 1]
            val p1 = stroke.points[i]
            // Quadratic smoothing for a more inky feel
            val midX = (p0.x + p1.x) / 2f
            val midY = (p0.y + p1.y) / 2f
            quadraticTo(p0.x, p0.y, midX, midY)
        }
        val last = stroke.points.last()
        lineTo(last.x, last.y)
    }
    drawPath(
        path = path,
        color = Color(stroke.colorArgb).copy(alpha = 0.95f),
        style = DrawStroke(
            width = stroke.widthPx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
}

private val AccentOrange = Color(0xFFE07A3C)
