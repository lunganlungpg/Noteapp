package com.lungan.noteapp.recog

import com.lungan.noteapp.math.Eval
import com.lungan.noteapp.math.MathActions
import com.lungan.noteapp.math.Semantics
import com.lungan.noteapp.math.Statement
import com.lungan.noteapp.math.toLatex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Synthetic handwriting: template symbols placed like a person would write them,
 * with random jitter, slant and size variation. Checks segmentation and 2-D layout.
 */
class RecognizerTest {

    private class Writer(seed: Int) {
        val rnd = Random(seed)
        val strokes = ArrayList<RStroke>()
        private var t = 0L

        /** Writes [label] into the box (x, y, w, h). */
        fun put(label: String, x: Float, y: Float, w: Float, h: Float, variant: Int = 0): Writer {
            val programs = Templates.SOURCE.getValue(label)
            val src = Templates.strokes(programs[variant % programs.size])
            val b = Box.ofStrokes(src)
            val slant = (rnd.nextFloat() - 0.5f) * 0.12f
            val sx = w / maxOf(b.width, 1e-3f) * (0.92f + 0.16f * rnd.nextFloat())
            val sy = h / maxOf(b.height, 1e-3f) * (0.92f + 0.16f * rnd.nextFloat())
            val dx = (rnd.nextFloat() - 0.5f) * 0.08f * h; val dy = (rnd.nextFloat() - 0.5f) * 0.08f * h
            for (s in src) {
                strokes.add(s.map { p ->
                    val px = (p.x - b.left) * sx; val py = (p.y - b.top) * sy
                    val jx = (rnd.nextFloat() - 0.5f) * 0.02f * h; val jy = (rnd.nextFloat() - 0.5f) * 0.02f * h
                    t += 8
                    Pt(x + dx + px + slant * (h - py) + jx, y + dy + py + jy, t)
                })
                t += 120
            }
            return this
        }

        /** A plain horizontal bar (minus or fraction line). */
        fun bar(x: Float, y: Float, w: Float): Writer {
            strokes.add((0..20).map { k -> t += 8; Pt(x + w * k / 20f, y + (rnd.nextFloat() - 0.5f) * 2f, t) }); t += 120
            return this
        }

        /** A radical sign covering width w and height h. */
        fun root(x: Float, y: Float, w: Float, h: Float): Writer {
            val pts = listOf(Pt(x, y + 0.55f * h), Pt(x + 0.1f * h, y + 0.45f * h), Pt(x + 0.3f * h, y + h), Pt(x + 0.55f * h, y), Pt(x + w, y))
            val out = ArrayList<Pt>()
            for (k in 1 until pts.size) for (j in 0..10) { t += 8; out.add(Pt(pts[k - 1].x + (pts[k].x - pts[k - 1].x) * j / 10, pts[k - 1].y + (pts[k].y - pts[k - 1].y) * j / 10, t)) }
            strokes.add(out); t += 120
            return this
        }
    }

    private val rec = MathRecognizer(SymbolClassifier())

    private fun latex(w: Writer) = rec.recognize(w.strokes).lines.joinToString(" \\\\ ") { it.toLatex() }.replace(" ", "")

    private val H = 40f // writing size in px

    @Test fun quadraticEquation() {
        for (seed in 1..5) {
            val w = Writer(seed)
            var x = 0f
            fun next(label: String, width: Float = 0.75f * H, height: Float = H, dy: Float = 0f, v: Int = seed) { w.put(label, x, 100f + dy, width, height, v); x += width + 0.3f * H }
            next("x", height = 0.7f * H, dy = 0.3f * H)
            w.put("2", x - 0.15f * H, 100f - 0.35f * H, 0.45f * H, 0.6f * H, seed); x += 0.5f * H
            next("+", height = 0.7f * H, dy = 0.15f * H)
            next("3")
            next("x", height = 0.7f * H, dy = 0.3f * H)
            w.bar(x, 100f + 0.5f * H, 0.6f * H); x += 0.9f * H
            next("4", v = 0)
            next("=", height = 0.5f * H, dy = 0.25f * H, v = 0)
            next("0", v = 0)
            assertEquals("seed $seed", "x^{2}+3x-4=0", latex(w))
        }
    }

    @Test fun fractionAndRoot() {
        val w = Writer(7)
        w.put("1", 10f, 40f, 0.35f * H, H, 1)
        w.bar(0f, 40f + 1.25f * H, 1.0f * H)
        w.put("2", 5f, 40f + 1.5f * H, 0.7f * H, H)
        w.put("+", 1.4f * H, 40f + 0.9f * H, 0.7f * H, 0.7f * H)
        w.root(2.4f * H, 40f + 0.6f * H, 2.6f * H, 1.3f * H)
        w.put("x", 3.2f * H, 40f + 1.15f * H, 0.6f * H, 0.65f * H)
        w.put("+", 4.0f * H, 40f + 1.05f * H, 0.6f * H, 0.6f * H)
        w.put("1", 4.8f * H, 40f + 0.85f * H, 0.3f * H, 0.95f * H, 1)
        assertEquals("\\frac{1}{2}+\\sqrt{x+1}", latex(w))
    }

    @Test fun integralWithLimits() {
        val w = Writer(3)
        w.put("∫", 0f, 0f, 0.6f * H, 2.4f * H)
        w.put("1", 0.75f * H, -0.15f * H, 0.25f * H, 0.6f * H, 1)
        w.put("0", 0.55f * H, 2.0f * H, 0.4f * H, 0.6f * H)
        w.put("x", 1.4f * H, 0.95f * H, 0.6f * H, 0.65f * H)
        w.put("2", 2.05f * H, 0.55f * H, 0.4f * H, 0.55f * H)
        w.put("d", 2.7f * H, 0.6f * H, 0.6f * H, H)
        w.put("x", 3.45f * H, 0.95f * H, 0.6f * H, 0.65f * H)
        val tex = latex(w)
        assertEquals("\\int_{0}^{1}x^{2}dx", tex)
        val value = Eval.num((Semantics.statement(rec.recognize(w.strokes).lines) as Statement.Single).expr)
        assertEquals(1.0 / 3, value, 1e-9)
    }

    @Test fun matrixWithBrackets() {
        val w = Writer(11)
        w.put("[", 0f, 0f, 0.4f * H, 2.8f * H)
        w.put("1", 0.8f * H, 0.2f * H, 0.3f * H, H, 1); w.put("2", 2.2f * H, 0.2f * H, 0.7f * H, H)
        w.put("3", 0.65f * H, 1.6f * H, 0.7f * H, H); w.put("4", 2.2f * H, 1.6f * H, 0.7f * H, H, 0)
        w.put("]", 3.4f * H, 0f, 0.4f * H, 2.8f * H)
        assertEquals("\\begin{bmatrix}1&2\\\\3&4\\end{bmatrix}", latex(w))
        val stmt = Semantics.statement(rec.recognize(w.strokes).lines)
        val det = MathActions.run(stmt, "det")
        assertTrue(det.answer!!.toLatex().replace(" ", "").endsWith("=-2"))
    }

    @Test fun functionNameAndTwoLines() {
        val w = Writer(5)
        // sin x = 1   (first line)
        w.put("s", 0f, 0.3f * H, 0.55f * H, 0.7f * H)
        w.put("i", 0.75f * H, 0f, 0.2f * H, H)
        w.put("n", 1.15f * H, 0.3f * H, 0.6f * H, 0.7f * H)
        w.put("x", 2.2f * H, 0.3f * H, 0.6f * H, 0.7f * H)
        w.put("=", 3.2f * H, 0.4f * H, 0.6f * H, 0.45f * H)
        w.put("1", 4.2f * H, 0f, 0.3f * H, H, 1)
        // y = 2   (second line)
        w.put("y", 0f, 2.0f * H, 0.65f * H, H)
        w.put("=", 1.2f * H, 2.1f * H, 0.6f * H, 0.45f * H)
        w.put("2", 2.2f * H, 1.8f * H, 0.7f * H, H)
        assertEquals("\\sinx=1\\\\y=2", latex(w))
    }

    @Test fun sumWithLimits() {
        val w = Writer(9)
        w.put("Σ", 0f, 0.6f * H, 1.4f * H, 1.6f * H)
        w.put("1", 0.8f * H, -0.6f * H, 0.25f * H, 0.8f * H, 1); w.put("0", 1.2f * H, -0.6f * H, 0.5f * H, 0.8f * H)
        w.put("n", 0.05f * H, 2.45f * H, 0.45f * H, 0.5f * H); w.put("=", 0.6f * H, 2.5f * H, 0.4f * H, 0.35f * H); w.put("1", 1.15f * H, 2.35f * H, 0.25f * H, 0.65f * H, 1)
        w.put("n", 1.9f * H, 1.15f * H, 0.6f * H, 0.65f * H)
        assertEquals("\\sum_{n=1}^{10}n", latex(w))
        val v = Eval.num((Semantics.statement(rec.recognize(w.strokes).lines) as Statement.Single).expr)
        assertEquals(55.0, v, 1e-9)
    }


    /** A free-hand stroke through the given points (x, y pairs). */
    private fun Writer.line(vararg xy: Float): Writer {
        val pts = ArrayList<Pt>()
        var t0 = (strokes.lastOrNull()?.last()?.t ?: 0L) + 120
        for (i in 0 until xy.size / 2 - 1) for (k in 0..10) {
            pts.add(Pt(xy[2 * i] + (xy[2 * i + 2] - xy[2 * i]) * k / 10 + (rnd.nextFloat() - 0.5f) * 1.5f, xy[2 * i + 1] + (xy[2 * i + 3] - xy[2 * i + 1]) * k / 10 + (rnd.nextFloat() - 0.5f) * 1.5f, t0)); t0 += 8
        }
        strokes.add(pts); return this
    }

    @Test fun plusIsNeverReadAsT() {
        // as in "6+1=", "7+4=", "99+1=": bar first, then the upright, crossing near the middle
        for (seed in 1..12) {
            val w = Writer(seed)
            w.put("6", 0f, 0f, 0.7f * H, H)
            val tilt = (seed % 5 - 2) * 2f
            w.line(1.1f * H, 0.5f * H, 1.9f * H, 0.45f * H)                                   // bar
            w.line(1.5f * H + tilt, 0.1f * H + seed % 3 * 2f, 1.5f * H - tilt, 0.95f * H)      // upright
            w.put("1", 2.3f * H, 0f, 0.25f * H, H, 0)
            w.put("=", 2.9f * H, 0.3f * H, 0.6f * H, 0.4f * H)
            assertEquals("seed $seed", "6+1=", latex(w))
        }
    }

    @Test fun curvyXInExpressions() {
        // the )( style x: "3x + y ="
        val w = Writer(4)
        w.put("3", 0f, 0f, 0.7f * H, H)
        w.put("x", 0.9f * H, 0.3f * H, 0.7f * H, 0.7f * H, 3)
        w.line(1.9f * H, 0.6f * H, 2.6f * H, 0.6f * H); w.line(2.25f * H, 0.25f * H, 2.25f * H, 0.95f * H)
        w.put("y", 2.9f * H, 0.3f * H, 0.65f * H, H)
        w.put("=", 3.8f * H, 0.35f * H, 0.6f * H, 0.4f * H)
        assertEquals("3x+y=", latex(w))
    }

    private fun Writer.dot(x: Float, y: Float) = line(x, y, x + 3f, y + 2f)

    @Test fun divisionSignAndSlash() {
        for (seed in 1..6) {
            val w = Writer(seed)
            w.put("3", 0f, 0f, 0.7f * H, H)
            w.line(0.95f * H, 0.5f * H, 1.55f * H, 0.5f * H)          // bar of ÷
            w.dot(1.22f * H, 0.25f * H); w.dot(1.22f * H, 0.75f * H)  // its dots
            w.put("4", 1.8f * H, 0f, 0.7f * H, H)
            w.put("=", 2.8f * H, 0.3f * H, 0.6f * H, 0.4f * H)
            assertEquals("seed $seed", "3\\div4=", latex(w))
        }
        for (seed in 1..6) {
            val w = Writer(seed)
            w.put("3", 0f, 0f, 0.7f * H, H)
            w.line(1.35f * H, -0.05f * H, 0.95f * H, 1.05f * H)       // the slash
            w.put("5", 1.55f * H, 0f, 0.7f * H, H)
            w.put("=", 2.5f * H, 0.3f * H, 0.6f * H, 0.4f * H)
            val l = latex(w)
            assertTrue("seed $seed: $l " + rec.recognize(w.strokes).glyphs.joinToString { it.strokeIndices.toString() + it.candidates.take(3).joinToString("/") { c -> c.label + "%.2f".format(c.score) } }, l == "3/5=" || l == "\\frac{3}{5}=")
        }
    }

    @Test fun determinantBars() {
        val w = Writer(3)
        w.line(0f, -0.2f * H, 0f, 1.2f * H)
        w.put("A", 0.25f * H, 0f, 0.8f * H, H)
        w.line(1.3f * H, -0.2f * H, 1.3f * H, 1.2f * H)
        w.put("=", 1.7f * H, 0.3f * H, 0.6f * H, 0.4f * H)
        assertEquals("|A|=", latex(w))
    }

    @Test fun eachLineKeepsItsOwnStrokes() {
        val w = Writer(5)
        w.put("x", 0f, 0f, 0.7f * H, 0.7f * H); w.put("=", 1f * H, 0.15f * H, 0.6f * H, 0.4f * H); w.put("2", 1.9f * H, -0.3f * H, 0.7f * H, H)
        val first = w.strokes.size
        w.put("y", 0f, 1.5f * H, 0.65f * H, H); w.put("=", 1f * H, 1.75f * H, 0.6f * H, 0.4f * H); w.put("3", 1.9f * H, 1.5f * H, 0.7f * H, H)
        val r = rec.recognize(w.strokes)
        assertEquals(2, r.lines.size)
        assertEquals((0 until first).toSet(), r.lineStrokes[0])
        assertEquals((first until w.strokes.size).toSet(), r.lineStrokes[1])
    }

    @Test fun primeMeansTranspose() {
        val w = Writer(6)
        w.put("A", 0f, 0f, 0.8f * H, H)
        w.line(0.95f * H, -0.35f * H, 0.82f * H, 0.05f * H) // the ′ tick
        w.put("=", 1.4f * H, 0.35f * H, 0.6f * H, 0.4f * H)
        assertEquals("A^{'}=", latex(w))
    }

    @Test fun bracketsDrawnInPieces() {
        // ] drawn as a top hook, an upright and a separate foot
        val w = Writer(8)
        w.put("[", 0f, 0f, 0.4f * H, 2.8f * H)
        w.put("2", 0.7f * H, 0.2f * H, 0.7f * H, H); w.put("3", 2.0f * H, 0.2f * H, 0.7f * H, H)
        w.put("4", 0.7f * H, 1.6f * H, 0.7f * H, H, 0); w.put("5", 2.0f * H, 1.6f * H, 0.7f * H, H)
        w.line(3.0f * H, 0f, 3.4f * H, -0.05f * H)
        w.line(3.4f * H, -0.05f * H, 3.45f * H, 2.8f * H)
        w.line(3.0f * H, 2.85f * H, 3.42f * H, 2.8f * H)
        assertEquals("\\begin{bmatrix}2&3\\\\4&5\\end{bmatrix}", latex(w))
    }

    @Test fun personalSamplesWin() {
        // a user who writes "+" as a tilted cross gets "+" rather than "×" once calibrated
        val tilted = Writer(1).put("×", 0f, 0f, H, H).strokes
        val calibrated = MathRecognizer(SymbolClassifier(personal = listOf(Sample("+", tilted))))
        val again = Writer(2).put("×", 0f, 0f, H, H).strokes
        assertEquals("+", calibrated.recognize(again).glyphs.single().label)
    }
}
