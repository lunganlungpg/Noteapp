package com.lungan.noteapp.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class InkGeometryTest {
    private val rnd = Random(4)
    private fun jitter(v: Float, a: Float = 2f) = v + (rnd.nextFloat() - 0.5f) * a
    private fun pts(vararg xy: Float, n: Int = 20): List<Point> {
        val out = ArrayList<Point>()
        var t = 0L
        for (i in 0 until xy.size / 2 - 1) for (k in 0 until n) {
            val f = k / n.toFloat()
            out += Point(jitter(xy[2 * i] + (xy[2 * i + 2] - xy[2 * i]) * f), jitter(xy[2 * i + 1] + (xy[2 * i + 3] - xy[2 * i + 1]) * f), t, 0.6f); t += 8
        }
        out += Point(xy[xy.size - 2], xy[xy.size - 1], t, 0.6f)
        return out
    }

    @Test fun snapsLinesAndSnapsAngles() {
        val s = InkGeometry.snapShape(pts(0f, 0f, 300f, 8f))
        assertEquals(InkGeometry.ShapeKind.LINE, s!!.kind)
        assertEquals(s.points.first().y, s.points.last().y, 0.01f) // 1.5° off horizontal → snapped flat
    }

    @Test fun snapsCirclesRectanglesTriangles() {
        val circle = (0..80).map { k -> val a = 2 * PI * k / 78; Point(jitter(200 + 100 * cos(a).toFloat(), 4f), jitter(200 + 100 * sin(a).toFloat(), 4f), k * 8L) }
        assertEquals(InkGeometry.ShapeKind.CIRCLE, InkGeometry.snapShape(circle)!!.kind)
        val rect = pts(0f, 0f, 300f, 0f, 300f, 200f, 0f, 200f, 0f, 2f)
        assertEquals(InkGeometry.ShapeKind.RECTANGLE, InkGeometry.snapShape(rect)!!.kind)
        val tri = pts(0f, 200f, 150f, 0f, 300f, 200f, 2f, 198f)
        assertEquals(InkGeometry.ShapeKind.TRIANGLE, InkGeometry.snapShape(tri)!!.kind)
        // an open squiggle is left alone
        assertNull(InkGeometry.snapShape(pts(0f, 0f, 100f, 80f, 200f, 0f, 300f, 90f)))
    }

    @Test fun scribbleIsDetectedButWritingIsNot() {
        val zig = ArrayList<Float>()
        for (i in 0..9) { zig += i * 12f; zig += if (i % 2 == 0) 0f else 60f }
        assertTrue(InkGeometry.isScribble(Stroke(pts(*zig.toFloatArray(), n = 6))))
        assertFalse(InkGeometry.isScribble(Stroke(pts(0f, 0f, 60f, 60f, 120f, 0f))))
    }

    @Test fun lassoAndHitTests() {
        val s = Stroke(pts(100f, 100f, 200f, 120f), widthPx = 6f)
        val loop = listOf(Point(50f, 50f, 0), Point(250f, 50f, 0), Point(250f, 200f, 0), Point(50f, 200f, 0))
        assertTrue(InkGeometry.lassoed(s, loop))
        assertTrue(InkGeometry.hits(s, 150f, 112f, 5f))
        assertFalse(InkGeometry.hits(s, 150f, 160f, 5f))
    }

    @Test fun outlineIsClosedAndWidthFollowsPressure() {
        val light = pts(0f, 0f, 200f, 0f).map { it.copy(pressure = 0.1f) }
        val heavy = pts(0f, 0f, 200f, 0f).map { it.copy(pressure = 1f) }
        fun span(o: FloatArray): Float { var mn = Float.MAX_VALUE; var mx = -Float.MAX_VALUE; for (i in 1 until o.size step 2) { mn = minOf(mn, o[i]); mx = maxOf(mx, o[i]) }; return mx - mn }
        val a = InkGeometry.outline(light, 10f, 0.3f, 0.8f, 0f); val b = InkGeometry.outline(heavy, 10f, 0.3f, 0.8f, 0f)
        assertNotNull(a); assertTrue(a.size > 40)
        assertTrue("heavy pressure should be wider", span(b) > 1.5f * span(a))
    }
}
