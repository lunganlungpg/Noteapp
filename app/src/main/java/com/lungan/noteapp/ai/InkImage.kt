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

    /** The strokes of one expression, cropped with a margin; the writing is scaled so symbols are ~90 px tall. */
    fun crop(strokes: List<RStroke>, ref: Float): ByteArray {
        val box = Box.ofStrokes(strokes)
        val margin = 0.6f * ref
        var scale = 90f / max(ref, 1f)
        val w0 = (box.width + 2 * margin); val h0 = (box.height + 2 * margin)
        scale = min(scale, 1600f / max(w0, h0))
        val w = max(32, (w0 * scale).toInt()); val h = max(32, (h0 * scale).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE)
        val p = paint(max(2.5f, 0.06f * ref * scale))
        for (s in strokes) c.drawPath(path(s, scale, box.left - margin, box.top - margin), p)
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
