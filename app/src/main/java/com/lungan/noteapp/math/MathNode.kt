package com.lungan.noteapp.math

/**
 * Presentation tree for a piece of mathematics: what the formula *looks like*.
 *
 * The handwriting recogniser and the text parser both produce this tree. It drives
 * typesetting (calligraphy rendering) and LaTeX export, and [Semantics] turns it
 * into a computable [Expr].
 */
sealed class MNode {
    /** A horizontal sequence. */
    data class Row(val items: List<MNode>) : MNode()

    /** A single token: number, identifier, function name or operator. */
    data class Tok(val text: String, val kind: Kind) : MNode()

    data class Frac(val num: MNode, val den: MNode) : MNode()

    /** Base with optional subscript and superscript. */
    data class Scripts(val base: MNode, val sub: MNode?, val sup: MNode?) : MNode()

    /** Square root, or n-th root when [index] is set. */
    data class Root(val arg: MNode, val index: MNode? = null) : MNode()

    /** Large operator with limits: integral, sum, product, limit. Body follows in the enclosing row. */
    data class Big(val op: String, val lower: MNode?, val upper: MNode?) : MNode()

    /** Matrix or determinant. [delim] is '[', '(' or '|'. */
    data class Matrix(val rows: List<List<MNode>>, val delim: Char = '[') : MNode()

    enum class Kind { NUMBER, IDENT, FUNC, OP, OPEN, CLOSE, TEXT }

    companion object {
        fun row(vararg n: MNode): MNode = if (n.size == 1) n[0] else Row(n.toList())
        fun num(s: String) = Tok(s, Kind.NUMBER)
        fun id(s: String) = Tok(s, Kind.IDENT)
        fun op(s: String) = Tok(s, Kind.OP)
        fun fn(s: String) = Tok(s, Kind.FUNC)
        val EMPTY = Row(emptyList())
    }
}

object MathSymbols {
    /** Function names recognised when letters are written next to each other. Longest first. */
    val FUNCTIONS = listOf(
        "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "sin", "cos", "tan",
        "sec", "csc", "cot", "log", "ln", "exp", "det", "adj", "lim", "max", "min", "abs"
    )

    val GREEK = mapOf(
        "α" to "alpha", "β" to "beta", "γ" to "gamma", "δ" to "delta", "ε" to "epsilon",
        "θ" to "theta", "λ" to "lambda", "μ" to "mu", "π" to "pi", "ρ" to "rho",
        "σ" to "sigma", "τ" to "tau", "φ" to "phi", "ω" to "omega", "Δ" to "Delta",
        "Σ" to "Sigma", "Ω" to "Omega", "Φ" to "Phi"
    )

    val OP_LATEX = mapOf(
        "×" to "\\times", "·" to "\\cdot", "÷" to "\\div", "±" to "\\pm", "∓" to "\\mp",
        "≤" to "\\le", "≥" to "\\ge", "≠" to "\\ne", "≈" to "\\approx", "→" to "\\to",
        "∞" to "\\infty", "−" to "-", "∂" to "\\partial", "′" to "'"
    )

    val RELATIONS = setOf("=", "<", ">", "≤", "≥", "≠", "≈")
}

/** LaTeX output for export, copying and the KaTeX preview. */
fun MNode.toLatex(): String = when (this) {
    is MNode.Row -> items.joinToString("") { child ->
        val s = child.toLatex()
        // keep "\sin x" from fusing into "\sinx"
        if (child is MNode.Tok && child.kind == MNode.Kind.FUNC) "$s " else s
    }.trim()
    is MNode.Tok -> when (kind) {
        MNode.Kind.FUNC -> if (text in setOf("arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "sin", "cos", "tan",
                "sec", "csc", "cot", "log", "ln", "exp", "det", "lim", "max", "min")) "\\$text" else "\\operatorname{$text}"
        MNode.Kind.IDENT -> MathSymbols.GREEK[text]?.let { "\\$it " } ?: text
        MNode.Kind.TEXT -> "\\text{$text}"
        MNode.Kind.OPEN -> if (text == "{") "\\{" else text
        MNode.Kind.CLOSE -> if (text == "}") "\\}" else text
        else -> MathSymbols.OP_LATEX[text]?.let { "$it " } ?: text
    }
    is MNode.Frac -> "\\frac{${num.toLatex()}}{${den.toLatex()}}"
    is MNode.Scripts -> buildString {
        val b = base.toLatex()
        append(if (base is MNode.Tok || base is MNode.Root || base is MNode.Matrix) b else "{$b}")
        sub?.let { append("_{").append(it.toLatex()).append("}") }
        sup?.let { append("^{").append(it.toLatex()).append("}") }
    }
    is MNode.Root -> if (index == null) "\\sqrt{${arg.toLatex()}}" else "\\sqrt[${index.toLatex()}]{${arg.toLatex()}}"
    is MNode.Big -> buildString {
        append(when (op) { "∫" -> "\\int"; "Σ", "∑" -> "\\sum"; "Π", "∏" -> "\\prod"; "lim" -> "\\lim"; else -> op })
        lower?.let { append("_{").append(it.toLatex()).append("}") }
        upper?.let { append("^{").append(it.toLatex()).append("}") }
        append(' ')
    }
    is MNode.Matrix -> {
        val env = when (delim) { '(' -> "pmatrix"; '|' -> "vmatrix"; else -> "bmatrix" }
        "\\begin{$env}" + rows.joinToString("\\\\") { r -> r.joinToString("&") { it.toLatex() } } + "\\end{$env}"
    }
}

/** Plain-text form, as typed in the Math Lab input box. */
fun MNode.toPlain(): String = when (this) {
    is MNode.Row -> items.joinToString("") { it.toPlain() }
    is MNode.Tok -> when {
        kind == MNode.Kind.FUNC -> "$text "
        text == "×" || text == "·" -> "*"
        text == "÷" -> "/"
        text == "−" -> "-"
        else -> text
    }
    is MNode.Frac -> "(${num.toPlain()})/(${den.toPlain()})"
    is MNode.Scripts -> buildString {
        append(base.toPlain())
        sub?.let { append("_").append(wrap(it)) }
        sup?.let { append("^").append(wrap(it)) }
    }
    is MNode.Root -> if (index == null) "sqrt(${arg.toPlain()})" else "root(${arg.toPlain()},${index.toPlain()})"
    is MNode.Big -> when (op) {
        "∫" -> "∫" + (lower?.let { "_" + wrap(it) } ?: "") + (upper?.let { "^" + wrap(it) } ?: "") + " "
        "lim" -> "lim_" + (lower?.let { wrap(it) } ?: "") + " "
        else -> op + (lower?.let { "_" + wrap(it) } ?: "") + (upper?.let { "^" + wrap(it) } ?: "") + " "
    }
    is MNode.Matrix -> rows.joinToString(",", "[", "]") { r -> r.joinToString(",", "[", "]") { it.toPlain() } }
}

private fun wrap(n: MNode): String {
    val s = n.toPlain()
    return if (s.length == 1) s else "{$s}"
}

/** Merges adjacent single letters that spell a function name (s,i,n → sin). */
fun mergeFunctionNames(items: List<MNode>): List<MNode> {
    val out = ArrayList<MNode>()
    var i = 0
    while (i < items.size) {
        var matched = false
        for (f in MathSymbols.FUNCTIONS) {
            if (i + f.length > items.size) continue
            var ok = true
            for (k in f.indices) {
                val t = items[i + k]
                // the last letter may carry a superscript: sin^2
                val tok = if (k == f.length - 1 && t is MNode.Scripts && t.sub == null) t.base else t
                if (tok !is MNode.Tok || tok.kind != MNode.Kind.IDENT || tok.text != f[k].toString()) { ok = false; break }
            }
            if (ok) {
                val last = items[i + f.length - 1]
                val fnTok = MNode.fn(f)
                out.add(if (last is MNode.Scripts) MNode.Scripts(fnTok, null, last.sup) else fnTok)
                i += f.length
                matched = true
                break
            }
        }
        if (!matched) { out.add(items[i]); i++ }
    }
    return out
}
