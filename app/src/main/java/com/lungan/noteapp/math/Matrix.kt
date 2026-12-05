package com.lungan.noteapp.math

import kotlin.math.*

/** Dense real matrix with the operations a linear-algebra course needs. */
class Matrix(val rows: Int, val cols: Int, init: (Int, Int) -> Double = { _, _ -> 0.0 }) {
    val a = Array(rows) { i -> DoubleArray(cols) { j -> init(i, j) } }

    operator fun get(i: Int, j: Int) = a[i][j]
    operator fun set(i: Int, j: Int, v: Double) { a[i][j] = v }

    val isSquare get() = rows == cols

    fun copy() = Matrix(rows, cols) { i, j -> a[i][j] }

    operator fun plus(o: Matrix): Matrix { requireSame(o, "add"); return Matrix(rows, cols) { i, j -> a[i][j] + o.a[i][j] } }
    operator fun minus(o: Matrix): Matrix { requireSame(o, "subtract"); return Matrix(rows, cols) { i, j -> a[i][j] - o.a[i][j] } }

    operator fun times(o: Matrix): Matrix {
        if (cols != o.rows) throw MathError("Cannot multiply ${rows}×$cols by ${o.rows}×${o.cols}: inner sizes differ")
        return Matrix(rows, o.cols) { i, j -> var s = 0.0; for (k in 0 until cols) s += a[i][k] * o.a[k][j]; s }
    }

    fun scale(k: Double) = Matrix(rows, cols) { i, j -> a[i][j] * k }

    fun transpose() = Matrix(cols, rows) { i, j -> a[j][i] }

    fun trace(): Double { requireSquare("trace"); return (0 until rows).sumOf { a[it][it] } }

    private fun requireSame(o: Matrix, what: String) {
        if (rows != o.rows || cols != o.cols) throw MathError("Cannot $what ${rows}×$cols and ${o.rows}×${o.cols} matrices")
    }

    private fun requireSquare(what: String) { if (!isSquare) throw MathError("The $what needs a square matrix (this one is ${rows}×$cols)") }

    /** LU decomposition with partial pivoting: returns (LU combined, permutation, sign) or null if singular. */
    private fun lu(): Triple<Array<DoubleArray>, IntArray, Int>? {
        val n = rows
        val m = Array(n) { a[it].copyOf() }
        val perm = IntArray(n) { it }
        var sign = 1
        for (k in 0 until n) {
            var p = k
            for (i in k + 1 until n) if (abs(m[i][k]) > abs(m[p][k])) p = i
            if (abs(m[p][k]) < 1e-14) return null
            if (p != k) { val t = m[p]; m[p] = m[k]; m[k] = t; val ti = perm[p]; perm[p] = perm[k]; perm[k] = ti; sign = -sign }
            for (i in k + 1 until n) {
                m[i][k] /= m[k][k]
                for (j in k + 1 until n) m[i][j] -= m[i][k] * m[k][j]
            }
        }
        return Triple(m, perm, sign)
    }

    fun det(): Double {
        requireSquare("determinant")
        val (m, _, s) = lu() ?: return 0.0
        var d = s.toDouble()
        for (i in 0 until rows) d *= m[i][i]
        return Format.snap(d)
    }

    fun inverse(): Matrix {
        requireSquare("inverse")
        val n = rows
        val aug = Matrix(n, 2 * n) { i, j -> if (j < n) a[i][j] else if (j - n == i) 1.0 else 0.0 }.rref()
        for (i in 0 until n) if (abs(aug[i, i] - 1.0) > 1e-9) throw MathError("The matrix is singular (determinant 0), so it has no inverse")
        return Matrix(n, n) { i, j -> Format.snap(aug[i, j + n]) }
    }

    /** Reduced row echelon form (Gauss–Jordan with partial pivoting). */
    fun rref(): Matrix {
        val m = copy()
        var lead = 0
        for (r in 0 until rows) {
            if (lead >= cols) break
            var i = r
            while (true) {
                var best = i
                for (k in i until rows) if (abs(m[k, lead]) > abs(m[best, lead])) best = k
                if (abs(m[best, lead]) > 1e-12) { i = best; break }
                lead++
                if (lead == cols) return m.snapped()
                i = r
            }
            val t = m.a[i]; m.a[i] = m.a[r]; m.a[r] = t
            val lv = m[r, lead]
            for (j in 0 until cols) m[r, j] /= lv
            for (k in 0 until rows) if (k != r) {
                val f = m[k, lead]
                if (f != 0.0) for (j in 0 until cols) m[k, j] -= f * m[r, j]
            }
            lead++
        }
        return m.snapped()
    }

    /** Adjugate: transpose of the cofactor matrix (works for singular matrices too). */
    fun adjugate(): Matrix {
        requireSquare("adjugate")
        val n = rows
        if (n == 1) return Matrix(1, 1) { _, _ -> 1.0 }
        return Matrix(n, n) { i, j ->
            // cofactor C(j, i)
            val minor = Matrix(n - 1, n - 1) { r, c -> a[if (r < j) r else r + 1][if (c < i) c else c + 1] }
            val sign = if ((i + j) % 2 == 0) 1.0 else -1.0
            Format.snap(sign * minor.det())
        }
    }

    fun rank(): Int = rref().a.count { row -> row.any { abs(it) > 1e-9 } }

    fun power(p: Int): Matrix {
        requireSquare("power")
        if (p < 0) return inverse().power(-p)
        var result = identity(rows); var base = this; var k = p
        while (k > 0) { if (k and 1 == 1) result *= base; base *= base; k = k shr 1 }
        return result
    }

    /** Solves A·x = b exactly for square non-singular A, otherwise by least squares. */
    fun solveLeastSquaresOrExact(b: DoubleArray): DoubleArray {
        if (isSquare && lu() != null) {
            val aug = Matrix(rows, cols + 1) { i, j -> if (j < cols) a[i][j] else b[i] }.rref()
            return DoubleArray(cols) { aug[it, cols] }
        }
        val at = transpose()
        val ata = at * this
        val atb = at * Matrix(rows, 1) { i, _ -> b[i] }
        return ata.solveLeastSquaresOrExact(DoubleArray(cols) { atb[it, 0] })
    }

    /** Characteristic polynomial coefficients c₀..cₙ of det(λI − A) (Faddeev–LeVerrier). */
    fun characteristicPolynomial(): DoubleArray {
        requireSquare("characteristic polynomial")
        val n = rows
        val c = DoubleArray(n + 1); c[n] = 1.0
        var mk = Matrix(n, n)
        for (k in 1..n) {
            val am = this * mk
            mk = am + identity(n).scale(c[n - k + 1])
            c[n - k] = -(this * mk).trace() / k
        }
        return DoubleArray(n + 1) { Format.snap(c[it]) }
    }

    fun eigenvalues(): List<Complex> {
        requireSquare("eigenvalues")
        if (isSymmetric()) return jacobiEigen().first.sorted().map { Complex(Format.snap(it)) }
        return Polynomial.roots(characteristicPolynomial())
    }

    /** Eigenvector for a real eigenvalue by inverse iteration, scaled so its largest entry is 1. */
    fun eigenvector(lambda: Double): DoubleArray? {
        val n = rows
        val shift = lambda + 1e-10 * max(1.0, abs(lambda))
        val b = this - identity(n).scale(shift)
        var x = DoubleArray(n) { 1.0 + 0.1 * it }
        repeat(4) {
            val y = gaussSolve(b, x)
            val norm = sqrt(y.sumOf { it * it })
            if (norm == 0.0 || !norm.isFinite()) return null
            x = DoubleArray(n) { y[it] / norm }
        }
        val big = x.maxByOrNull { abs(it) } ?: return null
        return DoubleArray(n) { Format.snap(x[it] / big) }
    }

    /** Gaussian elimination that tolerates (near-)singular matrices by nudging tiny pivots. */
    private fun gaussSolve(m0: Matrix, b0: DoubleArray): DoubleArray {
        val n = m0.rows
        val m = Array(n) { m0.a[it].copyOf() }; val b = b0.copyOf()
        val scale = m.maxOf { r -> r.maxOf { abs(it) } }.coerceAtLeast(1e-300)
        for (k in 0 until n) {
            var p = k
            for (i in k + 1 until n) if (abs(m[i][k]) > abs(m[p][k])) p = i
            val t = m[p]; m[p] = m[k]; m[k] = t; val tb = b[p]; b[p] = b[k]; b[k] = tb
            if (abs(m[k][k]) < 1e-14 * scale) m[k][k] = 1e-14 * scale
            for (i in k + 1 until n) {
                val f = m[i][k] / m[k][k]
                for (j in k until n) m[i][j] -= f * m[k][j]
                b[i] -= f * b[k]
            }
        }
        val x = DoubleArray(n)
        for (i in n - 1 downTo 0) { var s = b[i]; for (j in i + 1 until n) s -= m[i][j] * x[j]; x[i] = s / m[i][i] }
        return x
    }

    fun isSymmetric(): Boolean = isSquare && (0 until rows).all { i -> (0 until i).all { j -> abs(a[i][j] - a[j][i]) < 1e-12 } }

    /** Cyclic Jacobi for symmetric matrices: (eigenvalues, eigenvectors as columns). */
    fun jacobiEigen(): Pair<DoubleArray, Matrix> {
        val n = rows
        val m = copy(); val v = identity(n)
        repeat(100) {
            var off = 0.0
            for (p in 0 until n) for (q in p + 1 until n) off += m[p, q] * m[p, q]
            if (off < 1e-24) return@repeat
            for (p in 0 until n) for (q in p + 1 until n) {
                if (abs(m[p, q]) < 1e-300) continue
                val th = (m[q, q] - m[p, p]) / (2 * m[p, q])
                val t = sign(th).let { if (it == 0.0) 1.0 else it } / (abs(th) + sqrt(th * th + 1))
                val c = 1 / sqrt(t * t + 1); val s = t * c
                for (k in 0 until n) { val mkp = m[k, p]; val mkq = m[k, q]; m[k, p] = c * mkp - s * mkq; m[k, q] = s * mkp + c * mkq }
                for (k in 0 until n) { val mpk = m[p, k]; val mqk = m[q, k]; m[p, k] = c * mpk - s * mqk; m[q, k] = s * mpk + c * mqk }
                for (k in 0 until n) { val vkp = v[k, p]; val vkq = v[k, q]; v[k, p] = c * vkp - s * vkq; v[k, q] = s * vkp + c * vkq }
            }
        }
        return DoubleArray(n) { m[it, it] } to v
    }

    private fun snapped() = Matrix(rows, cols) { i, j -> Format.snap(a[i][j]) }

    fun toExpr(): Expr = Expr.Mat(List(rows) { i -> List(cols) { j -> Expr.Num(a[i][j]) } })

    override fun equals(other: Any?) = other is Matrix && other.rows == rows && other.cols == cols &&
        (0 until rows).all { i -> (0 until cols).all { j -> abs(a[i][j] - other.a[i][j]) < 1e-9 } }

    override fun hashCode() = rows * 31 + cols

    override fun toString() = a.joinToString("\n") { r -> r.joinToString("\t") { Format.plain(it) } }

    companion object {
        fun identity(n: Int) = Matrix(n, n) { i, j -> if (i == j) 1.0 else 0.0 }
        fun of(rows: List<List<Double>>): Matrix {
            val c = rows.firstOrNull()?.size ?: 0
            if (rows.any { it.size != c }) throw MathError("Every row of a matrix needs the same number of entries")
            return Matrix(rows.size, c) { i, j -> rows[i][j] }
        }
    }
}
