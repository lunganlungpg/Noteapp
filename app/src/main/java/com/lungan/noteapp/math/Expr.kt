package com.lungan.noteapp.math

import kotlin.math.*

/** Computable expression tree. Numbers are doubles; [Format] turns them back into fractions and surds. */
sealed class Expr {
    data class Num(val v: Double) : Expr()
    data class Sym(val name: String) : Expr()
    data class Add(val terms: List<Expr>) : Expr()
    data class Mul(val factors: List<Expr>) : Expr()
    data class Pow(val base: Expr, val exp: Expr) : Expr()
    /** Function call: sin, cos, tan, sec, csc, cot, asin, acos, atan, sinh, cosh, tanh, ln, log, exp, abs, fact, logb(x, b). */
    data class Call(val fn: String, val args: List<Expr>) : Expr()
    data class Mat(val rows: List<List<Expr>>) : Expr()
    data class Deriv(val body: Expr, val v: String, val order: Int = 1) : Expr()
    data class Integral(val body: Expr, val v: String, val lo: Expr? = null, val hi: Expr? = null) : Expr()
    data class Series(val body: Expr, val v: String, val lo: Expr, val hi: Expr, val product: Boolean = false) : Expr()
    data class Limit(val body: Expr, val v: String, val to: Expr, val side: Int = 0) : Expr()

    override fun toString(): String = ExprPrinter.print(this)

    companion object {
        val ZERO = Num(0.0)
        val ONE = Num(1.0)
        val MINUS_ONE = Num(-1.0)
        val PI = Sym("π")
        val E = Sym("e")
        fun n(v: Number) = Num(v.toDouble())
        fun s(name: String) = Sym(name)
        fun add(vararg t: Expr): Expr = Add(t.toList())
        fun mul(vararg f: Expr): Expr = Mul(f.toList())
        fun pow(b: Expr, e: Expr): Expr = Pow(b, e)
        fun div(a: Expr, b: Expr): Expr = Mul(listOf(a, Pow(b, MINUS_ONE)))
        fun neg(a: Expr): Expr = Mul(listOf(MINUS_ONE, a))
        fun sub(a: Expr, b: Expr): Expr = Add(listOf(a, neg(b)))
        fun call(fn: String, vararg a: Expr): Expr = Call(fn, a.toList())
    }
}

/** A parsed line of mathematics. */
sealed class Statement {
    data class Single(val expr: Expr) : Statement()
    data class Relation(val op: String, val lhs: Expr, val rhs: Expr) : Statement() {
        val isEquation get() = op == "="
    }
    data class System(val relations: List<Relation>) : Statement()
    /** A list of numbers, e.g. a data set written as "3, 5, 8, 13". */
    data class DataList(val values: List<Double>) : Statement()
    /** Several data lists, one per line: groups for ANOVA, two samples for a t-test, rows of a contingency table. */
    data class DataSets(val groups: List<List<Double>>) : Statement()
}

class MathError(msg: String) : RuntimeException(msg)

val CONSTANTS = mapOf("π" to PI, "pi" to PI, "e" to E, "∞" to Double.POSITIVE_INFINITY)

fun Expr.freeSymbols(): Set<String> {
    val out = linkedSetOf<String>()
    fun walk(e: Expr, bound: Set<String>) {
        when (e) {
            is Expr.Num -> {}
            is Expr.Sym -> if (e.name !in CONSTANTS && e.name !in bound) out += e.name
            is Expr.Add -> e.terms.forEach { walk(it, bound) }
            is Expr.Mul -> e.factors.forEach { walk(it, bound) }
            is Expr.Pow -> { walk(e.base, bound); walk(e.exp, bound) }
            is Expr.Call -> e.args.forEach { walk(it, bound) }
            is Expr.Mat -> e.rows.flatten().forEach { walk(it, bound) }
            is Expr.Deriv -> walk(e.body, bound)
            is Expr.Integral -> { walk(e.body, bound + e.v); e.lo?.let { walk(it, bound) }; e.hi?.let { walk(it, bound) } }
            is Expr.Series -> { walk(e.body, bound + e.v); walk(e.lo, bound); walk(e.hi, bound) }
            is Expr.Limit -> { walk(e.body, bound + e.v); walk(e.to, bound) }
        }
    }
    walk(this, emptySet())
    return out
}

fun Expr.contains(v: String): Boolean = v in freeSymbols()

fun Expr.isConst(): Boolean = freeSymbols().isEmpty() && !containsMatrix()

fun Expr.containsMatrix(): Boolean = when (this) {
    is Expr.Mat -> true
    is Expr.Add -> terms.any { it.containsMatrix() }
    is Expr.Mul -> factors.any { it.containsMatrix() }
    is Expr.Pow -> base.containsMatrix()
    is Expr.Call -> args.any { it.containsMatrix() }
    else -> false
}

/** Replace every free occurrence of [v] by [with]. */
fun Expr.subst(v: String, with: Expr): Expr = when (this) {
    is Expr.Sym -> if (name == v) with else this
    is Expr.Num -> this
    is Expr.Add -> Expr.Add(terms.map { it.subst(v, with) })
    is Expr.Mul -> Expr.Mul(factors.map { it.subst(v, with) })
    is Expr.Pow -> Expr.Pow(base.subst(v, with), exp.subst(v, with))
    is Expr.Call -> Expr.Call(fn, args.map { it.subst(v, with) })
    is Expr.Mat -> Expr.Mat(rows.map { r -> r.map { it.subst(v, with) } })
    is Expr.Deriv -> if (this.v == v) this else copy(body = body.subst(v, with))
    is Expr.Integral -> copy(body = if (this.v == v) body else body.subst(v, with), lo = lo?.subst(v, with), hi = hi?.subst(v, with))
    is Expr.Series -> copy(body = if (this.v == v) body else body.subst(v, with), lo = lo.subst(v, with), hi = hi.subst(v, with))
    is Expr.Limit -> copy(body = if (this.v == v) body else body.subst(v, with), to = to.subst(v, with))
}

object Eval {
    /** Numeric value of a scalar expression. Unknown symbols throw [MathError]. */
    fun num(e: Expr, env: Map<String, Double> = emptyMap()): Double = when (e) {
        is Expr.Num -> e.v
        is Expr.Sym -> env[e.name] ?: CONSTANTS[e.name] ?: throw MathError("No value for ${e.name}")
        is Expr.Add -> { var s = 0.0; for (t in e.terms) s += num(t, env); s }
        is Expr.Mul -> { var p = 1.0; for (f in e.factors) p *= num(f, env); p }
        is Expr.Pow -> power(num(e.base, env), num(e.exp, env), e.exp)
        is Expr.Call -> when {
            e.fn == "det" || (e.fn == "abs" && e.args[0].containsMatrix()) -> matrix(e.args[0], env).det()
            e.fn == "tr" -> matrix(e.args[0], env).trace()
            e.fn == "rank" -> matrix(e.args[0], env).rank().toDouble()
            e.fn == "transpose" && !e.args[0].containsMatrix() -> num(e.args[0], env)
            else -> call(e.fn, e.args.map { num(it, env) })
        }
        is Expr.Mat -> throw MathError("A matrix is not a number")
        is Expr.Deriv -> {
            val sym = Calculus.derivative(e.body, e.v, e.order)
            num(sym, env)
        }
        is Expr.Integral -> {
            if (e.lo == null || e.hi == null) throw MathError("Indefinite integral has no single value")
            Calculus.numericIntegral({ x -> num(e.body, env + (e.v to x)) }, num(e.lo, env), num(e.hi, env))
        }
        is Expr.Series -> Calculus.numericSeries(e, env)
        is Expr.Limit -> Calculus.numericLimit({ x -> num(e.body, env + (e.v to x)) }, num(e.to, env), e.side)
    }

    private fun power(b: Double, x: Double, exp: Expr): Double {
        if (b < 0 && x != floor(x)) {
            // odd roots of negatives: (-8)^(1/3) = -2
            val inv = 1.0 / x
            if (abs(inv - inv.roundToLong()) < 1e-9 && inv.roundToLong() % 2L != 0L) return -(-b).pow(x)
            return Double.NaN
        }
        return b.pow(x)
    }

    fun call(fn: String, a: List<Double>): Double {
        val x = a.firstOrNull() ?: throw MathError("$fn needs an argument")
        return when (fn) {
            "sin" -> sin(x); "cos" -> cos(x); "tan" -> tan(x)
            "sec" -> 1 / cos(x); "csc" -> 1 / sin(x); "cot" -> 1 / tan(x)
            "asin", "arcsin" -> asin(x); "acos", "arccos" -> acos(x); "atan", "arctan" -> atan(x)
            "sinh" -> sinh(x); "cosh" -> cosh(x); "tanh" -> tanh(x)
            "ln" -> ln(x); "log" -> log10(x); "exp" -> exp(x)
            "logb" -> ln(x) / ln(a.getOrElse(1) { 10.0 })
            "abs" -> abs(x); "sqrt" -> sqrt(x)
            "fact" -> Special.gamma(x + 1)
            "floor" -> floor(x); "ceil" -> ceil(x)
            "max" -> a.max(); "min" -> a.min()
            else -> throw MathError("Unknown function $fn")
        }
    }

    /** Evaluates to a matrix when the expression involves matrix literals. */
    fun matrix(e: Expr, env: Map<String, Double> = emptyMap()): Matrix = when (e) {
        is Expr.Mat -> Matrix.of(e.rows.map { r -> r.map { num(it, env) } })
        is Expr.Add -> {
            var acc: Any? = null
            for (t in e.terms) acc = addAny(acc, valueOf(t, env))
            acc as? Matrix ?: throw MathError("Not a matrix")
        }
        is Expr.Mul -> {
            var acc: Any? = null
            for (f in e.factors) acc = mulAny(acc, valueOf(f, env))
            acc as? Matrix ?: throw MathError("Not a matrix")
        }
        is Expr.Pow -> {
            val m = matrix(e.base, env)
            val p = num(e.exp, env)
            if (p == -1.0) m.inverse()
            else if (p == floor(p) && p >= 0) m.power(p.toInt())
            else throw MathError("Matrix powers must be whole numbers")
        }
        is Expr.Call -> when (e.fn) {
            "det", "abs" -> Matrix.of(listOf(listOf(matrix(e.args[0], env).det())))
            "transpose" -> matrix(e.args[0], env).transpose()
            "inv" -> matrix(e.args[0], env).inverse()
            "adj" -> matrix(e.args[0], env).adjugate()
            "tr" -> Matrix.of(listOf(listOf(matrix(e.args[0], env).trace())))
            "rank" -> Matrix.of(listOf(listOf(matrix(e.args[0], env).rank().toDouble())))
            else -> throw MathError("${e.fn} does not apply to matrices")
        }
        else -> throw MathError("Not a matrix")
    }

    fun valueOf(e: Expr, env: Map<String, Double>): Any =
        if (e.containsMatrix()) matrix(e, env) else num(e, env)

    private fun addAny(a: Any?, b: Any): Any = when {
        a == null -> b
        a is Matrix && b is Matrix -> a + b
        a is Double && b is Double -> a + b
        else -> throw MathError("Cannot add a number and a matrix")
    }

    private fun mulAny(a: Any?, b: Any): Any = when {
        a == null -> b
        a is Matrix && b is Matrix -> a * b
        a is Matrix && b is Double -> a.scale(b)
        a is Double && b is Matrix -> b.scale(a)
        else -> (a as Double) * (b as Double)
    }
}

/** Compact, unambiguous text form (used for keys and debugging). */
object ExprPrinter {
    fun print(e: Expr): String = when (e) {
        is Expr.Num -> Format.plain(e.v)
        is Expr.Sym -> e.name
        is Expr.Add -> e.terms.joinToString(" + ", "(", ")") { print(it) }
        is Expr.Mul -> e.factors.joinToString("*", "(", ")") { print(it) }
        is Expr.Pow -> "${print(e.base)}^${print(e.exp)}"
        is Expr.Call -> "${e.fn}(${e.args.joinToString(",") { print(it) }})"
        is Expr.Mat -> e.rows.joinToString(";", "[", "]") { r -> r.joinToString(",") { print(it) } }
        is Expr.Deriv -> "d${if (e.order > 1) "^${e.order}" else ""}/d${e.v}(${print(e.body)})"
        is Expr.Integral -> "∫(${print(e.body)})d${e.v}" + if (e.lo != null) "[${print(e.lo)},${print(e.hi!!)}]" else ""
        is Expr.Series -> (if (e.product) "∏" else "Σ") + "(${print(e.body)}, ${e.v}=${print(e.lo)}..${print(e.hi)})"
        is Expr.Limit -> "lim(${print(e.body)}, ${e.v}→${print(e.to)})"
    }
}
