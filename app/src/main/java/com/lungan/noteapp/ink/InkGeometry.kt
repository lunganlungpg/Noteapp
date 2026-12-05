package com.lungan.noteapp.ink

import kotlin.math.*

/** Stroke geometry that does not depend on Android: outlines, hit tests, scribbles and shapes. */
object InkGeometry {

    /** Pressure response: gamma < 1 makes light strokes darker (softer pen), > 1 firmer. */
    fun pressureCurve(p: Float, gamma: Float) = p.coerceIn(0f, 1f).pow(gamma)

    /**
     * Light smoothing that keeps corners: a weighted moving average whose strength
     * falls off with speed, plus exact endpoints so strokes still meet.
     */
    fun smooth(pts: List<Point>, strength: Float): List<Point> {
        if (pts.size < 4 || strength <= 0f) return pts
        val k = (1 + strength * 3).roundToInt()
        val out = ArrayList<Point>(pts.size)
        for (i in pts.indices) {
            if (i == 0 || i == pts.size - 1) { out.add(pts[i]); continue }
            var sx = 0f; var sy = 0f; var sw = 0f
            for (j in max(0, i - k)..min(pts.size - 1, i + k)) {
                val w = 1f / (1 + abs(i - j))
                sx += pts[j].x * w; sy += pts[j].y * w; sw += w
            }
            out.add(pts[i].copy(x = sx / sw, y = sy / sw))
        }
        return out
    }

    /**
     * Closed outline polygon (x0, y0, x1, y1, …) of a variable-width stroke, with round caps.
     * Width at each sample = base × (minFactor + (1 − minFactor) × pressure), widened by tilt.
     */
    fun outline(pts: List<Point>, base: Float, minFactor: Float, gamma: Float, tiltBoost: Float): FloatArray {
        if (pts.isEmpty()) return FloatArray(0)
        val p = dedupe(pts)
        fun half(i: Int): Float {
            val pr = pressureCurve(p[i].pressure, gamma)
            val tilt = (p[i].tiltRad / (PI.toFloat() / 2)).coerceIn(0f, 1f)
            return 0.5f * base * (minFactor + (1 - minFactor) * pr) * (1 + tiltBoost * tilt)
        }
        if (p.size == 1) return circle(p[0].x, p[0].y, half(0), 12)
        val left = ArrayList<Float>(); val right = ArrayList<Float>()
        for (i in p.indices) {
            val a = p[max(0, i - 1)]; val b = p[min(p.size - 1, i + 1)]
            var nx = -(b.y - a.y); var ny = b.x - a.x
            val len = hypot(nx, ny).takeIf { it > 1e-6f } ?: 1f
            nx /= len; ny /= len
            val h = half(i)
            left += p[i].x + nx * h; left += p[i].y + ny * h
            right += p[i].x - nx * h; right += p[i].y - ny * h
        }
        val out = ArrayList<Float>(left.size * 2 + 64)
        out.addAll(left)
        cap(out, p.last(), p[p.size - 2], half(p.size - 1))
        for (i in right.size / 2 - 1 downTo 0) { out += right[2 * i]; out += right[2 * i + 1] }
        cap(out, p.first(), p[1], half(0))
        return out.toFloatArray()
    }

    private fun dedupe(pts: List<Point>): List<Point> {
        val out = ArrayList<Point>(pts.size)
        for (q in pts) { val l = out.lastOrNull(); if (l == null || hypot(q.x - l.x, q.y - l.y) > 0.3f) out.add(q) }
        return out
    }

    /** Semicircle around [end], facing away from [prev]. */
    private fun cap(out: MutableList<Float>, end: Point, prev: Point, r: Float) {
        val a0 = atan2(end.y - prev.y, end.x - prev.x)
        for (k in 1 until 8) {
            val a = a0 + PI.toFloat() / 2 - PI.toFloat() * k / 8
            out += end.x + r * cos(a); out += end.y + r * sin(a)
        }
    }

    private fun circle(x: Float, y: Float, r: Float, n: Int) = FloatArray(2 * n) { i ->
        val a = 2 * PI * (i / 2) / n
        if (i % 2 == 0) x + r * cos(a).toFloat() else y + r * sin(a).toFloat()
    }

    fun bounds(s: Stroke): FloatArray {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (p in s.points) { l = min(l, p.x); t = min(t, p.y); r = max(r, p.x); b = max(b, p.y) }
        val pad = s.widthPx
        return floatArrayOf(l - pad, t - pad, r + pad, b + pad)
    }

    /** Does a circle of radius [r] at (x, y) touch the stroke? */
    fun hits(s: Stroke, x: Float, y: Float, r: Float): Boolean {
        val pts = s.points
        val rr = r + s.widthPx / 2
        if (pts.size == 1) return hypot(pts[0].x - x, pts[0].y - y) <= rr
        for (i in 1 until pts.size) if (segDist(x, y, pts[i - 1], pts[i]) <= rr) return true
        return false
    }

    fun segDist(x: Float, y: Float, a: Point, b: Point): Float {
        val dx = b.x - a.x; val dy = b.y - a.y
        val l2 = dx * dx + dy * dy
        if (l2 == 0f) return hypot(x - a.x, y - a.y)
        val t = (((x - a.x) * dx + (y - a.y) * dy) / l2).coerceIn(0f, 1f)
        return hypot(x - (a.x + t * dx), y - (a.y + t * dy))
    }

    /** Point-in-polygon (even–odd). */
    fun inPolygon(poly: List<Point>, x: Float, y: Float): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[j]
            if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    /** A stroke is lassoed when most of its points lie inside the loop. */
    fun lassoed(s: Stroke, loop: List<Point>): Boolean {
        if (loop.size < 3 || s.points.isEmpty()) return false
        val step = max(1, s.points.size / 24)
        var inside = 0; var total = 0
        for (i in s.points.indices step step) { total++; if (inPolygon(loop, s.points[i].x, s.points[i].y)) inside++ }
        return inside >= 0.6f * total
    }

    /**
     * A tight zig-zag drawn over ink means "erase this" (as in Apple's Scribble and Samsung Notes).
     * Returns true when the stroke has many sharp reversals within a compact area.
     */
    fun isScribble(s: Stroke): Boolean {
        val p = s.points
        if (p.size < 12) return false
        var l = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var t = Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (q in p) { l = min(l, q.x); r = max(r, q.x); t = min(t, q.y); b = max(b, q.y) }
        val size = max(r - l, b - t)
        if (size < 20f) return false
        val simp = rdp(p, size * 0.06f)
        var rev = 0
        for (i in 1 until simp.size - 1) {
            val ax = simp[i].x - simp[i - 1].x; val ay = simp[i].y - simp[i - 1].y
            val bx = simp[i + 1].x - simp[i].x; val by = simp[i + 1].y - simp[i].y
            val la = hypot(ax, ay); val lb = hypot(bx, by)
            if (la < size * 0.15f || lb < size * 0.15f) continue
            if ((ax * bx + ay * by) / (la * lb) < -0.6f) rev++
        }
        var len = 0f
        for (i in 1 until p.size) len += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return rev >= 5 && len > 4 * size
    }

    fun rdp(s: List<Point>, eps: Float): List<Point> {
        if (s.size < 3) return s
        var maxD = 0f; var idx = 0
        for (i in 1 until s.size - 1) { val d = segDist(s[i].x, s[i].y, s.first(), s.last()); if (d > maxD) { maxD = d; idx = i } }
        if (maxD <= eps) return listOf(s.first(), s.last())
        return rdp(s.subList(0, idx + 1), eps).dropLast(1) + rdp(s.subList(idx, s.size), eps)
    }

    // ---- shape snapping (draw a shape and hold the pen still) ----------------

    enum class ShapeKind { LINE, ARROW, CIRCLE, ELLIPSE, RECTANGLE, TRIANGLE, POLYGON }

    data class Snapped(val kind: ShapeKind, val points: List<Point>)

    fun snapShape(raw: List<Point>): Snapped? {
        if (raw.size < 5) return null
        val p = raw
        var l = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var t = Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (q in p) { l = min(l, q.x); r = max(r, q.x); t = min(t, q.y); b = max(b, q.y) }
        val w = r - l; val h = b - t
        val diag = hypot(w, h)
        if (diag < 30f) return null
        var len = 0f
        for (i in 1 until p.size) len += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        val chord = hypot(p.last().x - p.first().x, p.last().y - p.first().y)
        val pr = p.map { it.pressure }.average().toFloat()
        val time = p.first().t
        fun pt(x: Float, y: Float) = Point(x, y, time, pr)
        fun line(a: Point, c: Point, n: Int = 24) = (0..n).map { k -> pt(a.x + (c.x - a.x) * k / n, a.y + (c.y - a.y) * k / n) }

        if (chord / len > 0.94f) {
            // straight line, snapped to 0°, 45°, 90° when within 6°
            var a = p.first(); var c = p.last()
            val ang = atan2(c.y - a.y, c.x - a.x)
            val snapAng = (ang / (PI / 4)).roundToInt() * (PI / 4)
            if (abs(ang - snapAng) < 6 * PI / 180) {
                val L = chord
                c = Point(a.x + (L * cos(snapAng)).toFloat(), a.y + (L * sin(snapAng)).toFloat(), c.t, c.pressure)
            }
            return Snapped(ShapeKind.LINE, line(a, c, 32))
        }
        val closed = chord < 0.18f * len
        if (!closed) return null
        val corners = rdp(p, 0.07f * diag).dropLast(1)
        // circles and ellipses have no sharp corners: compare with the polygon fit
        val cx = (l + r) / 2; val cy = (t + b) / 2
        var dev = 0f
        for (q in p) {
            val ex = (q.x - cx) / (w / 2).coerceAtLeast(1f); val ey = (q.y - cy) / (h / 2).coerceAtLeast(1f)
            dev += abs(hypot(ex, ey) - 1f)
        }
        dev /= p.size
        if (dev < 0.12f || corners.size > 6) {
            val round = abs(w - h) < 0.15f * max(w, h)
            val rx = if (round) (w + h) / 4 else w / 2; val ry = if (round) (w + h) / 4 else h / 2
            val pts = (0..64).map { k -> val a = 2 * PI * k / 64; pt(cx + (rx * cos(a)).toFloat(), cy + (ry * sin(a)).toFloat()) }
            return Snapped(if (round) ShapeKind.CIRCLE else ShapeKind.ELLIPSE, pts)
        }
        val poly = corners.toMutableList()
        if (poly.size == 4) {
            // axis-aligned rectangle when the sides are near-horizontal/vertical
            val axis = (0 until 4).all { i ->
                val a = poly[i]; val c = poly[(i + 1) % 4]
                val ang = abs(atan2(c.y - a.y, c.x - a.x)) % (PI / 2).toFloat()
                ang < 0.17f || ang > (PI / 2).toFloat() - 0.17f
            }
            if (axis) {
                val rect = listOf(pt(l, t), pt(r, t), pt(r, b), pt(l, b))
                return Snapped(ShapeKind.RECTANGLE, (0 until 4).flatMap { i -> line(rect[i], rect[(i + 1) % 4], 12).dropLast(1) } + rect[0])
            }
        }
        if (poly.size < 3) return null
        val kind = if (poly.size == 3) ShapeKind.TRIANGLE else ShapeKind.POLYGON
        return Snapped(kind, poly.indices.flatMap { i -> line(poly[i], poly[(i + 1) % poly.size], 12).dropLast(1) } + poly[0])
    }
}
