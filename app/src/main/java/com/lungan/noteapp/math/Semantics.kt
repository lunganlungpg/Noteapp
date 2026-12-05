package com.lungan.noteapp.math

import com.lungan.noteapp.math.MNode.Kind

/**
 * Turns a presentation tree into something computable. Handles implicit
 * multiplication (2x, 3(x+1)), function application without brackets (sin 2x),
 * d/dx, integrals with "dx", sums, limits, matrices and determinants.
 */
object Semantics {

    fun statement(lines: List<MNode>): Statement {
        val nonEmpty = lines.filter { !(it is MNode.Row && it.items.isEmpty()) }
        if (nonEmpty.isEmpty()) throw MathError("Nothing to read")
        if (nonEmpty.size > 1) {
            val parsed = nonEmpty.map { statement(listOf(it)) }
            val rels = parsed.filterIsInstance<Statement.Relation>()
            if (rels.size == parsed.size) return Statement.System(rels)
            val data = parsed.filterIsInstance<Statement.DataList>()
            if (data.size == parsed.size) return Statement.DataSets(data.map { it.values })
            return parsed.last()
        }
        val items = prepare(nonEmpty[0])
        // a list of numbers separated by commas is a data set
        if (items.any { it.isOp(",") } && items.none { it.isRelation() }) {
            val parts = split(items) { it.isOp(",") || it.isOp(";") }
            val values = parts.filter { it.isNotEmpty() }.map { Parser(it).expr() }
            if (values.all { it.isConst() && !it.containsMatrix() }) return Statement.DataList(values.map { Eval.num(it) })
        }
        val p = Parser(items)
        val lhs = p.expr()
        if (p.atEnd()) return Statement.Single(lhs)
        val op = p.peek()
        if (op != null && op.isRelation()) {
            p.next()
            val rhs = p.expr()
            if (!p.atEnd()) {
                // chains such as 0 < x < 5 keep the first relation and a second one
                val op2 = p.next()
                if (op2.isRelation()) {
                    val rhs2 = p.expr()
                    return Statement.System(listOf(Statement.Relation(normOp(op), lhs, rhs), Statement.Relation(normOp(op2), rhs, rhs2)))
                }
                throw MathError("Could not read everything after ${rhs}")
            }
            return Statement.Relation(normOp(op), lhs, rhs)
        }
        throw MathError("Unexpected “${describe(op)}”")
    }

    fun expr(n: MNode): Expr {
        val p = Parser(prepare(n))
        val e = p.expr()
        if (!p.atEnd()) throw MathError("Unexpected “${describe(p.peek())}”")
        return e
    }

    private fun normOp(n: MNode) = when ((n as MNode.Tok).text) { "<=" -> "≤"; ">=" -> "≥"; "!=" -> "≠"; else -> n.text }

    private fun describe(n: MNode?): String = when (n) {
        null -> "end"
        is MNode.Tok -> n.text
        else -> n.toPlain()
    }

    private fun MNode.isOp(s: String) = this is MNode.Tok && (kind == Kind.OP || kind == Kind.OPEN || kind == Kind.CLOSE) && text == s
    private fun MNode.isRelation() = this is MNode.Tok && kind == Kind.OP && (text in MathSymbols.RELATIONS || text in setOf("<=", ">=", "!="))

    private fun split(items: List<MNode>, sep: (MNode) -> Boolean): List<List<MNode>> {
        val out = ArrayList<List<MNode>>(); var cur = ArrayList<MNode>(); var depth = 0
        for (it in items) {
            if (it is MNode.Tok && it.kind == Kind.OPEN) depth++
            if (it is MNode.Tok && it.kind == Kind.CLOSE) depth--
            if (depth == 0 && sep(it)) { out.add(cur); cur = ArrayList() } else cur.add(it)
        }
        out.add(cur)
        return out
    }

    /** Flattens nested rows, merges digits into numbers and letters into function names. */
    fun prepare(n: MNode): List<MNode> {
        val flat = ArrayList<MNode>()
        fun walk(x: MNode) { if (x is MNode.Row) x.items.forEach { walk(it) } else flat.add(x) }
        walk(n)
        val merged = ArrayList<MNode>()
        for (t in flat) {
            val last = merged.lastOrNull()
            val isDigitish = t is MNode.Tok && (t.kind == Kind.NUMBER || (t.kind == Kind.OP && t.text == "."))
            if (isDigitish && last is MNode.Tok && last.kind == Kind.NUMBER && !(last.text.contains('.') && (t as MNode.Tok).text == ".")) {
                merged[merged.size - 1] = MNode.num(last.text + (t as MNode.Tok).text)
            } else if (isDigitish && (t as MNode.Tok).text == ".") {
                merged.add(MNode.num("0."))
            } else merged.add(t)
        }
        return mergeFunctionNames(merged)
    }

    private class Parser(val items: List<MNode>) {
        var pos = 0
        fun atEnd() = pos >= items.size
        fun peek(): MNode? = items.getOrNull(pos)
        fun next(): MNode = items[pos++]

        fun expr(): Expr {
            var left = term()
            while (!atEnd()) {
                val t = peek()
                if (t is MNode.Tok && t.kind == Kind.OP && t.text in setOf("+", "-", "−", "±")) {
                    next()
                    val right = term()
                    left = if (t.text == "+" || t.text == "±") Expr.add(left, right) else Expr.sub(left, right)
                } else break
            }
            return left
        }

        fun term(): Expr {
            var left = unary()
            while (!atEnd()) {
                val t = peek()!!
                if (t is MNode.Tok && t.kind == Kind.OP && t.text in setOf("×", "·", "*", "⋅")) { next(); left = Expr.mul(left, unary()); continue }
                if (t is MNode.Tok && t.kind == Kind.OP && t.text in setOf("÷", "/")) { next(); left = Expr.div(left, unary()); continue }
                if (startsPrimary(t)) { left = Expr.mul(left, postfix()); continue }
                break
            }
            return left
        }

        /** Function arguments without brackets: sin 2x → sin(2x), but sin x + 1 → sin(x) + 1. */
        fun implicitProduct(): Expr {
            var left = postfix()
            while (!atEnd()) {
                val t = peek()!!
                if (startsPrimary(t) && !(t is MNode.Tok && t.kind == Kind.FUNC) && t !is MNode.Big) left = Expr.mul(left, postfix()) else break
            }
            return left
        }

        fun startsPrimary(t: MNode): Boolean = when (t) {
            is MNode.Tok -> when (t.kind) {
                Kind.NUMBER, Kind.IDENT, Kind.FUNC -> true
                Kind.OPEN -> t.text != "|" || true
                Kind.OP -> t.text == "∞" || t.text == "|"
                else -> false
            }
            else -> true
        }

        fun unary(): Expr {
            val t = peek()
            if (t is MNode.Tok && t.kind == Kind.OP && (t.text == "-" || t.text == "−")) { next(); return Expr.neg(unary()) }
            if (t is MNode.Tok && t.kind == Kind.OP && t.text == "+") { next(); return unary() }
            return postfix()
        }

        fun postfix(): Expr {
            var e = primary()
            while (!atEnd()) {
                val t = peek()
                if (t is MNode.Tok && t.kind == Kind.OP && t.text == "!") { next(); e = Expr.call("fact", e) }
                else if (t is MNode.Tok && t.kind == Kind.OP && t.text in setOf("^", "**")) { next(); e = Expr.pow(e, unary()) }
                else break
            }
            return e
        }

        fun primary(): Expr {
            if (atEnd()) throw MathError("Expression ends too early")
            val t = next()
            return when (t) {
                is MNode.Tok -> tok(t)
                is MNode.Frac -> frac(t)
                is MNode.Scripts -> scripts(t)
                is MNode.Root -> {
                    val a = expr(t.arg)
                    if (t.index == null) Expr.pow(a, Expr.n(0.5)) else Expr.pow(a, Expr.div(Expr.ONE, expr(t.index)))
                }
                is MNode.Matrix -> {
                    val m = Expr.Mat(t.rows.map { r -> r.map { expr(it) } })
                    if (t.delim == '|') Expr.call("det", m) else m
                }
                is MNode.Big -> big(t)
                is MNode.Row -> expr(t)
            }
        }

        private fun tok(t: MNode.Tok): Expr = when (t.kind) {
            Kind.NUMBER -> Expr.Num(t.text.toDoubleOrNull() ?: throw MathError("Bad number ${t.text}"))
            Kind.IDENT -> when (t.text) { "π", "pi" -> Expr.PI; else -> Expr.Sym(t.text) }
            Kind.FUNC -> function(t.text, null, null)
            Kind.OPEN -> {
                val close = matching(t.text)
                if (t.text == "|") {
                    val inner = until { it is MNode.Tok && it.text == "|" }
                    Expr.call("abs", inner)
                } else {
                    val inner = until { it is MNode.Tok && it.kind == Kind.CLOSE && it.text == close }
                    inner
                }
            }
            Kind.OP -> when (t.text) {
                "∞" -> Expr.Num(Double.POSITIVE_INFINITY)
                "|" -> Expr.call("abs", until { it is MNode.Tok && it.text == "|" })
                else -> throw MathError("Unexpected “${t.text}”")
            }
            else -> throw MathError("Unexpected “${t.text}”")
        }

        private fun matching(open: String) = when (open) { "(" -> ")"; "[" -> "]"; "{" -> "}"; else -> open }

        /** Parses up to (and consumes) the closing token. */
        private fun until(isClose: (MNode) -> Boolean): Expr {
            val start = pos
            var depth = 0
            while (!atEnd()) {
                val x = peek()!!
                if (depth == 0 && isClose(x)) break
                if (x is MNode.Tok && x.kind == Kind.OPEN && x.text != "|") depth++
                if (x is MNode.Tok && x.kind == Kind.CLOSE) depth--
                pos++
            }
            if (atEnd()) throw MathError("A bracket is not closed")
            val inner = items.subList(start, pos)
            pos++ // closing token
            if (inner.isEmpty()) throw MathError("Empty brackets")
            val p = Parser(inner)
            val e = p.expr()
            if (!p.atEnd()) {
                // (a, b) inside a function call: keep the first argument only here
                if (p.peek()?.isOp(",") == true) return e
                throw MathError("Unexpected “${describe(p.peek())}”")
            }
            return e
        }

        private fun function(name: String, sub: MNode?, sup: MNode?): Expr {
            if (name == "lim") {
                val lower = sub ?: throw MathError("Write the limit as lim with x→a underneath")
                return limit(lower)
            }
            // argument: (…) or an implicit product
            val arg: Expr
            val args = ArrayList<Expr>()
            val nx = peek()
            if (nx is MNode.Tok && nx.kind == Kind.OPEN && nx.text == "(") {
                next()
                val start = pos; var depth = 0
                while (!atEnd()) {
                    val x = peek()!!
                    if (depth == 0 && x is MNode.Tok && x.kind == Kind.CLOSE && x.text == ")") break
                    if (x is MNode.Tok && x.kind == Kind.OPEN) depth++
                    if (x is MNode.Tok && x.kind == Kind.CLOSE) depth--
                    pos++
                }
                if (atEnd()) throw MathError("A bracket is not closed")
                val inner = items.subList(start, pos); pos++
                for (part in split(inner) { it.isOp(",") }) args += Parser(part).expr()
                arg = args[0]
            } else if (nx is MNode.Matrix) {
                arg = primary()
            } else {
                arg = implicitProduct()
            }
            var fname = when (name) { "arcsin" -> "asin"; "arccos" -> "acos"; "arctan" -> "atan"; else -> name }
            var power: Expr? = null
            if (sup != null) {
                val s = Simplify.simplify(expr(sup))
                if (s == Expr.MINUS_ONE && fname in setOf("sin", "cos", "tan")) fname = "a$fname" else power = s
            }
            val call = when {
                fname == "log" && sub != null -> Expr.call("logb", arg, expr(sub))
                fname == "det" -> Expr.call("det", arg)
                args.size > 1 -> Expr.Call(fname, args)
                else -> Expr.call(fname, arg)
            }
            return if (power != null) Expr.pow(call, power) else call
        }

        private fun frac(f: MNode.Frac): Expr {
            dOrder(f.num)?.let { order ->
                val den = prepare(f.den)
                // d/dx or d²/dx²
                if (den.size == 2 && den[0].isIdent("d")) {
                    val v = when (val x = den[1]) {
                        is MNode.Tok -> x.text
                        is MNode.Scripts -> (x.base as? MNode.Tok)?.text
                        else -> null
                    }
                    if (v != null) {
                        if (atEnd()) throw MathError("Write what to differentiate after d/d$v")
                        // d/dx (…) applies to the bracket; without brackets it applies to everything that follows
                        val body = if (peek()?.let { it is MNode.Tok && it.kind == Kind.OPEN } == true) postfix() else expr()
                        return Expr.Deriv(body, v, order)
                    }
                }
            }
            // dy/dx with something written in the numerator: d(x²)/dx
            val num = prepare(f.num); val den = prepare(f.den)
            if (num.size >= 2 && num[0].isIdent("d") && den.size == 2 && den[0].isIdent("d") && den[1] is MNode.Tok) {
                val body = Parser(num.drop(1)).expr()
                return Expr.Deriv(body, (den[1] as MNode.Tok).text, 1)
            }
            return Expr.div(expr(f.num), expr(f.den))
        }

        private fun MNode.isIdent(s: String) = this is MNode.Tok && kind == Kind.IDENT && text == s

        private fun dOrder(n: MNode): Int? {
            val items = prepare(n)
            if (items.size != 1) return null
            val x = items[0]
            if (x.isIdent("d") || x.isIdent("∂")) return 1
            if (x is MNode.Scripts && x.base.isIdent("d") && x.sup != null) return (x.sup as? MNode.Tok)?.text?.toIntOrNull()
            return null
        }

        private fun scripts(s: MNode.Scripts): Expr {
            val b = s.base
            if (b is MNode.Tok && b.kind == Kind.FUNC) return function(b.text, s.sub, s.sup)
            val base: Expr = if (b is MNode.Tok && b.kind == Kind.IDENT && s.sub != null) {
                Expr.Sym(b.text + "_" + s.sub.toPlain())
            } else expr(b)
            return if (s.sup != null) {
                val sup = s.sup
                // prime marks: f′ is not a power
                // A′ is the transpose of a matrix (for functions write d/dx)
                if (sup is MNode.Tok && sup.text in setOf("′", "'")) return Expr.call("transpose", base)
                Expr.pow(base, expr(sup))
            } else base
        }

        private fun big(b: MNode.Big): Expr = when (b.op) {
            "∫" -> {
                // integrand runs to "d<var>"
                var k = pos
                var v: String? = null
                while (k < items.size - 1) {
                    if (items[k].isIdent("d") && items[k + 1] is MNode.Tok && (items[k + 1] as MNode.Tok).kind == Kind.IDENT) {
                        v = (items[k + 1] as MNode.Tok).text; break
                    }
                    k++
                }
                val body: Expr
                if (v != null) {
                    val slice = items.subList(pos, k)
                    body = if (slice.isEmpty()) Expr.ONE else Parser(slice).expr()
                    pos = k + 2
                } else {
                    // "dx" misread (d as a, o, ∂…): treat a trailing pair of letters ending in the variable as the differential
                    val rest = items.subList(pos, items.size)
                    val relAt = rest.indexOfFirst { it.isRelation() }.let { if (it < 0) rest.size else it }
                    val seg = rest.subList(0, relAt)
                    val tail = seg.takeLast(2)
                    if (seg.size >= 3 && tail.all { it is MNode.Tok && it.kind == Kind.IDENT } && (tail[1] as MNode.Tok).text in setOf("x", "y", "t", "u", "z", "θ")) {
                        v = (tail[1] as MNode.Tok).text
                        body = Parser(seg.dropLast(2)).expr()
                        pos += relAt
                    } else {
                        body = term(); v = Solver.preferredVariable(body.freeSymbols().toList()) ?: "x"
                    }
                }
                Expr.Integral(body, v!!, b.lower?.let { expr(it) }, b.upper?.let { expr(it) })
            }
            "Σ", "∑", "∏", "Π" -> {
                val lower = b.lower ?: throw MathError("Write the starting value under the sum, e.g. n=1")
                val parts = prepare(lower)
                val eq = parts.indexOfFirst { it.isOp("=") }
                if (eq != 1 || parts[0] !is MNode.Tok) throw MathError("Write the sum's start as n=1")
                val v = (parts[0] as MNode.Tok).text
                val lo = Parser(parts.drop(2)).expr()
                val hi = b.upper?.let { expr(it) } ?: throw MathError("Write the upper limit above the sum")
                Expr.Series(term(), v, lo, hi, product = b.op == "∏" || b.op == "Π")
            }
            "lim" -> limit(b.lower ?: throw MathError("Write x→a under lim"))
            else -> throw MathError("Unknown operator ${b.op}")
        }

        private fun limit(lower: MNode): Expr {
            val parts = prepare(lower)
            val arrow = parts.indexOfFirst { it.isOp("→") || it.isOp("->") }
            if (arrow != 1 || parts[0] !is MNode.Tok) throw MathError("Write the limit as x→a")
            val v = (parts[0] as MNode.Tok).text
            var rest = parts.drop(2)
            var side = 0
            val last = rest.lastOrNull()
            if (last is MNode.Scripts && last.sup != null) {
                val s = last.sup.toPlain()
                if (s == "+" || s == "-" || s == "−") { side = if (s == "+") 1 else -1; rest = rest.dropLast(1) + last.base }
            }
            val to = Parser(rest).expr()
            return Expr.Limit(term(), v, to, side)
        }
    }
}
