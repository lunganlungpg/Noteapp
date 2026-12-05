package com.lungan.noteapp.math

import kotlin.math.*

data class Complex(val re: Double, val im: Double = 0.0) {
    operator fun plus(o: Complex) = Complex(re + o.re, im + o.im)
    operator fun minus(o: Complex) = Complex(re - o.re, im - o.im)
    operator fun times(o: Complex) = Complex(re * o.re - im * o.im, re * o.im + im * o.re)
    operator fun div(o: Complex): Complex {
        val d = o.re * o.re + o.im * o.im
        return Complex((re * o.re + im * o.im) / d, (im * o.re - re * o.im) / d)
    }
    fun abs() = hypot(re, im)
    val isReal get() = abs(im) < 1e-9 * max(1.0, abs(re))
    override fun toString(): String = Format.complex(this)
}

object Polynomial {
    /** Coefficients c₀..cₙ when [e] is a polynomial in [v] with numeric coefficients; else null. */
    fun coefficients(e: Expr, v: String): DoubleArray? {
        val ex = runCatching { Simplify.expand(e) }.getOrNull() ?: return null
        val terms = if (ex is Expr.Add) ex.terms else listOf(ex)
        val map = HashMap<Int, Double>()
        for (t in terms) {
            val (c, rest) = Simplify.splitCoeff(t)
            val deg = monomialDegree(rest, v) ?: return null
            map[deg] = (map[deg] ?: 0.0) + c
        }
        val n = map.keys.maxOrNull() ?: 0
        val out = DoubleArray(n + 1) { map[it] ?: 0.0 }
        var top = n
        while (top > 0 && abs(out[top]) < 1e-14) top--
        return out.copyOf(top + 1)
    }

    private fun monomialDegree(m: Expr, v: String): Int? {
        return when {
            m == Expr.ONE -> 0
            m is Expr.Sym -> if (m.name == v) 1 else if (m.name in CONSTANTS) 0 else null
            m is Expr.Pow && m.base == Expr.Sym(v) -> (m.exp as? Expr.Num)?.v?.takeIf { it >= 0 && it == floor(it) }?.toInt()
            m is Expr.Mul -> {
                var d = 0
                for (f in m.factors) d += monomialDegree(f, v) ?: return null
                d
            }
            !m.contains(v) && m.isConst() -> 0
            else -> null
        }
    }

    fun eval(c: DoubleArray, x: Complex): Complex {
        var r = Complex(0.0)
        for (i in c.indices.reversed()) r = r * x + Complex(c[i])
        return r
    }

    /** All complex roots (Durand–Kerner, polished by Newton). */
    fun roots(cIn: DoubleArray): List<Complex> {
        var c = cIn
        val out = ArrayList<Complex>()
        // strip zero roots
        while (c.size > 1 && abs(c[0]) < 1e-14) { out.add(Complex(0.0)); c = c.copyOfRange(1, c.size) }
        val n = c.size - 1
        if (n < 1) return out
        if (n == 1) { out.add(Complex(-c[0] / c[1])); return out }
        if (n == 2) { out.addAll(quadratic(c[2], c[1], c[0])); return out }
        val lead = c[n]
        val a = DoubleArray(n + 1) { c[it] / lead }
        val z = Array(n) { k -> Complex(0.4, 0.9).let { seed -> var p = Complex(1.0); repeat(k) { p *= seed }; p } }
        repeat(500) {
            var change = 0.0
            for (i in 0 until n) {
                var den = Complex(1.0)
                for (j in 0 until n) if (j != i) den *= (z[i] - z[j])
                val delta = eval(a, z[i]) / den
                z[i] = z[i] - delta
                change = max(change, delta.abs())
            }
            if (change < 1e-14) return@repeat
        }
        for (i in 0 until n) {
            var r = z[i]
            repeat(5) {
                val d = derivCoeffs(a)
                val fd = eval(d, r)
                if (fd.abs() > 0) r -= eval(a, r) / fd
            }
            out.add(clean(r))
        }
        return out.sortedWith(compareBy<Complex>({ !it.isReal }, { it.re }, { it.im }))
    }

    fun quadratic(a: Double, b: Double, c: Double): List<Complex> {
        val disc = b * b - 4 * a * c
        return if (disc >= 0) {
            // numerically stable form
            val q = -0.5 * (b + sign(b).let { if (it == 0.0) 1.0 else it } * sqrt(disc))
            val r1 = q / a
            val r2 = if (q != 0.0) c / q else -b / (2 * a) - r1
            listOf(Complex(Simplify.clean(min(r1, r2))), Complex(Simplify.clean(max(r1, r2))))
        } else {
            val re = -b / (2 * a); val im = sqrt(-disc) / (2 * abs(a))
            listOf(Complex(Simplify.clean(re), -im), Complex(Simplify.clean(re), im))
        }
    }

    private fun derivCoeffs(c: DoubleArray) = DoubleArray(max(1, c.size - 1)) { i -> if (i + 1 < c.size) c[i + 1] * (i + 1) else 0.0 }

    private fun clean(z: Complex): Complex {
        val im = if (abs(z.im) < 1e-9 * max(1.0, abs(z.re))) 0.0 else z.im
        return Complex(Format.snap(z.re), if (im == 0.0) 0.0 else Format.snap(im))
    }

    fun toExpr(c: DoubleArray, v: String): Expr {
        val x = Expr.Sym(v)
        return Simplify.simplify(Expr.Add(c.indices.map { i -> Expr.Mul(listOf(Expr.Num(c[i]), Expr.Pow(x, Expr.Num(i.toDouble())))) }))
    }
}

/** A worked step shown under a result: a short caption and the maths. */
data class Step(val caption: String, val math: MNode? = null)

sealed class Solution {
    data class Roots(val variable: String, val roots: List<Complex>, val steps: List<Step>, val exact: List<MNode> = emptyList()) : Solution()
    data class Intervals(val variable: String, val text: String, val node: MNode) : Solution()
    data class LinearSystem(val variables: List<String>, val values: List<Double>?, val note: String, val steps: List<Step>) : Solution()
    data class Identity(val alwaysTrue: Boolean) : Solution()
}

object Solver {

    fun solve(rel: Statement.Relation, variable: String? = null): Solution {
        val h = Simplify.simplify(Expr.sub(rel.lhs, rel.rhs))
        val vars = h.freeSymbols().toList()
        val v = variable ?: preferredVariable(vars) ?: return Solution.Identity(runCatching { abs(Eval.num(h)) < 1e-9 }.getOrDefault(false))
        if (!rel.isEquation) return inequality(h, rel.op, v)
        val c = Polynomial.coefficients(h, v)
        if (c != null && (vars.size == 1)) return polynomial(c, v, h)
        if (vars.size > 1) {
            // solve for v symbolically when linear in v: a·v + b = 0
            val a = Simplify.simplify(Calculus.derivative(h, v))
            if (!a.contains(v)) {
                val b = Simplify.simplify(h.subst(v, Expr.ZERO))
                val sol = Simplify.simplify(Expr.neg(Expr.div(b, a)))
                return Solution.Roots(v, emptyList(), listOf(
                    Step("Collect the terms in $v", Typeset.row(Typeset.node(a), MNode.id(v), MNode.op("+"), Typeset.node(b), MNode.op("="), MNode.num("0"))),
                    Step("Divide by the coefficient of $v", Typeset.row(MNode.id(v), MNode.op("="), Typeset.node(sol)))
                ), exact = listOf(Typeset.node(sol)))
            }
            throw MathError("Give values for ${vars.filter { it != v }.joinToString()} first, or solve for a variable that appears linearly")
        }
        return numericRoots(h, v)
    }

    fun preferredVariable(vars: List<String>): String? =
        listOf("x", "y", "z", "t", "n").firstOrNull { it in vars } ?: vars.firstOrNull()

    private fun polynomial(c: DoubleArray, v: String, h: Expr): Solution {
        val deg = c.size - 1
        val x = MNode.id(v)
        val steps = ArrayList<Step>()
        when (deg) {
            0 -> return Solution.Identity(abs(c[0]) < 1e-12)
            1 -> {
                val r = -c[0] / c[1]
                steps += Step("Linear equation: move the constant, then divide by ${Format.plain(c[1])}",
                    Typeset.row(x, MNode.op("="), MNode.Frac(Typeset.number(-c[0]), Typeset.number(c[1]))))
                return Solution.Roots(v, listOf(Complex(Format.snap(r))), steps, listOf(Typeset.number(r)))
            }
            2 -> {
                val a = c[2]; val b = c[1]; val cc = c[0]
                val disc = b * b - 4 * a * cc
                steps += Step("Quadratic in standard form", Typeset.row(Typeset.node(Polynomial.toExpr(c, v)), MNode.op("="), MNode.num("0")))
                steps += Step("Discriminant", Typeset.row(MNode.id("Δ"), MNode.op("="), MNode.Scripts(MNode.id("b"), null, MNode.num("2")),
                    MNode.op("−"), MNode.num("4"), MNode.id("a"), MNode.id("c"), MNode.op("="), Typeset.number(disc)))
                steps += Step(when {
                    disc > 1e-12 -> "Δ > 0: two real roots"
                    abs(disc) <= 1e-12 -> "Δ = 0: one repeated root"
                    else -> "Δ < 0: two complex conjugate roots"
                }, Typeset.quadraticFormula(v))
                val exact = Typeset.quadraticRootsExact(a, b, cc)
                return Solution.Roots(v, Polynomial.quadratic(a, b, cc), steps, exact)
            }
            else -> {
                steps += Step("Polynomial of degree $deg", Typeset.row(Typeset.node(Polynomial.toExpr(c, v)), MNode.op("="), MNode.num("0")))
                val rational = rationalRoots(c)
                if (rational.isNotEmpty()) steps += Step("Rational roots found by the rational root test: " + rational.joinToString { Format.plain(it) })
                steps += Step("Remaining roots found numerically (Durand–Kerner)")
                return Solution.Roots(v, Polynomial.roots(c), steps)
            }
        }
    }

    private fun rationalRoots(c: DoubleArray): List<Double> {
        if (c.any { abs(it - it.roundToLong()) > 1e-12 } || abs(c[0]) > 1e6 || abs(c.last()) > 1e6) return emptyList()
        val p = abs(c[0].roundToLong()); val q = abs(c.last().roundToLong())
        if (p == 0L) return listOf(0.0)
        val out = sortedSetOf<Double>()
        for (a in divisors(p)) for (b in divisors(q)) for (s in listOf(1.0, -1.0)) {
            val r = s * a / b
            if (abs(Polynomial.eval(c, Complex(r)).re) < 1e-9) out += r
        }
        return out.toList()
    }

    private fun divisors(n: Long): List<Long> = (1..min(n, 10_000)).filter { n % it == 0L }

    /** Real roots of a general function by scanning for sign changes and refining with Brent's method. */
    fun numericRoots(h: Expr, v: String, lo: Double = -100.0, hi: Double = 100.0): Solution {
        val f = { x: Double -> runCatching { Eval.num(h, mapOf(v to x)) }.getOrDefault(Double.NaN) }
        val roots = findRoots(f, lo, hi)
        val steps = listOf(Step("No closed form: real roots in [${Format.plain(lo)}, ${Format.plain(hi)}] found numerically (sign changes + Brent's method)"))
        return Solution.Roots(v, roots.map { Complex(it) }, steps)
    }

    fun findRoots(f: (Double) -> Double, lo: Double, hi: Double, samples: Int = 4000): List<Double> {
        val out = ArrayList<Double>()
        val step = (hi - lo) / samples
        var x0 = lo; var y0 = f(x0)
        for (i in 1..samples) {
            val x1 = lo + i * step; val y1 = f(x1)
            if (y0.isFinite() && y1.isFinite()) {
                if (y0 == 0.0) out.add(x0)
                else if (y0 * y1 < 0) {
                    val r = brent(f, x0, x1)
                    // reject poles such as tan(x) or 1/x where |f| blows up across the change
                    if (abs(f(r)) < 1e-6) out.add(r)
                } else {
                    // touching roots such as x² = 0: look for a tiny local minimum of |f|
                    val xm = (x0 + x1) / 2; val ym = f(xm)
                    if (abs(ym) < 1e-10 && abs(ym) <= abs(y0) && abs(ym) <= abs(y1)) out.add(xm)
                }
            }
            x0 = x1; y0 = y1
        }
        return out.map { Format.snap(it) }.distinctBy { (it * 1e8).roundToLong() }
    }

    fun brent(f: (Double) -> Double, aIn: Double, bIn: Double, tol: Double = 1e-14): Double {
        var a = aIn; var b = bIn; var fa = f(a); var fb = f(b)
        if (abs(fa) < abs(fb)) { var t = a; a = b; b = t; t = fa; fa = fb; fb = t }
        var c = a; var fc = fa; var mflag = true; var d = 0.0
        repeat(200) {
            if (fb == 0.0 || abs(b - a) < tol * max(1.0, abs(b))) return b
            var s = if (fa != fc && fb != fc)
                a * fb * fc / ((fa - fb) * (fa - fc)) + b * fa * fc / ((fb - fa) * (fb - fc)) + c * fa * fb / ((fc - fa) * (fc - fb))
            else b - fb * (b - a) / (fb - fa)
            val cond = (s - (3 * a + b) / 4) * (s - b) > 0 ||
                (mflag && abs(s - b) >= abs(b - c) / 2) || (!mflag && abs(s - b) >= abs(c - d) / 2)
            if (cond) { s = (a + b) / 2; mflag = true } else mflag = false
            val fs = f(s); d = c; c = b; fc = fb
            if (fa * fs < 0) { b = s; fb = fs } else { a = s; fa = fs }
            if (abs(fa) < abs(fb)) { var t = a; a = b; b = t; t = fa; fa = fb; fb = t }
        }
        return b
    }

    private fun inequality(h: Expr, op: String, v: String): Solution {
        // h op 0: find real roots, test the sign between them
        val c = Polynomial.coefficients(h, v)
        val roots = if (c != null) Polynomial.roots(c).filter { it.isReal }.map { it.re }.distinct().sorted()
        else findRoots({ x -> Eval.num(h, mapOf(v to x)) }, -1e3, 1e3)
        val f = { x: Double -> Eval.num(h, mapOf(v to x)) }
        val holds = { y: Double -> when (op) { "<" -> y < 0; ">" -> y > 0; "≤" -> y <= 1e-12; "≥" -> y >= -1e-12; "≠" -> abs(y) > 1e-12; else -> abs(y) < 1e-12 } }
        val inclusive = op == "≤" || op == "≥"
        val pts = listOf(Double.NEGATIVE_INFINITY) + roots + Double.POSITIVE_INFINITY
        val parts = ArrayList<Pair<Double, Double>>()
        for (i in 0 until pts.size - 1) {
            val a = pts[i]; val b = pts[i + 1]
            val mid = when { a.isInfinite() && b.isInfinite() -> 0.0; a.isInfinite() -> b - 1; b.isInfinite() -> a + 1; else -> (a + b) / 2 }
            if (holds(f(mid))) parts += a to b
        }
        // merge neighbouring intervals joined at an included root
        val merged = ArrayList<Pair<Double, Double>>()
        for (p in parts) {
            val last = merged.lastOrNull()
            if (last != null && inclusive && last.second == p.first) merged[merged.size - 1] = last.first to p.second else merged += p
        }
        val text = if (merged.isEmpty()) {
            if (inclusive && roots.isNotEmpty()) "$v = " + roots.joinToString(" or ") { Format.plain(it) } else "no real solution"
        } else merged.joinToString(" ∪ ") { (a, b) ->
            val l = if (a.isInfinite()) "(−∞" else (if (inclusive) "[" else "(") + Format.plain(a)
            val r = if (b.isInfinite()) "∞)" else Format.plain(b) + (if (inclusive) "]" else ")")
            "$l, $r"
        }
        return Solution.Intervals(v, text, Typeset.row(MNode.id(v), MNode.op("∈"), MNode.Tok(text, MNode.Kind.TEXT)))
    }

    /** Linear system from several equations. */
    fun solveSystem(sys: Statement.System): Solution.LinearSystem {
        val hs = sys.relations.map { Simplify.expand(Expr.sub(it.lhs, it.rhs)) }
        val vars = hs.flatMap { it.freeSymbols() }.distinct().sorted()
        if (vars.isEmpty()) throw MathError("No unknowns in the system")
        val n = vars.size; val m = hs.size
        val a = Array(m) { DoubleArray(n) }; val b = DoubleArray(m)
        for ((i, h) in hs.withIndex()) {
            for ((j, v) in vars.withIndex()) {
                val coef = Simplify.simplify(Calculus.derivative(h, v))
                if (!coef.isConst()) throw MathError("Only linear systems can be solved exactly; ${v} appears non-linearly")
                a[i][j] = Eval.num(coef)
            }
            b[i] = -Eval.num(hs[i].let { var e = it; for (v in vars) e = e.subst(v, Expr.ZERO); e })
        }
        val aug = Matrix(m, n + 1) { i, j -> if (j < n) a[i][j] else b[i] }
        val r = aug.rref()
        val rankA = Matrix(m, n) { i, j -> a[i][j] }.rank()
        val rankAug = aug.rank()
        val steps = listOf(
            Step("Augmented matrix [A | b]", Typeset.matrix(aug)),
            Step("Reduced row echelon form", Typeset.matrix(r))
        )
        return when {
            rankA < rankAug -> Solution.LinearSystem(vars, null, "The system is inconsistent: no solution", steps)
            rankA < n -> Solution.LinearSystem(vars, null, "Infinitely many solutions (rank $rankA < $n unknowns)", steps)
            else -> {
                val sol = Matrix(m, n) { i, j -> a[i][j] }.solveLeastSquaresOrExact(b)
                Solution.LinearSystem(vars, sol.map { Format.snap(it) }, "Unique solution", steps)
            }
        }
    }
}
