package com.lungan.noteapp.recog

import com.lungan.noteapp.math.MNode
import com.lungan.noteapp.math.MathSymbols
import com.lungan.noteapp.math.mergeFunctionNames
import kotlin.math.*

/** One recognised symbol: its ink, where it is, and what it might be. */
data class Glyph(val strokeIndices: List<Int>, val strokes: List<RStroke>, val box: Box, val candidates: List<Candidate>) {
    val label: String get() = candidates.firstOrNull()?.label ?: "?"
    val confidence: Float get() = candidates.firstOrNull()?.score ?: 0f
    fun relabel(l: String) = copy(candidates = listOf(Candidate(l, 1f, "you")) + candidates.filter { it.label != l })
}

data class Recognition(val lines: List<MNode>, val glyphs: List<Glyph>, val refHeight: Float, val box: Box,
                       /** For each line, the indices of the input strokes it was read from. */
                       val lineStrokes: List<Set<Int>> = emptyList()) {
    val isEmpty get() = lines.isEmpty()
}

/**
 * Handwritten maths → presentation tree. Steps: estimate writing size, group
 * strokes into symbols, classify each symbol, then read the 2-D layout
 * (fractions, powers, roots, big operators, matrices, several lines).
 */
class MathRecognizer(private val classifier: SymbolClassifier) {

    fun recognize(strokes: List<RStroke>, forced: Map<Set<Int>, String> = emptyMap()): Recognition {
        val clean = strokes.withIndex().filter { it.value.isNotEmpty() }
        if (clean.isEmpty()) return Recognition(emptyList(), emptyList(), 0f, Box(0f, 0f, 0f, 0f))
        val ref = referenceHeight(clean.map { it.value })
        var glyphs = segment(clean.map { it.index to it.value }, ref)
        // corrections the user made earlier keep their label
        glyphs = glyphs.map { g -> forced[g.strokeIndices.toSet()]?.let { g.relabel(it) } ?: g }
        glyphs = contextFix(glyphs, ref)
        val layout = Layout(ref)
        val lines = layout.parse(glyphs)
        val bands = layout.lastBands
        val lineStrokes = bands.map { band -> glyphs.filter { band.contains(it.box.cx, it.box.cy) }.flatMap { it.strokeIndices }.toSet() }
        return Recognition(lines, glyphs, ref, Box.ofStrokes(clean.map { it.value }), lineStrokes)
    }

    /** Re-reads the layout after the user corrected some symbols. */
    fun relayout(glyphs: List<Glyph>, ref: Float): List<MNode> = Layout(ref).parse(glyphs)

    companion object {
        fun referenceHeight(strokes: List<RStroke>): Float {
            val hs = strokes.map { Box.of(it) }.filter { it.height >= 0.3f * it.width && it.height > 2f }.map { it.height }.sorted()
            if (hs.isEmpty()) return max(24f, strokes.map { Box.of(it).width }.maxOrNull() ?: 24f) / 2
            return hs[hs.size / 2].coerceAtLeast(8f)
        }

        private val MULTI_STROKE = setOf("[", "]", "(", ")", "{", "}", "+", "×", "=", "÷", "≤", "≥", "±", "π", "θ", "x", "y", "4", "5", "7", "i", "j", "t", "f", "k", "!", "→", "1", "A", "B", "d", "h", "n", "p", "a", "8")
    }

    private fun segment(strokes: List<Pair<Int, RStroke>>, ref: Float): List<Glyph> {
        val groups = ArrayList<MutableList<Pair<Int, RStroke>>>()
        for (s in strokes) {
            val sb = Box.of(s.second)
            var merged = false
            // look back over the last few groups: crossbars and dots are often added a little later
            for (gi in groups.indices.reversed().take(4)) {
                val g = groups[gi]
                val gb = Box.ofStrokes(g.map { it.second })
                // ÷ written as bar then dots (or dots then bar)
                val divGroup = g.all { val b = Box.of(it.second); max(b.width, b.height) < 0.3f * ref || (b.height < 0.3f * b.width && b.width < 1.6f * ref) }
                val bar = g.map { Box.of(it.second) }.firstOrNull { it.height < 0.3f * it.width && it.width > 0.3f * ref }
                val sIsBar = sb.height < 0.3f * sb.width && sb.width > 0.3f * ref && sb.width < 1.6f * ref
                if (divGroup && ((bar != null && isDivisionDot(sb, bar, ref)) || (sIsBar && g.all { isDivisionDot(Box.of(it.second), sb, ref) }))) {
                    g.add(s); merged = true; break
                }
                if (!shouldTryMerge(g.map { it.second }, gb, s.second, sb, ref)) continue
                val together = g.map { it.second } + listOf(s.second)
                val joint = classifier.classify(together, ref).firstOrNull() ?: continue
                val alone = classifier.classify(listOf(s.second), ref).firstOrNull()
                val before = classifier.classify(g.map { it.second }, ref).firstOrNull()
                // a straight slash is a generic piece of many letters (y, x, k, 4…): it should not block a merge
                fun weight(c: Candidate?) = if (c == null) 0f else if (c.label == "/") min(c.score, 0.6f) else c.score
                val sepScore = (weight(alone) + weight(before)) / 2
                val geometricTie = Geo.crosses(g.last().second, s.second) || isDotFor(sb, gb, ref) ||
                    Geo.minDistance(g.map { it.second }, listOf(s.second)) < 0.12f * ref
                // ")(" written back to back is the curvy x, never two brackets
                val backToBack = before?.label in setOf(")", "]") && alone?.label in setOf("(", "[") && sb.left > gb.left &&
                    Geo.minDistance(g.map { it.second }, listOf(s.second)) < 0.2f * ref && max(gb.height, sb.height) < 1.4f * ref
                if (backToBack) { g.add(s); merged = true; break }
                // two crossing or touching straight strokes are x, ×, y, v…, never two slashes
                if (g.size == 1 && (before?.label == "/" || alone?.label == "/") &&
                    (Geo.crosses(g.last().second, s.second) || (before?.label == alone?.label && Geo.minDistance(g.map { it.second }, listOf(s.second)) < 0.15f * ref))) {
                    g.add(s); merged = true; break
                }
                if (joint.label in MULTI_STROKE && (joint.score >= 0.8f * sepScore || geometricTie && joint.score >= 0.6f * sepScore)) {
                    g.add(s); merged = true; break
                }
            }
            if (!merged) groups.add(mutableListOf(s))
        }
        return groups.map { g ->
            val st = g.map { it.second }
            Glyph(g.map { it.first }, st, Box.ofStrokes(st), classifier.classify(st, ref))
        }
    }

    /** Dots just above or below a short flat bar make a ÷ sign. */
    private fun isDivisionDot(dot: Box, g: Box, ref: Float): Boolean =
        max(dot.width, dot.height) < 0.3f * ref && g.height < 0.3f * g.width && g.width < 1.6f * ref &&
            dot.cx in (g.left - 0.1f * ref)..(g.right + 0.1f * ref) && abs(dot.cy - g.cy) < 0.75f * ref

    private fun isDotFor(dot: Box, g: Box, ref: Float): Boolean =
        max(dot.width, dot.height) < 0.2f * ref && dot.cx in (g.left - 0.25f * ref)..(g.right + 0.25f * ref) && dot.bottom < g.top + 0.2f * ref && g.top - dot.bottom < 0.7f * ref

    private fun shouldTryMerge(g: List<RStroke>, gb: Box, s: RStroke, sb: Box, ref: Float): Boolean {
        val minW = max(min(gb.width, sb.width), 0.2f * ref)
        val xo = gb.xOverlap(sb) / minW
        val bothFlat = gb.height < 0.3f * gb.width && sb.height < 0.3f * sb.width
        if (gb.height < 2.2f * ref && sb.height < 2.2f * ref && Geo.crosses(g.last(), s)) return true
        if (bothFlat) return xo > 0.5f && abs(gb.cy - sb.cy) < 0.9f * ref
        val longBarG = gb.height < 0.3f * gb.width && gb.width > 1.6f * max(sb.width, 0.3f * ref)
        val longBarS = sb.height < 0.3f * sb.width && sb.width > 1.6f * max(gb.width, 0.3f * ref)
        // a fraction bar or a root never absorbs what is written over or under it
        if ((longBarG || longBarS) && !(gb.height < 0.3f * gb.width && sb.height < 0.3f * sb.width)) {
            // …except a short foot or cap that touches the stroke, as in a serifed 1 or a 5's top bar
            val bar = if (longBarG) gb else sb; val other = if (longBarG) sb else gb
            if (!(bar.width < 1.3f * other.height && Geo.minDistance(g, listOf(s)) < 0.1f * ref)) return false
        }
        if (gb.width > 1.4f * ref && gb.height > 0.6f * ref && sb.left > gb.left + 0.3f * gb.width) return false
        if (gb.height > 2.2f * ref || sb.height > 2.2f * ref) {
            // serifs of a tall bracket touch the ends of the upright
            val tall = if (gb.height > sb.height) gb else sb; val small = if (tall === gb) sb else gb
            val nearEnd = small.cy < tall.top + 0.2f * tall.height || small.cy > tall.bottom - 0.2f * tall.height
            if (small.height < 0.35f * tall.height && nearEnd && Geo.minDistance(g, listOf(s)) < 0.25f * ref) return true
            return Geo.crosses(g.last(), s)
        }
        if (isDotFor(sb, gb, ref) || isDotFor(gb, sb, ref)) return true
        if (Geo.crosses(g.last(), s)) return true
        val vGap = max(0f, max(gb.top, sb.top) - min(gb.bottom, sb.bottom))
        return xo > 0.3f && vGap < 0.45f * ref || Geo.minDistance(g, listOf(s)) < 0.12f * ref
    }

    /** Prefers letters that spell sin, cos, log, lim… and digits next to digits. */
    private fun contextFix(glyphs: List<Glyph>, ref: Float): List<Glyph> {
        val out = glyphs.toMutableList()
        // the glyph written just to the right on the same line
        fun rightOf(i: Int): Int? = out.indices.filter { j ->
            j != i && out[j].box.left > out[i].box.left && out[j].box.left - out[i].box.right < 0.8f * ref &&
                out[i].box.yOverlap(out[j].box) > 0.2f * min(out[i].box.height, out[j].box.height)
        }.minByOrNull { out[it].box.left }
        val used = HashSet<Int>()
        for (f in MathSymbols.FUNCTIONS.sortedByDescending { it.length }) {
            for (start in out.indices) {
                if (start in used) continue
                val idx = ArrayList<Int>(); var cur: Int? = start
                while (cur != null && idx.size < f.length) { idx.add(cur); cur = if (idx.size < f.length) rightOf(cur) else null }
                if (idx.size < f.length || idx.any { it in used }) continue
                // only when the letters are plausible and most of them were already read as letters,
                // so "4x" is never turned into "ln"
                val ok = f.indices.all { k ->
                    val want = f[k].toString()
                    val top = out[idx[k]].confidence
                    out[idx[k]].candidates.take(3).any { (it.label == want || (want == "l" && it.label == "1") || (want == "i" && it.label == "1")) && it.score >= 0.7f * top }
                } && f.indices.count { k -> out[idx[k]].label.firstOrNull()?.isLetter() == true } * 2 > f.length
                if (ok) { f.indices.forEach { k -> out[idx[k]] = out[idx[k]].relabel(f[k].toString()) }; used.addAll(idx) }
            }
        }
        return out
    }
}

/** Reads the 2-D arrangement of recognised glyphs. */
class Layout(private val ref: Float) {

    private sealed class El {
        abstract val box: Box
        class G(val g: Glyph, override val box: Box = g.box) : El() { val label get() = g.label }
        class N(val node: MNode, override val box: Box, val scriptable: Boolean = true, val big: String? = null) : El()
    }

    /** Bounding box of each line returned by the last [parse]. */
    var lastBands: List<Box> = emptyList()
        private set

    fun parse(glyphs: List<Glyph>): List<MNode> {
        if (glyphs.isEmpty()) return emptyList()
        val els = structure(glyphs.map { El.G(it) })
        val ls = lines(els).filter { it.isNotEmpty() }
        lastBands = ls.map { l -> Box.union(l.map { it.box }) }
        return ls.map { baseline(it) }
    }

    // ---- structures: fractions, roots, big operators, matrices -------------

    private fun structure(input: List<El>): List<El> {
        var els = input
        els = matrices(els)
        els = fractions(els)
        els = roots(els)
        els = bigOps(els)
        return els
    }

    private fun isBar(e: El) = e is El.G && e.label in setOf("−", "-") && e.box.width >= 1.0f * ref

    private fun fractions(input: List<El>): List<El> {
        var els = input
        while (true) {
            val bars = els.filter { isBar(it) }.sortedByDescending { it.box.width }
            var done = true
            for (bar in bars) {
                val b = bar.box
                val span = { e: El -> e !== bar && e.box.cx >= b.left - 0.15f * ref && e.box.cx <= b.right + 0.15f * ref }
                val above = chain(els.filter { span(it) && it.box.bottom <= b.cy + 0.2f * ref }, b, up = true)
                val below = chain(els.filter { span(it) && it.box.top >= b.cy - 0.2f * ref }, b, up = false)
                if (above.isEmpty() || below.isEmpty()) continue
                // a minus sign between two terms is not a fraction: the "numerator" must sit over the bar
                val num = row(structure(above)); val den = row(structure(below))
                val box = Box.union(above.map { it.box } + below.map { it.box } + b)
                els = els.filter { it !== bar && it !in above && it !in below } + El.N(MNode.Frac(num, den), box)
                done = false
                break
            }
            if (done) return els
        }
    }

    /** Elements stacked next to the bar, stopping at a large vertical gap. */
    private fun chain(cands: List<El>, bar: Box, up: Boolean): List<El> {
        val sorted = if (up) cands.sortedByDescending { it.box.bottom } else cands.sortedBy { it.box.top }
        val out = ArrayList<El>()
        var edge = bar.cy
        for (e in sorted) {
            val gap = if (up) edge - e.box.bottom else e.box.top - edge
            if (gap > 1.1f * ref && out.isNotEmpty()) break
            if (gap > 1.6f * ref) break
            out.add(e)
            edge = if (up) min(edge, e.box.top) else max(edge, e.box.bottom)
        }
        // pull in neighbours on the same rows (e.g. a superscript in the numerator)
        return out
    }

    private fun roots(input: List<El>): List<El> {
        var els = input
        while (true) {
            val r = els.firstOrNull { it is El.G && it.label == "√" && els.any { o -> o !== it && inside(o.box, it.box) } } ?: return els
            val b = r.box
            val arg = els.filter { it !== r && inside(it.box, b) }
            // the index of an n-th root sits in the crook of the sign, above its small hook
            val idx = els.filter { it !== r && it !in arg && it.box.right > b.left - 0.1f * ref && it.box.right < b.left + 0.45f * b.width &&
                it.box.bottom < b.top + 0.55f * b.height && it.box.top < b.top + 0.3f * b.height && it.box.height < 0.7f * b.height }
            val node = MNode.Root(row(structure(arg)), if (idx.isNotEmpty()) row(structure(idx)) else null)
            els = els.filter { it !== r && it !in arg && it !in idx } + El.N(node, Box.union(listOf(b) + arg.map { it.box } + idx.map { it.box }))
        }
    }

    private fun inside(e: Box, r: Box) = e.cx > r.left + 0.22f * r.width && e.cx < r.right + 0.2f * ref && e.cy > r.top - 0.1f * ref && e.cy < r.bottom + 0.15f * ref

    private fun bigOps(input: List<El>): List<El> {
        var els = input
        for (op in els.filter { it is El.G && it.label in setOf("Σ", "∫", "∏") }) {
            val b = op.box
            // limits are often written a little to the left of the sign's foot or right of its head
            val near = { e: El -> e !== op && e.box.cx > b.left - 0.9f * b.width - 0.5f * ref && e.box.cx < b.right + 0.9f * b.width + 0.3f * ref }
            val upper = els.filter { near(it) && it.box.cy < b.top + 0.12f * b.height && b.top - it.box.bottom < 1.2f * ref }
            val lower = els.filter { near(it) && it.box.cy > b.bottom - 0.12f * b.height && it.box.top - b.bottom < 1.2f * ref }
            if (upper.isEmpty() && lower.isEmpty()) continue
            val sym = (op as El.G).label
            val node = MNode.Big(sym, lower.takeIf { it.isNotEmpty() }?.let { row(structure(it)) }, upper.takeIf { it.isNotEmpty() }?.let { row(structure(it)) })
            els = els.filter { it !== op && it !in upper && it !in lower } +
                El.N(node, Box(b.left, b.top, b.right, b.bottom), scriptable = false, big = sym)
        }
        // "lim" with x→a underneath
        val letters = els.filterIsInstance<El.G>().sortedBy { it.box.left }
        for (i in 0..letters.size - 3) {
            val l = letters[i]; val ii = letters[i + 1]; val m = letters[i + 2]
            if (l.label in setOf("l", "1") && ii.label == "i" && m.label == "m" && ii.box.left - l.box.right < 0.8f * ref && m.box.left - ii.box.right < 0.8f * ref) {
                val b = l.box.union(ii.box).union(m.box)
                val below = els.filter { it !== l && it !== ii && it !== m && it.box.top >= b.bottom - 0.1f * ref && it.box.top - b.bottom < 1.2f * ref &&
                    it.box.cx > b.left - 0.6f * ref && it.box.cx < b.right + 0.8f * ref }
                if (below.isNotEmpty()) {
                    els = els.filter { it !== l && it !== ii && it !== m && it !in below } +
                        El.N(MNode.Big("lim", row(structure(below)), null), b, scriptable = false, big = "lim")
                }
                break
            }
        }
        return els
    }

    private fun isTallOpen(e: El) = e is El.G && e.label in setOf("(", "[", "|", "1", "{") && e.box.height > 2.0f * ref
    private fun isTallClose(e: El) = e is El.G && e.label in setOf(")", "]", "|", "1", "}") && e.box.height > 2.0f * ref

    private fun matrices(input: List<El>): List<El> {
        var els = input
        val opens = els.filter { isTallOpen(it) }.sortedBy { it.box.left }
        for (o in opens) {
            if (o !in els) continue
            val c = els.filter { it !== o && isTallClose(it) && it.box.left > o.box.right && it.box.yOverlap(o.box) > 0.6f * min(it.box.height, o.box.height) }
                .minByOrNull { it.box.left } ?: continue
            val inner = els.filter { it !== o && it !== c && it.box.cx > o.box.right && it.box.cx < c.box.left && it.box.cy > o.box.top && it.box.cy < o.box.bottom }
                // commas between entries ([2, 3; 4, 5]) only separate; drop them
                .filter { !(it is El.G && max(it.box.width, it.box.height) < 0.45f * ref && it.label in setOf(",", ".", "1", "/", "(", ")", "l", "|", "'", "−")) }
            if (inner.isEmpty()) continue
            val rows = clusterRows(inner)
            if (rows.size < 2) continue
            val cols = columnBoundaries(inner)
            val cells = rows.map { r -> List(cols.size + 1) { k ->
                val lo = if (k == 0) Float.NEGATIVE_INFINITY else cols[k - 1]
                val hi = if (k == cols.size) Float.POSITIVE_INFINITY else cols[k]
                row(structure(r.filter { it.box.cx in lo..hi }))
            } }
            // the classifier often reads a tall bracket as "1"; look further down its candidate list
            val labels = ((o as El.G).g.candidates + (c as El.G).g.candidates).take(10).map { it.label }
            val delim = when {
                labels.any { it == "[" || it == "]" } -> '['
                labels.any { it == "(" || it == ")" } -> '('
                else -> '|'
            }
            els = els.filter { it !== o && it !== c && it !in inner } + El.N(MNode.Matrix(cells, delim), o.box.union(c.box))
        }
        return els
    }

    private fun clusterRows(els: List<El>): List<List<El>> {
        val sorted = els.sortedBy { it.box.cy }
        val rows = ArrayList<MutableList<El>>()
        var bottom = Float.NEGATIVE_INFINITY
        for (e in sorted) {
            if (rows.isEmpty() || e.box.top > bottom - 0.15f * ref) { rows.add(mutableListOf(e)); bottom = e.box.bottom }
            else { rows.last().add(e); bottom = max(bottom, e.box.bottom) }
        }
        return rows
    }

    /** x positions of the gaps that separate matrix columns in every row. */
    private fun columnBoundaries(els: List<El>): List<Float> {
        val spans = els.map { it.box.left to it.box.right }.sortedBy { it.first }
        val out = ArrayList<Float>()
        var right = spans.first().second
        for ((l, r) in spans.drop(1)) {
            if (l - right > 0.42f * ref) out.add((l + right) / 2)
            right = max(right, r)
        }
        return out
    }

    // ---- lines and baselines -----------------------------------------------

    private fun lines(els: List<El>): List<List<El>> {
        val sorted = els.sortedBy { it.box.top }
        val bands = ArrayList<Pair<Box, MutableList<El>>>()
        for (e in sorted) {
            val hit = bands.indexOfFirst { (b, members) ->
                b.yOverlap(e.box) > 0.25f * min(b.height, e.box.height).coerceAtLeast(1f) ||
                    // a small mark just above or below a symbol (prime, high exponent) belongs to its line
                    (min(e.box.height, b.height) < 0.6f * max(e.box.height, b.height) && max(b.top - e.box.bottom, e.box.top - b.bottom) < 0.35f * ref &&
                        members.any { m -> e.box.left - m.box.right < 0.6f * ref && m.box.left - e.box.right < 0.6f * ref })
            }
            if (hit >= 0) { val (b, l) = bands[hit]; l.add(e); bands[hit] = b.union(e.box) to l }
            else bands.add(e.box to mutableListOf(e))
        }
        return bands.sortedBy { it.first.top }.map { it.second }
    }

    private fun row(els: List<El>): MNode = baseline(els).let { if (it.items.size == 1) it.items[0] else it }

    private class Core(val top: Float, val bottom: Float) { val h get() = bottom - top }

    private fun core(e: El): Core {
        val b = e.box
        if (e !is El.G) return Core(b.top, b.bottom)
        return when (Templates.shape(e.label)) {
            Templates.Shape.DESCENDER -> Core(b.top, b.top + 0.62f * b.height)
            Templates.Shape.CENTRAL -> Core(b.top, b.bottom)
            else -> Core(b.top, b.bottom)
        }
    }

    private fun canTakeScripts(e: El): Boolean = when (e) {
        is El.N -> e.scriptable || e.big == "∫" || e.big == "Σ"
        is El.G -> { val l = e.label; l[0].isLetterOrDigit() || l in setOf(")", "]", "}", "π", "θ", "α", "β", "λ", "μ", "σ", "∫", "Σ", "!", "|") }
    }

    private fun baseline(input: List<El>): MNode.Row {
        val els = bars(input).sortedBy { it.box.left }
        val items = ArrayList<MNode>()
        var i = 0
        var base: El? = null
        var baseNodeIndex = -1
        while (i < els.size) {
            val e = els[i]
            val b = base
            if (b != null && canTakeScripts(b) && e.box.height < 1.05f * max(core(b).h, 0.5f * ref)) {
                val c = core(b)
                val tallBase = b is El.G && b.label in setOf("∫", "Σ", "∏") || b is El.N && b.big != null
                fun small(x: El) = !(x is El.G && Templates.shape(x.label) == Templates.Shape.OPERATOR) || x.box.height < 0.6f * c.h
                fun isSup(x: El) = small(x) && if (tallBase) x.box.cy < c.top + 0.35f * c.h && x.box.height < 0.55f * c.h
                    else x.box.cy < c.top + 0.22f * c.h && x.box.bottom < c.top + 0.6f * c.h
                fun isSub(x: El) = small(x) && if (tallBase) x.box.cy > c.top + 0.65f * c.h && x.box.height < 0.55f * c.h
                    else x.box.cy > c.bottom - 0.1f * c.h && x.box.top > c.top + 0.45f * c.h
                val sup = isSup(e)
                val sub = isSub(e)
                if (sup || sub) {
                    val group = ArrayList<El>()
                    var j = i
                    while (j < els.size) {
                        val x = els[j]
                        val near = group.isEmpty() || x.box.left - group.maxOf { it.box.right } < 0.8f * ref
                        val op = x is El.G && Templates.shape(x.label) == Templates.Shape.OPERATOR
                        // an operator continues a superscript only while it stays small (x^{n+1}, not x² + 3)
                        if (op && group.isNotEmpty() && x.box.height > 0.45f * c.h) break
                        if (near && ((sup && isSup(x)) || (sub && isSub(x)))) { group.add(x); j++ } else break
                    }
                    val scriptNode = if (sup && isPrime(group, c)) MNode.op("′") else row(structure(preferDigits(group)))
                    val prev = items[baseNodeIndex]
                    items[baseNodeIndex] = attach(prev, scriptNode, sup)
                    i = j
                    continue
                }
            }
            val node = toNode(e, els.getOrNull(i - 1), els.getOrNull(i + 1), items.lastOrNull())
            items.add(node)
            baseNodeIndex = items.size - 1
            base = e
            i++
        }
        return MNode.Row(mergeFunctionNames(items))
    }

    /** A short slanted tick at the top right: a prime (A′ = transpose, f′). */
    private fun isPrime(group: List<El>, c: Core): Boolean {
        val g = group.singleOrNull() as? El.G ?: return false
        if (g.g.strokes.size != 1 || g.box.height > 0.55f * c.h) return false
        val s = g.g.strokes[0]
        val dx = s.last().x - s.first().x; val dy = s.last().y - s.first().y
        val slant = Math.toDegrees(atan2(abs(dx).toDouble(), abs(dy).toDouble()))
        val straightTick = Geo.straightness(Geo.simplify(s, 0.15f * max(g.box.width, g.box.height))) > 0.85f
        return straightTick && slant in 10.0..65.0
    }

    /** In exponents, a symbol that might be a digit usually is (x², not xᵛ). */
    private fun preferDigits(group: List<El>): List<El> = group.map { e ->
        if (e !is El.G) return@map e
        val top = e.g.candidates.firstOrNull() ?: return@map e
        if (top.label.length != 1 || !top.label[0].isLetter() || top.label in setOf("n", "x", "k", "t", "i", "m", "a", "b", "c", "e", "T", "y")) return@map e
        val digit = e.g.candidates.firstOrNull { it.label.length == 1 && it.label[0].isDigit() && it.score >= 0.55f * top.score } ?: return@map e
        El.G(e.g.relabel(digit.label))
    }

    /** Two tall thin uprights around something are absolute-value / determinant bars, not ones. */
    private fun bars(els: List<El>): List<El> {
        val tall = els.filter { it is El.G && it.label in setOf("1", "l", "|", "[", "]", "(", ")") && it.box.height > 0.9f * ref && it.box.width < 0.3f * it.box.height }
            .sortedBy { it.box.left }
        if (tall.size < 2) return els
        val pairs = HashSet<El>()
        var i = 0
        while (i + 1 < tall.size) {
            val a = tall[i]; val b = tall[i + 1]
            val inner = els.filter { it !== a && it !== b && it.box.cx > a.box.right && it.box.cx < b.box.left }
            val between = inner.isNotEmpty() && min(a.box.height, b.box.height) > 1.1f * inner.maxOf { it.box.height } &&
                inner.all { it.box.cy > a.box.top && it.box.cy < a.box.bottom }
            val same = (a as El.G).label in setOf("1", "l", "|") && (b as El.G).label in setOf("1", "l", "|")
            if (between && same && a.box.yOverlap(b.box) > 0.5f * min(a.box.height, b.box.height)) { pairs += a; pairs += b; i += 2 } else i++
        }
        return els.map { if (it in pairs) El.G((it as El.G).g.relabel("|")) else it }
    }

    private fun attach(base: MNode, script: MNode, sup: Boolean): MNode = when (base) {
        is MNode.Big -> if (sup) base.copy(upper = script) else base.copy(lower = script)
        is MNode.Scripts -> if (sup && base.sup == null) base.copy(sup = script) else if (!sup && base.sub == null) base.copy(sub = script) else MNode.Scripts(base, if (sup) null else script, if (sup) script else null)
        else -> MNode.Scripts(base, if (sup) null else script, if (sup) script else null)
    }

    /** A digit on the same line, whatever its size: "3 x 6" between digits means times. */
    private fun isNumNear(x: El?, e: El) = x is El.G && x.label.length == 1 && x.label[0].isDigit() && abs(x.box.cy - e.box.cy) < 0.8f * ref &&
        x.box.height > 0.6f * ref

    /** Something that can sit either side of a multiplication sign: a digit, or a bracket facing the sign. */
    private fun isOperand(x: El?, e: El, left: Boolean): Boolean {
        if (x is El.N) return x.big == null && abs(x.box.cy - e.box.cy) < 0.8f * ref
        if (x !is El.G) return false
        val l = x.label
        val capital = l.length == 1 && l[0].isUpperCase() && abs(x.box.cy - e.box.cy) < 0.8f * ref
        return isNumNear(x, e) || capital || (left && l == ")") || (!left && l == "(")
    }

    private fun toNode(e: El, prev: El?, next: El?, prevNode: MNode?): MNode {
        if (e is El.N) return e.node
        val l = (e as El.G).label
        val isNum = { x: El? -> x is El.G && x.label.length == 1 && x.label[0].isDigit() &&
            abs(x.box.cy - e.box.cy) < 0.35f * ref && x.box.height > 0.7f * e.box.height }
        return when {
            l.length == 1 && l[0].isDigit() -> MNode.num(l)
            l == "." -> if (isNum(prev) && isNum(next) && e.box.cy > (prev!!.box.top + 0.6f * prev.box.height)) MNode.op(".") else MNode.op("·")
            (l == "x" || l == "×") && isOperand(prev, e, true) && isOperand(next, e, false) -> MNode.op("×")
            l == "×" -> MNode.id("x")
            l == "∫" || l == "Σ" || l == "∏" -> MNode.Big(l, null, null)
            l in setOf("(", "[", "{") -> MNode.Tok(l, MNode.Kind.OPEN)
            l in setOf(")", "]", "}") -> MNode.Tok(l, MNode.Kind.CLOSE)
            l == "−" || l == "-" -> MNode.op("−")
            l == "∞" -> MNode.op("∞")
            l == "|" -> MNode.op("|")
            l[0].isLetter() -> MNode.id(l)
            else -> MNode.op(l)
        }
    }
}
