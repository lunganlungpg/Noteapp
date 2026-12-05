package com.lungan.noteapp.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cases from real use: each line is what the recogniser hands over for one line of ink. */
class LiveMathTest {
    private var nextKey = 1L
    private fun key() = setOf(nextKey++)
    private fun line(s: String) = TextParser.parseOne(s)
    private fun tex(o: LiveMath.Outcome): String = when (o) {
        is LiveMath.Outcome.Answer -> o.node.toLatex()
        is LiveMath.Outcome.Solved -> o.node.toLatex()
        else -> o.toString()
    }.replace(" ", "")

    @Test fun arithmetic() {
        val lm = LiveMath()
        assertEquals("7", tex(lm.process(key(), line("6+1="))))
        assertEquals("11", tex(lm.process(key(), line("7+4="))))
        assertEquals("100", tex(lm.process(key(), line("99+1="))))
        assertEquals("18", tex(lm.process(key(), line("3×6="))))
        assertEquals("29", tex(lm.process(key(), line("35-6="))))
        assertEquals("\\frac{7}{2}", tex(lm.process(key(), line("\\frac{7}{2}="))))
    }

    @Test fun equationsAndSystems() {
        val lm = LiveMath()
        assertEquals("x=2,3", tex(lm.process(key(), line("x^2 - 5x + 6 = 0"))))
        assertEquals("x=\\frac{5}{2}", tex(lm.process(key(), line("2x - 5 = 0"))))
        val lm2 = LiveMath()
        assertEquals(LiveMath.Outcome.Nothing, lm2.process(key(), line("2x + 3y = 4")))
        assertEquals("x=-1,y=2", tex(lm2.process(key(), line("4x + 7y = 10"))))
        // later lines can use the solution
        assertEquals("1", tex(lm2.process(key(), line("x + y ="))))
    }

    @Test fun variables() {
        val lm = LiveMath()
        assertEquals(LiveMath.Outcome.Stored, lm.process(key(), line("a = 3")))
        assertEquals(LiveMath.Outcome.Stored, lm.process(key(), line("b = a^2 + 1")))
        assertEquals("13", tex(lm.process(key(), line("a + b ="))))
    }

    @Test fun matrices() {
        val lm = LiveMath()
        val k = key()
        assertEquals(LiveMath.Outcome.Stored, lm.process(k, line("A = [[2,3],[4,5]]")))
        assertEquals("\\begin{bmatrix}-\\frac{5}{2}&\\frac{3}{2}\\\\2&-1\\end{bmatrix}", tex(lm.process(key(), line("A^{-1} ="))))
        // A′ as the recogniser produces it
        val transpose = MNode.Row(listOf(MNode.Scripts(MNode.id("A"), null, MNode.op("′")), MNode.op("=")))
        assertEquals("\\begin{bmatrix}2&4\\\\3&5\\end{bmatrix}", tex(lm.process(key(), transpose)))
        val ata = MNode.Row(listOf(MNode.Scripts(MNode.id("A"), null, MNode.op("′")), MNode.id("A"), MNode.op("=")))
        assertEquals("\\begin{bmatrix}20&26\\\\26&34\\end{bmatrix}", tex(lm.process(key(), ata)))
        assertEquals("\\begin{bmatrix}2&4\\\\3&5\\end{bmatrix}", tex(lm.process(key(), line("A^T ="))))
        assertEquals("-2", tex(lm.process(key(), line("det A ="))))
        assertEquals("\\begin{bmatrix}16&21\\\\28&37\\end{bmatrix}", tex(lm.process(key(), line("A^2 ="))))
        // erasing the definition forgets it
        lm.forget(emptySet())
        assertTrue(lm.variables.isEmpty())
    }

    @Test fun moreMatrixOperations() {
        val lm = LiveMath()
        lm.process(key(), line("A = [[2,3],[4,5]]"))
        assertEquals("\\begin{bmatrix}16&21\\\\28&37\\end{bmatrix}", tex(lm.process(key(), line("A × A ="))))
        assertEquals("-2", tex(lm.process(key(), line("|A| ="))))
        assertEquals("\\begin{bmatrix}5&-3\\\\-4&2\\end{bmatrix}", tex(lm.process(key(), line("adj A ="))))
        val m3 = Matrix.of(listOf(listOf(1.0, 2.0, 3.0), listOf(0.0, 4.0, 5.0), listOf(1.0, 0.0, 6.0)))
        assertEquals(m3.inverse().scale(m3.det()), m3.adjugate())
    }

    @Test fun systemThenAskForValues() {
        val lm = LiveMath()
        lm.process(key(), line("2y + 3x = 5"))
        lm.process(key(), line("4y + 5x = 7"))
        assertEquals("x=3,y=-2", tex(lm.process(key(), line("x = y ="))).replace(" ", ""))
        assertEquals("\\frac{3}{5}", tex(lm.process(key(), MNode.Row(listOf(MNode.Frac(MNode.num("3"), MNode.num("5")), MNode.op("="))))))
        assertEquals("\\frac{3}{4}", tex(lm.process(key(), line("3 ÷ 4 ="))))
    }

    @Test fun calculusOnThePage() {
        val lm = LiveMath()
        assertEquals("2x+1", tex(lm.process(key(), line("d/dx x^2 + x ="))))
        assertEquals("\\frac{4}{3}", tex(lm.process(key(), line("int_0^1 2x + x^2 dx ="))))
        assertEquals("\\frac{x^{3}}{3}+x^{2}+C", tex(lm.process(key(), line("int 2x + x^2 dx ="))))
        assertEquals("1", tex(lm.process(key(), line("lim_{x->0} sin(x)/x ="))))
        assertEquals("55", tex(lm.process(key(), line("sum_{n=1}^{10} n ="))))
    }

    @Test fun unreadableIsReported() {
        val lm = LiveMath()
        val o = lm.process(key(), line("1/0 + ="))
        assertTrue(o.toString(), o is LiveMath.Outcome.Unreadable)
    }
}
