package com.lungan.noteapp.ai

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A stroke as the grouping sees it: its id and its points. */
data class InkStroke(val id: Long, val points: RStroke) {
    val box: Box by lazy { Box.of(points) }
    val start: Long get() = points.firstOrNull()?.t ?: 0L
}

/**
 * Splits a page of ink into expressions — ink that belongs together: a line of symbols, a fraction,
 * an integral with its limits, a matrix in brackets. No reading happens here; this only decides
 * which strokes to send to Gemini together, and whether a line ends with "=" (a question).
 */
object Expressions {

    /** Typical symbol height: the median height of strokes that are not flat marks. */
    fun referenceHeight(strokes: List<RStroke>): Float {
        val hs = strokes.map { Box.of(it) }.filter { it.height >= 0.3f * it.width && it.height > 2f }.map { it.height }.sorted()
        if (hs.isEmpty()) return max(24f, strokes.maxOfOrNull { Box.of(it).width } ?: 24f) / 2
        return hs[hs.size / 2].coerceAtLeast(8f)
    }

    /** Symbol height around [recent], measured from the writing near it (so a lone "=" still knows the size). */
    fun localRef(all: List<InkStroke>, recent: Set<Long>): Float {
        val r = all.filter { it.id in recent }.ifEmpty { all }
        if (r.isEmpty()) return 40f
        val region = Box.union(r.map { it.box })
        val nearby = all.filter { abs(it.box.cy - region.cy) < 400f && abs(it.box.cx - region.cx) < 900f && max(it.box.width, it.box.height) < 300f }
        return referenceHeight(nearby.ifEmpty { r }.map { it.points }).coerceIn(12f, 160f)
    }

    private fun flat(b: Box) = b.height < 0.3f * b.width

    /** Groups strokes into expressions. Drawings much larger than the writing (frames, shapes) are left out. */
    fun group(all: List<InkStroke>, ref: Float): List<List<InkStroke>> {
        val ink = all.filter { it.points.isNotEmpty() && max(it.box.width, it.box.height) < 5f * ref }
        val boxes = ink.map { it.box }
        val n = ink.size
        val parent = IntArray(n) { it }
        fun find(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        fun join(a: Int, b: Int) { parent[find(a)] = find(b) }

        for (i in 0 until n) for (j in i + 1 until n) {
            val a = boxes[i]; val b = boxes[j]
            val gapX = max(0f, max(a.left, b.left) - min(a.right, b.right))
            val gapY = max(0f, max(a.top, b.top) - min(a.bottom, b.bottom))
            val overlapY = min(a.bottom, b.bottom) - max(a.top, b.top)
            val hMin = max(min(a.height, b.height), 0.15f * ref)
            // same line: side by side with enough vertical overlap (flat marks like −, = sit inside the line)
            // people often leave a wider gap before "=", so flat marks reach further
            val reach = if (flat(a) || flat(b)) 2.4f * ref else 1.6f * ref
            val sameLine = gapX < reach && (overlapY > 0.25f * hMin ||
                (flat(a) && a.cy > b.top - 0.15f * ref && a.cy < b.bottom + 0.15f * ref) ||
                (flat(b) && b.cy > a.top - 0.15f * ref && b.cy < a.bottom + 0.15f * ref))
            // scripts: a smaller mark just above-right or below-right (A⁻¹, A′, x², limits)
            val small = if (a.height < b.height) a else b; val big = if (small === a) b else a
            val script = small.height < 0.8f * ref && gapX < 0.6f * ref && gapY < 0.5f * ref &&
                small.cx > big.left && (small.cy < big.top + 0.3f * big.height || small.cy > big.bottom - 0.3f * big.height)
            // pieces of one symbol (dots of ÷, i, j; the two bars of =)
            val touching = gapX < 0.15f * ref && gapY < 0.35f * ref && (min(a.width, a.height) < 0.35f * ref || min(b.width, b.height) < 0.35f * ref)
            if (sameLine || script || touching) join(i, j)
        }
        // stacking: a long bar with ink just above and just below is a fraction (or d/dx)
        for (i in 0 until n) {
            val bar = boxes[i]
            if (!flat(bar) || bar.width < 0.9f * ref) continue
            val partOfEquals = (0 until n).any { j -> j != i && flat(boxes[j]) && abs(boxes[j].cy - bar.cy) < 0.5f * ref && boxes[j].xOverlap(bar) > 0.5f * min(bar.width, boxes[j].width) }
            if (partOfEquals) continue
            fun overBar(b: Box) = b.xOverlap(bar) > 0.3f * max(b.width, 1f)
            val above = (0 until n).filter { it != i && overBar(boxes[it]) && boxes[it].bottom <= bar.cy + 0.2f * ref && bar.top - boxes[it].bottom < 0.8f * ref }
            val below = (0 until n).filter { it != i && overBar(boxes[it]) && boxes[it].top >= bar.cy - 0.2f * ref && boxes[it].top - bar.bottom < 0.8f * ref }
            if (above.isNotEmpty() && below.isNotEmpty()) (above + below).forEach { join(i, it) }
        }
        return (0 until n).groupBy { find(it) }.values.map { g -> g.map { ink[it] } }
    }

    /**
     * True when the expression ends with an "=": its right-most ink is two short parallel flat strokes
     * (or one stroke drawn as both bars), with nothing written after them.
     */
    fun endsWithEquals(expr: List<InkStroke>, ref: Float): Boolean {
        if (expr.size < 2) return false
        val right = expr.maxOf { it.box.right }
        val bars = expr.filter { flat(it.box) && it.box.width > 0.25f * ref && it.box.width < 2.5f * ref }
        for (i in bars.indices) for (j in bars.indices) {
            if (i == j) continue
            val top = bars[i].box; val bottom = bars[j].box
            if (top.cy >= bottom.cy) continue
            val gap = bottom.cy - top.cy
            if (gap < 0.08f * ref || gap > 0.9f * ref) continue
            if (top.xOverlap(bottom) < 0.4f * min(top.width, bottom.width)) continue
            val eq = Box.union(listOf(top, bottom))
            if (eq.right < right - 0.3f * ref) continue
            // something must stand to the left of the "=" (a question, not a stray mark)
            val before = expr.filter { it !== bars[i] && it !== bars[j] }
            if (before.isEmpty() || before.any { it.box.cx > eq.right }) continue
            if (before.any { it.box.right < eq.left + 0.2f * ref }) return true
        }
        return false
    }

    /**
     * Two strokes form an "=": both mostly horizontal (width > 2.5 × height), similar widths, aligned
     * left-to-right, and stacked with a small vertical gap.
     */
    fun isEqualsPair(a: Box, b: Box): Boolean {
        fun flat(x: Box) = x.width > 2.5f * max(x.height, 1f)
        if (!flat(a) || !flat(b)) return false
        val wMax = max(a.width, b.width); val wMin = min(a.width, b.width)
        if (wMin < 0.45f * wMax) return false
        if (a.xOverlap(b) < 0.5f * wMin) return false
        val gap = abs(a.cy - b.cy)
        return gap > 0.06f * wMax && gap < 0.8f * wMax
    }

    /** The expression that ends with the "=" made of strokes [top] and [bottom], or null if something is already written after it. */
    fun questionFor(all: List<InkStroke>, top: Long, bottom: Long): Pair<List<InkStroke>, Float>? {
        val eq = all.filter { it.id == top || it.id == bottom }
        if (eq.size != 2) return null
        val ref = localRef(all, eq.map { it.id }.toSet())
        val g = group(all, ref).firstOrNull { grp -> grp.any { it.id == top } && grp.any { it.id == bottom } } ?: return null
        return if (endsWithEquals(g, ref)) g to ref else null
    }

    /** Expressions that contain any of [recent] and end in "=": the questions to answer now. */
    fun questions(all: List<InkStroke>, recent: Set<Long>): Pair<List<List<InkStroke>>, Float> {
        val ref = localRef(all, recent)
        val groups = group(all, ref).filter { g -> g.any { it.id in recent } && endsWithEquals(g, ref) }
        return groups.sortedBy { g -> g.minOf { it.start } } to ref
    }
}
