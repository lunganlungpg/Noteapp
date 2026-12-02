package com.lungan.noteapp.core

import net.objecthunter.exp4j.ExpressionBuilder
import net.objecthunter.exp4j.function.Function

/**
 * Evaluates a math expression found inside a handwritten note.
 *
 * Supports:
 *  - Basic arithmetic: + - * / ^ %
 *  - Parentheses
 *  - Variables (the caller can supply bindings)
 *  - Constants: pi, e, tau
 *  - Functions: sqrt, cbrt, sin, cos, tan, log/log10, ln, abs, exp, asin, acos, atan
 *
 * If evaluation fails, returns null.
 */
object ExpressionEvaluator {

    private fun expFn(name: String, argc: Int = 1, body: (DoubleArray) -> Double): Function =
        object : Function(name, argc) {
            override fun apply(vararg args: Double): Double = body(args)
        }

    internal val extraFunctions = listOf(
        expFn("cbrt") { Math.cbrt(it[0]) },
        expFn("log10") { Math.log10(it[0]) },
        expFn("log") { Math.log10(it[0]) },
        expFn("lg") { Math.log10(it[0]) },
        expFn("ln") { Math.log(it[0]) },
        expFn("cot") { 1.0 / Math.tan(it[0]) },
        expFn("sec") { 1.0 / Math.cos(it[0]) },
        expFn("csc") { 1.0 / Math.sin(it[0]) }
    )

    /**
     * Try to compute a numeric result from [raw].
     * Returns null if parsing / evaluation fails.
     */
    fun evaluate(raw: String, vars: Map<String, Double> = emptyMap()): Double? = runCatching {
        val cleaned = sanitize(raw)
        if (cleaned.isBlank()) return null
        val builder = ExpressionBuilder(cleaned)
            .variables(vars.keys + setOf("pi", "e", "tau"))
        extraFunctions.forEach { builder.function(it) }
        val expr = builder.build()
        expr.setVariable("pi", Math.PI)
        expr.setVariable("e", Math.E)
        expr.setVariable("tau", 2 * Math.PI)
        vars.forEach { (k, v) -> expr.setVariable(k, v) }
        expr.evaluate()
    }.getOrNull()

    /** Returns true if the string looks like a math expression we can attempt. */
    fun looksMathy(raw: String): Boolean {
        val s = sanitize(raw)
        if (s.isBlank()) return false
        val hasDigit = s.any { it.isDigit() }
        val hasOp = s.any { it in "+-*/^%=()<>" } ||
            setOf("sqrt", "cbrt", "sin", "cos", "tan", "log", "ln", "exp", "abs").any { s.contains(it) }
        return hasDigit && hasOp
    }

    /**
     * Auto-format a result. Picks the most readable of:
     *   - integer ("42")
     *   - simple fraction ("7/2")  if within 1e-6 of a rational with denom <= 1000
     *   - fixed decimal ("3.14159")
     *   - scientific notation ("1.23e-7") if very small / very large
     */
    fun formatAuto(value: Double): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        val abs = Math.abs(value)
        // Integer?
        if (abs % 1.0 < 1e-9 || abs % 1.0 > 1 - 1e-9) {
            return "${Math.round(value)}"
        }
        // Very large / very small → scientific
        if (abs >= 1e10 || abs < 1e-4) {
            return formatScientific(value)
        }
        // Try fraction
        formatAsFraction(value)?.let { return it }
        // Default decimal
        return formatDecimal(value)
    }

    /** Integer-style formatting, no decimals. */
    fun formatResult(value: Double): String = formatAuto(value)

    /** Round to 8 significant decimals. */
    fun formatDecimal(value: Double): String {
        val rounded = Math.round(value * 1e8) / 1e8
        val s = if (rounded % 1.0 == 0.0) "${rounded.toLong()}"
        else rounded.toString()
        return s
    }

    /** Scientific notation, 4 decimals. */
    fun formatScientific(value: Double): String {
        val s = String.format(java.util.Locale.US, "%.4e", value)
        // 1.2345e+07 → 1.2345×10^7 (we keep simple form here for display)
        return s
    }

    /**
     * Find the closest rational p/q with denom <= [maxDenom] within 1e-6 of [value].
     * Returns "p/q" or null if no good match.
     */
    fun formatAsFraction(value: Double, maxDenom: Int = 1000): String? {
        val sign = if (value < 0) "-" else ""
        val abs = Math.abs(value)
        val whole = abs.toLong()
        val frac = abs - whole
        if (frac < 1e-9) return null  // integer — let caller decide
        var bestN = 0L
        var bestD = 1L
        var bestErr = frac
        for (d in 1..maxDenom) {
            val n = Math.round(frac * d)
            val err = Math.abs(frac - n.toDouble() / d)
            if (err < bestErr) {
                bestErr = err
                bestN = n
                bestD = d.toLong()
            }
        }
        if (bestErr > 1e-6) return null
        val combined = whole * bestD + bestN
        return if (combined == 0L) "0"
        else "$sign$combined/$bestD"
    }

    internal fun sanitize(raw: String): String {
        return raw
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace("√", "sqrt")
            .replace("∛", "cbrt")
            .replace("π", "pi")
            .replace("τ", "tau")
            .replace("²", "^2")
            .replace("³", "^3")
            .replace("\u00d7", "*")
            .replace("\u00f7", "/")
            .replace("[", "(")
            .replace("]", ")")
            .replace("{", "(")
            .replace("}", ")")
            .trim()
    }
}
