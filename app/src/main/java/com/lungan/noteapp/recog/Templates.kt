package com.lungan.noteapp.recog

import kotlin.math.*

/**
 * Built-in handwriting templates for maths symbols, written as small path
 * programs in a unit box (y grows downwards):
 *   M x y   move,   L x y   line,   Q cx cy x y   quadratic curve,
 *   C c1x c1y c2x c2y x y   cubic curve,   O cx cy rx ry   full ellipse (anticlockwise from the top).
 * Strokes are separated by "|". Several variants per symbol cover common ways of writing it.
 * The user's own calibration samples are added on top of these and weigh more.
 */
object Templates {

    val SOURCE: Map<String, List<String>> = linkedMapOf(
        // ---- digits ----
        "0" to listOf("O .35 .5 .33 .5", "M .45 .02 C .05 .0 .0 .95 .35 1 C .75 1 .75 .05 .4 .02"),
        "1" to listOf("M .1 0 L .1 1", "M 0 .2 L .25 0 L .25 1", "M 0 .2 L .25 0 L .25 1 | M 0 1 L .5 1"),
        "2" to listOf("M .05 .25 C .05 -.05 .8 -.05 .75 .3 C .7 .55 .1 .85 .02 1 L .8 1",
                      "M .05 .2 C .2 -.05 .8 0 .7 .35 L .02 1 L .8 1"),
        "3" to listOf("M .05 .1 C .4 -.08 .85 .1 .65 .38 C .55 .5 .3 .48 .3 .48 C .9 .5 .9 1.05 .05 .9",
                      "M .05 .05 L .7 .05 L .3 .45 C .9 .45 .9 1.05 .05 .9"),
        "4" to listOf("M .55 0 L .02 .68 L .85 .68 | M .62 .3 L .62 1",
                      "M .1 0 L .05 .6 L .85 .6 | M .65 0 L .65 1",
                      "M .65 1 L .65 0 L .02 .7 L .9 .7"),
        "5" to listOf("M .75 0 L .15 0 L .1 .45 C .45 .3 .85 .45 .78 .75 C .7 1.05 .25 1 .05 .85",
                      "M .15 0 L .1 .45 C .45 .3 .85 .45 .78 .75 C .7 1.05 .25 1 .05 .85 | M .15 0 L .78 0"),
        "6" to listOf("M .7 .02 C .3 -.05 .02 .4 .07 .7 C .12 1.05 .75 1.05 .75 .7 C .75 .4 .2 .4 .07 .7"),
        "7" to listOf("M .02 0 L .8 0 L .3 1", "M .02 0 L .8 0 L .3 1 | M .2 .5 L .7 .5"),
        "8" to listOf("M .4 .48 C -.1 .3 .15 -.05 .4 0 C .68 -.05 .9 .3 .4 .48 C -.1 .7 .08 1.05 .4 1 C .75 1.05 .9 .7 .4 .48",
                      "O .4 .25 .28 .25 | O .4 .74 .33 .26"),
        "9" to listOf("M .72 .28 C .72 -.04 .05 -.04 .05 .28 C .05 .55 .72 .55 .72 .28 L .68 1",
                      "M .72 .28 C .72 -.04 .05 -.04 .05 .28 C .05 .55 .72 .55 .72 .28 C .72 .7 .6 1 .2 1"),
        // ---- letters common in maths ----
        "x" to listOf("M 0 0 L 1 1 | M 1 0 L 0 1", "M 0 .1 C .4 -.1 .55 1.1 1 .9 | M 1 .1 C .6 .15 .4 .85 0 .9",
                      // the ")(" x common in Indian and British schools: two arcs back to back
                      "M .02 .05 C .7 .08 .7 .92 .02 .95 | M .98 .05 C .3 .08 .3 .92 .98 .95",
                      "M .02 .12 C .35 -.05 .5 .25 .5 .5 C .5 .8 .35 1.02 .05 .9 | M .95 .1 C .65 -.02 .5 .25 .5 .5 C .5 .8 .7 1.02 1 .88"),
        "y" to listOf("M 0 0 L .63 .56 | M 1 0 L .35 1", "M 0 0 Q .1 .6 .5 .5 Q .8 .4 .9 0 L .85 .8 Q .8 1.05 .3 .95"),
        "z" to listOf("M 0 0 L 1 0 L 0 1 L 1 1"),
        "a" to listOf("M .85 .2 C .55 -.12 .02 .15 .08 .62 C .14 1.05 .78 .95 .85 .5 L .85 .05 L .92 1",
                      "M .85 .3 C .7 -.1 .0 0 .05 .6 C .1 1.05 .7 1 .85 .6 | M .85 .05 L .85 1"),
        "b" to listOf("M .12 0 L .12 1 C .12 .5 .88 .4 .85 .75 C .8 1.05 .2 1 .12 .9"),
        "c" to listOf("M .88 .2 C .5 -.12 .02 .2 .08 .55 C .14 1 .65 1.05 .92 .8"),
        "d" to listOf("M .88 0 L .88 1 | M .88 .6 C .7 .35 .1 .4 .12 .75 C .15 1.05 .75 1.05 .88 .8",
                      "M .88 .6 C .7 .35 .1 .4 .12 .75 C .15 1.05 .75 1.05 .88 .8 L .88 0 L .9 1"),
        "e" to listOf("M .1 .5 L .85 .5 C .9 .08 .2 -.02 .1 .5 C .04 1 .7 1.05 .92 .85"),
        "f" to listOf("M .85 .05 C .6 -.08 .45 .1 .45 .3 L .45 1 | M .1 .38 L .8 .38"),
        "g" to listOf("M .82 .25 C .82 -.05 .08 -.05 .08 .25 C .08 .55 .82 .55 .82 .25 L .8 .85 C .78 1.05 .25 1.05 .1 .9"),
        "h" to listOf("M .12 0 L .12 1 | M .12 .55 C .3 .3 .85 .3 .85 .6 L .85 1", "M .12 0 L .12 1 C .12 .55 .3 .3 .85 .4 L .85 1"),
        "i" to listOf("M .5 .3 L .5 1 | M .5 0 L .5 .03"),
        "j" to listOf("M .6 .3 L .6 .85 C .6 1.05 .2 1.05 .1 .9 | M .6 0 L .6 .03"),
        "k" to listOf("M .12 0 L .12 1 | M .85 .3 L .12 .7 L .85 1", "M .12 0 L .12 1 | M .85 .3 L .15 .65 | M .35 .55 L .85 1"),
        "l" to listOf("M .5 0 L .5 1", "M .2 .85 C .6 .5 .8 .1 .55 0 C .3 0 .25 .7 .35 .95 C .45 1.05 .75 .9 .9 .8"),
        "m" to listOf("M .05 1 L .05 .1 C .2 -.05 .45 0 .5 .3 L .5 1 L .5 .3 C .55 0 .9 -.05 .95 .3 L .95 1"),
        "n" to listOf("M .1 1 L .1 .15 C .3 -.05 .85 -.05 .85 .4 L .85 1", "M .1 0 L .1 1 | M .1 .3 C .3 -.05 .85 -.05 .85 .4 L .85 1"),
        "p" to listOf("M .12 .05 L .12 1 | M .12 .15 C .3 -.05 .9 0 .88 .3 C .85 .6 .3 .6 .12 .45"),
        "q" to listOf("M .85 .3 C .85 -.05 .1 -.05 .1 .3 C .1 .6 .85 .6 .85 .3 L .85 1 L .95 .9"),
        "r" to listOf("M .1 1 L .1 .1 | M .1 .35 C .3 0 .65 -.05 .9 .1", "M .1 1 L .1 .1 C .3 0 .65 -.05 .9 .12"),
        "s" to listOf("M .85 .12 C .6 -.08 .05 .05 .15 .35 C .25 .55 .85 .5 .85 .78 C .85 1.05 .25 1.05 .05 .85"),
        "t" to listOf("M .45 0 L .45 .9 C .45 1.02 .7 1.02 .85 .9 | M .1 .3 L .85 .3", "M .45 0 L .45 1 | M .1 .3 L .85 .3"),
        "u" to listOf("M .08 0 L .08 .7 C .1 1.05 .8 1.05 .85 .6 L .85 0 L .9 1"),
        "v" to listOf("M 0 0 L .5 1 L 1 0"),
        "w" to listOf("M 0 0 L .25 1 L .5 .3 L .75 1 L 1 0"),
        "A" to listOf("M 0 1 L .5 0 L 1 1 | M .2 .6 L .8 .6"),
        "B" to listOf("M .1 0 L .1 1 | M .1 0 C .9 0 .9 .48 .1 .48 C 1 .48 1 1 .1 1"),
        "C" to listOf("M .9 .12 C .6 -.1 .0 .05 .02 .5 C .04 .95 .6 1.1 .92 .88"),
        "N" to listOf("M .1 1 L .1 0 L .9 1 L .9 0"),
        // ---- Greek ----
        "π" to listOf("M 0 .1 L 1 .1 | M .3 .1 L .25 1 | M .7 .1 L .75 1", "M 0 .2 Q .5 0 1 .12 | M .3 .1 L .22 1 | M .7 .1 Q .7 .8 .9 1"),
        "θ" to listOf("O .4 .5 .38 .5 | M .05 .5 L .75 .5", "M .4 0 C -.1 0 -.1 1 .4 1 C .9 1 .9 0 .4 0 L .1 .5 L .75 .5"),
        "α" to listOf("M .95 .1 C .6 1.15 0 1 .08 .5 C .15 0 .6 .1 1 .95"),
        "β" to listOf("M .15 1.3 L .15 .3 C .15 -.05 .75 -.05 .7 .25 C .65 .45 .35 .45 .3 .45 C .95 .45 .95 1 .15 .85"),
        "λ" to listOf("M .1 0 L 1 1 | M .55 .45 L 0 1"),
        "μ" to listOf("M .1 1.3 L .1 0 L .1 .7 C .12 1 .75 1 .8 .6 L .8 0 L .85 1"),
        "σ" to listOf("M 1 .05 L .4 .05 C -.05 .05 .0 1 .45 1 C .9 1 .85 .1 .4 .05"),
        "Δ" to listOf("M .5 0 L 0 1 L 1 1 L .5 0"),
        // ---- operators and punctuation ----
        "+" to listOf("M .5 0 L .5 1 | M 0 .5 L 1 .5", "M 0 .5 L 1 .5 | M .5 0 L .5 1"),
        "×" to listOf("M .1 .1 L .9 .9 | M .9 .1 L .1 .9"),
        "÷" to listOf("M 0 .5 L 1 .5 | M .5 .05 L .5 .08 | M .5 .92 L .5 .95"),
        "=" to listOf("M 0 .25 L 1 .25 | M 0 .75 L 1 .75"),
        "<" to listOf("M 1 0 L 0 .5 L 1 1"),
        ">" to listOf("M 0 0 L 1 .5 L 0 1"),
        "≤" to listOf("M 1 0 L 0 .4 L 1 .75 | M 0 1 L 1 1"),
        "≥" to listOf("M 0 0 L 1 .4 L 0 .75 | M 0 1 L 1 1"),
        "±" to listOf("M .5 0 L .5 .7 | M 0 .35 L 1 .35 | M 0 1 L 1 1"),
        "(" to listOf("M .9 0 C 0 .25 0 .75 .9 1"),
        ")" to listOf("M .1 0 C 1 .25 1 .75 .1 1"),
        "[" to listOf("M .9 0 L .1 0 L .1 1 L .9 1"),
        "]" to listOf("M .1 0 L .9 0 L .9 1 L .1 1"),
        "{" to listOf("M .9 0 C .3 0 .6 .45 .05 .5 C .6 .55 .3 1 .9 1"),
        "}" to listOf("M .1 0 C .7 0 .4 .45 .95 .5 C .4 .55 .7 1 .1 1"),
        "/" to listOf("M 1 0 L 0 1"),
        "!" to listOf("M .5 0 L .5 .72 | M .5 .97 L .5 1"),
        "∞" to listOf("M .5 .5 C .3 .05 0 .2 0 .5 C 0 .8 .3 .95 .5 .5 C .7 .05 1 .2 1 .5 C 1 .8 .7 .95 .5 .5"),
        "→" to listOf("M 0 .5 L 1 .5 | M .75 .2 L 1 .5 L .75 .8", "M 0 .5 L 1 .5 L .75 .2 | M 1 .5 L .75 .8"),
        "Σ" to listOf("M .95 .05 L .05 .05 L .55 .5 L .05 .95 L .95 .95", "M .9 0 L .05 0 L .55 .5 L .05 1 L .95 1"),
        "∫" to listOf("M .95 .08 C .8 -.05 .55 0 .5 .3 L .45 .7 C .4 1 .15 1.05 .02 .9")
    )

    /** How a symbol sits on the line, used by the layout analyser. */
    enum class Shape { ASCENDER, DESCENDER, CENTRAL, OPERATOR, TALL }

    fun shape(label: String): Shape = when {
        label.length > 1 -> Shape.ASCENDER
        label[0] in "gjpqyβμ" -> Shape.DESCENDER
        label[0] in "acemnorsuvwxzαθπσ∞" -> Shape.CENTRAL
        label[0] in "+−-×÷=<>≤≥±→·" -> Shape.OPERATOR
        label[0] in "()[]{}|∫Σ√" -> Shape.TALL
        else -> Shape.ASCENDER
    }

    /** Parses one template program into strokes. */
    fun strokes(program: String): List<RStroke> = program.split('|').map { strokeOf(it.trim()) }

    private fun strokeOf(src: String): RStroke {
        val tok = src.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val pts = ArrayList<Pt>()
        var i = 0; var cx = 0f; var cy = 0f
        fun f() = tok[i++].toFloat()
        while (i < tok.size) {
            when (tok[i++]) {
                "M" -> { cx = f(); cy = f(); pts.add(Pt(cx, cy)) }
                "L" -> { val x = f(); val y = f(); for (k in 1..8) pts.add(Pt(cx + (x - cx) * k / 8, cy + (y - cy) * k / 8)); cx = x; cy = y }
                "Q" -> { val qx = f(); val qy = f(); val x = f(); val y = f()
                    for (k in 1..12) { val t = k / 12f; val u = 1 - t; pts.add(Pt(u * u * cx + 2 * u * t * qx + t * t * x, u * u * cy + 2 * u * t * qy + t * t * y)) }
                    cx = x; cy = y }
                "C" -> { val ax = f(); val ay = f(); val bx = f(); val by = f(); val x = f(); val y = f()
                    for (k in 1..16) { val t = k / 16f; val u = 1 - t
                        pts.add(Pt(u * u * u * cx + 3 * u * u * t * ax + 3 * u * t * t * bx + t * t * t * x, u * u * u * cy + 3 * u * u * t * ay + 3 * u * t * t * by + t * t * t * y)) }
                    cx = x; cy = y }
                "O" -> { val ox = f(); val oy = f(); val rx = f(); val ry = f()
                    for (k in 0..32) { val a = -PI / 2 - 2 * PI * k / 32; pts.add(Pt(ox + rx * cos(a).toFloat(), oy + ry * sin(a).toFloat())) }
                    cx = pts.last().x; cy = pts.last().y }
            }
        }
        // give templates a time order so they can also be fed to ML Kit in tests
        return pts.mapIndexed { k, p -> Pt(p.x, p.y, k * 8L) }
    }
}
