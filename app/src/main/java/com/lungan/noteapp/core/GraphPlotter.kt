package com.lungan.noteapp.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.lungan.noteapp.ui.theme.AccentBlue
import com.lungan.noteapp.ui.theme.AccentOrange
import com.lungan.noteapp.ui.theme.GridLine
import com.lungan.noteapp.ui.theme.InkFaint
import com.lungan.noteapp.ui.theme.InkSoft
import com.lungan.noteapp.ui.theme.Paper
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Plots a function y = f(x) on a paper-themed grid.
 * `fn` is a (Double) -> Double. xMin..xMax is the visible range.
 */
@Composable
fun GraphPlotter(
    fn: (Double) -> Double,
    xMin: Double = -5.0,
    xMax: Double = 5.0,
    yMin: Double = -5.0,
    yMax: Double = 5.0,
    modifier: Modifier = Modifier,
    lineColor: Color = AccentBlue
) {
    Box(modifier = modifier.background(Paper)) {
        Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            val w = size.width
            val h = size.height

            // Grid
            val cellPx = 40f
            var x = 0f
            while (x < w) {
                drawLine(GridLine.copy(alpha = 0.4f), Offset(x, 0f), Offset(x, h), 1f)
                x += cellPx
            }
            var y = 0f
            while (y < h) {
                drawLine(GridLine.copy(alpha = 0.4f), Offset(0f, y), Offset(w, y), 1f)
                y += cellPx
            }

            // Axes
            val origin = mapPoint(0.0, 0.0, xMin, xMax, yMin, yMax, w, h)
            drawLine(InkSoft, Offset(0f, origin.y), Offset(w, origin.y), 1.5f)
            drawLine(InkSoft, Offset(origin.x, 0f), Offset(origin.x, h), 1.5f)

            // Function
            val path = Path()
            val samples = 240
            var started = false
            for (i in 0..samples) {
                val xv = xMin + (xMax - xMin) * i / samples
                val yv = runCatching { fn(xv) }.getOrNull() ?: continue
                if (yv.isNaN() || yv.isInfinite()) continue
                val p = mapPoint(xv, yv, xMin, xMax, yMin, yMax, w, h)
                if (!started) { path.moveTo(p.x, p.y); started = true }
                else path.lineTo(p.x, p.y)
            }
            drawPath(
                path,
                color = lineColor,
                style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

private fun mapPoint(
    x: Double, y: Double,
    xMin: Double, xMax: Double,
    yMin: Double, yMax: Double,
    w: Float, h: Float
): Offset {
    val px = ((x - xMin) / (xMax - xMin) * w).toFloat()
    // Y is flipped
    val py = (h - ((y - yMin) / (yMax - yMin) * h)).toFloat()
    return Offset(px, py)
}
