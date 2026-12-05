package com.lungan.noteapp.math

import kotlin.math.abs

/** Something the user can do with the maths they wrote. */
data class MathAction(val id: String, val label: String, val group: String, val params: List<Param> = emptyList()) {
    data class Param(val key: String, val label: String, val default: String)
}

data class PlotSpec(val functions: List<Expr>, val variable: String, val points: List<Pair<Double, Double>> = emptyList(),
                    val line: Pair<Double, Double>? = null)

/** A computed answer, ready to show in the result sheet and to place on the page. */
data class MathResult(
    val title: String,
    /** The headline answer, typeset; this is what "Insert on page" writes in calligraphy. */
    val answer: MNode? = null,
    val extra: List<MNode> = emptyList(),
    val steps: List<Step> = emptyList(),
    val rows: List<StatRow> = emptyList(),
    val table: List<List<String>>? = null,
    val note: String? = null,
    val plot: PlotSpec? = null
)

object MathActions {

    private val P_ALPHA = MathAction.Param("alpha", "Significance level α", "0.05")

    fun suggest(s: Statement): List<MathAction> = when (s) {
        is Statement.Single -> suggestExpr(s.expr)
        is Statement.Relation -> {
            val vars = Simplify.simplify(Expr.sub(s.lhs, s.rhs)).freeSymbols().toList()
            val list = ArrayList<MathAction>()
            list += MathAction("solve", if (s.isEquation) "Solve" else "Solve inequality", "Algebra",
                if (vars.size > 1) listOf(MathAction.Param("var", "Solve for", Solver.preferredVariable(vars) ?: "x")) else emptyList())
            if (vars.size == 1) list += MathAction("plot", "Plot both sides", "Graph")
            list += MathAction("check", "Check (evaluate both sides)", "Algebra", vars.map { MathAction.Param(it, "Value of $it", "1") })
            list
        }
        is Statement.System -> listOf(MathAction("system", "Solve the system", "Algebra"), MathAction("plot", "Plot the equations", "Graph"))
        is Statement.DataList -> listOf(
            MathAction("describe", "Describe the data", "Statistics"),
            MathAction("t1", "One-sample t-test", "Statistics", listOf(MathAction.Param("mu", "Hypothesised mean μ₀", "0"), P_ALPHA)),
            MathAction("z1", "One-sample z-test", "Statistics", listOf(MathAction.Param("mu", "Hypothesised mean μ₀", "0"), MathAction.Param("sigma", "Known σ", "1"), P_ALPHA)),
            MathAction("gof", "Chi-square goodness of fit (equal expected)", "Statistics", listOf(P_ALPHA))
        )
        is Statement.DataSets -> {
            val g = s.groups
            val list = ArrayList<MathAction>()
            list += MathAction("describe", "Describe each group", "Statistics")
            if (g.size == 2) {
                list += MathAction("welch", "Two-sample t-test (Welch)", "Statistics", listOf(P_ALPHA))
                list += MathAction("pooled", "Two-sample t-test (equal variances)", "Statistics", listOf(P_ALPHA))
                if (g[0].size == g[1].size) {
                    list += MathAction("paired", "Paired t-test", "Statistics", listOf(P_ALPHA))
                    list += MathAction("regress", "Linear regression (line 1 = x, line 2 = y)", "Statistics", listOf(P_ALPHA))
                }
            }
            if (g.size >= 2) list += MathAction("anova1", "One-way ANOVA", "Statistics", listOf(P_ALPHA))
            if (g.size >= 2 && g.all { it.size == g[0].size && it.size >= 2 }) {
                list += MathAction("chiind", "Chi-square test of independence (rows × columns)", "Statistics", listOf(P_ALPHA))
                list += MathAction("anova2", "Two-way ANOVA (rows × columns, 1 per cell)", "Statistics", listOf(P_ALPHA))
            }
            if (g.size == 2 && g[0].size == g[1].size) list += MathAction("gof2", "Chi-square goodness of fit (line 1 observed, line 2 expected)", "Statistics", listOf(P_ALPHA))
            list
        }
    }

    private fun suggestExpr(e: Expr): List<MathAction> {
        if (e.containsMatrix()) {
            if (e is Expr.Mat) {
                val square = e.rows.size == e.rows[0].size
                val list = ArrayList<MathAction>()
                if (square) {
                    list += MathAction("det", "Determinant", "Matrix")
                    list += MathAction("inv", "Inverse", "Matrix")
                    list += MathAction("eigen", "Eigenvalues and eigenvectors", "Matrix")
                    list += MathAction("trace", "Trace", "Matrix")
                    list += MathAction("charpoly", "Characteristic polynomial", "Matrix")
                    list += MathAction("power", "Power Aⁿ", "Matrix", listOf(MathAction.Param("n", "n", "2")))
                }
                list += MathAction("transpose", "Transpose", "Matrix")
                list += MathAction("rref", "Row-reduce (RREF)", "Matrix")
                list += MathAction("rank", "Rank", "Matrix")
                return list
            }
            return listOf(MathAction("evalmatrix", "Calculate", "Matrix"))
        }
        val vars = e.freeSymbols().toList()
        val list = ArrayList<MathAction>()
        when (e) {
            is Expr.Deriv -> list += MathAction("simplify", "Differentiate", "Calculus")
            is Expr.Integral -> list += MathAction(if (e.lo != null) "evaluate" else "integrate", if (e.lo != null) "Evaluate the integral" else "Integrate", "Calculus")
            is Expr.Limit, is Expr.Series -> list += MathAction("evaluate", "Evaluate", "Calculus")
            else -> {}
        }
        if (vars.isEmpty()) {
            if (list.isEmpty()) list += MathAction("evaluate", "Calculate", "Arithmetic")
            list += MathAction("exact", "Exact form", "Arithmetic")
            return list
        }
        val v = Solver.preferredVariable(vars)!!
        val varParam = if (vars.size > 1) listOf(MathAction.Param("var", "Variable", v)) else emptyList()
        list += MathAction("simplify", "Simplify", "Algebra")
        list += MathAction("expand", "Expand", "Algebra")
        if (Polynomial.coefficients(e, v)?.let { it.size >= 3 } == true && vars.size == 1) list += MathAction("factor", "Factor / roots", "Algebra")
        list += MathAction("derivative", "Differentiate d/d$v", "Calculus", varParam)
        list += MathAction("integrate", "Integrate ∫ d$v", "Calculus", varParam)
        list += MathAction("definite", "Definite integral", "Calculus", varParam + listOf(MathAction.Param("a", "From", "0"), MathAction.Param("b", "To", "1")))
        list += MathAction("limit", "Limit", "Calculus", varParam + listOf(MathAction.Param("to", "As $v →", "0")))
        list += MathAction("taylor", "Taylor series", "Calculus", varParam + listOf(MathAction.Param("a", "About", "0"), MathAction.Param("n", "Order", "5")))
        list += MathAction("zero", "Solve = 0", "Algebra", varParam)
        list += MathAction("evalat", "Evaluate at…", "Arithmetic", vars.map { MathAction.Param(it, "$it =", "1") })
        if (vars.size == 1) list += MathAction("plot", "Plot", "Graph")
        return list
    }

    fun run(s: Statement, id: String, params: Map<String, String> = emptyMap()): MathResult {
        val alpha = params["alpha"]?.toDoubleOrNull() ?: 0.05
        fun numParam(k: String, d: Double): Double = params[k]?.let { p ->
            runCatching { Eval.num(Semantics.expr(TextParser.parseOne(p))) }.getOrNull() } ?: d
        return when (s) {
            is Statement.Single -> runExpr(s.expr, id, params, ::numParam)
            is Statement.Relation -> when (id) {
                "solve" -> solveResult(Solver.solve(s, params["var"]?.takeIf { it.isNotBlank() }))
                "plot" -> MathResult("Graph", plot = PlotSpec(listOf(s.lhs, s.rhs), Solver.preferredVariable(Expr.sub(s.lhs, s.rhs).freeSymbols().toList()) ?: "x"))
                "check" -> {
                    val env = s.lhs.freeSymbols().plus(s.rhs.freeSymbols()).associateWith { numParam(it, 1.0) }
                    val l = Eval.num(s.lhs, env); val r = Eval.num(s.rhs, env)
                    val ok = when (s.op) { "=" -> abs(l - r) < 1e-9 * maxOf(1.0, abs(l)); "<" -> l < r; ">" -> l > r; "≤" -> l <= r; "≥" -> l >= r; else -> abs(l - r) > 1e-12 }
                    MathResult("Check", Typeset.row(Typeset.number(l), MNode.op(s.op), Typeset.number(r)), note = if (ok) "True for these values ✓" else "Not true for these values ✗")
                }
                else -> throw MathError("Unknown action")
            }
            is Statement.System -> when (id) {
                "plot" -> MathResult("Graph", plot = PlotSpec(s.relations.mapNotNull { r ->
                    // y = f(x) lines: solve each for y when linear in y
                    runCatching { (Solver.solve(r, "y") as Solution.Roots).exact.firstOrNull()?.let { Semantics.expr(it) } }.getOrNull()
                }, "x"))
                else -> {
                    val r = Solver.solveSystem(s)
                    val answer = r.values?.let { vals ->
                        MNode.Row(r.variables.zip(vals).flatMapIndexed { i, (v, x) ->
                            listOfNotNull(if (i > 0) MNode.op(",") else null, MNode.id(v), MNode.op("="), Typeset.number(x)) })
                    }
                    MathResult("Linear system", answer, steps = r.steps, note = r.note)
                }
            }
            is Statement.DataList -> when (id) {
                "describe" -> MathResult("Descriptive statistics", rows = Stats.describe(s.values))
                "t1" -> testResult(Stats.oneSampleT(s.values, numParam("mu", 0.0), alpha = alpha))
                "z1" -> testResult(Stats.zTest(s.values, numParam("mu", 0.0), numParam("sigma", 1.0), alpha = alpha))
                "gof" -> testResult(Stats.chiSquareGof(s.values, alpha = alpha))
                else -> throw MathError("Unknown action")
            }
            is Statement.DataSets -> {
                val g = s.groups
                when (id) {
                    "describe" -> MathResult("Descriptive statistics", rows = g.flatMapIndexed { i, x ->
                        listOf(StatRow("— Group ${i + 1} —", "")) + Stats.describe(x).take(8) })
                    "welch" -> testResult(Stats.twoSampleT(g[0], g[1], equalVar = false, alpha = alpha))
                    "pooled" -> testResult(Stats.twoSampleT(g[0], g[1], equalVar = true, alpha = alpha))
                    "paired" -> testResult(Stats.pairedT(g[0], g[1], alpha = alpha))
                    "anova1" -> testResult(Stats.oneWayAnova(g, alpha))
                    "anova2" -> testResult(Stats.twoWayAnova(g.map { r -> r.map { listOf(it) } }, alpha))
                    "chiind" -> testResult(Stats.chiSquareIndependence(g, alpha))
                    "gof2" -> testResult(Stats.chiSquareGof(g[0], g[1], alpha))
                    "regress" -> {
                        val r = testResult(Stats.regressionTest(g[0], g[1], alpha))
                        val lr = Stats.linearRegression(g[0], g[1])
                        r.copy(plot = PlotSpec(listOf(Expr.add(Expr.n(lr.intercept), Expr.mul(Expr.n(lr.slope), Expr.Sym("x")))), "x",
                            points = g[0].zip(g[1])))
                    }
                    else -> throw MathError("Unknown action")
                }
            }
        }
    }

    private fun testResult(t: TestResult): MathResult {
        val head = listOfNotNull(
            StatRow(t.statisticName, Format.num(t.statistic)),
            t.df?.let { StatRow("Degrees of freedom", it) },
            StatRow("p-value", Format.p(t.pValue))
        )
        return MathResult(t.title, rows = head + t.rows, table = t.table, note = t.conclusion,
            answer = Typeset.row(MNode.id(t.statisticName.substringBefore(' ')), MNode.op("="), MNode.num(Format.num(t.statistic)),
                MNode.op(","), MNode.id("p"), MNode.op(if (t.pValue < 0.0001) "<" else "="), MNode.num(if (t.pValue < 0.0001) "0.0001" else Format.p(t.pValue))))
    }

    private fun solveResult(sol: Solution): MathResult = when (sol) {
        is Solution.Roots -> {
            val v = MNode.id(sol.variable)
            val answer: MNode? = when {
                sol.exact.isNotEmpty() -> MNode.Row(listOf(v, MNode.op("=")) + sol.exact.flatMapIndexed { i, n -> if (i > 0) listOf(MNode.op(","), n) else listOf(n) })
                sol.roots.isEmpty() -> null
                else -> MNode.Row(listOf(v, MNode.op("=")) + sol.roots.flatMapIndexed { i, z -> if (i > 0) listOf(MNode.op(","), Typeset.complex(z)) else listOf(Typeset.complex(z)) })
            }
            val decimals = if (sol.exact.isNotEmpty() && sol.roots.isNotEmpty()) "≈ " + sol.roots.joinToString(", ") { Format.complex(it) } else null
            MathResult("Solve for ${sol.variable}", answer ?: Typeset.row(MNode.Tok("no real solutions", MNode.Kind.TEXT)), steps = sol.steps, note = decimals)
        }
        is Solution.Intervals -> MathResult("Solve inequality", sol.node, note = sol.text)
        is Solution.Identity -> MathResult("Solve", MNode.Tok(if (sol.alwaysTrue) "true for every value" else "no solution", MNode.Kind.TEXT))
        is Solution.LinearSystem -> MathResult("System", note = sol.note)
    }

    private fun runExpr(e: Expr, id: String, params: Map<String, String>, numParam: (String, Double) -> Double): MathResult {
        val v = params["var"]?.takeIf { it.isNotBlank() } ?: Solver.preferredVariable(e.freeSymbols().toList()) ?: "x"
        val x = MNode.id(v)
        fun eq(lhs: MNode, rhs: Expr) = Typeset.row(lhs, MNode.op("="), Typeset.node(rhs))
        return when (id) {
            "evaluate" -> {
                val value = Eval.num(e)
                MathResult("Result", Typeset.row(Typeset.node(e), MNode.op("="), Typeset.number(value)), note = "≈ ${Format.num(value)}")
            }
            "exact" -> {
                val s = Simplify.simplify(e)
                val value = runCatching { Eval.num(e) }.getOrNull()
                MathResult("Exact form", Typeset.node(s), note = value?.let { "≈ ${Format.num(it)}" })
            }
            "simplify" -> {
                val s = Simplify.simplify(e)
                MathResult(if (e is Expr.Deriv) "Derivative" else "Simplified", Typeset.row(Typeset.node(e), MNode.op("="), Typeset.node(s)))
            }
            "expand" -> MathResult("Expanded", Typeset.node(Simplify.expand(e)))
            "factor" -> {
                val c = Polynomial.coefficients(e, v) ?: throw MathError("Not a polynomial in $v")
                val roots = Polynomial.roots(c)
                val lead = c.last()
                val factors = ArrayList<MNode>()
                if (lead != 1.0) factors.add(Typeset.number(lead))
                val real = roots.filter { it.isReal }
                for (r in real) factors.add(Typeset.paren(Typeset.node(Simplify.simplify(Expr.sub(Expr.Sym(v), Expr.n(r.re))))))
                val complexCount = roots.size - real.size
                if (complexCount > 0) {
                    // pair conjugates into real quadratics x² − 2re·x + |z|²
                    roots.filter { !it.isReal && it.im > 0 }.forEach { z ->
                        val q = Polynomial.toExpr(doubleArrayOf(z.re * z.re + z.im * z.im, -2 * z.re, 1.0), v)
                        factors.add(Typeset.paren(Typeset.node(q)))
                    }
                }
                MathResult("Factorised", MNode.Row(factors), note = "Roots: " + roots.joinToString(", ") { Format.complex(it) })
            }
            "derivative" -> {
                val d = Calculus.derivative(e, v)
                MathResult("Derivative", Typeset.row(MNode.Frac(MNode.id("d"), Typeset.row(MNode.id("d"), x)), Typeset.paren(Typeset.node(e)), MNode.op("="), Typeset.node(d)),
                    extra = listOf(Typeset.row(MNode.Frac(MNode.Scripts(MNode.id("d"), null, MNode.num("2")), Typeset.row(MNode.id("d"), MNode.Scripts(x, null, MNode.num("2")))), MNode.op("="),
                        Typeset.node(Calculus.derivative(d, v)))))
            }
            "integrate" -> {
                val body = if (e is Expr.Integral) e.body else e
                val iv = if (e is Expr.Integral) e.v else v
                val big = Calculus.integrate(body, iv) ?: throw MathError("No elementary antiderivative found. Try a definite integral, which is computed numerically.")
                MathResult("Antiderivative", Typeset.row(MNode.Big("∫", null, null), Typeset.node(body), MNode.id("d"), MNode.id(iv), MNode.op("="), Typeset.node(big), MNode.op("+"), MNode.id("C")))
            }
            "definite" -> {
                val a = numParam("a", 0.0); val b = numParam("b", 1.0)
                val value = Calculus.numericIntegral({ t -> Eval.num(e, mapOf(v to t)) }, a, b)
                val big = Calculus.integrate(e, v)
                val exact = big?.let { runCatching { Eval.num(it, mapOf(v to b)) - Eval.num(it, mapOf(v to a)) }.getOrNull() }
                val use = if (exact != null && abs(exact - value) < 1e-6 * maxOf(1.0, abs(value))) exact else value
                MathResult("Definite integral", Typeset.row(MNode.Big("∫", Typeset.number(a), Typeset.number(b)), Typeset.node(e), MNode.id("d"), x, MNode.op("="), Typeset.number(use)),
                    steps = if (big != null) listOf(Step("Antiderivative", Typeset.node(big)), Step("Evaluate F(b) − F(a)")) else listOf(Step("Computed numerically (adaptive Gauss–Kronrod)")),
                    note = "≈ ${Format.num(use)}", plot = PlotSpec(listOf(e), v))
            }
            "limit" -> {
                val to = numParam("to", 0.0)
                val l = Calculus.numericLimit({ t -> Eval.num(e, mapOf(v to t)) }, to)
                MathResult("Limit", Typeset.row(MNode.Big("lim", Typeset.row(x, MNode.op("→"), Typeset.number(to)), null), Typeset.node(e), MNode.op("="), Typeset.number(l)),
                    note = if (l.isNaN()) "The one-sided limits differ, so the limit does not exist" else null)
            }
            "taylor" -> {
                val a = numParam("a", 0.0); val n = numParam("n", 5.0).toInt().coerceIn(1, 12)
                val t = Calculus.taylor(e, v, a, n)
                MathResult("Taylor series (order $n about ${Format.plain(a)})", Typeset.row(Typeset.node(t), MNode.op("+"), MNode.id("…")), plot = PlotSpec(listOf(e, t), v))
            }
            "zero" -> solveResult(Solver.solve(Statement.Relation("=", e, Expr.ZERO), v))
            "evalat" -> {
                val env = e.freeSymbols().associateWith { numParam(it, 1.0) }
                val value = Eval.num(e, env)
                MathResult("Value", Typeset.row(Typeset.node(e), MNode.op("="), Typeset.number(value)),
                    note = env.entries.joinToString { "${it.key} = ${Format.plain(it.value)}" })
            }
            "plot" -> MathResult("Graph", plot = PlotSpec(listOf(e), v))
            "evalmatrix" -> {
                val m = Eval.matrix(e)
                MathResult("Result", Typeset.matrix(m))
            }
            "det", "inv", "transpose", "rref", "rank", "trace", "eigen", "charpoly", "power" -> matrixResult(Eval.matrix(e), id, numParam("n", 2.0).toInt())
            else -> throw MathError("Unknown action")
        }
    }

    private fun matrixResult(m: Matrix, id: String, n: Int): MathResult {
        val a = MNode.id("A")
        fun eq(lhs: MNode, rhs: MNode) = Typeset.row(lhs, MNode.op("="), rhs)
        return when (id) {
            "det" -> MathResult("Determinant", eq(Typeset.row(MNode.fn("det"), a), Typeset.number(m.det())), extra = listOf(Typeset.matrix(m)))
            "inv" -> MathResult("Inverse", eq(MNode.Scripts(a, null, Typeset.row(MNode.op("−"), MNode.num("1"))), Typeset.matrix(m.inverse())),
                note = "det A = ${Format.plain(m.det())}")
            "transpose" -> MathResult("Transpose", eq(MNode.Scripts(a, null, MNode.id("T")), Typeset.matrix(m.transpose())))
            "rref" -> MathResult("Reduced row echelon form", Typeset.matrix(m.rref()), note = "Rank ${m.rank()}")
            "rank" -> MathResult("Rank", eq(Typeset.row(MNode.fn("rank"), a), MNode.num(m.rank().toString())))
            "trace" -> MathResult("Trace", eq(Typeset.row(MNode.fn("tr"), a), Typeset.number(m.trace())))
            "power" -> MathResult("Power", eq(MNode.Scripts(a, null, MNode.num(n.toString())), Typeset.matrix(m.power(n))))
            "charpoly" -> {
                val c = m.characteristicPolynomial()
                MathResult("Characteristic polynomial", eq(Typeset.row(MNode.fn("det"), Typeset.paren(Typeset.row(MNode.id("λ"), MNode.id("I"), MNode.op("−"), a))),
                    Typeset.node(Polynomial.toExpr(c, "λ"))))
            }
            "eigen" -> {
                val vals = m.eigenvalues()
                val lines = ArrayList<MNode>()
                val distinct = vals.distinctBy { (it.re * 1e8).toLong() to (it.im * 1e8).toLong() }
                for ((i, z) in distinct.withIndex()) {
                    val lam = MNode.Scripts(MNode.id("λ"), MNode.num("${i + 1}"), null)
                    val vec = if (z.isReal) m.eigenvector(z.re) else null
                    lines += if (vec != null) Typeset.row(lam, MNode.op("="), Typeset.complex(z), MNode.op(","), MNode.Scripts(MNode.id("v"), MNode.num("${i + 1}"), null), MNode.op("="),
                        MNode.Matrix(vec.map { listOf(Typeset.number(it)) }, '('))
                    else Typeset.row(lam, MNode.op("="), Typeset.complex(z))
                }
                MathResult("Eigenvalues", Typeset.row(MNode.id("λ"), MNode.op("="), MNode.Row(vals.flatMapIndexed { i, z -> if (i > 0) listOf(MNode.op(","), Typeset.complex(z)) else listOf(Typeset.complex(z)) })),
                    extra = lines, steps = listOf(Step("Characteristic polynomial", Typeset.node(Polynomial.toExpr(m.characteristicPolynomial(), "λ")))))
            }
            else -> throw MathError("Unknown action")
        }
    }
}
