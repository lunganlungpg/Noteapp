package com.lungan.noteapp.math

import kotlin.math.*

/** Special functions behind the probability distributions. */
object Special {
    private val LANCZOS = doubleArrayOf(0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
        -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7)

    fun lnGamma(x: Double): Double {
        if (x < 0.5) return ln(PI / abs(sin(PI * x))) - lnGamma(1 - x)
        val z = x - 1
        var s = LANCZOS[0]
        for (i in 1 until 9) s += LANCZOS[i] / (z + i)
        val t = z + 7.5
        return 0.5 * ln(2 * PI) + (z + 0.5) * ln(t) - t + ln(s)
    }

    fun gamma(x: Double): Double {
        if (x == floor(x) && x <= 0) return Double.NaN
        if (x == floor(x) && x <= 171) { var f = 1.0; for (k in 2 until x.toInt()) f *= k; return f }
        if (x < 0.5) return PI / (sin(PI * x) * gamma(1 - x))
        return exp(lnGamma(x))
    }

    /** Regularised lower incomplete gamma P(a, x). */
    fun gammaP(a: Double, x: Double): Double {
        if (x <= 0) return 0.0
        if (x < a + 1) {
            var sum = 1 / a; var term = sum; var n = a
            repeat(1000) { n += 1; term *= x / n; sum += term; if (abs(term) < abs(sum) * 1e-16) return sum * exp(-x + a * ln(x) - lnGamma(a)) }
            return sum * exp(-x + a * ln(x) - lnGamma(a))
        }
        return 1 - gammaQcf(a, x)
    }

    private fun gammaQcf(a: Double, x: Double): Double {
        var b = x + 1 - a; var c = 1 / 1e-300; var d = 1 / b; var h = d
        for (i in 1..1000) {
            val an = -i * (i - a); b += 2
            d = an * d + b; if (abs(d) < 1e-300) d = 1e-300
            c = b + an / c; if (abs(c) < 1e-300) c = 1e-300
            d = 1 / d; val del = d * c; h *= del
            if (abs(del - 1) < 1e-16) break
        }
        return exp(-x + a * ln(x) - lnGamma(a)) * h
    }

    /** Regularised incomplete beta I_x(a, b). */
    fun betaI(a: Double, b: Double, x: Double): Double {
        if (x <= 0) return 0.0
        if (x >= 1) return 1.0
        val bt = exp(lnGamma(a + b) - lnGamma(a) - lnGamma(b) + a * ln(x) + b * ln(1 - x))
        return if (x < (a + 1) / (a + b + 2)) bt * betaCf(a, b, x) / a else 1 - bt * betaCf(b, a, 1 - x) / b
    }

    private fun betaCf(a: Double, b: Double, x: Double): Double {
        val qab = a + b; val qap = a + 1; val qam = a - 1
        var c = 1.0; var d = 1 - qab * x / qap
        if (abs(d) < 1e-300) d = 1e-300
        d = 1 / d; var h = d
        for (m in 1..3000) {
            val m2 = 2 * m
            var aa = m * (b - m) * x / ((qam + m2) * (a + m2))
            d = 1 + aa * d; if (abs(d) < 1e-300) d = 1e-300
            c = 1 + aa / c; if (abs(c) < 1e-300) c = 1e-300
            d = 1 / d; h *= d * c
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2))
            d = 1 + aa * d; if (abs(d) < 1e-300) d = 1e-300
            c = 1 + aa / c; if (abs(c) < 1e-300) c = 1e-300
            d = 1 / d; val del = d * c; h *= del
            if (abs(del - 1) < 1e-16) break
        }
        return h
    }

    fun erf(x: Double): Double = if (x >= 0) gammaP(0.5, x * x) else -gammaP(0.5, x * x)
}

object Dist {
    fun normalCdf(z: Double): Double = 0.5 * (1 + Special.erf(z / sqrt(2.0)))
    fun normalPdf(z: Double): Double = exp(-0.5 * z * z) / sqrt(2 * PI)

    /** Inverse normal CDF (Acklam), refined by one Halley step. */
    fun normalInv(p: Double): Double {
        if (p <= 0) return Double.NEGATIVE_INFINITY
        if (p >= 1) return Double.POSITIVE_INFINITY
        val a = doubleArrayOf(-39.69683028665376, 220.9460984245205, -275.9285104469687, 138.3577518672690, -30.66479806614716, 2.506628277459239)
        val b = doubleArrayOf(-54.47609879822406, 161.5858368580409, -155.6989798598866, 66.80131188771972, -13.28068155288572)
        val c = doubleArrayOf(-7.784894002430293e-3, -0.3223964580411365, -2.400758277161838, -2.549732539343734, 4.374664141464968, 2.938163982698783)
        val d = doubleArrayOf(7.784695709041462e-3, 0.3224671290700398, 2.445134137142996, 3.754408661907416)
        val pl = 0.02425
        var x = when {
            p < pl -> { val q = sqrt(-2 * ln(p)); (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1) }
            p > 1 - pl -> { val q = sqrt(-2 * ln(1 - p)); -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1) }
            else -> { val q = p - 0.5; val r = q * q; (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q / (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1) }
        }
        val e = normalCdf(x) - p
        val u = e * sqrt(2 * PI) * exp(x * x / 2)
        x -= u / (1 + x * u / 2)
        return x
    }

    fun tCdf(t: Double, df: Double): Double {
        val x = df / (df + t * t)
        val tail = 0.5 * Special.betaI(df / 2, 0.5, x)
        return if (t >= 0) 1 - tail else tail
    }

    fun chi2Cdf(x: Double, k: Double): Double = if (x <= 0) 0.0 else Special.gammaP(k / 2, x / 2)

    fun fCdf(f: Double, d1: Double, d2: Double): Double = if (f <= 0) 0.0 else Special.betaI(d1 / 2, d2 / 2, d1 * f / (d1 * f + d2))

    /** Generic inverse by bisection on a monotone CDF. */
    fun inverse(cdf: (Double) -> Double, p: Double, lo0: Double, hi0: Double): Double {
        var lo = lo0; var hi = hi0
        while (cdf(hi) < p) hi *= 2
        repeat(200) { val m = (lo + hi) / 2; if (cdf(m) < p) lo = m else hi = m }
        return (lo + hi) / 2
    }

    fun tInv(p: Double, df: Double) = inverse({ tCdf(it, df) }, p, -1e3, 1e3)
    fun chi2Inv(p: Double, k: Double) = inverse({ chi2Cdf(it, k) }, p, 0.0, max(10.0, 4 * k))
    fun fInv(p: Double, d1: Double, d2: Double) = inverse({ fCdf(it, d1, d2) }, p, 0.0, 100.0)
}

enum class Tail(val label: String) { TWO("two-sided"), LESS("less than"), GREATER("greater than") }

/** One labelled number in a result table. */
data class StatRow(val label: String, val value: String)

data class TestResult(
    val title: String,
    val statisticName: String,
    val statistic: Double,
    val df: String?,
    val pValue: Double,
    val rows: List<StatRow>,
    val conclusion: String,
    val table: List<List<String>>? = null
)

object Stats {

    // ---- descriptive --------------------------------------------------------

    fun mean(x: List<Double>) = x.sum() / x.size

    fun variance(x: List<Double>, sample: Boolean = true): Double {
        val m = mean(x); val ss = x.sumOf { (it - m) * (it - m) }
        return ss / (x.size - if (sample) 1 else 0)
    }

    fun sd(x: List<Double>, sample: Boolean = true) = sqrt(variance(x, sample))

    /** Quantile with linear interpolation (type 7, the default in R and NumPy). */
    fun quantile(x: List<Double>, q: Double): Double {
        val s = x.sorted(); val h = (s.size - 1) * q
        val lo = floor(h).toInt(); val hi = ceil(h).toInt()
        return s[lo] + (h - lo) * (s[hi] - s[lo])
    }

    fun median(x: List<Double>) = quantile(x, 0.5)

    fun modes(x: List<Double>): List<Double> {
        val counts = x.groupingBy { it }.eachCount()
        val top = counts.values.maxOrNull() ?: return emptyList()
        return if (top == 1) emptyList() else counts.filter { it.value == top }.keys.sorted()
    }

    fun describe(x: List<Double>): List<StatRow> {
        if (x.size < 2) throw MathError("Need at least two values")
        val n = x.size; val m = mean(x); val s = sd(x)
        val skew = x.sumOf { ((it - m) / s).pow(3) } * n / ((n - 1.0) * (n - 2.0)).coerceAtLeast(1.0)
        val kurt = if (n > 3) {
            val k4 = x.sumOf { ((it - m) / s).pow(4) }
            n * (n + 1.0) / ((n - 1.0) * (n - 2) * (n - 3)) * k4 - 3.0 * (n - 1.0).pow(2) / ((n - 2.0) * (n - 3))
        } else Double.NaN
        val q1 = quantile(x, 0.25); val q3 = quantile(x, 0.75)
        val se = s / sqrt(n.toDouble())
        val tcrit = Dist.tInv(0.975, n - 1.0)
        val mo = modes(x)
        return listOf(
            StatRow("n", n.toString()),
            StatRow("Mean", Format.num(m)),
            StatRow("Median", Format.num(median(x))),
            StatRow("Mode", if (mo.isEmpty()) "none" else mo.joinToString { Format.num(it) }),
            StatRow("Std deviation (s)", Format.num(s)),
            StatRow("Variance (s²)", Format.num(s * s)),
            StatRow("Std error of mean", Format.num(se)),
            StatRow("95% CI for mean", "[${Format.num(m - tcrit * se)}, ${Format.num(m + tcrit * se)}]"),
            StatRow("Min / Max", "${Format.num(x.min())} / ${Format.num(x.max())}"),
            StatRow("Range", Format.num(x.max() - x.min())),
            StatRow("Q1 / Q3", "${Format.num(q1)} / ${Format.num(q3)}"),
            StatRow("IQR", Format.num(q3 - q1)),
            StatRow("Skewness", Format.num(skew)),
            StatRow("Excess kurtosis", if (kurt.isNaN()) "–" else Format.num(kurt)),
            StatRow("Sum", Format.num(x.sum())),
            StatRow("Coefficient of variation", Format.num(100 * s / m) + "%")
        )
    }

    private fun pFromT(t: Double, df: Double, tail: Tail) = when (tail) {
        Tail.TWO -> 2 * (1 - Dist.tCdf(abs(t), df))
        Tail.LESS -> Dist.tCdf(t, df)
        Tail.GREATER -> 1 - Dist.tCdf(t, df)
    }

    private fun pFromZ(z: Double, tail: Tail) = when (tail) {
        Tail.TWO -> 2 * (1 - Dist.normalCdf(abs(z)))
        Tail.LESS -> Dist.normalCdf(z)
        Tail.GREATER -> 1 - Dist.normalCdf(z)
    }

    fun conclude(p: Double, alpha: Double, h1: String): String =
        if (p < alpha) "p = ${Format.p(p)} < α = ${Format.num(alpha)}: reject H₀. Evidence that $h1."
        else "p = ${Format.p(p)} ≥ α = ${Format.num(alpha)}: fail to reject H₀. Not enough evidence that $h1."

    private fun h1Sym(tail: Tail) = when (tail) { Tail.TWO -> "≠"; Tail.LESS -> "<"; Tail.GREATER -> ">" }

    // ---- t and z tests ------------------------------------------------------

    fun oneSampleT(x: List<Double>, mu0: Double, tail: Tail = Tail.TWO, alpha: Double = 0.05): TestResult {
        val n = x.size; if (n < 2) throw MathError("Need at least two values")
        val m = mean(x); val s = sd(x); val se = s / sqrt(n.toDouble())
        val t = (m - mu0) / se; val df = n - 1.0
        val p = pFromT(t, df, tail)
        val tc = Dist.tInv(1 - alpha / 2, df)
        return TestResult("One-sample t-test", "t", t, Format.num(df), p, listOf(
            StatRow("H₀", "μ = ${Format.num(mu0)}"), StatRow("H₁", "μ ${h1Sym(tail)} ${Format.num(mu0)}"),
            StatRow("Sample mean", Format.num(m)), StatRow("Sample sd", Format.num(s)), StatRow("Std error", Format.num(se)),
            StatRow("${Format.num(100 * (1 - alpha))}% CI", "[${Format.num(m - tc * se)}, ${Format.num(m + tc * se)}]"),
            StatRow("Cohen's d", Format.num((m - mu0) / s))
        ), conclude(p, alpha, "the mean differs from ${Format.num(mu0)}".let { if (tail == Tail.TWO) it else "μ ${h1Sym(tail)} ${Format.num(mu0)}" }))
    }

    fun twoSampleT(x: List<Double>, y: List<Double>, equalVar: Boolean = false, tail: Tail = Tail.TWO, alpha: Double = 0.05): TestResult {
        if (x.size < 2 || y.size < 2) throw MathError("Each group needs at least two values")
        val n1 = x.size.toDouble(); val n2 = y.size.toDouble()
        val m1 = mean(x); val m2 = mean(y); val v1 = variance(x); val v2 = variance(y)
        val (se, df) = if (equalVar) {
            val sp2 = ((n1 - 1) * v1 + (n2 - 1) * v2) / (n1 + n2 - 2)
            sqrt(sp2 * (1 / n1 + 1 / n2)) to (n1 + n2 - 2)
        } else {
            val a = v1 / n1; val b = v2 / n2
            sqrt(a + b) to ((a + b).pow(2) / (a * a / (n1 - 1) + b * b / (n2 - 1)))
        }
        val t = (m1 - m2) / se
        val p = pFromT(t, df, tail)
        val tc = Dist.tInv(1 - alpha / 2, df)
        val sPooled = sqrt(((n1 - 1) * v1 + (n2 - 1) * v2) / (n1 + n2 - 2))
        return TestResult(if (equalVar) "Two-sample t-test (pooled variance)" else "Welch's two-sample t-test", "t", t, Format.num(df), p, listOf(
            StatRow("H₀", "μ₁ = μ₂"), StatRow("H₁", "μ₁ ${h1Sym(tail)} μ₂"),
            StatRow("Mean 1 / Mean 2", "${Format.num(m1)} / ${Format.num(m2)}"),
            StatRow("sd 1 / sd 2", "${Format.num(sqrt(v1))} / ${Format.num(sqrt(v2))}"),
            StatRow("Difference", Format.num(m1 - m2)),
            StatRow("${Format.num(100 * (1 - alpha))}% CI of difference", "[${Format.num(m1 - m2 - tc * se)}, ${Format.num(m1 - m2 + tc * se)}]"),
            StatRow("Cohen's d", Format.num((m1 - m2) / sPooled))
        ), conclude(p, alpha, "the group means differ"))
    }

    fun pairedT(x: List<Double>, y: List<Double>, tail: Tail = Tail.TWO, alpha: Double = 0.05): TestResult {
        if (x.size != y.size) throw MathError("Paired samples need the same number of values (${x.size} vs ${y.size})")
        val d = x.zip(y) { a, b -> a - b }
        val r = oneSampleT(d, 0.0, tail, alpha)
        return r.copy(title = "Paired t-test", rows = listOf(StatRow("H₀", "mean difference = 0")) + r.rows.drop(2),
            conclusion = conclude(r.pValue, alpha, "the paired values differ"))
    }

    fun zTest(x: List<Double>, mu0: Double, sigma: Double, tail: Tail = Tail.TWO, alpha: Double = 0.05): TestResult {
        val m = mean(x); val se = sigma / sqrt(x.size.toDouble())
        val z = (m - mu0) / se; val p = pFromZ(z, tail)
        val zc = Dist.normalInv(1 - alpha / 2)
        return TestResult("One-sample z-test", "z", z, null, p, listOf(
            StatRow("H₀", "μ = ${Format.num(mu0)}"), StatRow("Known σ", Format.num(sigma)),
            StatRow("Sample mean", Format.num(m)), StatRow("Std error", Format.num(se)),
            StatRow("${Format.num(100 * (1 - alpha))}% CI", "[${Format.num(m - zc * se)}, ${Format.num(m + zc * se)}]")
        ), conclude(p, alpha, "the mean differs from ${Format.num(mu0)}"))
    }

    // ---- ANOVA ---------------------------------------------------------------

    fun oneWayAnova(groups: List<List<Double>>, alpha: Double = 0.05): TestResult {
        if (groups.size < 2 || groups.any { it.size < 2 }) throw MathError("ANOVA needs at least two groups with two or more values each")
        val all = groups.flatten(); val grand = mean(all)
        val k = groups.size; val n = all.size
        val ssb = groups.sumOf { g -> g.size * (mean(g) - grand).pow(2) }
        val ssw = groups.sumOf { g -> val m = mean(g); g.sumOf { (it - m).pow(2) } }
        val dfb = k - 1.0; val dfw = n - k.toDouble()
        val msb = ssb / dfb; val msw = ssw / dfw
        val f = msb / msw; val p = 1 - Dist.fCdf(f, dfb, dfw)
        val eta2 = ssb / (ssb + ssw)
        val table = listOf(
            listOf("Source", "SS", "df", "MS", "F", "p"),
            listOf("Between groups", Format.num(ssb), Format.num(dfb), Format.num(msb), Format.num(f), Format.p(p)),
            listOf("Within groups", Format.num(ssw), Format.num(dfw), Format.num(msw), "", ""),
            listOf("Total", Format.num(ssb + ssw), Format.num(n - 1.0), "", "", "")
        )
        val rows = groups.mapIndexed { i, g -> StatRow("Group ${i + 1}", "n = ${g.size}, mean = ${Format.num(mean(g))}, sd = ${Format.num(sd(g))}") } +
            StatRow("η² (effect size)", Format.num(eta2))
        return TestResult("One-way ANOVA", "F", f, "${Format.num(dfb)}, ${Format.num(dfw)}", p, rows,
            conclude(p, alpha, "at least one group mean differs"), table)
    }

    /**
     * Two-way ANOVA. [cells][i][j] holds the observations for level i of factor A and level j of factor B.
     * With one observation per cell the interaction is not estimable and is pooled into the error.
     */
    fun twoWayAnova(cells: List<List<List<Double>>>, alpha: Double = 0.05): TestResult {
        val a = cells.size; val b = cells.firstOrNull()?.size ?: 0
        if (a < 2 || b < 2 || cells.any { it.size != b }) throw MathError("Two-way ANOVA needs a full grid of at least 2 × 2 cells")
        val r = cells[0][0].size
        if (cells.any { row -> row.any { it.size != r } } || r < 1) throw MathError("Every cell needs the same number of observations (balanced design)")
        val all = cells.flatten().flatten(); val grand = mean(all); val n = all.size.toDouble()
        val rowMeans = cells.map { row -> mean(row.flatten()) }
        val colMeans = (0 until b).map { j -> mean(cells.flatMap { it[j] }) }
        val ssA = b * r * rowMeans.sumOf { (it - grand).pow(2) }
        val ssB = a * r * colMeans.sumOf { (it - grand).pow(2) }
        val ssT = all.sumOf { (it - grand).pow(2) }
        val dfA = a - 1.0; val dfB = b - 1.0
        val table = mutableListOf(listOf("Source", "SS", "df", "MS", "F", "p"))
        val rows = ArrayList<StatRow>()
        val fA: Double; val pA: Double; val fB: Double; val pB: Double
        if (r == 1) {
            val ssE = ssT - ssA - ssB; val dfE = dfA * dfB; val msE = ssE / dfE
            fA = (ssA / dfA) / msE; pA = 1 - Dist.fCdf(fA, dfA, dfE)
            fB = (ssB / dfB) / msE; pB = 1 - Dist.fCdf(fB, dfB, dfE)
            table += listOf("Factor A (rows)", Format.num(ssA), Format.num(dfA), Format.num(ssA / dfA), Format.num(fA), Format.p(pA))
            table += listOf("Factor B (columns)", Format.num(ssB), Format.num(dfB), Format.num(ssB / dfB), Format.num(fB), Format.p(pB))
            table += listOf("Error", Format.num(ssE), Format.num(dfE), Format.num(msE), "", "")
            rows += StatRow("Design", "$a × $b, one observation per cell (no interaction term)")
        } else {
            val ssW = cells.flatten().sumOf { c -> val m = mean(c); c.sumOf { (it - m).pow(2) } }
            val ssAB = ssT - ssA - ssB - ssW
            val dfAB = dfA * dfB; val dfW = a * b * (r - 1.0); val msW = ssW / dfW
            fA = (ssA / dfA) / msW; pA = 1 - Dist.fCdf(fA, dfA, dfW)
            fB = (ssB / dfB) / msW; pB = 1 - Dist.fCdf(fB, dfB, dfW)
            val fAB = (ssAB / dfAB) / msW; val pAB = 1 - Dist.fCdf(fAB, dfAB, dfW)
            table += listOf("Factor A (rows)", Format.num(ssA), Format.num(dfA), Format.num(ssA / dfA), Format.num(fA), Format.p(pA))
            table += listOf("Factor B (columns)", Format.num(ssB), Format.num(dfB), Format.num(ssB / dfB), Format.num(fB), Format.p(pB))
            table += listOf("Interaction A×B", Format.num(ssAB), Format.num(dfAB), Format.num(ssAB / dfAB), Format.num(fAB), Format.p(pAB))
            table += listOf("Within (error)", Format.num(ssW), Format.num(dfW), Format.num(msW), "", "")
            rows += StatRow("Design", "$a × $b with $r replicates per cell")
            rows += StatRow("Interaction", if (pAB < alpha) "significant (p = ${Format.p(pAB)})" else "not significant (p = ${Format.p(pAB)})")
        }
        table += listOf("Total", Format.num(ssT), Format.num(n - 1), "", "", "")
        val concl = "Factor A: " + (if (pA < alpha) "significant" else "not significant") + " (p = ${Format.p(pA)}). " +
            "Factor B: " + (if (pB < alpha) "significant" else "not significant") + " (p = ${Format.p(pB)})."
        return TestResult("Two-way ANOVA", "F (A)", fA, null, pA, rows, concl, table)
    }

    // ---- chi-square ----------------------------------------------------------

    fun chiSquareGof(observed: List<Double>, expected: List<Double>? = null, alpha: Double = 0.05): TestResult {
        val total = observed.sum()
        val exp = expected?.let { e -> val s = e.sum(); e.map { it / s * total } } ?: List(observed.size) { total / observed.size }
        if (exp.size != observed.size) throw MathError("Observed and expected need the same number of categories")
        val chi = observed.indices.sumOf { (observed[it] - exp[it]).pow(2) / exp[it] }
        val df = observed.size - 1.0
        val p = 1 - Dist.chi2Cdf(chi, df)
        return TestResult("Chi-square goodness of fit", "χ²", chi, Format.num(df), p, listOf(
            StatRow("Categories", observed.size.toString()),
            StatRow("Expected counts", exp.joinToString { Format.num(it) }),
            StatRow("Smallest expected", Format.num(exp.min()) + if (exp.min() < 5) " (below 5: treat with care)" else "")
        ), conclude(p, alpha, "the distribution differs from the expected one"))
    }

    fun chiSquareIndependence(table: List<List<Double>>, alpha: Double = 0.05): TestResult {
        val r = table.size; val c = table.firstOrNull()?.size ?: 0
        if (r < 2 || c < 2 || table.any { it.size != c }) throw MathError("Need a table with at least 2 rows and 2 columns")
        val rowT = table.map { it.sum() }; val colT = (0 until c).map { j -> table.sumOf { it[j] } }; val n = rowT.sum()
        var chi = 0.0; var minE = Double.MAX_VALUE
        for (i in 0 until r) for (j in 0 until c) { val e = rowT[i] * colT[j] / n; minE = min(minE, e); chi += (table[i][j] - e).pow(2) / e }
        val df = (r - 1.0) * (c - 1.0)
        val p = 1 - Dist.chi2Cdf(chi, df)
        val v = sqrt(chi / (n * (min(r, c) - 1)))
        return TestResult("Chi-square test of independence", "χ²", chi, Format.num(df), p, listOf(
            StatRow("Table", "$r × $c, N = ${Format.num(n)}"), StatRow("Cramér's V", Format.num(v)),
            StatRow("Smallest expected count", Format.num(minE) + if (minE < 5) " (below 5: treat with care)" else "")
        ), conclude(p, alpha, "the two variables are associated"))
    }

    // ---- correlation and regression ----------------------------------------

    data class Regression(val slope: Double, val intercept: Double, val r: Double, val r2: Double,
                          val seSlope: Double, val seIntercept: Double, val tSlope: Double, val pSlope: Double,
                          val f: Double, val n: Int)

    fun linearRegression(x: List<Double>, y: List<Double>): Regression {
        if (x.size != y.size || x.size < 3) throw MathError("Regression needs paired x and y lists with at least three points")
        val n = x.size; val mx = mean(x); val my = mean(y)
        val sxx = x.sumOf { (it - mx).pow(2) }; val sxy = x.indices.sumOf { (x[it] - mx) * (y[it] - my) }; val syy = y.sumOf { (it - my).pow(2) }
        val b1 = sxy / sxx; val b0 = my - b1 * mx
        val sse = x.indices.sumOf { (y[it] - b0 - b1 * x[it]).pow(2) }
        val s2 = sse / (n - 2)
        val seB1 = sqrt(s2 / sxx); val seB0 = sqrt(s2 * (1.0 / n + mx * mx / sxx))
        val t = b1 / seB1; val p = 2 * (1 - Dist.tCdf(abs(t), n - 2.0))
        val r = sxy / sqrt(sxx * syy)
        return Regression(b1, b0, r, r * r, seB1, seB0, t, p, t * t, n)
    }

    fun regressionTest(x: List<Double>, y: List<Double>, alpha: Double = 0.05): TestResult {
        val g = linearRegression(x, y)
        return TestResult("Linear regression  y = a + b·x", "t (slope)", g.tSlope, (g.n - 2).toString(), g.pSlope, listOf(
            StatRow("Equation", "ŷ = ${Format.num(g.intercept)} ${if (g.slope < 0) "−" else "+"} ${Format.num(abs(g.slope))}·x"),
            StatRow("Slope b (SE)", "${Format.num(g.slope)} (${Format.num(g.seSlope)})"),
            StatRow("Intercept a (SE)", "${Format.num(g.intercept)} (${Format.num(g.seIntercept)})"),
            StatRow("Pearson r", Format.num(g.r)), StatRow("R²", Format.num(g.r2)), StatRow("F(1, ${g.n - 2})", Format.num(g.f))
        ), conclude(g.pSlope, alpha, "y depends linearly on x"))
    }
}
