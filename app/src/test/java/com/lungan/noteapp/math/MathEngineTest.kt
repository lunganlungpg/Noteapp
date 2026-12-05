package com.lungan.noteapp.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

class MathEngineTest {

    private fun st(s: String) = Semantics.statement(TextParser.parse(s))
    private fun ex(s: String) = (st(s) as Statement.Single).expr
    private fun num(s: String) = Eval.num(ex(s))
    private fun simp(s: String) = ExprPrinter.print(Simplify.simplify(ex(s)))
    private fun d(s: String) = Calculus.derivative(ex(s), "x")
    private fun at(e: Expr, x: Double) = Eval.num(e, mapOf("x" to x))

    // ---- parsing and evaluation ---------------------------------------------

    @Test fun arithmeticAndPrecedence() {
        assertEquals(14.0, num("2+3*4"), 1e-12)
        assertEquals(20.0, num("(2+3)4"), 1e-12)
        assertEquals(-9.0, num("-3^2"), 1e-12)
        assertEquals(512.0, num("2^3^2"), 1e-12)
        assertEquals(0.5, num("1/2"), 1e-12)
        assertEquals(120.0, num("5!"), 1e-9)
        assertEquals(3.0, num("sqrt(9)"), 1e-12)
        assertEquals(2.0, num("root(8,3)"), 1e-12)
        assertEquals(1.0, num("sin(pi/2)"), 1e-12)
        assertEquals(3.0, num("log_2(8)"), 1e-12)
        assertEquals(1.0, num("ln(e)"), 1e-12)
        assertEquals(5.0, num("|3-8|"), 1e-12)
    }

    @Test fun latexInput() {
        assertEquals(0.75, num("\\frac{3}{4}"), 1e-12)
        assertEquals(3.0, num("\\sqrt[3]{27}"), 1e-12)
        assertEquals(1.0 / 3, num("\\int_0^1 x^2 dx"), 1e-10)
        assertEquals(55.0, num("\\sum_{n=1}^{10} n"), 1e-9)
        assertEquals(-2.0, num("\\begin{vmatrix}1&2\\\\3&4\\end{vmatrix}"), 1e-12)
    }

    @Test fun functionPowerConvention() {
        // sin(x)^2 is (sin x)², not sin(x²)
        val e = ex("sin(x)^2")
        assertEquals(sin(0.7).pow(2), at(e, 0.7), 1e-12)
        val inv = ex("sin^-1(x)")
        assertEquals(asin(0.3), at(inv, 0.3), 1e-12)
    }

    @Test fun implicitMultiplication() {
        assertEquals(4.0, at(ex("2x(x+1)"), 1.0), 1e-12)
        assertEquals(sin(2 * 0.4), at(ex("sin 2x"), 0.4), 1e-12)
        assertEquals(sin(0.4) + 1, at(ex("sin x + 1"), 0.4), 1e-12)
    }

    // ---- simplification ------------------------------------------------------

    @Test fun simplifyCollectsLikeTerms() {
        assertEquals("((5*x) + 3)", simp("2x + 3 + 3x"))
        assertEquals("0", simp("x - x"))
        assertEquals("x^5", simp("x^2 * x^3"))
        assertEquals("(2*2^1/2)", simp("sqrt(8)"))
        assertEquals("(x^2 + (2*x) + 1)", ExprPrinter.print(Simplify.expand(ex("(x+1)^2"))))
    }

    @Test fun typesetRoundTrip() {
        val n = Typeset.node(Simplify.simplify(ex("x/2 + 3/4")))
        assertTrue(n.toLatex(), n.toLatex().contains("\\frac"))
        assertEquals("\\frac{1}{2}", Typeset.number(0.5).toLatex())
        assertEquals("\\frac{\\pi }{4}", Typeset.number(PI / 4).toLatex())
    }

    // ---- calculus ------------------------------------------------------------

    @Test fun derivatives() {
        val cases = mapOf(
            "x^3" to { x: Double -> 3 * x * x },
            "sin(x)cos(x)" to { x: Double -> cos(2 * x) },
            "e^(2x)" to { x: Double -> 2 * exp(2 * x) },
            "ln(x^2+1)" to { x: Double -> 2 * x / (x * x + 1) },
            "x^x" to { x: Double -> x.pow(x) * (ln(x) + 1) },
            "atan(x)" to { x: Double -> 1 / (1 + x * x) },
            "sqrt(x)" to { x: Double -> 0.5 / sqrt(x) },
            "tan(3x)" to { x: Double -> 3 / cos(3 * x).pow(2) }
        )
        for ((f, df) in cases) for (x in listOf(0.3, 1.1, 2.0)) assertEquals("d/dx $f at $x", df(x), at(d(f), x), 1e-9)
        assertEquals(6.0, at(Calculus.derivative(ex("x^3"), "x", 2), 1.0), 1e-12)
        // written as d/dx
        assertEquals(2 * 1.5, Eval.num(ex("d/dx x^2"), mapOf("x" to 1.5)), 1e-12)
    }

    @Test fun antiderivativesCheckByDifferentiation() {
        val fs = listOf("x^2", "3x^2 + 2x + 1", "sin(x)", "cos(3x)", "e^(2x)", "1/x", "x e^x", "x sin(x)", "ln(x)",
            "1/(1+x^2)", "(2x+1)^3", "sec(x)^2", "1/sqrt(1-x^2)", "x^2 ln(x)", "2^x")
        for (f in fs) {
            val e = ex(f)
            val big = Calculus.integrate(e, "x")
            assertTrue("no antiderivative for $f", big != null)
            val back = Calculus.derivative(big!!, "x")
            for (x in listOf(0.3, 0.7)) assertEquals("∫ $f", at(e, x), at(back, x), 1e-8)
        }
    }

    @Test fun definiteIntegralsAndLimits() {
        assertEquals(2.0, num("int_0^pi sin(x) dx"), 1e-10)
        assertEquals(sqrt(PI), num("int_{-inf}^{inf} e^(-x^2) dx"), 1e-8)
        assertEquals(1.0, num("int_1^inf 1/x^2 dx"), 1e-8)
        assertEquals(1.0, num("lim_{x->0} sin(x)/x"), 1e-6)
        assertEquals(E, num("lim_{x->inf} (1+1/x)^x"), 1e-4)
        assertEquals(PI * PI / 6, num("sum_{n=1}^{inf} 1/n^2"), 1e-9)
        assertEquals(ln(2.0), num("sum_{n=1}^{inf} (-1)^(n+1)/n"), 1e-9)
        assertEquals(2.0, num("sum_{n=0}^{inf} 1/2^n"), 1e-12)
        var diverged = false
        try { num("sum_{n=1}^{inf} 1/n") } catch (e: MathError) { diverged = true }
        assertTrue("harmonic series must be reported as divergent", diverged)
    }

    @Test fun taylorSeries() {
        val t = Calculus.taylor(ex("e^x"), "x", 0.0, 5)
        assertEquals(exp(0.2), at(t, 0.2), 1e-5)
    }

    // ---- solving -------------------------------------------------------------

    private fun roots(s: String) = (Solver.solve(st(s) as Statement.Relation) as Solution.Roots).roots

    @Test fun linearAndQuadratic() {
        assertEquals(listOf(Complex(2.5)), roots("2x - 5 = 0"))
        assertEquals(listOf(Complex(-4.0), Complex(1.0)), roots("x^2 + 3x - 4 = 0"))
        val c = roots("x^2 + 2x + 5 = 0")
        assertEquals(-1.0, c[0].re, 1e-12); assertEquals(2.0, abs(c[0].im), 1e-12)
        val exact = (Solver.solve(st("x^2 - 2x - 1 = 0") as Statement.Relation) as Solution.Roots).exact
        assertEquals("1\\pm \\sqrt{2}", exact[0].toLatex())
    }

    @Test fun higherDegreeAndNumeric() {
        val r = roots("x^3 - 6x^2 + 11x - 6 = 0").map { it.re }
        assertEquals(listOf(1.0, 2.0, 3.0), r)
        val q = roots("x^4 = 1")
        assertEquals(4, q.size)
        assertEquals(2, q.count { it.isReal })
        val tr = roots("cos(x) = x").map { it.re }
        assertEquals(0.7390851332, tr.single(), 1e-9)
    }

    @Test fun inequalities() {
        val s = Solver.solve(st("x^2 - 4 < 0") as Statement.Relation) as Solution.Intervals
        assertEquals("(−2, 2)", s.text)
        val t = Solver.solve(st("x^2 >= 9") as Statement.Relation) as Solution.Intervals
        assertEquals("(−∞, −3] ∪ [3, ∞)", t.text)
    }

    @Test fun linearSystems() {
        val s = st("x + y = 3\n x - y = 1") as Statement.System
        val r = Solver.solveSystem(s)
        assertEquals(listOf("x", "y"), r.variables)
        assertEquals(listOf(2.0, 1.0), r.values)
        val three = Solver.solveSystem(st("2x + y - z = 8; -3x - y + 2z = -11; -2x + y + 2z = -3") as Statement.System)
        assertEquals(listOf(2.0, 3.0, -1.0), three.values)
        val none = Solver.solveSystem(st("x + y = 1; x + y = 2") as Statement.System)
        assertEquals(null, none.values)
    }

    @Test fun solveForOneOfSeveralVariables() {
        val r = Solver.solve(st("2a + 3b = 12") as Statement.Relation, "b") as Solution.Roots
        assertEquals(2.0, Eval.num(Semantics.expr(r.exact[0]), mapOf("a" to 3.0)), 1e-12)
    }

    // ---- matrices --------------------------------------------------------------

    private val n = Matrix.of(listOf(listOf(2.0, -1.0, 0.0), listOf(1.0, 3.0, 4.0), listOf(0.0, 5.0, -2.0)))

    @Test fun matrixBasics() {
        assertEquals(-54.0, n.det(), 1e-9)
        val inv = n.inverse()
        assertEquals(0.4814814814814815, inv[0, 0], 1e-12)
        assertEquals(-0.12962962962962962, inv[2, 2], 1e-12)
        assertEquals(Matrix.identity(3), n * inv)
        assertEquals(3, n.rank())
        assertEquals(1, Matrix.of(listOf(listOf(1.0, 2.0), listOf(2.0, 4.0))).rank())
        assertEquals(Matrix.of(listOf(listOf(7.0, 10.0), listOf(15.0, 22.0))), Matrix.of(listOf(listOf(1.0, 2.0), listOf(3.0, 4.0))).power(2))
    }

    @Test fun eigenvalues() {
        val m = Matrix.of(listOf(listOf(4.0, 1.0, 2.0), listOf(1.0, 3.0, 0.0), listOf(2.0, 0.0, 5.0)))
        val e = m.eigenvalues().map { it.re }
        assertEquals(1.8548973087995744, e[0], 1e-9); assertEquals(6.669079088282289, e[2], 1e-9)
        val en = n.eigenvalues().map { it.re }.sorted()
        assertEquals(-4.58502106, en[0], 1e-7); assertEquals(5.40671461, en[2], 1e-7)
        val rot = Matrix.of(listOf(listOf(0.0, -1.0), listOf(1.0, 0.0))).eigenvalues()
        assertTrue(rot.all { !it.isReal && abs(abs(it.im) - 1) < 1e-9 })
        val v = m.eigenvector(e[2])!!
        val mv = m * Matrix(3, 1) { i, _ -> v[i] }
        for (i in 0 until 3) assertEquals(e[2] * v[i], mv[i, 0], 1e-6)
    }

    @Test fun matrixExpressions() {
        val p = Eval.matrix(ex("[[1,2],[3,4]] * [[0,1],[1,0]]"))
        assertEquals(Matrix.of(listOf(listOf(2.0, 1.0), listOf(4.0, 3.0))), p)
        assertEquals(-2.0, num("det [[1,2],[3,4]]"), 1e-12)
    }

    // ---- statistics --------------------------------------------------------------

    private val a = listOf(12.1, 14.3, 11.8, 15.2, 13.9, 12.7, 14.8, 13.1)
    private val b = listOf(10.9, 12.2, 11.5, 10.1, 12.8, 11.0, 11.9)
    private val c = listOf(14.0, 15.5, 13.8, 16.1, 15.0, 14.6)

    @Test fun distributions() {
        assertEquals(0.9031995154143897, Dist.normalCdf(1.3), 1e-12)
        assertEquals(1.959963984540054, Dist.normalInv(0.975), 1e-9)
        assertEquals(0.9630644018935387, Dist.tCdf(2.1, 7.0), 1e-10)
        assertEquals(2.364624251592784, Dist.tInv(0.975, 7.0), 1e-8)
        assertEquals(0.8422755496033374, Dist.chi2Cdf(5.2, 3.0), 1e-10)
        assertEquals(0.8908452876049937, Dist.fCdf(2.5, 3.0, 12.0), 1e-10)
        assertEquals(9.487729036781154, Dist.chi2Inv(0.95, 4.0), 1e-7)
        assertEquals(3.682320343673241, Dist.fInv(0.95, 2.0, 15.0), 1e-7)
        assertEquals(120.0, Special.gamma(6.0), 1e-9)
        assertEquals(sqrt(PI), Special.gamma(0.5), 1e-12)
    }

    @Test fun tTests() {
        val t1 = Stats.oneSampleT(a, 13.0)
        assertEquals(1.0985137249685324, t1.statistic, 1e-10); assertEquals(0.3083215202382517, t1.pValue, 1e-10)
        val w = Stats.twoSampleT(a, b)
        assertEquals(3.5734056449269467, w.statistic, 1e-10); assertEquals(0.0035613940304160953, w.pValue, 1e-10)
        val p = Stats.twoSampleT(a, b, equalVar = true)
        assertEquals(3.4932525106861085, p.statistic, 1e-10); assertEquals(0.003965021257270229, p.pValue, 1e-10)
        val pr = Stats.pairedT(a.take(7), b)
        assertEquals(3.461098492236765, pr.statistic, 1e-10); assertEquals(0.013449220043758862, pr.pValue, 1e-10)
    }

    @Test fun anova() {
        val r = Stats.oneWayAnova(listOf(a, b, c))
        assertEquals(16.90059281715717, r.statistic, 1e-9); assertEquals(7.385760921515935e-05, r.pValue, 1e-12)
        val two = Stats.twoWayAnova(listOf(
            listOf(listOf(4.1, 4.5), listOf(5.2, 5.0), listOf(6.3, 6.9)),
            listOf(listOf(3.9, 3.6), listOf(4.8, 5.3), listOf(7.1, 7.4))))
        assertEquals("104.525", two.table!![2][4])
        assertEquals("0.010101", two.table!![1][4])
        assertEquals("4.40404", two.table!![3][4])
        val noRep = Stats.twoWayAnova(listOf(listOf(4.1, 5.2, 6.3), listOf(3.9, 4.8, 7.1), listOf(4.4, 5.5, 6.0)).map { r -> r.map { listOf(it) } })
        assertEquals("16.3319", noRep.table!![2][4])
        assertEquals("0.0119", noRep.table!![2][5])
    }

    @Test fun chiSquareAndRegression() {
        val g = Stats.chiSquareGof(listOf(18.0, 22.0, 30.0, 30.0), listOf(25.0, 25.0, 25.0, 25.0))
        assertEquals(4.32, g.statistic, 1e-12); assertEquals(0.22891886433610517, g.pValue, 1e-10)
        val ind = Stats.chiSquareIndependence(listOf(listOf(20.0, 15.0, 25.0), listOf(30.0, 35.0, 15.0)))
        assertEquals(9.84375, ind.statistic, 1e-10); assertEquals(0.007285457798938987, ind.pValue, 1e-10)
        val lr = Stats.linearRegression(listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0), listOf(2.1, 3.9, 6.2, 7.8, 10.1, 12.2, 13.8, 16.1))
        assertEquals(1.9976190476190478, lr.slope, 1e-12); assertEquals(0.0357142857142847, lr.intercept, 1e-10)
        assertEquals(0.999419474795813, lr.r, 1e-12); assertEquals(4.888933612558556e-10, lr.pSlope, 1e-14)
        assertEquals(0.02780044426688687, lr.seSlope, 1e-12); assertEquals(0.14038536208104183, lr.seIntercept, 1e-12)
    }

    @Test fun descriptive() {
        val rows = Stats.describe(a).associate { it.label to it.value }
        assertEquals("13.4875", rows["Mean"])
        assertEquals("12.55 / 14.425", rows["Q1 / Q3"])
        assertEquals("−0.0128492", rows["Skewness"])
        assertEquals("−1.54986", rows["Excess kurtosis"])
        assertEquals(Statement.DataList(listOf(3.0, 5.0, 8.0, 13.0)), st("3, 5, 8, 13"))
    }

    @Test fun formatting() {
        assertEquals("1/3", Format.plain(1.0 / 3))
        assertEquals("−7/4", Format.plain(-1.75))
        assertEquals("0.333333".length, Format.num(1.0 / 3).length)
        assertEquals("1.5×10⁻⁷", Format.num(1.5e-7))
        assertEquals("< 0.0001", Format.p(7.3e-5))
        assertEquals("2 + i", Format.complex(Complex(2.0, 1.0)))
        assertEquals("−3i", Format.complex(Complex(0.0, -3.0)))
    }
}

class MathActionsTest {
    private fun st(s: String) = Semantics.statement(TextParser.parse(s))

    @Test fun everySuggestedActionRuns() {
        val inputs = listOf("x^2 + 3x - 4", "sin(x)/x", "2x - 5 = 3", "x^2 - 4 < 0", "x + y = 3\nx - y = 1", "[[2,1],[1,3]]",
            "[[1,2],[3,4]]*[[0,1],[1,0]]", "3, 5, 8, 13, 21", "1,2,3,4,5\n2.1,3.9,6.2,8.1,9.8", "4,5,6\n7,8,9\n5,5,6",
            "int_0^1 x^2 dx", "d/dx x^3", "2+3*4", "a x + b = c")
        for (s in inputs) {
            val stmt = st(s)
            val actions = MathActions.suggest(stmt)
            org.junit.Assert.assertTrue("no actions for $s", actions.isNotEmpty())
            for (a in actions) {
                try {
                    val r = MathActions.run(stmt, a.id, a.params.associate { it.key to it.default })
                    org.junit.Assert.assertTrue("empty result for $s / ${a.id}", r.answer != null || r.rows.isNotEmpty() || r.plot != null || r.note != null)
                    r.answer?.toLatex()
                } catch (e: AssertionError) { throw e
                } catch (e: RuntimeException) {
                    if (e !is MathError) throw AssertionError("$s / ${a.id}: $e")
                    // some actions legitimately have no answer (e.g. an integral with no closed form), but they must say why
                    org.junit.Assert.assertTrue("blank error for $s / ${a.id}", !e.message.isNullOrBlank())
                }
            }
        }
    }

    @Test fun quadraticSolveShowsSteps() {
        val r = MathActions.run(st("x^2 + 3x - 4 = 0"), "solve")
        org.junit.Assert.assertEquals("x=-4,1", r.answer!!.toLatex().replace(" ", ""))
        org.junit.Assert.assertEquals(3, r.steps.size)
    }
}
