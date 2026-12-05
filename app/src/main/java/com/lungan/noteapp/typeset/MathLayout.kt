package com.lungan.noteapp.typeset

import com.lungan.noteapp.math.MNode
import kotlin.math.*

/** Font measurements supplied by the platform (Android Paint) or by tests. */
interface Measurer {
    fun width(text: String, size: Float): Float
    /** Height of capital letters and digits above the baseline, for [size]. */
    fun capHeight(size: Float): Float = 0.7f * size
}

/** A drawing instruction, relative to the box origin (x = 0 at the left, y = 0 on the baseline, y grows down). */
sealed class Op {
    data class Text(val text: String, val x: Float, val y: Float, val size: Float, val role: Role) : Op()
    /** Hand-drawn stroke (fraction bars, radicals, brackets, integral signs). */
    data class Stroke(val points: List<Float>, val width: Float) : Op()
    enum class Role { NUMBER, IDENT, FUNC, OP, TEXT }
}

/** A laid-out box: width, height above the baseline (ascent) and below it (descent). */
data class Laid(val width: Float, val ascent: Float, val descent: Float, val ops: List<Op>) {
    val height get() = ascent + descent
    fun shifted(dx: Float, dy: Float) = ops.map { it.shift(dx, dy) }

    companion object { val EMPTY = Laid(0f, 0f, 0f, emptyList()) }
}

fun Op.shift(dx: Float, dy: Float): Op = when (this) {
    is Op.Text -> copy(x = x + dx, y = y + dy)
    is Op.Stroke -> copy(points = points.mapIndexed { i, v -> if (i % 2 == 0) v + dx else v + dy })
}

/**
 * A small TeX-like layout engine. Text uses the chosen handwriting typeface;
 * bars, roots, brackets and big operators are drawn as pen strokes so that the
 * result looks hand-written but perfectly aligned.
 */
class MathLayout(private val m: Measurer) {

    fun layout(n: MNode, size: Float): Laid = node(n, size)

    fun layoutLines(lines: List<MNode>, size: Float, lineGap: Float = 0.5f): Laid {
        if (lines.isEmpty()) return Laid.EMPTY
        val laid = lines.map { node(it, size) }
        val ops = ArrayList<Op>()
        var y = 0f
        var width = 0f
        for ((i, l) in laid.withIndex()) {
            if (i > 0) y += laid[i - 1].descent + lineGap * size + l.ascent
            ops += l.shifted(0f, y)
            width = max(width, l.width)
        }
        return Laid(width, laid[0].ascent, y + laid.last().descent, ops)
    }

    private fun axis(size: Float) = 0.3f * size
    private fun pen(size: Float) = max(1.2f, 0.055f * size)

    private fun node(n: MNode, size: Float): Laid = when (n) {
        is MNode.Row -> row(n.items, size)
        is MNode.Tok -> tok(n, size)
        is MNode.Frac -> frac(n, size)
        is MNode.Scripts -> scripts(n, size)
        is MNode.Root -> root(n, size)
        is MNode.Big -> big(n, size, null)
        is MNode.Matrix -> matrix(n, size)
    }

    private fun text(s: String, size: Float, role: Op.Role): Laid {
        val w = m.width(s, size)
        val asc = if (s.all { it in "acemnorsuvwxz+−-=×·<>≤≥±→∞αεπσω" }) 0.5f * size else m.capHeight(size)
        val desc = if (s.any { it in "gjpqyβμ(),[]{}|" }) 0.22f * size else 0.02f * size
        return Laid(w, asc, desc, listOf(Op.Text(s, 0f, 0f, size, role)))
    }

    private fun tok(t: MNode.Tok, size: Float): Laid = when (t.kind) {
        MNode.Kind.NUMBER -> text(t.text, size, Op.Role.NUMBER)
        MNode.Kind.IDENT -> text(t.text, size, Op.Role.IDENT)
        MNode.Kind.FUNC -> text(t.text, size, Op.Role.FUNC)
        MNode.Kind.TEXT -> text(t.text, size * 0.9f, Op.Role.TEXT)
        MNode.Kind.OPEN, MNode.Kind.CLOSE -> bracket(t.text, max(m.capHeight(size), 0.5f * size) + 0.1f * size, 0.18f * size, size)
        MNode.Kind.OP -> {
            val s = when (t.text) { "-" -> "−"; "*" -> "·"; else -> t.text }
            if (s == "−") {
                // draw the minus as a stroke: many handwriting fonts lack U+2212
                val w = 0.55f * size; val y = -axis(size)
                Laid(w, axis(size) + pen(size), 0f, listOf(Op.Stroke(listOf(0.04f * size, y, w - 0.04f * size, y), pen(size))))
            } else text(s, size, Op.Role.OP)
        }
    }

    /** Space around binary operators and relations, as TeX does. */
    private fun spaceAround(n: MNode, prev: MNode?): Float {
        if (n !is MNode.Tok || n.kind != MNode.Kind.OP) return 0f
        val unary = prev == null || (prev is MNode.Tok && (prev.kind == MNode.Kind.OP || prev.kind == MNode.Kind.OPEN) && prev.text != "!")
        return when (n.text) {
            "=", "<", ">", "≤", "≥", "≠", "≈", "→", "∈" -> 0.28f
            "+", "−", "-", "±", "×", "÷", "·" -> if (unary) 0f else 0.22f
            "," -> 0.0f
            else -> 0.05f
        }
    }

    private fun row(items: List<MNode>, size: Float): Laid {
        if (items.isEmpty()) return Laid(0f, 0.5f * size, 0f, emptyList())
        // lay out everything once, then grow brackets to the height of what they enclose
        val laid = items.mapIndexed { i, it -> if (it is MNode.Big) big(it, size, items.getOrNull(i + 1)?.let { nx -> node(nx, size) }) else node(it, size) }.toMutableList()
        val stack = ArrayList<Int>()
        for ((i, it) in items.withIndex()) {
            if (it is MNode.Tok && it.kind == MNode.Kind.OPEN) stack.add(i)
            if (it is MNode.Tok && it.kind == MNode.Kind.CLOSE && stack.isNotEmpty()) {
                val o = stack.removeAt(stack.size - 1)
                var asc = 0f; var desc = 0f
                for (k in o + 1 until i) { asc = max(asc, laid[k].ascent); desc = max(desc, laid[k].descent) }
                if (asc + desc > 0) {
                    laid[o] = bracket((items[o] as MNode.Tok).text, asc + 0.08f * size, desc + 0.08f * size, size)
                    laid[i] = bracket(it.text, asc + 0.08f * size, desc + 0.08f * size, size)
                }
            }
        }
        val ops = ArrayList<Op>()
        var x = 0f; var asc = 0f; var desc = 0f
        for ((i, l) in laid.withIndex()) {
            val n = items[i]; val prev = items.getOrNull(i - 1)
            val sp = spaceAround(n, prev) * size
            x += sp
            // a little room after function names and before a following letter
            if (prev is MNode.Tok && prev.kind == MNode.Kind.FUNC) x += 0.12f * size
            if (prev is MNode.Scripts && prev.base is MNode.Tok && (prev.base as MNode.Tok).kind == MNode.Kind.FUNC) x += 0.12f * size
            ops += l.shifted(x, 0f)
            x += l.width + sp + 0.03f * size
            asc = max(asc, l.ascent); desc = max(desc, l.descent)
        }
        return Laid(x, asc, desc, ops)
    }

    private fun smaller(size: Float, f: Float) = max(size * f, 9f)

    private fun frac(f: MNode.Frac, size: Float): Laid {
        val s = smaller(size, 0.82f)
        val num = node(f.num, s); val den = node(f.den, s)
        val w = max(num.width, den.width) + 0.3f * size
        val ax = axis(size); val gap = 0.14f * size; val p = pen(size)
        val ops = ArrayList<Op>()
        ops += num.shifted((w - num.width) / 2, -ax - gap - num.descent)
        ops += den.shifted((w - den.width) / 2, -ax + gap + den.ascent)
        ops += Op.Stroke(listOf(0.05f * size, -ax, w - 0.05f * size, -ax), p)
        return Laid(w, ax + gap + num.height, max(0f, -ax + gap + den.height), ops)
    }

    private fun scripts(sc: MNode.Scripts, size: Float): Laid {
        if (sc.base is MNode.Big) return big((sc.base as MNode.Big).copy(lower = sc.sub ?: (sc.base as MNode.Big).lower, upper = sc.sup ?: (sc.base as MNode.Big).upper), size, null)
        val base = node(sc.base, size)
        val s = smaller(size, 0.62f)
        val ops = ArrayList<Op>(base.ops)
        var w = base.width; var asc = base.ascent; var desc = base.descent
        val x0 = base.width + 0.04f * size
        var sw = 0f
        sc.sup?.let {
            val l = node(it, s)
            val rise = max(0.42f * size, base.ascent - 0.45f * l.ascent)
            ops += l.shifted(x0, -rise)
            asc = max(asc, rise + l.ascent); sw = max(sw, l.width)
        }
        sc.sub?.let {
            val l = node(it, s)
            val drop = max(0.22f * size, base.descent + 0.1f * size)
            ops += l.shifted(x0, drop)
            desc = max(desc, drop + l.descent); sw = max(sw, l.width)
        }
        w = x0 + sw
        return Laid(w, asc, desc, ops)
    }

    private fun root(r: MNode.Root, size: Float): Laid {
        val arg = node(r.arg, size)
        val p = pen(size)
        val gap = 0.12f * size
        val top = arg.ascent + gap + p
        val bottom = arg.descent
        val hook = 0.55f * size
        val ops = ArrayList<Op>()
        var x0 = 0f
        var asc = top + p
        r.index?.let {
            val idx = node(it, smaller(size, 0.55f))
            val lift = 0.25f * size + idx.descent
            ops += idx.shifted(0f, -lift)
            x0 = max(0f, idx.width - 0.25f * hook)
            asc = max(asc, lift + idx.ascent)
        }
        // √ as one pen stroke: small tick, down to the bottom, up to the top bar, along the bar
        val yMid = -0.25f * size
        ops += Op.Stroke(listOf(
            x0, yMid + 0.05f * size,
            x0 + 0.15f * hook, yMid - 0.05f * size,
            x0 + 0.45f * hook, bottom,
            x0 + hook, -top,
            x0 + hook + arg.width + 0.12f * size, -top
        ), p)
        ops += arg.shifted(x0 + hook + 0.06f * size, 0f)
        return Laid(x0 + hook + arg.width + 0.18f * size, asc, max(bottom, 0f) + p, ops)
    }

    private fun big(b: MNode.Big, size: Float, body: Laid?): Laid {
        val p = pen(size)
        val ops = ArrayList<Op>()
        val bodyAsc = max(body?.ascent ?: 0f, 0.7f * size)
        val bodyDesc = max(body?.descent ?: 0f, 0.2f * size)
        val ls = smaller(size, 0.62f)
        val lower = b.lower?.let { node(it, ls) }
        val upper = b.upper?.let { node(it, ls) }
        return when (b.op) {
            "∫" -> {
                val h = max(1.9f * size, bodyAsc + bodyDesc + 0.4f * size)
                val ax = axis(size)
                val topY = -ax - h / 2; val botY = -ax + h / 2
                val w = 0.5f * size
                ops += Op.Stroke(curve(listOf(
                    w * 0.95f, topY + 0.08f * h, w * 0.75f, topY - 0.02f * h, w * 0.55f, topY + 0.02f * h, w * 0.5f, topY + 0.2f * h,
                    w * 0.45f, botY - 0.2f * h, w * 0.4f, botY - 0.02f * h, w * 0.2f, botY + 0.02f * h, w * 0.02f, botY - 0.08f * h)), p * 1.1f)
                var width = w
                var asc = -topY; var desc = botY
                upper?.let { ops += it.shifted(w * 0.85f, topY + it.ascent * 0.9f); width = max(width, w * 0.85f + it.width); asc = max(asc, -topY + 0.1f * it.ascent) }
                lower?.let { ops += it.shifted(w * 0.35f, botY + it.ascent * 0.3f); width = max(width, w * 0.35f + it.width); desc = max(desc, botY + it.ascent * 0.3f + it.descent) }
                Laid(width + 0.12f * size, asc, desc, ops)
            }
            "lim" -> {
                val t = text("lim", size, Op.Role.FUNC)
                val w = max(t.width, lower?.width ?: 0f)
                ops += t.shifted((w - t.width) / 2, 0f)
                var desc = t.descent
                lower?.let { ops += it.shifted((w - it.width) / 2, 0.25f * size + it.ascent); desc = 0.25f * size + it.height }
                Laid(w + 0.1f * size, t.ascent, desc, ops)
            }
            else -> {
                // Σ or ∏ drawn as strokes, limits above and below
                val h = 1.3f * size; val sw = 0.95f * size
                val ax = axis(size)
                val topY = -ax - h / 2; val botY = -ax + h / 2
                val w = max(sw, max(lower?.width ?: 0f, upper?.width ?: 0f))
                val x0 = (w - sw) / 2
                if (b.op == "∏" || b.op == "Π") {
                    ops += Op.Stroke(listOf(x0, topY, x0 + sw, topY), p)
                    ops += Op.Stroke(listOf(x0 + 0.2f * sw, topY, x0 + 0.2f * sw, botY), p)
                    ops += Op.Stroke(listOf(x0 + 0.8f * sw, topY, x0 + 0.8f * sw, botY), p)
                } else {
                    ops += Op.Stroke(listOf(x0 + sw, topY + 0.12f * h, x0 + sw * 0.95f, topY, x0, topY, x0 + 0.55f * sw, -ax, x0, botY, x0 + sw * 0.95f, botY, x0 + sw, botY - 0.12f * h), p)
                }
                var asc = -topY; var desc = botY
                upper?.let { ops += it.shifted((w - it.width) / 2, topY - 0.12f * size - it.descent); asc = -topY + 0.12f * size + it.height }
                lower?.let { ops += it.shifted((w - it.width) / 2, botY + 0.12f * size + it.ascent); desc = botY + 0.12f * size + it.height }
                Laid(w + 0.15f * size, asc, desc, ops)
            }
        }
    }

    /** Catmull–Rom through the given points, flattened to a polyline. */
    private fun curve(p: List<Float>): List<Float> {
        val n = p.size / 2
        val out = ArrayList<Float>()
        for (i in 0 until n - 1) {
            val p0 = max(i - 1, 0); val p1 = i; val p2 = i + 1; val p3 = min(i + 2, n - 1)
            for (k in 0 until 8) {
                val t = k / 8f; val t2 = t * t; val t3 = t2 * t
                fun c(a: Float, b: Float, c: Float, d: Float) = 0.5f * (2 * b + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3)
                out += c(p[2 * p0], p[2 * p1], p[2 * p2], p[2 * p3]); out += c(p[2 * p0 + 1], p[2 * p1 + 1], p[2 * p2 + 1], p[2 * p3 + 1])
            }
        }
        out += p[p.size - 2]; out += p[p.size - 1]
        return out
    }

    /** Round, square or curly bracket, or a bar, spanning [asc] above and [desc] below the baseline. */
    private fun bracket(kind: String, asc: Float, desc: Float, size: Float): Laid {
        val p = pen(size)
        val h = asc + desc
        val w = min(0.38f * size, 0.12f * size + 0.1f * h)
        val top = -asc; val bot = desc
        val left = kind in setOf("(", "[", "{")
        val pts: List<Float> = when (kind) {
            "(", ")" -> {
                val xEdge = if (left) w * 0.9f else w * 0.1f; val xMid = if (left) w * 0.12f else w * 0.88f
                curve(listOf(xEdge, top, xMid, top + 0.35f * h, xMid, bot - 0.35f * h, xEdge, bot))
            }
            "[", "]" -> {
                val xEdge = if (left) w * 0.9f else w * 0.1f; val xStem = if (left) w * 0.2f else w * 0.8f
                listOf(xEdge, top, xStem, top, xStem, bot, xEdge, bot)
            }
            "{", "}" -> {
                val xEdge = if (left) w * 0.9f else w * 0.1f; val xStem = if (left) w * 0.5f else w * 0.5f; val xTip = if (left) w * 0.05f else w * 0.95f
                val mid = (top + bot) / 2
                curve(listOf(xEdge, top, xStem, top + 0.1f * h, xStem, mid - 0.1f * h, xTip, mid, xStem, mid + 0.1f * h, xStem, bot - 0.1f * h, xEdge, bot))
            }
            else -> listOf(w / 2, top, w / 2, bot)
        }
        return Laid(w, asc, desc, listOf(Op.Stroke(pts, p)))
    }

    private fun matrix(mt: MNode.Matrix, size: Float): Laid {
        val cells = mt.rows.map { r -> r.map { node(it, size) } }
        val cols = cells.maxOf { it.size }
        val colW = (0 until cols).map { c -> cells.maxOf { r -> r.getOrNull(c)?.width ?: 0f } }
        val rowAsc = cells.map { r -> r.maxOf { max(it.ascent, 0.6f * size) } }
        val rowDesc = cells.map { r -> r.maxOf { max(it.descent, 0.15f * size) } }
        val colGap = 0.8f * size; val rowGap = 0.35f * size
        val totalH = rowAsc.sum() + rowDesc.sum() + rowGap * (cells.size - 1)
        val ax = axis(size)
        val top = -ax - totalH / 2
        val inner = ArrayList<Op>()
        var y = top
        val bw = 0.35f * size
        for ((ri, r) in cells.withIndex()) {
            y += rowAsc[ri]
            var x = bw + 0.15f * size
            for (c in 0 until cols) {
                val cell = r.getOrNull(c)
                if (cell != null) inner += cell.shifted(x + (colW[c] - cell.width) / 2, y)
                x += colW[c] + colGap
            }
            y += rowDesc[ri] + rowGap
        }
        val contentW = colW.sum() + colGap * (cols - 1)
        val asc = -top + 0.1f * size; val desc = top + totalH + 0.1f * size
        val (o, c) = when (mt.delim) { '(' -> "(" to ")"; '|' -> "|" to "|"; else -> "[" to "]" }
        val lb = bracket(o, asc, desc, size); val rb = bracket(c, asc, desc, size)
        val ops = ArrayList<Op>()
        ops += lb.ops
        ops += inner.map { it.shift(lb.width - bw, 0f) }
        val rx = lb.width + 0.15f * size + contentW + 0.15f * size
        ops += rb.shifted(rx, 0f)
        return Laid(rx + rb.width, asc, desc, ops)
    }
}
