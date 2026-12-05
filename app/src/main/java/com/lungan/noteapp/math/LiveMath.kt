package com.lungan.noteapp.math

import kotlin.math.abs

/**
 * Live maths for a page, like a calculator that reads the whole sheet:
 *  - "a = 3" and "A = [matrix]" define variables used by later lines;
 *  - "expr =" gets its value (numbers, matrices, d/dx, ∫, lim, Σ, values of defined variables);
 *  - an equation in one unknown is solved; several equations sharing unknowns are solved as a system.
 * Lines are keyed by the ids of the strokes they were read from, so erasing ink forgets them.
 */
class LiveMath {

    sealed class Outcome {
        /** Show [node] after the "=" sign. */
        data class Answer(val node: MNode) : Outcome()
        /** Show [node] (x = …, y = …) beside the equation. [keys] are all lines that took part. */
        data class Solved(val node: MNode, val keys: List<Set<Long>>) : Outcome()
        /** A definition was stored. */
        object Stored : Outcome()
        /** Could not make sense of the line; [reason] is shown when the user taps the hint. */
        data class Unreadable(val reason: String) : Outcome()
        object Nothing : Outcome()
    }

    private data class Def(val name: String, val value: Expr)

    private val defs = LinkedHashMap<Set<Long>, Def>()
    private val equations = LinkedHashMap<Set<Long>, Statement.Relation>()

    val variables: Map<String, Expr> get() = defs.values.associate { it.name to it.value }

    /** Drops lines whose ink no longer exists. */
    fun forget(alive: Set<Long>) {
        defs.keys.removeAll { !alive.containsAll(it) }
        equations.keys.removeAll { !alive.containsAll(it) }
    }

    /** Lines read from overlapping ink replace each other. */
    private fun replaceLine(key: Set<Long>) {
        defs.keys.removeAll { it.any { id -> id in key } }
        equations.keys.removeAll { it.any { id -> id in key } }
    }

    fun process(key: Set<Long>, line: MNode): Outcome {
        replaceLine(key)
        val items = runCatching { Semantics.prepare(line) }.getOrElse { return Outcome.Unreadable(it.message ?: "") }
        if (items.isEmpty()) return Outcome.Nothing
        val last = items.last()
        if (last is MNode.Tok && last.text == "=") {
            if (items.size == 1) return Outcome.Nothing
            // "x =   y =" on one line: several questions
            val parts = split(items.dropLast(1)) { it is MNode.Tok && it.text == "=" }
            if (parts.size > 1 && parts.all { it.isNotEmpty() }) return several(parts)
            val lhs = runCatching { Semantics.expr(MNode.Row(items.dropLast(1))) }.getOrElse { return Outcome.Unreadable(it.message ?: "Could not read the left side") }
            return answer(lhs)
        }
        val st = runCatching { Semantics.statement(listOf(line)) }.getOrElse { return Outcome.Unreadable(it.message ?: "") }
        return when (st) {
            is Statement.Relation -> relation(key, st)
            is Statement.System -> st.relations.firstOrNull()?.let { relation(key, it) } ?: Outcome.Nothing
            else -> Outcome.Nothing
        }
    }

    private fun split(items: List<MNode>, sep: (MNode) -> Boolean): List<List<MNode>> {
        val out = ArrayList<List<MNode>>(); var cur = ArrayList<MNode>()
        for (it in items) if (sep(it)) { out.add(cur); cur = ArrayList() } else cur.add(it)
        out.add(cur)
        return out
    }

    private fun several(parts: List<List<MNode>>): Outcome {
        val nodes = ArrayList<MNode>()
        for (p in parts) {
            val e = runCatching { Semantics.expr(MNode.Row(p)) }.getOrElse { return Outcome.Unreadable(it.message ?: "") }
            val a = answer(e) as? Outcome.Answer ?: return Outcome.Unreadable("Could not work out ${MNode.Row(p).toPlain()}")
            if (nodes.isNotEmpty()) nodes += MNode.op(",")
            nodes += MNode.Row(p); nodes += MNode.op("="); nodes += a.node
        }
        return Outcome.Answer(MNode.Row(nodes))
    }

    private fun relation(key: Set<Long>, r: Statement.Relation): Outcome {
        if (!r.isEquation) {
            return runCatching {
                val sol = Solver.solve(Statement.Relation(r.op, resolve(r.lhs), resolve(r.rhs)))
                if (sol is Solution.Intervals) Outcome.Solved(sol.node, listOf(key)) else Outcome.Nothing
            }.getOrElse { Outcome.Nothing }
        }
        // definitions: a = 3, A = [[…]], f = x² is kept as an expression
        val lhs = r.lhs
        if (lhs is Expr.Sym && lhs.name !in CONSTANTS) {
            val value = runCatching { resolve(r.rhs) }.getOrNull()
            if (value != null && (value.containsMatrix() || value.freeSymbols().isEmpty())) {
                val v = if (value.containsMatrix()) Eval.matrix(value).toExpr() else Expr.Num(Eval.num(value))
                defs[key] = Def(lhs.name, v)
                return Outcome.Stored
            }
        }
        equations[key] = r
        return solveAround(key, r)
    }

    private fun unknowns(r: Statement.Relation): Set<String> {
        val defined = variables.keys
        return (r.lhs.freeSymbols() + r.rhs.freeSymbols()).filter { it !in defined }.toSet()
    }

    private fun solveAround(key: Set<Long>, r: Statement.Relation): Outcome {
        val unk = unknowns(r)
        if (unk.isEmpty()) return Outcome.Nothing
        val resolved = Statement.Relation("=", resolve(r.lhs), resolve(r.rhs))
        if (unk.size == 1) {
            val sol = runCatching { Solver.solve(resolved, unk.first()) }.getOrElse { return Outcome.Unreadable(it.message ?: "") }
            return when (sol) {
                is Solution.Roots -> rootsNode(sol)?.let { Outcome.Solved(it, listOf(key)) } ?: Outcome.Nothing
                else -> Outcome.Nothing
            }
        }
        // a system: collect equations connected to this one through shared unknowns
        val group = LinkedHashMap<Set<Long>, Statement.Relation>()
        group[key] = r
        var vars = unk
        var grown = true
        while (grown) {
            grown = false
            for ((k, e) in equations) if (k !in group) {
                val u = unknowns(e)
                if (u.any { it in vars }) { group[k] = e; vars = vars + u; grown = true }
            }
        }
        if (group.size < vars.size) return Outcome.Nothing // wait for more equations
        val sys = Statement.System(group.values.map { Statement.Relation("=", resolve(it.lhs), resolve(it.rhs)) })
        val res = runCatching { Solver.solveSystem(sys) }.getOrElse { return Outcome.Unreadable(it.message ?: "") }
        val vals = res.values ?: return Outcome.Solved(MNode.Tok(res.note.lowercase(), MNode.Kind.TEXT), group.keys.toList())
        val node = MNode.Row(res.variables.zip(vals).flatMapIndexed { i, (v, x) ->
            listOfNotNull(if (i > 0) MNode.op(",") else null, MNode.id(v), MNode.op("="), Typeset.number(x))
        })
        return Outcome.Solved(node, group.keys.toList())
    }

    private fun rootsNode(sol: Solution.Roots): MNode? {
        val v = MNode.id(sol.variable)
        if (sol.exact.isNotEmpty()) return MNode.Row(listOf(v, MNode.op("=")) + sol.exact.flatMapIndexed { i, n -> if (i > 0) listOf(MNode.op(","), n) else listOf(n) })
        val roots = sol.roots.filter { it.isReal }.ifEmpty { sol.roots }
        if (roots.isEmpty()) return MNode.Tok("no real solution", MNode.Kind.TEXT)
        return MNode.Row(listOf(v, MNode.op("=")) + roots.flatMapIndexed { i, z -> if (i > 0) listOf(MNode.op(","), Typeset.complex(z)) else listOf(Typeset.complex(z)) })
    }

    /** Substitutes defined variables and turns Aᵀ, A^T and A′ into transposes. */
    fun resolve(e: Expr): Expr {
        var r = e
        for ((name, v) in variables) r = r.subst(name, v)
        return fixMatrixOps(r)
    }

    private fun fixMatrixOps(e: Expr): Expr = when (e) {
        is Expr.Pow -> {
            val b = fixMatrixOps(e.base)
            if (b.containsMatrix() && e.exp is Expr.Sym && (e.exp as Expr.Sym).name == "T") Expr.call("transpose", b)
            else Expr.Pow(b, fixMatrixOps(e.exp))
        }
        is Expr.Add -> Expr.Add(e.terms.map { fixMatrixOps(it) })
        is Expr.Mul -> Expr.Mul(e.factors.map { fixMatrixOps(it) })
        is Expr.Call -> Expr.Call(e.fn, e.args.map { fixMatrixOps(it) })
        else -> e
    }

    private fun answer(raw: Expr): Outcome {
        val e = resolve(raw)
        return runCatching {
            when {
                e.containsMatrix() -> {
                    val v = Eval.valueOf(e, emptyMap())
                    Outcome.Answer(if (v is Matrix) (if (v.rows == 1 && v.cols == 1) Typeset.number(v[0, 0]) else Typeset.matrix(v)) else Typeset.number(v as Double))
                }
                e is Expr.Deriv -> Outcome.Answer(Typeset.node(Simplify.expand(Calculus.derivative(e.body, e.v, e.order))))
                e is Expr.Integral && e.lo == null -> {
                    val big = Calculus.integrate(e.body, e.v) ?: return Outcome.Unreadable("No elementary antiderivative; add limits for a number")
                    Outcome.Answer(Typeset.row(Typeset.node(big), MNode.op("+"), MNode.id("C")))
                }
                e.freeSymbols().isEmpty() -> {
                    val v = when (e) {
                        is Expr.Integral -> definite(e)
                        else -> Eval.num(e)
                    }
                    if (v.isNaN()) Outcome.Unreadable("This has no real value") else Outcome.Answer(Typeset.number(v))
                }
                else -> {
                    // unknowns: use equations on the page that pin them down
                    val unk = e.freeSymbols()
                    val sys = equations.values.filter { r -> unknowns(r).any { it in unk } }
                    val values = solvedValues(sys, unk)
                    if (values != null) Outcome.Answer(Typeset.number(Eval.num(e, values)))
                    else {
                        val s = Simplify.expand(e)
                        if (ExprPrinter.print(s) == ExprPrinter.print(Simplify.simplify(e)) && s == Simplify.simplify(raw)) Outcome.Nothing
                        else Outcome.Answer(Typeset.node(s))
                    }
                }
            }
        }.getOrElse { Outcome.Unreadable((it as? MathError)?.message ?: "Could not work this out") }
    }

    /** ∫ₐᵇ, exact from the antiderivative when it agrees with the numeric value. */
    private fun definite(e: Expr.Integral): Double {
        val a = Eval.num(e.lo!!); val b = Eval.num(e.hi!!)
        val num = Calculus.numericIntegral({ t -> Eval.num(e.body, mapOf(e.v to t)) }, a, b)
        val big = Calculus.integrate(e.body, e.v) ?: return num
        val exact = runCatching { Eval.num(big, mapOf(e.v to b)) - Eval.num(big, mapOf(e.v to a)) }.getOrNull() ?: return num
        return if (abs(exact - num) < 1e-6 * maxOf(1.0, abs(num))) exact else num
    }

    private fun solvedValues(sys: List<Statement.Relation>, unk: Set<String>): Map<String, Double>? {
        if (sys.isEmpty()) return null
        val all = sys.flatMap { unknowns(it) }.toSet()
        if (!all.containsAll(unk) || sys.size < all.size) return null
        val r = runCatching { Solver.solveSystem(Statement.System(sys.map { Statement.Relation("=", resolve(it.lhs), resolve(it.rhs)) })) }.getOrNull() ?: return null
        val vals = r.values ?: return null
        return r.variables.zip(vals).toMap()
    }
}
