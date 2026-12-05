package com.lungan.noteapp.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Layouts taken from real pages: dense lines, two columns, fractions, a lone "=" written after a pause. */
class ExpressionsTest {
    private var nextId = 1L
    private var time = 0L
    private val ink = ArrayList<InkStroke>()
    private val H = 44f // symbol height in page units

    private fun line(x0: Float, y0: Float, x1: Float, y1: Float): Long {
        val id = nextId++
        ink += InkStroke(id, (0..10).map { k -> Pt(x0 + (x1 - x0) * k / 10, y0 + (y1 - y0) * k / 10, time++) })
        time += 100
        return id
    }
    /** A digit-sized upright mark standing for any symbol. */
    private fun sym(x: Float, y: Float, h: Float = H) = line(x, y, x + 0.3f * h, y + h)
    private fun eq(x: Float, y: Float) = listOf(line(x, y + 0.35f * H, x + 0.6f * H, y + 0.35f * H), line(x, y + 0.65f * H, x + 0.6f * H, y + 0.65f * H))
    private fun plus(x: Float, y: Float) = listOf(line(x, y + 0.5f * H, x + 0.6f * H, y + 0.5f * H), line(x + 0.3f * H, y + 0.2f * H, x + 0.3f * H, y + 0.8f * H))
    /** "a + b =" starting at x. Returns its ids. */
    private fun sum(x: Float, y: Float): Set<Long> =
        (listOf(sym(x, y)) + plus(x + 0.6f * H, y) + listOf(sym(x + 1.5f * H, y)) + eq(x + 2.3f * H, y)).toSet()

    private fun groups() = Expressions.group(ink, Expressions.localRef(ink, ink.map { it.id }.toSet()))
    private fun groupOf(id: Long) = groups().first { g -> g.any { it.id == id } }.map { it.id }.toSet()

    @Test fun denseLinesAndTwoColumnsStaySeparate() {
        val a = sum(100f, 100f); val b = sum(450f, 100f)          // same row, two columns
        val c = sum(100f, 100f + 1.7f * H); val d = sum(450f, 100f + 1.7f * H) // the next row, close below
        assertEquals(a, groupOf(a.first()))
        assertEquals(b, groupOf(b.first()))
        assertEquals(c, groupOf(c.first()))
        assertEquals(d, groupOf(d.first()))
        val ref = Expressions.localRef(ink, a)
        for (s in listOf(a, b, c, d)) assertTrue(Expressions.endsWithEquals(ink.filter { it.id in s }, ref))
    }

    @Test fun loneEqualsWrittenLaterFindsItsLine() {
        val left = listOf(sym(100f, 100f), sym(140f, 100f)) + plus(190f, 100f) + listOf(sym(240f, 100f))
        val later = eq(240f + 1.9f * H, 100f) // a wide gap before "=", written after a pause
        val (qs, _) = Expressions.questions(ink, later.toSet())
        assertEquals(1, qs.size)
        assertEquals((left + later).toSet(), qs[0].map { it.id }.toSet())
    }

    @Test fun fractionJoinsAboveAndBelowButEqualsDoesNotStack() {
        val num = sym(120f, 100f)
        val bar = line(100f, 100f + 1.2f * H, 100f + 1.4f * H, 100f + 1.2f * H)
        val den = sym(120f, 100f + 1.45f * H)
        val e = eq(100f + 2.2f * H, 100f + 0.9f * H)
        val g = groupOf(num)
        assertTrue(bar in g && den in g && e.all { it in g })
        // a line written right under an "=" is not pulled in
        val under = sym(100f + 2.2f * H, 100f + 1.75f * H + H)
        assertFalse(under in groupOf(num))
    }

    @Test fun answeredLineIsNotAQuestion() {
        val s = sum(100f, 100f)
        val answer = sym(100f + 3.2f * H, 100f)
        val ref = Expressions.localRef(ink, s)
        assertFalse(Expressions.endsWithEquals(ink.filter { it.id in s || it.id == answer }, ref))
    }

    @Test fun bigDrawingsAreIgnored() {
        val s = sum(100f, 100f)
        val frame = line(60f, 80f, 60f + 12 * H, 80f) // a long frame edge touching the line
        assertFalse(frame in groupOf(s.first()))
    }

    @Test fun equalsHeuristicOnTheLastTwoStrokes() {
        fun b(l: Float, t: Float, r: Float, bt: Float) = Box(l, t, r, bt)
        assertTrue(Expressions.isEqualsPair(b(0f, 0f, 40f, 3f), b(2f, 14f, 41f, 17f)))
        assertFalse("too far apart", Expressions.isEqualsPair(b(0f, 0f, 40f, 3f), b(0f, 60f, 40f, 63f)))
        assertFalse("not stacked", Expressions.isEqualsPair(b(0f, 0f, 40f, 3f), b(60f, 0f, 100f, 3f)))
        assertFalse("not flat", Expressions.isEqualsPair(b(0f, 0f, 40f, 30f), b(0f, 14f, 40f, 17f)))
        assertFalse("very different widths", Expressions.isEqualsPair(b(0f, 0f, 80f, 3f), b(0f, 14f, 20f, 17f)))
        // the whole equation is found from the "=" pair; an answered line is not asked again
        val s = sum(100f, 100f)
        val eq = ink.takeLast(2).map { it.id }
        val (q, _) = Expressions.questionFor(ink, eq[0], eq[1])!!
        assertEquals(s, q.map { it.id }.toSet())
        sym(100f + 3.2f * H, 100f)
        assertEquals(null, Expressions.questionFor(ink, eq[0], eq[1]))
    }
}
