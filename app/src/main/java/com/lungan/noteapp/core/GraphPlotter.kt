package com.lungan.noteapp.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.lungan.noteapp.ui.theme.AccentBlue
import com.lungan.noteapp.ui.theme.GridLine
import com.lungan.noteapp.ui.theme.InkSoft
import com.lungan.noteapp.ui.theme.Paper

/**
 * Plots a function y = f(x) on a paper-themed grid with pinch-to-zoom
 * and one-finger pan.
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
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(modifier = modifier
        .background(Paper)
        .pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(0.2f, 10f)
                offset += pan
            }
        }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            val w = size.width
            val h = size.height

            // Effective visible range after pan/zoom
            val xRange = (xMax - xMin) / scale
            val yRange = (yMax - yMin) / scale
            val cx = (xMin + xMax) / 2 - offset.x / w * xRange
            val cy = (yMin + yMax) / 2 + offset.y / h * yRange
            val vxMin = cx - xRange / 2
            val vxMax = cx + xRange / 2
            val vyMin = cy - yRange / 2
            val vyMax = cy + yRange / 2

            // Grid — density scales with zoom
            val targetGridPx = 40f
            val gridStepX = pickGridStep(xRange, w, targetGridPx)
            val gridStepY = pickGridStep(yRange, h, targetGridPx)

            var gx = Math.floor(vxMin / gridStepX) * gridStepX
            while (gx <= vxMax) {
                val px = ((gx - vxMin) / (vxMax - vxMin) * w).toFloat()
                drawLine(GridLine.copy(alpha = 0.4f), Offset(px, 0f), Offset(px, h), 1f)
                gx += gridStepX
            }
            var gy = Math.floor(vyMin / gridStepY) * gridStepY
            while (gy <= vyMax) {
                val py = (h - ((gy - vyMin) / (vyMax - vyMin) * h)).toFloat()
                drawLine(GridLine.copy(alpha = 0.4f), Offset(0f, py), Offset(w, py), 1f)
                gy += gridStepY
            }

            // Axes
            val origin = mapPoint(0.0, 0.0, vxMin, vxMax, vyMin, vyMax, w, h)
            if (origin.y in 0f..h) {
                drawLine(InkSoft, Offset(0f, origin.y), Offset(w, origin.y), 1.5f)
            }
            if (origin.x in 0f..w) {
                drawLine(InkSoft, Offset(origin.x, 0f), Offset(origin.x, h), 1.5f)
            }

            // Function
            val path = Path()
            val samples = 240
            var started = false
            for (i in 0..samples) {
                val xv = vxMin + (vxMax - vxMin) * i / samples
                val yv = runCatching { fn(xv) }.getOrNull() ?: continue
                if (yv.isNaN() || yv.isInfinite()) {
                    started = false
                    continue
                }
                val p = mapPoint(xv, yv, vxMin, vxMax, vyMin, vyMax, w, h)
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

/** Pick a "nice" grid step (1, 2, 5 × 10^k) close to the desired spacing. */
private fun pickGridStep(range: Double, viewSize: Float, targetPx: Float): Double {
    val desiredRangePerCell = range * targetPx / viewSize
    val magnitude = Math.pow(10.0, Math.floor(Math.log10(desiredRangePerCell)))
    val normalized = desiredRangePerCell / magnitude
    val nice = when {
        normalized < 1.5 -> 1.0
        normalized < 3.5 -> 2.0
        normalized < 7.5 -> 5.0
        else -> 10.0
    }
    return nice * magnitude
}

private fun mapPoint(
    x: Double, y: Double,
    xMin: Double, xMax: Double,
    yMin: Double, yMax: Double,
    w: Float, h: Float
): Offset {
    val px = ((x - xMin) / (xMax - xMin) * w).toFloat()
    val py = (h - ((y - yMin) / (yMax - yMin) * h)).toFloat()
    return Offset(px, py)
}
