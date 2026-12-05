package com.lungan.noteapp.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MathInkTest {

    private val rng = Random(42) // fixed seed: reproducible jitter

    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, n: Int = 12, jitter: Float = 1.2f): Stroke =
        Stroke(points = (0 until n).map { i ->
            val f = i / (n - 1f)
            Point(
                x0 + (x1 - x0) * f + rng.nextFloat() * 2 * jitter - jitter,
                y0 + (y1 - y0) * f + rng.nextFloat() * 2 * jitter - jitter,
                t = i.toLong()
            )
        })

    // x-height band is y = 60..100
    private val letterX = listOf(line(0f, 60f, 40f, 100f), line(40f, 60f, 0f, 100f))
    private val plus = listOf(line(60f, 80f, 100f, 80f), line(80f, 60f, 80f, 100f))
    private val letterY = listOf(line(120f, 60f, 140f, 85f), line(155f, 60f, 125f, 130f))

    @Test fun plusSignIsDetected() {
        assertTrue(MathInk.isPlusSign(plus))
    }

    @Test fun skewedPlusIsStillDetected() {
        assertTrue(MathInk.isPlusSign(listOf(line(60f, 82f, 100f, 76f, jitter = 2f), line(79f, 58f, 83f, 101f, jitter = 2f))))
    }

    @Test fun letterTWithHighCrossbarIsNotPlus() {
        val stem = line(200f, 30f, 200f, 100f)
        val bar = line(188f, 48f, 214f, 48f)
        assertFalse(MathInk.isPlusSign(listOf(stem, bar)))
    }

    @Test fun letterTWithCurledStemIsNotPlus() {
        val stem = line(200f, 30f, 200f, 95f, n = 10)
        val curled = stem.copy(points = stem.points + listOf(
            Point(203f, 99f, 10), Point(208f, 100f, 11), Point(213f, 98f, 12)
        ))
        assertFalse(MathInk.isPlusSign(listOf(curled, line(188f, 62f, 214f, 62f))))
    }

    @Test fun equalsAndXAreNotPlus() {
        assertFalse(MathInk.isPlusSign(listOf(line(0f, 70f, 40f, 70f), line(0f, 85f, 40f, 85f))))
        assertFalse(MathInk.isPlusSign(letterX))
    }

    @Test fun clustersSplitXPlusYIntoThreeSymbols() {
        val clusters = MathInk.symbolClusters(letterX + plus + letterY)
        assertEquals(3, clusters.size)
        assertEquals(listOf(false, true, false), clusters.map { MathInk.isPlusSign(it) })
    }

    @Test fun xtyIsRepairedToXPlusY() {
        val flags = MathInk.symbolClusters(letterX + plus + letterY).map { MathInk.isPlusSign(it) }
        assertEquals("x+y", MathCandidateRanker.choose(listOf("xty", "x+y", "Xty"), flags, mathMode = true))
        assertEquals("x+y", MathCandidateRanker.choose(listOf("xty"), flags, mathMode = true))
    }

    @Test fun textModeLeavesCandidateUntouched() {
        val flags = listOf(false, true, false)
        assertEquals("xty", MathCandidateRanker.choose(listOf("xty"), flags, mathMode = false))
    }

    @Test fun noPlusEvidenceKeepsWords() {
        assertEquals("cat", MathCandidateRanker.applyPlusEvidence("cat", listOf(false, false, false)))
    }

    @Test fun misalignedCountsUseRelativePosition() {
        // ML Kit merged two symbols: 4 clusters but 3 visible chars.
        assertEquals("a+b", MathCandidateRanker.applyPlusEvidence("atb", listOf(false, false, true, false)))
    }

    @Test fun mathScorePrefersExpressionsOverWords() {
        assertTrue(MathCandidateRanker.mathScore("x+y") > MathCandidateRanker.mathScore("xty"))
        assertTrue(MathCandidateRanker.mathScore("sin(x)+1") > MathCandidateRanker.mathScore("sinx)+1"))
    }

    @Test fun linesAreSplitTopToBottomKeepingStrokeOrder() {
        val top = line(0f, 0f, 40f, 0f).copy(points = listOf(Point(0f, 0f, 0), Point(10f, 30f, 1), Point(20f, 0f, 2)))
        val bottom1 = line(0f, 100f, 30f, 130f)
        val bottom2 = line(40f, 100f, 70f, 130f)
        val lines = MathInk.splitLines(listOf(bottom2, top, bottom1))
        assertEquals(2, lines.size)
        assertEquals(listOf(top), lines[0])
        assertEquals(listOf(bottom2, bottom1), lines[1]) // original temporal order preserved
    }

    @Test fun minusSignStaysOnItsLine() {
        val a = line(0f, 60f, 30f, 100f)
        val minus = line(40f, 80f, 70f, 80f)
        val b = line(80f, 60f, 110f, 100f)
        assertEquals(1, MathInk.splitLines(listOf(a, minus, b)).size)
    }
}
