package com.lungan.noteapp.math

import kotlin.math.*

/**
 * Algebraic simplification: flattening, constant folding, collecting like terms
 * and combining powers. [expand] additionally distributes products over sums.
 */
object Simplify {

    fun simplify(e: Expr): Expr = when (e) {
        is Expr.Num, is Expr.Sym -> e
        is Expr.Add -> simplifyAdd(e.terms.map { simplify(it) })
        is Expr.Mul -> simplifyMul(e.factors.map { simplify(it) })
        is Expr.Pow -> simplifyPow(simplify(e.base), simplify(e.exp))
        is Expr.Call -> simplifyCall(e.fn, e.args.map { simplify(it) })
        is Expr.Mat -> Expr.Mat(e.rows.map { r -> r.map { simplify(it) } })
        is Expr.Deriv -> simplify(Calculus.derivative(e.body, e.v, e.order))
        is Expr.Integral -> e.copy(body = simplify(e.body), lo = e.lo?.let { simplify(it) }, hi = e.hi?.let { simplify(it) })
        is Expr.Series -> e.copy(body = simplify(e.body))
        is Expr.Limit -> e.copy(body = simplify(e.body))
    }

    fun expand(e: Expr): Expr = simplify(expandOnce(simplify(e)))

    private fun expandOnce(e: Expr): Expr = when (e) {
        is Expr.Add -> Expr.Add(e.terms.map { expandOnce(it) })
        is Expr.Mul -> {
            val fs = e.factors.map { expandOnce(it) }
            var acc: List<Expr> = listOf(Expr.ONE)
            for (f in fs) {
                val parts = if (f is Expr.Add) f.terms else listOf(f)
                acc = acc.flatMap { a -> parts.map { p -> simplifyMul(listOf(a, p)) } }
            }
            Expr.Add(acc)
        }
        is Expr.Pow -> {
            val b = expandOnce(e.base)
            val n = (e.exp as? Expr.Num)?.v
            if (b is Expr.Add && n != null && n == floor(n) && n in 2.0..12.0) {
                var acc: Expr = b
                repeat(n.toInt() - 1) { acc = expandOnce(Expr.Mul(listOf(acc, b))) }
                acc
            } else Expr.Pow(b, expandOnce(e.exp))
        }
        is Expr.Call -> Expr.Call(e.fn, e.args.map { expandOnce(it) })
        else -> e
    }

    // ---- sums -------------------------------------------------------------

    private fun simplifyAdd(terms: List<Expr>): Expr {
        val flat = ArrayList<Expr>()
        for (t in terms) if (t is Expr.Add) flat.addAll(t.terms) else flat.add(t)
        if (flat.any { it is Expr.Mat }) return addMatrices(flat)
        var constant = 0.0
        val coeffs = LinkedHashMap<String, Pair<Expr, Double>>()
        for (t in flat) {
            if (t is Expr.Num) { constant += t.v; continue }
            val (c, rest) = splitCoeff(t)
            val key = ExprPrinter.print(rest)
            val prev = coeffs[key]
            coeffs[key] = rest to ((prev?.second ?: 0.0) + c)
        }
        val out = ArrayList<Expr>()
        for ((rest, c) in coeffs.values) {
            if (abs(c) < 1e-14) continue
            out.add(if (c == 1.0) rest else simplifyMul(listOf(Expr.Num(c), rest)))
        }
        out.sortWith(TermOrder)
        if (abs(constant) > 0.0 || out.isEmpty()) out.add(Expr.Num(clean(constant)))
        return if (out.size == 1) out[0] else Expr.Add(out)
    }

    private fun addMatrices(items: List<Expr>): Expr {
        val mats = items.filterIsInstance<Expr.Mat>()
        if (mats.size != items.size) return Expr.Add(items)
        val r = mats[0].rows.size; val c = mats[0].rows[0].size
        if (mats.any { it.rows.size != r || it.rows[0].size != c }) throw MathError("Matrix sizes do not match")
        return Expr.Mat(List(r) { i -> List(c) { j -> simplifyAdd(mats.map { it.rows[i][j] }) } })
    }

    /** Splits 3·x²·y into (3, x²·y). */
    fun splitCoeff(t: Expr): Pair<Double, Expr> {
        if (t is Expr.Num) return t.v to Expr.ONE
        if (t is Expr.Mul) {
            var c = 1.0
            val rest = ArrayList<Expr>()
            for (f in t.factors) if (f is Expr.Num) c *= f.v else rest.add(f)
            val r = when (rest.size) { 0 -> Expr.ONE; 1 -> rest[0]; else -> Expr.Mul(rest) }
            return c to r
        }
        return 1.0 to t
    }

    // ---- products ---------------------------------------------------------

    private fun simplifyMul(factors: List<Expr>): Expr {
        val flat = ArrayList<Expr>()
        for (f in factors) if (f is Expr.Mul) flat.addAll(f.factors) else flat.add(f)
        if (flat.any { it is Expr.Mat }) return mulMatrices(flat)
        var c = 1.0
        val powers = LinkedHashMap<String, Pair<Expr, MutableList<Expr>>>()
        for (f in flat) {
            when {
                f is Expr.Num -> c *= f.v
                f is Expr.Pow && f.base is Expr.Num && f.exp is Expr.Num && (f.exp as Expr.Num).v == -1.0 && (f.base as Expr.Num).v != 0.0 ->
                    c /= (f.base as Expr.Num).v
                else -> {
                    val (b, ex) = if (f is Expr.Pow) f.base to f.exp else f to Expr.ONE
                    val key = ExprPrinter.print(b)
                    powers.getOrPut(key) { b to ArrayList() }.second.add(ex)
                }
            }
        }
        if (c == 0.0) return Expr.ZERO
        val out = ArrayList<Expr>()
        for ((b, exps) in powers.values) {
            val ex = simplifyAdd(exps)
            val p = simplifyPow(b, ex)
            if (p is Expr.Num) c *= p.v
            else if (p is Expr.Mul) { for (q in p.factors) if (q is Expr.Num) c *= q.v else out.add(q) }
            else out.add(p)
        }
        out.sortWith(FactorOrder)
        c = clean(c)
        if (out.isEmpty()) return Expr.Num(c)
        if (c != 1.0) out.add(0, Expr.Num(c))
        // distribute a numeric coefficient over a single sum: 2(x+1) stays; -(x+1) → -x-1
        if (out.size == 2 && c == -1.0 && out[1] is Expr.Add) {
            return simplifyAdd((out[1] as Expr.Add).terms.map { simplifyMul(listOf(Expr.MINUS_ONE, it)) })
        }
        return if (out.size == 1) out[0] else Expr.Mul(out)
    }

    private fun mulMatrices(items: List<Expr>): Expr {
        var scalar: Expr = Expr.ONE
        var mat: Expr.Mat? = null
        for (f in items) {
            if (f is Expr.Mat) {
                val m = mat
                mat = if (m == null) f else {
                    if (m.rows[0].size != f.rows.size) throw MathError("Cannot multiply ${m.rows.size}×${m.rows[0].size} by ${f.rows.size}×${f.rows[0].size}")
                    Expr.Mat(List(m.rows.size) { i -> List(f.rows[0].size) { j ->
                        simplifyAdd(List(f.rows.size) { k -> simplifyMul(listOf(m.rows[i][k], f.rows[k][j])) }) } })
                }
            } else scalar = simplifyMul(listOf(scalar, f))
        }
        val m = mat!!
        return if (scalar == Expr.ONE) m else Expr.Mat(m.rows.map { r -> r.map { simplifyMul(listOf(scalar, it)) } })
    }

    // ---- powers -----------------------------------------------------------

    private fun simplifyPow(b: Expr, e: Expr): Expr {
        if (e is Expr.Num) {
            if (e.v == 0.0) return Expr.ONE
            if (e.v == 1.0) return b
        }
        if (b is Expr.Num) {
            if (b.v == 1.0) return Expr.ONE
            if (b.v == 0.0 && e is Expr.Num && e.v > 0) return Expr.ZERO
            if (e is Expr.Num) {
                val r = b.v.pow(e.v)
                // keep surds such as √2 exact; fold whole results and reciprocals
                if (e.v == floor(e.v) && abs(e.v) <= 64 && r.isFinite()) {
                    if (e.v > 0 || isWhole(1 / r) || isWhole(r)) return Expr.Num(clean(r))
                    return Expr.Pow(Expr.Num(b.v.pow(-e.v)), Expr.MINUS_ONE)
                }
                if (r.isFinite() && isWhole(r) && b.v > 0) return Expr.Num(clean(r))
                // √8 → 2√2
                if (e.v == 0.5 && b.v > 0 && isWhole(b.v)) {
                    val (out, inside) = Format.extractSquare(b.v.toLong())
                    if (out > 1) return if (inside == 1L) Expr.Num(out.toDouble())
                    else Expr.Mul(listOf(Expr.Num(out.toDouble()), Expr.Pow(Expr.Num(inside.toDouble()), Expr.Num(0.5))))
                }
            }
        }
        if (b is Expr.Pow && e is Expr.Num && e.v == floor(e.v)) return simplifyPow(b.base, simplifyMul(listOf(b.exp, e)))
        if (b is Expr.Pow && b.exp is Expr.Num && e is Expr.Num) {
            val inner = (b.exp as Expr.Num).v
            // (x²)^½ is |x| in general; we follow the usual school convention and return x
            if (inner == floor(inner)) return simplifyPow(b.base, Expr.Num(inner * e.v))
        }
        if (b is Expr.Mul && e is Expr.Num && e.v == floor(e.v)) return simplifyMul(b.factors.map { simplifyPow(it, e) })
        if (b is Expr.Call && b.fn == "exp") return simplifyCall("exp", listOf(simplifyMul(listOf(b.args[0], e))))
        if (b is Expr.Mat && e is Expr.Num) {
            val m = Eval.matrix(b)
            val r = if (e.v == -1.0) m.inverse() else m.power(e.v.toInt())
            return r.toExpr()
        }
        return Expr.Pow(b, e)
    }

    // ---- functions --------------------------------------------------------

    private fun simplifyCall(fn: String, args: List<Expr>): Expr {
        val a = args.firstOrNull() ?: return Expr.Call(fn, args)
        if (fn == "sqrt") return simplifyPow(a, Expr.Num(0.5))
        if (fn == "ln" && a == Expr.E) return Expr.ONE
        if (fn == "ln" && a is Expr.Pow && a.base == Expr.E) return a.exp
        if (fn == "exp" && a is Expr.Call && a.fn == "ln") return a.args[0]
        if (fn == "abs" && a is Expr.Num) return Expr.Num(abs(a.v))
        if (a.isConst()) {
            val v = runCatching { Eval.num(Expr.Call(fn, args)) }.getOrNull()
            // only fold when the answer is exact: sin(0) = 0, ln(1) = 0, cos(π) = -1
            if (v != null && v.isFinite() && abs(v - v.roundToLong()) < 1e-12) return Expr.Num(clean(v))
            if (v != null && a !is Expr.Num && fn in setOf("sin", "cos", "tan")) {
                Format.exactTrig(v)?.let { return it }
            }
        }
        return Expr.Call(fn, args)
    }

    // ---- ordering ---------------------------------------------------------

    /** Higher degree first, then alphabetical: x³ + 2x² + x + 1. */
    private val TermOrder = Comparator<Expr> { a, b ->
        val da = degree(a); val db = degree(b)
        if (da != db) db.compareTo(da) else ExprPrinter.print(splitCoeff(a).second).compareTo(ExprPrinter.print(splitCoeff(b).second))
    }

    private val FactorOrder = Comparator<Expr> { a, b ->
        fun rank(e: Expr) = when (e) {
            is Expr.Num -> 0
            is Expr.Sym -> if (e.name in CONSTANTS) 1 else 2
            is Expr.Pow -> if (e.base is Expr.Sym) 2 else 4
            is Expr.Call -> 5
            is Expr.Add -> 6
            else -> 7
        }
        val r = rank(a).compareTo(rank(b))
        if (r != 0) r else baseName(a).compareTo(baseName(b))
    }

    private fun baseName(e: Expr): String = if (e is Expr.Pow) ExprPrinter.print(e.base) else ExprPrinter.print(e)

    fun degree(e: Expr): Double = when (e) {
        is Expr.Num -> 0.0
        is Expr.Sym -> if (e.name in CONSTANTS) 0.0 else 1.0
        is Expr.Pow -> (e.exp as? Expr.Num)?.v?.times(degree(e.base)) ?: 1.0
        is Expr.Mul -> e.factors.sumOf { degree(it) }
        is Expr.Add -> e.terms.maxOf { degree(it) }
        else -> 0.5
    }

    fun clean(v: Double): Double {
        if (!v.isFinite()) return v
        if (v == 0.0) return 0.0 // drop -0.0
        val r = v.roundToLong().toDouble()
        return if (abs(v - r) < 1e-11 * max(1.0, abs(v))) r else v
    }

    private fun isWhole(v: Double) = v.isFinite() && abs(v - v.roundToLong()) < 1e-11 * max(1.0, abs(v))
}
