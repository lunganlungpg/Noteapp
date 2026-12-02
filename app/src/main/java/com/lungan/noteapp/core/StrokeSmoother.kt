package com.lungan.noteapp.core

import kotlin.math.max
import kotlin.math.min

/**
 * Stroke beautification utilities:
 *  - [smoothPoints] — moving-average smoothing to remove jitter
 *  - [catmullRomSubdivide] — spline interpolation for smoother curves
 *  - [beautify] — full pipeline: smooth + subdivide
 *
 * Applied on stroke commit (ACTION_UP) when the user has beautify enabled.
 */
object StrokeSmoother {

    /**
     * Moving-average smoothing. Each point's x/y/pressure is replaced with the
     * average of itself and its neighbours within ±[windowRadius].
     *
     * windowRadius = 0 returns the input unchanged.
     */
    fun smoothPoints(points: List<Point>, windowRadius: Int = 2): List<Point> {
        if (points.size <= 2 || windowRadius <= 0) return points
        return points.mapIndexed { i, p ->
            val from = max(0, i - windowRadius)
            val to = min(points.size - 1, i + windowRadius)
            val window = points.subList(from, to + 1)
            val n = window.size
            p.copy(
                x = window.sumOf { it.x.toDouble() }.toFloat() / n,
                y = window.sumOf { it.y.toDouble() }.toFloat() / n,
                pressure = window.sumOf { it.pressure.toDouble() }.toFloat() / n
            )
        }
    }

    /**
     * Catmull-Rom spline subdivision. Inserts [segments] intermediate points
     * between each pair of original points, producing a visually smooth curve
     * with C1 continuity.
     */
    fun catmullRomSubdivide(points: List<Point>, segments: Int = 4): List<Point> {
        if (points.size < 3 || segments <= 0) return points
        val result = ArrayList<Point>(points.size * segments)
        for (i in 0 until points.size - 1) {
            val p0 = points[max(0, i - 1)]
            val p1 = points[i]
            val p2 = points[i + 1]
            val p3 = points[min(points.size - 1, i + 2)]
            for (t in 0 until segments) {
                val s = t.toFloat() / segments
                result.add(catmullRomPoint(p0, p1, p2, p3, s))
            }
        }
        result.add(points.last())
        return result
    }

    private fun catmullRomPoint(
        p0: Point, p1: Point, p2: Point, p3: Point, t: Float
    ): Point {
        val s2 = t * t
        val s3 = s2 * t
        val x = 0.5f * (
            (2 * p1.x) +
            (-p0.x + p2.x) * t +
            (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * s2 +
            (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * s3
        )
        val y = 0.5f * (
            (2 * p1.y) +
            (-p0.y + p2.y) * t +
            (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * s2 +
            (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * s3
        )
        // Interpolate pressure linearly between p1 and p2
        val pressure = p1.pressure + (p2.pressure - p1.pressure) * t
        val tilt = p1.tiltRad + (p2.tiltRad - p1.tiltRad) * t
        val orient = p1.orientationRad + (p2.orientationRad - p1.orientationRad) * t
        return Point(x, y, p1.t, pressure, tilt, orient)
    }

    /**
     * Full beautification pipeline. Returns a new stroke with smoothed,
     * subdivided points. Original stroke metadata (color, width) is preserved.
     *
     * @param smoothing 0.0 = no smoothing, 1.0 = maximum smoothing.
     */
    fun beautify(stroke: Stroke, smoothing: Float): Stroke {
        if (smoothing <= 0f) return stroke
        val radius = (smoothing * 3f).toInt().coerceIn(1, 3)
        val segments = (smoothing * 8f).toInt().coerceIn(2, 8)
        val smoothed = smoothPoints(stroke.points, radius)
        val subdivided = catmullRomSubdivide(smoothed, segments)
        return stroke.copy(points = subdivided)
    }
}
