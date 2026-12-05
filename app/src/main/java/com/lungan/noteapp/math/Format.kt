package com.lungan.noteapp.math

import kotlin.math.*

/** Number formatting: integers, fractions, surds and multiples of π where they are exact. */
object Format {

    /** Rounds values that are within floating-point noise of a short decimal. */
    fun snap(v: Double): Double {
        if (!v.isFinite() || v == 0.0) return if (v == 0.0) 0.0 else v
        val r = v.roundToLong().toDouble()
        if (abs(v - r) < 1e-9 * max(1.0, abs(v))) return r
        val mag = 10.0.pow(12 - ceil(log10(abs(v))).toInt())
        return (v * mag).roundToLong() / mag
    }

    /** Short plain form for captions and tables. */
    fun plain(v: Double): String {
        if (v.isNaN()) return "undefined"
        if (v.isInfinite()) return if (v > 0) "∞" else "−∞"
        val s = snap(v)
        if (s == s.roundToLong().toDouble() && abs(s) < 1e15) return minus(s.roundToLong().toString())
        fraction(s)?.let { (p, q) -> return minus("$p/$q") }
        return num(s)
    }

    /** Decimal with up to 6 significant digits; scientific for very large or small values. */
    fun num(v: Double): String {
        if (v.isNaN()) return "–"
        if (v.isInfinite()) return if (v > 0) "∞" else "−∞"
        val s = snap(v)
        if (s == s.roundToLong().toDouble() && abs(s) < 1e12) return minus(s.roundToLong().toString())
        val a = abs(s)
        if (a >= 1e9 || a < 1e-4) {
            val e = floor(log10(a)).toInt()
            val m = s / 10.0.pow(e)
            return minus(trim("%.4f".format(java.util.Locale.ROOT, m))) + "×10" + superscript(e)
        }
        val digits = (6 - ceil(log10(a)).toInt()).coerceIn(0, 10)
        return minus(trim("%.${digits}f".format(java.util.Locale.ROOT, s)))
    }

    /** p-values as journals print them. */
    fun p(v: Double): String = when {
        v < 0.0001 -> "< 0.0001"
        else -> trim("%.4f".format(java.util.Locale.ROOT, v))
    }

    private fun trim(s: String) = if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
    private fun minus(s: String) = s.replace('-', '−')

    fun superscript(n: Int): String {
        val map = "⁰¹²³⁴⁵⁶⁷⁸⁹"
        return n.toString().map { if (it == '-') '⁻' else map[it - '0'] }.joinToString("")
    }

    /** p/q with a small denominator if [v] is (numerically) rational. */
    fun fraction(v: Double, maxDen: Long = 1000): Pair<Long, Long>? {
        if (!v.isFinite()) return null
        var h0 = 0L; var h1 = 1L; var k0 = 1L; var k1 = 0L
        var x = v
        repeat(30) {
            val a = floor(x)
            val h2 = a.toLong() * h1 + h0; val k2 = a.toLong() * k1 + k0
            if (k2 > maxDen) return null
            h0 = h1; h1 = h2; k0 = k1; k1 = k2
            if (abs(v - h1.toDouble() / k1) < 1e-10 * max(1.0, abs(v))) return if (k1 == 1L) null else h1 to k1
            val f = x - a
            if (f < 1e-12) return null
            x = 1 / f
        }
        return null
    }

    /** √n = out·√inside. */
    fun extractSquare(n: Long): Pair<Long, Long> {
        var out = 1L; var inside = n; var f = 2L
        while (f * f <= inside) { while (inside % (f * f) == 0L) { inside /= f * f; out *= f }; f++ }
        return out to inside
    }

    /** Recognises values like √3/2 or 1/2 from trig at nice angles. */
    fun exactTrig(v: Double): Expr? = exactSurd(v)

    /** Expresses v as (p/q)·√r when that is exact with small numbers, else null. */
    fun exactSurd(v: Double): Expr? {
        if (!v.isFinite() || v == 0.0) return null
        fraction(v)?.let { return null }
        for (r in listOf(2L, 3L, 5L, 6L, 7L, 10L, 11L, 13L, 14L, 15L)) {
            val k = v / sqrt(r.toDouble())
            val f = fraction(k, 100) ?: if (abs(k - k.roundToLong()) < 1e-10) (k.roundToLong() to 1L) else null
            if (f != null) {
                val root = Expr.Pow(Expr.Num(r.toDouble()), Expr.Num(0.5))
                val coef = f.first.toDouble() / f.second
                return if (coef == 1.0) root else Expr.Mul(listOf(Expr.Num(coef), root))
            }
        }
        return null
    }

    /** Multiples of π such as 3π/4. */
    fun piMultiple(v: Double): Pair<Long, Long>? {
        if (v == 0.0) return null
        val k = v / PI
        if (abs(k - k.roundToLong()) < 1e-10) return k.roundToLong() to 1L
        return fraction(k, 12)
    }

    fun complex(z: Complex): String {
        if (z.isReal) return plain(z.re)
        val re = if (abs(z.re) < 1e-12) "" else plain(z.re)
        val im = abs(z.im)
        val imS = if (abs(im - 1) < 1e-12) "i" else num(im) + "i"
        return when {
            re.isEmpty() -> (if (z.im < 0) "−" else "") + imS
            else -> "$re ${if (z.im < 0) "−" else "+"} $imS"
        }
    }
}
