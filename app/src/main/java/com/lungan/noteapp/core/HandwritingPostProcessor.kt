package com.lungan.noteapp.core

/**
 * Cleans up ML Kit handwriting recognition output and maps common symbols /
 * spoken-math words into tokens our expression evaluator can handle.
 *
 * Examples:
 *   "2 × 3"            → "2*3"
 *   "√16"              → "sqrt16"  (downstream code wraps as sqrt(16))
 *   "square root of 9" → "sqrt of 9"
 *   "sin π"            → "sin pi"
 *   "2²"               → "2^2"
 */
object HandwritingPostProcessor {

    private val symbolMap = linkedMapOf(
        "√" to "sqrt",
        "∛" to "cbrt",
        "×" to "*",
        "÷" to "/",
        "−" to "-",
        "π" to "pi",
        "τ" to "tau",
        "∞" to "Infinity",
        "²" to "^2",
        "³" to "^3",
        "⁴" to "^4",
        "≈" to "~=",
        "≠" to "!=",
        "≤" to "<=",
        "≥" to ">=",
        "•" to "*",
        "·" to "*",
        "→" to "->"
    )

    private val functionWords = linkedMapOf(
        "sine" to "sin",
        "cosine" to "cos",
        "tangent" to "tan",
        "cotangent" to "cot",
        "secant" to "sec",
        "cosecant" to "csc",
        "arcsine" to "asin",
        "arccos" to "acos",
        "arctangent" to "atan",
        "natural log" to "ln",
        "natural logarithm" to "ln",
        "log base ten" to "log10",
        "log base 10" to "log10",
        "square root" to "sqrt",
        "cube root" to "cbrt",
        "absolute value" to "abs",
        "to the power of" to "^",
        "raised to" to "^",
        "divided by" to "/",
        "times" to "*",
        "plus" to "+",
        "minus" to "-",
        "equals" to "=",
        "sum of" to "sum"
    )

    /**
     * Run the full cleanup pass on recognized text.
     */
    fun process(text: String): String {
        if (text.isBlank()) return text
        var s = text
        // Word-level substitutions (case-insensitive)
        for ((word, sym) in functionWords) {
            val re = Regex("(?i)\\b" + Regex.escape(word) + "\\b")
            s = re.replace(s, sym)
        }
        // Symbol substitutions
        for ((sym, replacement) in symbolMap) {
            s = s.replace(sym, replacement)
        }
        // Insert () after sqrt/cbrt when followed by a digit or paren-less token
        s = Regex("(sqrt|cbrt|sin|cos|tan|log|ln|abs|exp)(\\d)").replace(s) { m ->
            "${m.groupValues[1]}(${m.groupValues[2]}"
        }
        // Close dangling openings: count ( and ), append ) if unbalanced
        val open = s.count { it == '(' }
        val close = s.count { it == ')' }
        if (open > close) s = s + ")".repeat(open - close)
        // Tighten whitespace around operators
        s = s.replace(Regex("\\s*([+\\-*/^%=<>])\\s*"), "\$1")
        // Collapse multiple spaces
        s = s.replace(Regex("\\s{2,}"), " ")
        return s.trim()
    }
}
