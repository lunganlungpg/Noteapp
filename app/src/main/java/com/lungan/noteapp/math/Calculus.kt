package com.lungan.noteapp.math

import com.lungan.noteapp.math.Expr.Companion.add
import com.lungan.noteapp.math.Expr.Companion.call
import com.lungan.noteapp.math.Expr.Companion.div
import com.lungan.noteapp.math.Expr.Companion.mul
import com.lungan.noteapp.math.Expr.Companion.n
import com.lungan.noteapp.math.Expr.Companion.neg
import com.lungan.noteapp.math.Expr.Companion.pow
import kotlin.math.*

object Calculus {

    // ---- differentiation --------------------------------------------------

    fun derivative(e: Expr, v: String, order: Int = 1): Expr {
        var r = e
        repeat(order) { r = Simplify.simplify(d(r, v)) }
        return r
    }

    private fun d(e: Expr, v: String): Expr {
        if (!e.contains(v)) return Expr.ZERO
        return when (e) {
            is Expr.Num -> Expr.ZERO
            is Expr.Sym -> if (e.name == v) Expr.ONE else Expr.ZERO
            is Expr.Add -> Expr.Add(e.terms.map { d(it, v) })
            is Expr.Mul -> {
                // product rule over n factors
                Expr.Add(e.factors.indices.map { i ->
                    Expr.Mul(e.factors.mapIndexed { j, f -> if (i == j) d(f, v) else f })
                })
            }
            is Expr.Pow -> {
                val b = e.base; val x = e.exp
                when {
                    !x.contains(v) -> mul(x, pow(b, add(x, Expr.MINUS_ONE)), d(b, v))
                    !b.contains(v) -> mul(e, call("ln", b), d(x, v))
                    else -> mul(e, add(mul(d(x, v), call("ln", b)), mul(x, d(b, v), pow(b, Expr.MINUS_ONE))))
                }
            }
            is Expr.Call -> {
                val u = e.args[0]
                val du = d(u, v)
                val outer: Expr = when (e.fn) {
                    "sin" -> call("cos", u)
                    "cos" -> neg(call("sin", u))
                    "tan" -> pow(call("sec", u), n(2))
                    "sec" -> mul(call("sec", u), call("tan", u))
                    "csc" -> neg(mul(call("csc", u), call("cot", u)))
                    "cot" -> neg(pow(call("csc", u), n(2)))
                    "asin", "arcsin" -> pow(add(Expr.ONE, neg(pow(u, n(2)))), n(-0.5))
                    "acos", "arccos" -> neg(pow(add(Expr.ONE, neg(pow(u, n(2)))), n(-0.5)))
                    "atan", "arctan" -> pow(add(Expr.ONE, pow(u, n(2))), Expr.MINUS_ONE)
                    "sinh" -> call("cosh", u)
                    "cosh" -> call("sinh", u)
                    "tanh" -> add(Expr.ONE, neg(pow(call("tanh", u), n(2))))
                    "ln" -> pow(u, Expr.MINUS_ONE)
                    "log" -> pow(mul(u, call("ln", n(10))), Expr.MINUS_ONE)
                    "logb" -> pow(mul(u, call("ln", e.args[1])), Expr.MINUS_ONE)
                    "exp" -> e
                    "sqrt" -> mul(n(0.5), pow(u, n(-0.5)))
                    "abs" -> div(u, call("abs", u))
                    else -> throw MathError("Cannot differentiate ${e.fn}")
                }
                mul(outer, du)
            }
            is Expr.Deriv -> d(derivative(e.body, e.v, e.order), v)
            else -> throw MathError("Cannot differentiate this expression")
        }
    }

    // ---- symbolic integration ---------------------------------------------

    /** Antiderivative, or null when no closed form is found by the rules below. */
    fun integrate(e: Expr, v: String): Expr? {
        val s = Simplify.simplify(e)
        return integ(s, v, 0)?.let { Simplify.simplify(it) }
    }

    private fun integ(e: Expr, v: String, depth: Int): Expr? {
        if (depth > 6) return null
        val x = Expr.Sym(v)
        if (!e.contains(v)) return mul(e, x)
        if (e is Expr.Add) {
            val parts = e.terms.map { integ(it, v, depth + 1) ?: return null }
            return Expr.Add(parts)
        }
        if (e is Expr.Mul) {
            val consts = e.factors.filter { !it.contains(v) }
            val rest = e.factors.filter { it.contains(v) }
            if (consts.isNotEmpty()) {
                val inner = if (rest.size == 1) rest[0] else Expr.Mul(rest)
                return integ(inner, v, depth + 1)?.let { Expr.Mul(consts + it) }
            }
            // products of polynomials: expand first
            val expanded = Simplify.expand(e)
            if (expanded is Expr.Add) return integ(expanded, v, depth + 1)
            byParts(rest, v, depth)?.let { return it }
            return null
        }
        table(e, v)?.let { return it }
        if (e is Expr.Pow && e.base is Expr.Add && (e.exp as? Expr.Num)?.v?.let { it > 0 && it == floor(it) } == true) {
            return integ(Simplify.expand(e), v, depth + 1)
        }
        return null
    }

    /** Linear argument a·v + b, returns (a, b) or null. */
    private fun linear(u: Expr, v: String): Pair<Expr, Expr>? {
        val a = Simplify.simplify(derivative(u, v))
        if (a.contains(v)) return null
        val b = Simplify.simplify(u.subst(v, Expr.ZERO))
        return a to b
    }

    private fun table(e: Expr, v: String): Expr? {
        val x = Expr.Sym(v)
        when (e) {
            is Expr.Sym -> return mul(n(0.5), pow(x, n(2)))
            is Expr.Pow -> {
                val b = e.base; val k = e.exp
                if (b is Expr.Call && (k as? Expr.Num)?.v == 2.0) {
                    val u = b.args[0]
                    val a = linear(u, v)?.first ?: return null
                    val r: Expr = when (b.fn) {
                        "sec" -> call("tan", u)
                        "csc" -> neg(call("cot", u))
                        // sin²u = (u − sin u cos u)/2 per unit of u
                        "sin" -> mul(n(0.5), add(u, neg(mul(call("sin", u), call("cos", u)))))
                        "cos" -> mul(n(0.5), add(u, mul(call("sin", u), call("cos", u))))
                        "tan" -> add(call("tan", u), neg(u))
                        else -> return null
                    }
                    return div(r, a)
                }
                if (!k.contains(v)) {
                    val kv = (k as? Expr.Num)?.v
                    val lin = linear(b, v)
                    if (lin == null) {
                        // 1/(p·x² + q) → atan,  (q − p·x²)^(−½) → asin
                        val c = Polynomial.coefficients(b, v) ?: return null
                        if (c.size != 3 || abs(c[1]) > 1e-12) return null
                        val q = c[0]; val p = c[2]
                        if (kv == -1.0 && p > 0 && q > 0) return mul(n(1 / sqrt(p * q)), call("atan", mul(n(sqrt(p / q)), x)))
                        if (kv == -0.5 && p < 0 && q > 0) return mul(n(1 / sqrt(-p)), call("asin", mul(n(sqrt(-p / q)), x)))
                        return null
                    }
                    val a = lin.first
                    return if (kv == -1.0) div(call("ln", call("abs", b)), a)
                    else div(pow(b, add(k, Expr.ONE)), mul(a, add(k, Expr.ONE)))
                }
                if (!b.contains(v)) {
                    val (a, _) = linear(k, v) ?: return null
                    return div(e, mul(a, call("ln", b)))
                }
                return null
            }
            is Expr.Call -> {
                val u = e.args[0]
                val (a, _) = linear(u, v) ?: return null
                val r: Expr = when (e.fn) {
                    "sin" -> neg(call("cos", u))
                    "cos" -> call("sin", u)
                    "tan" -> neg(call("ln", call("abs", call("cos", u))))
                    "sec" -> call("ln", call("abs", add(call("sec", u), call("tan", u))))
                    "csc" -> neg(call("ln", call("abs", add(call("csc", u), call("cot", u)))))
                    "cot" -> call("ln", call("abs", call("sin", u)))
                    "exp" -> e
                    "sinh" -> call("cosh", u)
                    "cosh" -> call("sinh", u)
                    "ln" -> add(mul(u, call("ln", u)), neg(u))
                    "log" -> div(add(mul(u, call("ln", u)), neg(u)), call("ln", n(10)))
                    "atan", "arctan" -> add(mul(u, e), mul(n(-0.5), call("ln", add(Expr.ONE, pow(u, n(2))))))
                    "asin", "arcsin" -> add(mul(u, e), pow(add(Expr.ONE, neg(pow(u, n(2)))), n(0.5)))
                    "sqrt" -> mul(n(2.0 / 3), pow(u, n(1.5)))
                    else -> return null
                }
                return div(r, a)
            }
            else -> {}
        }
        // 1/(1+x²) and 1/√(1−x²) appear as powers of sums
        return null
    }

    /** ∫ xⁿ·f(ax+b) for f in exp, sin, cos, ln via repeated integration by parts. */
    private fun byParts(factors: List<Expr>, v: String, depth: Int): Expr? {
        if (factors.size != 2) return null
        val poly = factors.firstOrNull { polyDegree(it, v) != null } ?: return null
        val other = factors.first { it !== poly }
        if (other is Expr.Call && other.fn == "ln") {
            // ∫ p·ln(u) = P·ln(u) − ∫ P·u'/u
            val bigP = integ(poly, v, depth + 1) ?: return null
            val rest = Simplify.simplify(mul(bigP, derivative(other, v)))
            val r2 = integ(Simplify.expand(rest), v, depth + 1) ?: return null
            return add(mul(bigP, other), neg(r2))
        }
        val vInt = integ(other, v, depth + 1) ?: return null
        val du = Simplify.simplify(derivative(poly, v))
        val rest = Simplify.simplify(mul(du, vInt))
        val r2 = integ(rest, v, depth + 1) ?: return null
        return add(mul(poly, vInt), neg(r2))
    }

    private fun polyDegree(e: Expr, v: String): Int? = Polynomial.coefficients(e, v)?.let { it.size - 1 }?.takeIf { it >= 1 }

    // ---- numeric methods --------------------------------------------------

    /** Adaptive Gauss–Kronrod (7–15) integration; handles infinite limits by substitution. */
    fun numericIntegral(f: (Double) -> Double, a: Double, b: Double, tol: Double = 1e-10): Double {
        if (a == b) return 0.0
        if (a > b) return -numericIntegral(f, b, a, tol)
        if (a.isInfinite() || b.isInfinite()) {
            return when {
                a.isInfinite() && b.isInfinite() -> numericIntegral(f, a, 0.0, tol) + numericIntegral(f, 0.0, b, tol)
                b.isInfinite() -> numericIntegral({ t -> val s = 1 - t; f(a + t / s) / (s * s) }, 0.0, 1.0, tol)
                else -> numericIntegral({ t -> val s = 1 - t; f(b - t / s) / (s * s) }, 0.0, 1.0, tol)
            }
        }
        return adaptGK(f, a, b, tol, 0)
    }

    private val XGK = doubleArrayOf(0.991455371120813, 0.949107912342759, 0.864864423359769, 0.741531185599394,
        0.586087235467691, 0.405845151377397, 0.207784955007898, 0.0)
    private val WGK = doubleArrayOf(0.022935322010529, 0.063092092629979, 0.104790010322250, 0.140653259715525,
        0.169004726639267, 0.190350578064785, 0.204432940075298, 0.209482141084728)
    private val WG = doubleArrayOf(0.129484966168870, 0.279705391489277, 0.381830050505119, 0.417959183673469)

    private fun safe(f: (Double) -> Double, x: Double): Double { val y = f(x); return if (y.isFinite()) y else 0.0 }

    private fun adaptGK(f: (Double) -> Double, a: Double, b: Double, tol: Double, depth: Int): Double {
        val c = (a + b) / 2; val h = (b - a) / 2
        var k = WGK[7] * safe(f, c)
        var g = WG[3] * safe(f, c)
        for (i in 0 until 7) {
            val dx = h * XGK[i]
            val s = safe(f, c - dx) + safe(f, c + dx)
            k += WGK[i] * s
            if (i % 2 == 1) g += WG[i / 2] * s
        }
        k *= h; g *= h
        if (abs(k - g) <= max(tol, 1e-13 * abs(k)) || depth > 40) return k
        return adaptGK(f, a, c, tol / 2, depth + 1) + adaptGK(f, c, b, tol / 2, depth + 1)
    }

    /** Two-sided (or one-sided) numeric limit with extrapolation; returns ±∞ for divergence, NaN if none. */
    fun numericLimit(f: (Double) -> Double, to: Double, side: Int = 0): Double {
        if (to.isInfinite()) {
            val xs = (3..9).map { 10.0.pow(it) * sign(to) }
            val ys = xs.map(f)
            val last = ys.last()
            if (ys.takeLast(3).all { it.isInfinite() || abs(it) > 1e12 }) return sign(last) * Double.POSITIVE_INFINITY
            return Format.snap(last)
        }
        fun approach(s: Int): Double {
            val ys = (2..8).map { k -> f(to + s * 10.0.pow(-k)) }.filter { it.isFinite() }
            if (ys.size < 3) {
                val y = f(to + s * 1e-6)
                return if (y.isInfinite()) y else Double.NaN
            }
            val a = ys[ys.size - 1]; val b = ys[ys.size - 2]
            if (abs(a) > 1e6 && abs(a) > 5 * abs(b)) return sign(a) * Double.POSITIVE_INFINITY
            return a
        }
        val r = when (side) { 1 -> approach(1); -1 -> approach(-1); else -> {
            val l = approach(-1); val rr = approach(1)
            if (l.isInfinite() && rr.isInfinite() && l == rr) l
            else if (abs(l - rr) <= 1e-5 * max(1.0, abs(l))) (l + rr) / 2 else Double.NaN
        } }
        return Format.snap(r)
    }

    fun numericSeries(e: Expr.Series, env: Map<String, Double>): Double {
        val lo = Eval.num(e.lo, env).roundToLong()
        val hiD = Eval.num(e.hi, env)
        val f = { k: Long -> Eval.num(e.body, env + (e.v to k.toDouble())) }
        if (hiD.isInfinite()) {
            if (e.product) throw MathError("Infinite products are not supported")
            return infiniteSum({ x -> Eval.num(e.body, env + (e.v to x)) }, lo)
        }
        val hi = hiD.roundToLong()
        if (hi - lo > 10_000_000) throw MathError("Too many terms")
        var acc = if (e.product) 1.0 else 0.0
        for (k in lo..hi) acc = if (e.product) acc * f(k) else acc + f(k)
        return acc
    }

    /**
     * Σ f(k) for k ≥ lo. Fast-decaying series are summed directly; alternating series use repeated
     * averaging of partial sums; slowly decaying positive series add an Euler–Maclaurin tail.
     */
    fun infiniteSum(f: (Double) -> Double, lo: Long): Double {
        val n = 4000
        val terms = DoubleArray(n) { f((lo + it).toDouble()) }
        if (terms.any { !it.isFinite() }) throw MathError("A term of the series is undefined")
        val partial = DoubleArray(n); var s = 0.0
        for (i in 0 until n) { s += terms[i]; partial[i] = s }
        val last = abs(terms[n - 1])
        if (last < 1e-16 * max(1.0, abs(s))) return s
        val tail = terms.takeLast(200)
        val alternating = tail.zipWithNext().all { (a, b) -> a * b < 0 }
        if (alternating) {
            var row = partial.takeLast(30).toDoubleArray()
            while (row.size > 1) row = DoubleArray(row.size - 1) { (row[it] + row[it + 1]) / 2 }
            if (tail.zipWithNext().all { (a, b) -> abs(b) <= abs(a) * (1 + 1e-12) }) return row[0]
            throw MathError("The series does not seem to converge")
        }
        val sameSign = tail.all { it > 0 } || tail.all { it < 0 }
        if (!sameSign) throw MathError("The series does not seem to converge")
        // power-law tails 1/k^p converge only for p > 1
        val k1 = (lo + n / 2 - 1).toDouble(); val k2 = (lo + n - 1).toDouble()
        val p = ln(abs(terms[n / 2 - 1]) / abs(terms[n - 1])) / ln(k2 / k1)
        if (p < 1.02) throw MathError("The series diverges (terms shrink like 1/k^${Format.num(p)})")
        // Euler–Maclaurin: Σ_{k<N} f(k) + ∫_N^∞ f + f(N)/2 − f′(N)/12
        fun em(m: Int): Double {
            val big = (lo + m).toDouble()
            val integral = numericIntegral(f, big, Double.POSITIVE_INFINITY, 1e-13)
            val h = 1e-3 * big
            val fp = (f(big + h) - f(big - h)) / (2 * h)
            return partial[m - 1] + integral + f(big) / 2 - fp / 12
        }
        val a = em(n / 2); val b = em(n)
        if (!a.isFinite() || !b.isFinite() || abs(a - b) > 1e-7 * max(1.0, abs(b)) || last * n > 1e3 * max(1.0, abs(s))) {
            throw MathError("The series does not seem to converge")
        }
        return b
    }

    /** Taylor polynomial of [e] about [a] up to [order]. */
    fun taylor(e: Expr, v: String, a: Double, order: Int): Expr {
        val x = Expr.Sym(v)
        val terms = ArrayList<Expr>()
        var dk = e
        var fact = 1.0
        for (k in 0..order) {
            if (k > 0) { dk = derivative(dk, v); fact *= k }
            val c = Eval.num(dk, mapOf(v to a)) / fact
            if (abs(c) < 1e-14) continue
            val shift = if (a == 0.0) x else add(x, n(-a))
            terms.add(if (k == 0) n(c) else mul(n(c), pow(shift, n(k))))
        }
        return Simplify.simplify(Expr.Add(terms.ifEmpty { listOf(Expr.ZERO) }))
    }
}
