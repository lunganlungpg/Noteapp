package com.lungan.noteapp.math

import com.lungan.noteapp.math.MNode.Kind

/**
 * Reads typed maths, in plain form or LaTeX, into presentation trees:
 *   x^2 + 3x - 4 = 0      \frac{1}{2}      sqrt(2)      int_0^1 x^2 dx
 *   d/dx sin(x)^2         sum_{n=1}^10 n^2  lim_{x->0} sin(x)/x
 *   [[1,2],[3,4]]         det [[1,2],[3,4]]  3, 5, 8, 13
 * Separate lines (or ";" between equations) become separate [MNode]s.
 */
object TextParser {

    fun parse(text: String): List<MNode> {
        val lines = text.split('\n').flatMap { line ->
            // "x+y=3; x-y=1" is a system; a matrix uses ; inside brackets so split only at depth 0
            splitTop(line, ';')
        }.map { it.trim() }.filter { it.isNotEmpty() }
        return lines.map { Reader(it).row() }
    }

    fun parseOne(text: String): MNode = parse(text).let { if (it.size == 1) it[0] else MNode.Row(it) }

    private fun splitTop(s: String, sep: Char): List<String> {
        val out = ArrayList<String>(); var depth = 0; val cur = StringBuilder()
        for (c in s) {
            if (c in "([{") depth++
            if (c in ")]}") depth--
            if (c == sep && depth == 0) { out.add(cur.toString()); cur.clear() } else cur.append(c)
        }
        out.add(cur.toString())
        return out
    }

    private val GREEK_WORDS = MathSymbols.GREEK.entries.associate { (k, v) -> v to k } + mapOf("pi" to "π", "inf" to "∞", "infty" to "∞", "infinity" to "∞")

    private val LATEX_OPS = mapOf(
        "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓", "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥",
        "ne" to "≠", "neq" to "≠", "approx" to "≈", "to" to "→", "rightarrow" to "→", "infty" to "∞", "partial" to "∂"
    )

    private class Reader(val s: String) {
        var i = 0

        fun row(stop: (Char) -> Boolean = { false }): MNode {
            val items = ArrayList<MNode>()
            while (true) {
                skipWs()
                if (i >= s.length || stop(s[i])) break
                val n = atom(items) ?: continue
                items.add(n)
                attachScripts(items)
                fractionBySlash(items)
            }
            return MNode.Row(items)
        }

        private fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }

        /** x^2, x_1, x_1^2 attach to the previous item. */
        private fun attachScripts(items: ArrayList<MNode>) {
            while (true) {
                skipWs()
                if (i >= s.length) return
                val c = s[i]
                val isSup = c == '^' || (c == '*' && s.startsWith("**", i))
                if (!isSup && c != '_') return
                i += if (s.startsWith("**", i)) 2 else 1
                val arg = scriptArg()
                val last = items.removeAt(items.size - 1)
                // sin(x)^2 means (sin x)²: move the power onto the function name
                val before = items.lastOrNull()
                if (isSup && last is MNode.Row && (last.items.firstOrNull() as? MNode.Tok)?.kind == Kind.OPEN &&
                    before is MNode.Tok && before.kind == Kind.FUNC) {
                    items[items.size - 1] = MNode.Scripts(before, null, arg)
                    items.add(last)
                    continue
                }
                // keep sums and limits as Big operators with their limits
                if (last is MNode.Big) {
                    items.add(if (isSup) last.copy(upper = arg) else last.copy(lower = arg)); continue
                }
                if (isSup && last is MNode.Scripts && last.sup != null) {
                    // 2^3^2 = 2^(3^2): exponentiation groups to the right
                    items.add(last.copy(sup = MNode.Scripts(last.sup, null, arg))); continue
                }
                if (last is MNode.Scripts && (if (isSup) last.sup == null else last.sub == null)) {
                    items.add(if (isSup) last.copy(sup = arg) else last.copy(sub = arg))
                } else {
                    items.add(if (isSup) MNode.Scripts(last, null, arg) else MNode.Scripts(last, arg, null))
                }
            }
        }

        /** a/b between two atoms becomes a fraction; parentheses around either side are dropped. */
        private fun fractionBySlash(items: ArrayList<MNode>) {
            skipWs()
            if (i >= s.length || s[i] != '/' || items.isEmpty()) return
            // keep "d/dx" readable as a fraction too
            i++
            skipWs()
            val lastItem = items.removeAt(items.size - 1)
            val prevItem = items.lastOrNull()
            // sin(x)/x: the numerator is the whole function call, not just its bracket
            val isCall = lastItem is MNode.Row && (lastItem.items.firstOrNull() as? MNode.Tok)?.kind == Kind.OPEN &&
                (prevItem is MNode.Tok && prevItem.kind == Kind.FUNC || prevItem is MNode.Scripts && (prevItem.base as? MNode.Tok)?.kind == Kind.FUNC)
            val numer = if (isCall) MNode.Row(listOf(items.removeAt(items.size - 1), lastItem)) else stripParens(lastItem)
            val next = atom(items) ?: return
            val holder = arrayListOf(next)
            attachScripts(holder)
            items.add(MNode.Frac(numer, stripParens(holder[0])))
            fractionBySlash(items)
        }

        private fun stripParens(n: MNode): MNode {
            if (n is MNode.Row && n.items.size >= 2) {
                val f = n.items.first(); val l = n.items.last()
                if (f is MNode.Tok && f.kind == Kind.OPEN && f.text == "(" && l is MNode.Tok && l.kind == Kind.CLOSE) return MNode.Row(n.items.subList(1, n.items.size - 1))
            }
            return n
        }

        private fun scriptArg(): MNode {
            skipWs()
            if (i < s.length && s[i] == '{') { i++; val r = row { it == '}' }; i++; return unwrap(r) }
            if (i < s.length && s[i] == '(') return stripParens(atom(arrayListOf())!!)
            if (i < s.length && (s[i] == '-' || s[i] == '−' || s[i] == '+')) {
                val sign = s[i]; i++
                // x->0^+ : a lone sign as the script
                if (i >= s.length || !(s[i].isLetterOrDigit() || s[i] == '(' || s[i] == '{')) return MNode.op(if (sign == '+') "+" else "−")
                return MNode.Row(listOf(MNode.op("−".takeIf { sign != '+' } ?: "+"), scriptArg()))
            }
            if (i < s.length && s[i].isDigit()) { val st = i; while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++; return MNode.num(s.substring(st, i)) }
            return atom(arrayListOf()) ?: MNode.EMPTY
        }

        private fun unwrap(n: MNode) = if (n is MNode.Row && n.items.size == 1) n.items[0] else n

        private fun atom(prev: List<MNode>): MNode? {
            skipWs()
            if (i >= s.length) return null
            val c = s[i]
            when {
                c.isDigit() || (c == '.' && i + 1 < s.length && s[i + 1].isDigit()) -> {
                    val st = i
                    while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                    return MNode.num(s.substring(st, i))
                }
                c == '\\' -> return latex()
                c.isLetter() && c !in "πθαβγδλμσφωΔΣ∫∑∏" -> return word()
                c == '[' && i + 1 < s.length && s[i + 1] == '[' -> return matrix('[')
                c == '(' || c == '[' || c == '{' -> {
                    val close = when (c) { '(' -> ')'; '[' -> ']'; else -> '}' }
                    i++
                    val inner = row { it == close }
                    if (i < s.length) i++
                    if (c == '{') return unwrap(inner)
                    return MNode.Row(listOf(MNode.Tok(c.toString(), Kind.OPEN)) + (inner as MNode.Row).items + MNode.Tok(close.toString(), Kind.CLOSE))
                }
                c == ')' || c == ']' || c == '}' -> { i++; return MNode.Tok(c.toString(), Kind.CLOSE) }
                c == '∫' -> { i++; return MNode.Big("∫", null, null) }
                c == '∑' || c == 'Σ' -> { i++; return MNode.Big("Σ", null, null) }
                c == '∏' -> { i++; return MNode.Big("∏", null, null) }
                c == '√' -> {
                    i++
                    val arg = atom(arrayListOf()) ?: MNode.EMPTY
                    return MNode.Root(stripParens(arg))
                }
                c in "πθαβγδλμσφωΔ" -> { i++; return MNode.id(c.toString()) }
                else -> {
                    val two = if (i + 1 < s.length) s.substring(i, i + 2) else ""
                    val op = when (two) { "<=" -> "≤"; ">=" -> "≥"; "!=" -> "≠"; "->" -> "→"; "+-" -> "±"; else -> null }
                    if (op != null) { i += 2; return MNode.op(op) }
                    i++
                    return MNode.op(when (c) { '*' -> "·"; '-' -> "−"; else -> c.toString() })
                }
            }
        }

        private fun word(): MNode {
            val st = i
            while (i < s.length && s[i].isLetter()) i++
            val w = s.substring(st, i)
            GREEK_WORDS[w]?.let { return if (it == "∞") MNode.op("∞") else MNode.id(it) }
            when (w) {
                "sqrt" -> { val a = atom(arrayListOf()) ?: MNode.EMPTY; return MNode.Root(stripParens(a)) }
                "root" -> {
                    // root(x, n)
                    val a = atom(arrayListOf())
                    if (a is MNode.Row) {
                        val inner = stripParens(a) as MNode.Row
                        val comma = inner.items.indexOfFirst { it is MNode.Tok && it.text == "," }
                        if (comma > 0) return MNode.Root(MNode.Row(inner.items.subList(0, comma)), MNode.Row(inner.items.subList(comma + 1, inner.items.size)))
                    }
                    return MNode.Root(a ?: MNode.EMPTY)
                }
                "int", "integral" -> return MNode.Big("∫", null, null)
                "sum" -> return MNode.Big("Σ", null, null)
                "prod" -> return MNode.Big("∏", null, null)
                "lim" -> return MNode.Big("lim", null, null)
                "det" -> {
                    skipWs()
                    if (s.startsWith("[[", i)) { val m = matrix('[') as MNode.Matrix; return m.copy(delim = '|') }
                    return MNode.fn("det")
                }
            }
            if (w in MathSymbols.FUNCTIONS || w in setOf("asin", "acos", "atan")) return MNode.fn(if (w.startsWith("a") && w.length == 4) "arc" + w.drop(1) else w)
            if (w == "d" || w.length == 1) return MNode.id(w)
            // "dx" right after an integrand, "xy" as a product
            return MNode.Row(w.map { MNode.id(it.toString()) })
        }

        private fun latex(): MNode? {
            i++ // backslash
            val st = i
            while (i < s.length && s[i].isLetter()) i++
            val cmd = s.substring(st, i)
            if (cmd.isEmpty()) { if (i < s.length) i++; return null } // "\," spacing etc.
            when (cmd) {
                "frac", "dfrac", "tfrac" -> { val a = group(); val b = group(); return MNode.Frac(a, b) }
                "sqrt" -> {
                    skipWs()
                    var idx: MNode? = null
                    if (i < s.length && s[i] == '[') { i++; idx = unwrap(row { it == ']' }); i++ }
                    return MNode.Root(group(), idx)
                }
                "int" -> return MNode.Big("∫", null, null)
                "sum" -> return MNode.Big("Σ", null, null)
                "prod" -> return MNode.Big("∏", null, null)
                "lim" -> return MNode.Big("lim", null, null)
                "left", "right", "big", "Big", "bigg" -> return null
                "begin" -> {
                    val env = (group() as? MNode.Row)?.items?.joinToString("") { (it as? MNode.Tok)?.text ?: "" } ?: ""
                    return latexMatrix(env)
                }
                "text", "mathrm", "operatorname" -> return group()
                "quad", "qquad" -> return null
            }
            LATEX_OPS[cmd]?.let { return MNode.op(it) }
            GREEK_WORDS[cmd]?.let { return if (it == "∞") MNode.op("∞") else MNode.id(it) }
            if (cmd in MathSymbols.FUNCTIONS) return MNode.fn(cmd)
            return MNode.Tok(cmd, Kind.TEXT)
        }

        private fun group(): MNode {
            skipWs()
            if (i < s.length && s[i] == '{') { i++; val r = row { it == '}' }; i++; return unwrap(r) }
            return atom(arrayListOf()) ?: MNode.EMPTY
        }

        private fun latexMatrix(env: String): MNode {
            val end = s.indexOf("\\end", i).takeIf { it >= 0 } ?: s.length
            val body = s.substring(i, end)
            i = s.indexOf('}', end).let { if (it < 0) s.length else it + 1 }
            val rows = body.split("\\\\").map { it.trim() }.filter { it.isNotEmpty() }
                .map { r -> r.split('&').map { cell -> unwrap(Reader(cell.trim()).row()) } }
            return MNode.Matrix(rows, when (env) { "pmatrix" -> '('; "vmatrix" -> '|'; else -> '[' })
        }

        /** [[1,2],[3,4]] */
        private fun matrix(open: Char): MNode {
            i++ // outer [
            val rows = ArrayList<List<MNode>>()
            while (true) {
                skipWs()
                if (i >= s.length) break
                if (s[i] == ']') { i++; break }
                if (s[i] == ',' || s[i] == ';') { i++; continue }
                if (s[i] == '[') {
                    i++
                    val cells = ArrayList<MNode>()
                    while (true) {
                        val cell = row { it == ',' || it == ']' }
                        cells.add(unwrap(cell))
                        if (i >= s.length) break
                        val ch = s[i]; i++
                        if (ch == ']') break
                    }
                    rows.add(cells)
                } else throw MathError("Write matrices as [[1,2],[3,4]]")
            }
            return MNode.Matrix(rows, open)
        }
    }
}
