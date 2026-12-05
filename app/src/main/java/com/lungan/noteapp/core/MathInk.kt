package com.lungan.noteapp.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin geometry helpers for math handwriting. No Android dependencies,
 * so everything here is covered by JVM unit tests.
 *
 * Why this exists: ML Kit's text models (`en`, …) have a strong letter prior,
 * so a hand-drawn "+" between two letters is often read as "t" (x+y → "xty").
 * ML Kit has no maths model, so we add the structural knowledge ourselves:
 *
 *  1. [splitLines]      — separate lines so each is recognised on its own.
 *  2. [symbolClusters]  — group strokes into symbols by horizontal overlap.
 *  3. [isPlusSign]      — a "+" is two near-straight strokes, one horizontal
 *                         and one vertical, crossing near BOTH midpoints. A "t"
 *                         crosses near the top of its stem, and the stem curls.
 *  4. [MathCandidateRanker] uses that evidence to fix and rank candidates.
 */
object MathInk {

    data class Box(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
        val width get() = maxX - minX
        val height get() = maxY - minY
        val centerX get() = (minX + maxX) / 2f
        val centerY get() = (minY + maxY) / 2f
        fun union(o: Box) = Box(min(minX, o.minX), min(minY, o.minY), max(maxX, o.maxX), max(maxY, o.maxY))
    }

    fun bounds(s: Stroke): Box {
        var x0 = Float.POSITIVE_INFINITY; var y0 = Float.POSITIVE_INFINITY
        var x1 = Float.NEGATIVE_INFINITY; var y1 = Float.NEGATIVE_INFINITY
        for (p in s.points) {
            if (p.x < x0) x0 = p.x; if (p.x > x1) x1 = p.x
            if (p.y < y0) y0 = p.y; if (p.y > y1) y1 = p.y
        }
        return if (s.points.isEmpty()) Box(0f, 0f, 0f, 0f) else Box(x0, y0, x1, y1)
    }

    fun bounds(strokes: List<Stroke>): Box =
        strokes.filter { it.points.isNotEmpty() }.map { bounds(it) }.reduceOrNull { a, b -> a.union(b) }
            ?: Box(0f, 0f, 0f, 0f)

    private fun overlap(a0: Float, a1: Float, b0: Float, b1: Float): Float =
        max(0f, min(a1, b1) - max(a0, b0))

    /**
     * Splits strokes into text lines, top to bottom. Strokes keep their
     * original (temporal) order inside each line, which ML Kit relies on.
     *
     * A stroke joins a line when its vertical extent overlaps the line's band
     * by at least 40 % of the stroke's own height, or (for flat strokes such as
     * "-", "=" or a fraction bar) when its centre lies inside the band.
     */
    fun splitLines(strokes: List<Stroke>): List<List<Stroke>> {
        val indexed = strokes.withIndex().filter { it.value.points.isNotEmpty() }
        if (indexed.isEmpty()) return emptyList()
        val bandsBoxes = mutableListOf<Box>()
        val members = mutableListOf<MutableList<Int>>()
        for ((i, s) in indexed.sortedBy { bounds(it.value).minY }) {
            val b = bounds(s)
            val target = bandsBoxes.indices.firstOrNull { k ->
                val band = bandsBoxes[k]
                val ov = overlap(b.minY, b.maxY, band.minY, band.maxY)
                val h = max(b.height, 1f)
                ov >= 0.4f * h || (b.centerY in band.minY..band.maxY)
            }
            if (target == null) {
                bandsBoxes += b
                members += mutableListOf(i)
            } else {
                bandsBoxes[target] = bandsBoxes[target].union(b)
                members[target] += i
            }
        }
        return bandsBoxes.indices
            .sortedBy { bandsBoxes[it].minY }
            .map { k -> members[k].sorted().map { strokes[it] } }
    }

    /**
     * Groups the strokes of ONE line into symbols, left to right. Two strokes
     * belong to the same symbol when their x-ranges overlap by at least half of
     * the narrower one (e.g. the two bars of "+", "=", "x", or the dot of "i").
     */
    fun symbolClusters(line: List<Stroke>): List<List<Stroke>> {
        val items = line.filter { it.points.isNotEmpty() }.sortedBy { bounds(it).minX }
        val clusters = mutableListOf<MutableList<Stroke>>()
        val boxes = mutableListOf<Box>()
        for (s in items) {
            val b = bounds(s)
            val last = boxes.lastOrNull()
            if (last != null) {
                val ov = overlap(b.minX, b.maxX, last.minX, last.maxX)
                val narrow = max(min(b.width, last.width), 1f)
                if (ov >= 0.5f * narrow) {
                    clusters.last() += s
                    boxes[boxes.lastIndex] = last.union(b)
                    continue
                }
            }
            clusters += mutableListOf(s)
            boxes += b
        }
        return clusters
    }

    private fun pathLength(s: Stroke): Float {
        var len = 0f
        for (i in 1 until s.points.size) {
            len += hypot(s.points[i].x - s.points[i - 1].x, s.points[i].y - s.points[i - 1].y)
        }
        return len
    }

    /** Straightness = endpoint distance / path length (1.0 = perfectly straight). */
    fun straightness(s: Stroke): Float {
        if (s.points.size < 2) return 0f
        val a = s.points.first(); val b = s.points.last()
        val chord = hypot(b.x - a.x, b.y - a.y)
        val len = pathLength(s)
        return if (len <= 0f) 0f else chord / len
    }

    /** Angle of the chord in degrees, folded into 0..90 (0 = horizontal, 90 = vertical). */
    fun chordAngle(s: Stroke): Float {
        val a = s.points.first(); val b = s.points.last()
        val deg = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
        val folded = abs(deg) % 180f
        return if (folded > 90f) 180f - folded else folded
    }

    /**
     * Intersection of the two chords, returned as (t on h, t on v) with t in
     * 0..1 along each chord measured from its min-x / min-y end. Null if the
     * chords do not cross.
     */
    private fun chordCrossing(h: Stroke, v: Stroke): Pair<Float, Float>? {
        // Normalise direction: h from left to right, v from top to bottom.
        val (h0, h1) = h.points.first().let { a -> h.points.last().let { b -> if (a.x <= b.x) a to b else b to a } }
        val (v0, v1) = v.points.first().let { a -> v.points.last().let { b -> if (a.y <= b.y) a to b else b to a } }
        val rx = h1.x - h0.x; val ry = h1.y - h0.y
        val sx = v1.x - v0.x; val sy = v1.y - v0.y
        val denom = rx * sy - ry * sx
        if (abs(denom) < 1e-6f) return null
        val qpx = v0.x - h0.x; val qpy = v0.y - h0.y
        val t = (qpx * sy - qpy * sx) / denom
        val u = (qpx * ry - qpy * rx) / denom
        val slack = 0.08f // tolerate bars that stop just short of each other
        if (t < -slack || t > 1 + slack || u < -slack || u > 1 + slack) return null
        return t.coerceIn(0f, 1f) to u.coerceIn(0f, 1f)
    }

    /**
     * True when [cluster] is geometrically a plus sign.
     *
     * Rules (all must hold):
     *  - exactly two strokes, both near-straight (straightness ≥ 0.85);
     *  - one within 30° of horizontal, the other within 30° of vertical;
     *  - bar lengths within a factor of 2.2 of each other;
     *  - the bars cross at 25–75 % along the horizontal bar AND 30–70 % along
     *    the vertical bar. A handwritten "t" crosses at ~10–30 % of its stem.
     */
    fun isPlusSign(cluster: List<Stroke>): Boolean {
        if (cluster.size != 2) return false
        if (cluster.any { it.points.size < 2 }) return false
        val a = cluster[0]; val b = cluster[1]
        if (straightness(a) < 0.85f || straightness(b) < 0.85f) return false
        val angA = chordAngle(a); val angB = chordAngle(b)
        val (h, v) = when {
            angA <= 30f && angB >= 60f -> a to b
            angB <= 30f && angA >= 60f -> b to a
            else -> return false
        }
        val lh = bounds(h).width; val lv = bounds(v).height
        if (lh <= 0f || lv <= 0f) return false
        val ratio = lh / lv
        if (ratio < 1f / 2.2f || ratio > 2.2f) return false
        val (th, tv) = chordCrossing(h, v) ?: return false
        return th in 0.25f..0.75f && tv in 0.30f..0.70f
    }
}

/**
 * Picks the best recognition candidate for a line of handwriting and repairs
 * operator confusions using the ink geometry from [MathInk].
 */
object MathCandidateRanker {

    /** Characters ML Kit's text model commonly outputs for a drawn "+". */
    private val PLUS_CONFUSABLES = setOf('t', 'T', '+', 'f', '4', 'k', '1', 'l', '|', 'I')

    private val FUNCTION_WORDS = setOf(
        "sin", "cos", "tan", "cot", "sec", "csc", "asin", "acos", "atan", "sinh", "cosh", "tanh",
        "log", "ln", "exp", "sqrt", "cbrt", "abs", "lim", "max", "min", "det", "mod", "pi"
    )

    private const val OPERATORS = "+-*/^=<>×÷−·"

    /**
     * Replaces characters at plus-sign positions with '+'.
     *
     * @param text            one ML Kit candidate for the line
     * @param plusFlags       per-symbol-cluster flags from [MathInk.isPlusSign], left → right
     */
    fun applyPlusEvidence(text: String, plusFlags: List<Boolean>): String {
        if (plusFlags.none { it }) return text
        val chars = text.toCharArray()
        // Positions of visible (non-space) characters.
        val visible = chars.indices.filter { !chars[it].isWhitespace() }
        if (visible.isEmpty()) return text

        if (visible.size == plusFlags.size) {
            // One character per symbol: align directly.
            plusFlags.forEachIndexed { k, isPlus ->
                if (isPlus) chars[visible[k]] = '+'
            }
            return String(chars)
        }

        // Counts differ (merged/split symbols): map by relative x position.
        val n = plusFlags.size
        val used = mutableSetOf<Int>()
        plusFlags.forEachIndexed { k, isPlus ->
            if (!isPlus) return@forEachIndexed
            val r = (k + 0.5f) / n
            val best = visible.withIndex()
                .filter { (j, pos) -> j !in used && chars[pos] in PLUS_CONFUSABLES }
                .minByOrNull { (j, _) -> abs((j + 0.5f) / visible.size - r) }
            if (best != null && abs((best.index + 0.5f) / visible.size - r) <= 0.2f) {
                used += best.index
                chars[best.value] = '+'
            }
        }
        return String(chars)
    }

    /**
     * Plausibility of [s] as a maths expression. Higher is better.
     * Rewards balanced brackets and operator–operand alternation, penalises
     * long letter runs that are not function names (those are words, not maths).
     */
    fun mathScore(s: String): Float {
        val t = s.replace(" ", "")
        if (t.isEmpty()) return Float.NEGATIVE_INFINITY
        var score = 0f
        // Bracket balance
        var depth = 0; var broken = false
        for (c in t) {
            if (c == '(') depth++
            if (c == ')') { depth--; if (depth < 0) broken = true }
        }
        if (broken || depth != 0) score -= 1f
        // Operators between operands
        for (i in 1 until t.length - 1) {
            if (t[i] in OPERATORS && (t[i - 1].isLetterOrDigit() || t[i - 1] == ')') &&
                (t[i + 1].isLetterOrDigit() || t[i + 1] == '(')) score += 1f
        }
        // Doubled operators / leading binary operator
        if (Regex("[+*/^=×÷]{2,}").containsMatchIn(t)) score -= 1.5f
        if (t.first() in "+*/^=×÷") score -= 1f
        // Letter runs that are not known functions look like words
        for (m in Regex("[A-Za-z]{3,}").findAll(t)) {
            if (m.value.lowercase() !in FUNCTION_WORDS) score -= 0.5f * (m.value.length - 2)
        }
        return score
    }

    /**
     * Chooses among ML Kit candidates (best first).
     *
     * @param candidates  ML Kit candidates in rank order
     * @param plusFlags   per-cluster plus evidence for this line
     * @param mathMode    when false, the top candidate is returned untouched
     */
    fun choose(candidates: List<String>, plusFlags: List<Boolean>, mathMode: Boolean): String {
        val cleaned = candidates.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return ""
        if (!mathMode) return cleaned.first()
        val pool = cleaned.take(5)
        return pool.mapIndexed { rank, c ->
            val fixed = applyPlusEvidence(c, plusFlags)
            // Rank prior: ML Kit's order matters, but less than structure.
            val score = mathScore(fixed) - 0.6f * rank
            fixed to score
        }.maxByOrNull { it.second }!!.first
    }
}
