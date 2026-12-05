package com.lungan.noteapp.recog

import kotlin.math.*

/** A pen sample used by the recogniser (screen pixels, milliseconds). */
data class Pt(val x: Float, val y: Float, val t: Long = 0L)

typealias RStroke = List<Pt>

data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val cx get() = (left + right) / 2
    val cy get() = (top + bottom) / 2
    fun union(o: Box) = Box(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))
    fun xOverlap(o: Box) = max(0f, min(right, o.right) - max(left, o.left))
    fun yOverlap(o: Box) = max(0f, min(bottom, o.bottom) - max(top, o.top))
    fun intersects(o: Box) = xOverlap(o) > 0 && yOverlap(o) > 0
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    fun inflate(d: Float) = Box(left - d, top - d, right + d, bottom + d)

    companion object {
        fun of(points: Iterable<Pt>): Box {
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            for (p in points) { l = min(l, p.x); t = min(t, p.y); r = max(r, p.x); b = max(b, p.y) }
            return Box(l, t, r, b)
        }
        fun ofStrokes(strokes: List<RStroke>) = of(strokes.flatten())
        fun union(boxes: List<Box>) = boxes.reduce { a, b -> a.union(b) }
    }
}

object Geo {
    fun length(s: RStroke): Float {
        var d = 0f
        for (i in 1 until s.size) d += dist(s[i - 1], s[i])
        return d
    }

    fun dist(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)

    /** Resamples a stroke to [n] equally spaced points along its length. */
    fun resample(s: RStroke, n: Int): List<Pt> {
        if (s.size < 2) return List(n) { s.firstOrNull() ?: Pt(0f, 0f) }
        val total = length(s)
        if (total == 0f) return List(n) { s[0] }
        val step = total / (n - 1)
        val out = ArrayList<Pt>(n); out.add(s[0])
        var acc = 0f; var prev = s[0]; var i = 1
        while (i < s.size && out.size < n) {
            val cur = s[i]; val d = dist(prev, cur)
            if (acc + d >= step && d > 0) {
                val r = (step - acc) / d
                val q = Pt(prev.x + r * (cur.x - prev.x), prev.y + r * (cur.y - prev.y))
                out.add(q); prev = q; acc = 0f
            } else { acc += d; prev = cur; i++ }
        }
        while (out.size < n) out.add(s.last())
        return out
    }

    /** Ramer–Douglas–Peucker simplification. */
    fun simplify(s: RStroke, eps: Float): RStroke {
        if (s.size < 3) return s
        var maxD = 0f; var idx = 0
        val a = s.first(); val b = s.last()
        for (i in 1 until s.size - 1) { val d = segDist(s[i], a, b); if (d > maxD) { maxD = d; idx = i } }
        if (maxD <= eps) return listOf(a, b)
        return simplify(s.subList(0, idx + 1), eps).dropLast(1) + simplify(s.subList(idx, s.size), eps)
    }

    fun segDist(p: Pt, a: Pt, b: Pt): Float {
        val dx = b.x - a.x; val dy = b.y - a.y
        val l2 = dx * dx + dy * dy
        if (l2 == 0f) return dist(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / l2).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    /** How straight a stroke is: chord length / path length (1 = straight). */
    fun straightness(s: RStroke): Float {
        val l = length(s)
        return if (l == 0f) 1f else dist(s.first(), s.last()) / l
    }

    /** Number of sharp direction reversals, used to spot scribbles. */
    fun reversals(s: RStroke, minSeg: Float): Int {
        val simp = simplify(s, minSeg / 3)
        var count = 0
        for (i in 1 until simp.size - 1) {
            val ax = simp[i].x - simp[i - 1].x; val ay = simp[i].y - simp[i - 1].y
            val bx = simp[i + 1].x - simp[i].x; val by = simp[i + 1].y - simp[i].y
            val la = hypot(ax, ay); val lb = hypot(bx, by)
            if (la < minSeg || lb < minSeg) continue
            val cos = (ax * bx + ay * by) / (la * lb)
            if (cos < -0.5f) count++
        }
        return count
    }

    /** Do two strokes cross? (segment intersection on simplified polylines) */
    fun crosses(a: RStroke, b: RStroke): Boolean {
        val pa = simplify(a, 2f); val pb = simplify(b, 2f)
        for (i in 1 until pa.size) for (j in 1 until pb.size) if (segIntersect(pa[i - 1], pa[i], pb[j - 1], pb[j])) return true
        return false
    }

    private fun segIntersect(p1: Pt, p2: Pt, p3: Pt, p4: Pt): Boolean {
        fun cross(o: Pt, a: Pt, b: Pt) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val d1 = cross(p3, p4, p1); val d2 = cross(p3, p4, p2); val d3 = cross(p1, p2, p3); val d4 = cross(p1, p2, p4)
        return ((d1 > 0) != (d2 > 0)) && ((d3 > 0) != (d4 > 0))
    }

    /** Minimum distance between any points of two strokes. */
    fun minDistance(a: List<RStroke>, b: List<RStroke>): Float {
        var best = Float.MAX_VALUE
        val ra = a.flatMap { resample(it, 16) }; val rb = b.flatMap { resample(it, 16) }
        for (p in ra) for (q in rb) best = min(best, dist(p, q))
        return best
    }
}

/**
 * $P point-cloud recogniser (Vatavu, Anthony & Wobbrock, 2012): order- and
 * direction-independent multi-stroke matching. Used for maths symbols and for
 * the user's own calibration samples.
 */
object PointCloud {
    const val N = 32

    class Cloud(val points: Array<FloatArray>) // [x, y, strokeId]

    fun normalize(strokes: List<RStroke>): Cloud {
        val all = ArrayList<Pt>(); val ids = ArrayList<Float>()
        // resample over the total path length so long strokes get proportionally more points
        val lengths = strokes.map { max(Geo.length(it), 1e-3f) }
        val total = lengths.sum()
        var assigned = 0
        for ((k, s) in strokes.withIndex()) {
            val n = if (k == strokes.size - 1) N - assigned else max(2, (N * lengths[k] / total).roundToInt()).coerceAtMost(N - assigned - (strokes.size - k - 1) * 2).coerceAtLeast(1)
            val r = Geo.resample(s, max(n, 1)).take(n)
            all.addAll(r); repeat(r.size) { ids.add(k.toFloat()) }
            assigned += r.size
        }
        while (all.size < N) { all.add(all.last()); ids.add(ids.last()) }
        val pts = all.take(N)
        val box = Box.of(pts)
        val size = max(max(box.width, box.height), 1e-3f)
        val cx = pts.map { it.x }.average().toFloat(); val cy = pts.map { it.y }.average().toFloat()
        return Cloud(Array(N) { i -> floatArrayOf((pts[i].x - cx) / size, (pts[i].y - cy) / size, ids[i]) })
    }

    fun distance(a: Cloud, b: Cloud): Float {
        val step = floor(sqrt(N.toDouble())).toInt().coerceAtLeast(1)
        var best = Float.MAX_VALUE
        var i = 0
        while (i < N) {
            best = min(best, min(cloudDistance(a, b, i, best), cloudDistance(b, a, i, best)))
            i += step
        }
        return best
    }

    private fun cloudDistance(a: Cloud, b: Cloud, start: Int, bound: Float): Float {
        val matched = BooleanArray(N)
        var sum = 0f; var i = start
        do {
            var minD = Float.MAX_VALUE; var idx = -1
            for (j in 0 until N) if (!matched[j]) {
                val dx = a.points[i][0] - b.points[j][0]; val dy = a.points[i][1] - b.points[j][1]
                val d = dx * dx + dy * dy
                if (d < minD) { minD = d; idx = j }
            }
            matched[idx] = true
            val weight = 1f - ((i - start + N) % N).toFloat() / N
            sum += weight * sqrt(minD)
            if (sum >= bound) return sum
            i = (i + 1) % N
        } while (i != start)
        return sum
    }
}
