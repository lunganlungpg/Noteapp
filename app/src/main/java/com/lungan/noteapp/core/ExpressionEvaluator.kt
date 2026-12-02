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
 *  - Constants: pi, e
 *  - Functions: sqrt, sin, cos, tan, log, ln, abs, exp, asin, acos, atan
 *
 * If evaluation fails, returns null.
 */
object ExpressionEvaluator {

    private val extraFunctions = listOf(
        Function("log10", 1) { Math.log10(it[0]) },
        Function("ln", 1) { Math.log(it[0]) },
        Function("log", 1) { Math.log10(it[0]) },
        Function("lg", 1) { Math.log10(it[0]) }
    )

    /**
     * Try to compute a numeric result from [raw].
     * Returns null if parsing / evaluation fails.
     */
    fun evaluate(raw: String, vars: Map<String, Double> = emptyMap()): Double? = runCatching {
        val cleaned = sanitize(raw)
        if (cleaned.isBlank()) return null
        val builder = ExpressionBuilder(cleaned)
            .variables(vars.keys + setOf("pi", "e"))
        extraFunctions.forEach { builder.function(it) }
        val expr = builder.build()
        expr.setVariable("pi", Math.PI)
        expr.setVariable("e", Math.E)
        vars.forEach { (k, v) -> expr.setVariable(k, v) }
        expr.evaluate()
    }.getOrNull()

    /** Returns true if the string looks like a math expression we can attempt. */
    fun looksMathy(raw: String): Boolean {
        val s = sanitize(raw)
        if (s.isBlank()) return false
        // Must contain at least one digit and one operator / function
        val hasDigit = s.any { it.isDigit() }
        val hasOp = s.any { it in "+-*/^%=()" } ||
            setOf("sqrt", "sin", "cos", "tan", "log", "ln", "exp", "abs").any { s.contains(it) }
        return hasDigit && hasOp
    }

    /** Format a result for display. */
    fun formatResult(value: Double): String {
        val rounded = Math.round(value * 1e8) / 1e8
        return if (rounded % 1.0 == 0.0) "${rounded.toLong()}"
        else rounded.toString()
    }

    private fun sanitize(raw: String): String {
        return raw
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace("√", "sqrt")
            .replace("π", "pi")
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
