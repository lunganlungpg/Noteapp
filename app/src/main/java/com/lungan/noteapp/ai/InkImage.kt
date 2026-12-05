package com.lungan.noteapp.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/** Renders ink to PNG for Gemini: black on white, cropped, at a size the model reads well. */
object InkImage {

    private fun paint(width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = width
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    private fun path(s: RStroke, scale: Float, dx: Float, dy: Float): Path {
        val p = Path()
        s.forEachIndexed { i, q -> val x = (q.x - dx) * scale; val y = (q.y - dy) * scale; if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
        if (s.size == 1) p.lineTo((s[0].x - dx) * scale + 0.5f, (s[0].y - dy) * scale)
        return p
    }

    private fun png(b: Bitmap): ByteArray = ByteArrayOutputStream().use { out -> b.compress(Bitmap.CompressFormat.PNG, 100, out); b.recycle(); out.toByteArray() }

    /** The strokes of one expression on white, high-contrast black ink, 24 px padding; symbols scaled to ~90 px tall. */
    fun crop(strokes: List<RStroke>, ref: Float, padPx: Int = 24): ByteArray {
        val box = Box.ofStrokes(strokes)
        val scale = min(90f / max(ref, 1f), 1600f / max(max(box.width, box.height), 1f))
        val w = max(32, (box.width * scale).toInt() + 2 * padPx); val h = max(32, (box.height * scale).toInt() + 2 * padPx)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE)
        val p = paint(max(2.5f, 0.06f * ref * scale))
        val pad = padPx / scale
        for (s in strokes) c.drawPath(path(s, scale, box.left - pad, box.top - pad), p)
        return png(bmp)
    }

    /**
     * One picture for live maths: the page down to the equation (or all of it), black ink on white with 24 px
     * padding, and the target "=" in bright red so Gemini knows exactly which line to solve. [extras] draws more
     * content (kept answers) in page coordinates before the red "=" goes on top.
     */
    fun context(ink: List<Pair<Long, RStroke>>, target: Set<Long>, cutBottom: Float, extraBoxes: List<Box> = emptyList(),
                maxW: Int = 1280, maxH: Int = 1600, padPx: Int = 24, extras: ((Canvas) -> Unit)? = null): ByteArray {
        val used = ink.filter { (id, s) -> id in target || (s.isNotEmpty() && s.minOf { it.y } <= cutBottom) }
        val boxes = used.map { Box.of(it.second) } + extraBoxes.filter { it.top <= cutBottom }
        val area = if (boxes.isEmpty()) Box(0f, 0f, 100f, 100f) else Box.union(boxes)
        val scale = min(1f, min((maxW - 2f * padPx) / max(area.width, 1f), (maxH - 2f * padPx) / max(area.height, 1f)))
        val w = max(96, (area.width * scale + 2 * padPx).toInt()); val h = max(96, (area.height * scale + 2 * padPx).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE)
        val black = paint(max(2f, 3.5f * scale))
        val red = paint(max(3f, 5f * scale)).apply { color = Color.rgb(0xE5, 0x39, 0x35) }
        val dx = area.left - padPx / scale; val dy = area.top - padPx / scale
        for ((id, s) in used) if (id !in target) c.drawPath(path(s, scale, dx, dy), black)
        extras?.let { draw -> c.save(); c.scale(scale, scale); c.translate(-dx, -dy); draw(c); c.restore() }
        for ((id, s) in used) if (id in target) c.drawPath(path(s, scale, dx, dy), red)
        return png(bmp)
    }

    /** The whole page (or the written part of it) with [highlight] outlined in orange, up to 1280 px wide. */
    fun page(strokes: List<RStroke>, highlight: Box?, pageW: Float, pageH: Float): ByteArray {
        val all = if (strokes.isEmpty()) Box(0f, 0f, pageW, pageH) else Box.ofStrokes(strokes)
        val area = Box(max(0f, all.left - 40f), max(0f, all.top - 40f), min(pageW, all.right + 40f), min(pageH, all.bottom + 40f))
        val scale = min(1280f / max(area.width, 1f), 1600f / max(area.height, 1f)).coerceAtMost(1f)
        val w = max(64, (area.width * scale).toInt()); val h = max(64, (area.height * scale).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE)
        val p = paint(max(1.5f, 3f * scale))
        for (s in strokes) c.drawPath(path(s, scale, area.left, area.top), p)
        highlight?.let { b ->
            val o = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 140, 0); style = Paint.Style.STROKE; strokeWidth = max(3f, 6f * scale) }
            c.drawRoundRect(RectF((b.left - area.left - 12) * scale, (b.top - area.top - 12) * scale, (b.right - area.left + 12) * scale, (b.bottom - area.top + 12) * scale), 12f, 12f, o)
        }
        return png(bmp)
    }
}
