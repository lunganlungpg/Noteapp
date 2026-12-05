package com.lungan.noteapp.math

import kotlin.math.*

/** Builds presentation trees ([MNode]) from computed results, for display in calligraphy. */
object Typeset {

    fun row(vararg n: MNode): MNode = MNode.Row(n.toList())

    fun number(v: Double): MNode {
        if (v.isNaN()) return MNode.Tok("undefined", MNode.Kind.TEXT)
        if (v.isInfinite()) return if (v > 0) MNode.op("∞") else row(MNode.op("−"), MNode.op("∞"))
        val s = Format.snap(v)
        val neg = s < 0
        val a = abs(s)
        val body: MNode = when {
            a == a.roundToLong().toDouble() && a < 1e12 -> MNode.num(a.roundToLong().toString())
            Format.fraction(a) != null -> Format.fraction(a)!!.let { (p, q) -> MNode.Frac(MNode.num(p.toString()), MNode.num(q.toString())) }
            Format.piMultiple(a) != null -> Format.piMultiple(a)!!.let { (p, q) ->
                val top = if (p == 1L) MNode.id("π") else row(MNode.num(p.toString()), MNode.id("π"))
                if (q == 1L) top else MNode.Frac(top, MNode.num(q.toString()))
            }
            Format.exactSurd(a) != null -> node(Format.exactSurd(a)!!)
            else -> MNode.num(Format.num(a))
        }
        return if (neg) row(MNode.op("−"), body) else body
    }

    fun complex(z: Complex): MNode {
        if (z.isReal) return number(z.re)
        val im = abs(z.im)
        val imNode: MNode = if (abs(im - 1) < 1e-12) MNode.id("i") else row(number(im), MNode.id("i"))
        val sign = if (z.im < 0) "−" else "+"
        return if (abs(z.re) < 1e-12) (if (z.im < 0) row(MNode.op("−"), imNode) else imNode)
        else row(number(z.re), MNode.op(sign), imNode)
    }

    fun matrix(m: Matrix): MNode = MNode.Matrix(List(m.rows) { i -> List(m.cols) { j -> number(m[i, j]) } })

    /** Expression → presentation, with fractions for negative powers and implicit multiplication. */
    fun node(e: Expr): MNode = when (e) {
        is Expr.Num -> number(e.v)
        is Expr.Sym -> MNode.id(if (e.name == "pi") "π" else e.name)
        is Expr.Add -> {
            val out = ArrayList<MNode>()
            for ((i, t) in e.terms.withIndex()) {
                val (c, _) = Simplify.splitCoeff(t)
                if (c < 0) {
                    out.add(MNode.op("−"))
                    out.add(node(Simplify.simplify(Expr.Mul(listOf(Expr.MINUS_ONE, t)))))
                } else {
                    if (i > 0) out.add(MNode.op("+"))
                    out.add(node(t))
                }
            }
            MNode.Row(out)
        }
        is Expr.Mul -> mulNode(e)
        is Expr.Pow -> powNode(e)
        is Expr.Call -> callNode(e)
        is Expr.Mat -> MNode.Matrix(e.rows.map { r -> r.map { node(it) } })
        is Expr.Deriv -> row(MNode.Frac(if (e.order > 1) MNode.Scripts(MNode.id("d"), null, MNode.num("${e.order}")) else MNode.id("d"),
            row(MNode.id("d"), if (e.order > 1) MNode.Scripts(MNode.id(e.v), null, MNode.num("${e.order}")) else MNode.id(e.v))), paren(node(e.body)))
        is Expr.Integral -> row(MNode.Big("∫", e.lo?.let { node(it) }, e.hi?.let { node(it) }), node(e.body), MNode.id("d"), MNode.id(e.v))
        is Expr.Series -> row(MNode.Big(if (e.product) "∏" else "Σ", row(MNode.id(e.v), MNode.op("="), node(e.lo)), node(e.hi)), node(e.body))
        is Expr.Limit -> row(MNode.Big("lim", row(MNode.id(e.v), MNode.op("→"), node(e.to)), null), node(e.body))
    }

    private fun needsParen(e: Expr) = e is Expr.Add || (e is Expr.Num && e.v < 0)

    fun paren(n: MNode): MNode = row(MNode.Tok("(", MNode.Kind.OPEN), n, MNode.Tok(")", MNode.Kind.CLOSE))

    private fun mulNode(e: Expr.Mul): MNode {
        val numer = ArrayList<Expr>(); val denom = ArrayList<Expr>()
        var coef = 1.0
        for (f in e.factors) {
            when {
                f is Expr.Num -> coef *= f.v
                f is Expr.Pow && f.exp is Expr.Num && (f.exp as Expr.Num).v < 0 -> {
                    val p = -(f.exp as Expr.Num).v
                    denom.add(if (p == 1.0) f.base else Expr.Pow(f.base, Expr.Num(p)))
                }
                else -> numer.add(f)
            }
        }
        val neg = coef < 0
        coef = abs(coef)
        // a fractional coefficient goes into the fraction: (3/4)x → 3x/4
        val frac = Format.fraction(coef)
        val top = ArrayList<MNode>(); val bottom = ArrayList<MNode>()
        if (frac != null) {
            if (frac.first != 1L || numer.isEmpty()) top.add(MNode.num(frac.first.toString()))
            bottom.add(MNode.num(frac.second.toString()))
        } else if (coef != 1.0 || numer.isEmpty()) top.add(number(coef))
        appendFactors(top, numer)
        appendFactors(bottom, denom)
        val body: MNode = if (bottom.isEmpty()) MNode.Row(top) else MNode.Frac(MNode.Row(top.ifEmpty { listOf(MNode.num("1")) }), MNode.Row(bottom))
        return if (neg) row(MNode.op("−"), body) else body
    }

    private fun appendFactors(out: ArrayList<MNode>, fs: List<Expr>) {
        for (f in fs) {
            val n = if (needsParen(f)) paren(node(f)) else node(f)
            // a number after something else needs an explicit ×: x·2 is unusual but 2·3 must not read as 23
            if (out.isNotEmpty() && (f is Expr.Num || (out.last() is MNode.Tok && (out.last() as MNode.Tok).kind == MNode.Kind.NUMBER && f is Expr.Pow && f.base is Expr.Num))) out.add(MNode.op("·"))
            out.add(n)
        }
    }

    private fun powNode(e: Expr.Pow): MNode {
        val ex = e.exp
        if (ex is Expr.Num) {
            if (ex.v == 0.5) return MNode.Root(node(e.base))
            if (ex.v < 0) return mulNode(Expr.Mul(listOf(e)))
            val inv = 1 / ex.v
            if (abs(inv - inv.roundToLong()) < 1e-12 && inv > 2 && inv < 10) return MNode.Root(node(e.base), MNode.num(inv.roundToLong().toString()))
            if (ex.v == 1.5) return MNode.Scripts(MNode.Root(node(e.base)), null, MNode.num("3"))
        }
        val base = node(e.base)
        val b = if (e.base is Expr.Add || e.base is Expr.Mul || e.base is Expr.Pow || (e.base is Expr.Num && (e.base as Expr.Num).v < 0) ||
            (e.base is Expr.Num && Format.fraction((e.base as Expr.Num).v) != null)) paren(base) else base
        if (e.base is Expr.Call && (e.base as Expr.Call).fn in TRIG) {
            // sin²x
            val c = e.base as Expr.Call
            return row(MNode.Scripts(MNode.fn(c.fn), null, node(ex)), argNode(c.args[0]))
        }
        return MNode.Scripts(b, null, node(ex))
    }

    private val TRIG = setOf("sin", "cos", "tan", "sec", "csc", "cot", "sinh", "cosh", "tanh")

    private fun argNode(a: Expr): MNode = if (a is Expr.Sym || (a is Expr.Num && a.v >= 0)) node(a) else paren(node(a))

    private fun callNode(e: Expr.Call): MNode = when (e.fn) {
        "sqrt" -> MNode.Root(node(e.args[0]))
        "abs" -> row(MNode.op("|"), node(e.args[0]), MNode.op("|"))
        "exp" -> MNode.Scripts(MNode.id("e"), null, node(e.args[0]))
        "fact" -> row(argNode(e.args[0]), MNode.op("!"))
        "logb" -> row(MNode.Scripts(MNode.fn("log"), node(e.args[1]), null), argNode(e.args[0]))
        "asin", "acos", "atan" -> row(MNode.fn("arc" + e.fn.drop(1)), argNode(e.args[0]))
        else -> row(MNode.fn(e.fn), argNode(e.args[0]))
    }

    fun quadraticFormula(v: String): MNode = row(MNode.id(v), MNode.op("="),
        MNode.Frac(row(MNode.op("−"), MNode.id("b"), MNode.op("±"), MNode.Root(row(MNode.Scripts(MNode.id("b"), null, MNode.num("2")), MNode.op("−"), MNode.num("4"), MNode.id("a"), MNode.id("c")))),
            row(MNode.num("2"), MNode.id("a"))))

    /** Exact roots (−b ± √Δ)/2a with the surd simplified, when coefficients are integers. */
    fun quadraticRootsExact(a: Double, b: Double, c: Double): List<MNode> {
        val ints = listOf(a, b, c).all { abs(it - it.roundToLong()) < 1e-12 }
        val disc = b * b - 4 * a * c
        if (!ints || disc == 0.0 || abs(disc) > 1e12) return emptyList()
        val (out, inside) = Format.extractSquare(abs(disc).roundToLong())
        if (inside == 1L && disc > 0) return emptyList() // rational roots read fine as numbers
        var p = -b.roundToLong(); var q = out; var r = 2 * a.roundToLong()
        val g = gcd(gcd(abs(p), abs(q)), abs(r)).coerceAtLeast(1)
        p /= g; q /= g; r /= g
        if (r < 0) { p = -p; r = -r }
        val surd: MNode = if (disc > 0) MNode.Root(MNode.num(inside.toString())) else
            if (inside == 1L) MNode.id("i") else row(MNode.id("i"), MNode.Root(MNode.num(inside.toString())))
        val qs: MNode = if (q == 1L) surd else row(MNode.num(q.toString()), surd)
        val top = if (p == 0L) row(MNode.op("±"), qs) else row(MNode.num(p.toString().replace('-', '−')), MNode.op("±"), qs)
        return listOf(if (r == 1L) top else MNode.Frac(top, MNode.num(r.toString())))
    }

    private fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
}
