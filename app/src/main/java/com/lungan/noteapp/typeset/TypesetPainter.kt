package com.lungan.noteapp.typeset

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.lungan.noteapp.R
import com.lungan.noteapp.math.MNode

/** A handwriting font: bundled ([res]) or added by the user ([file]). */
data class FontInfo(val key: String, val name: String, val res: Int, val mathFriendly: Boolean, val note: String, val file: String? = null) {
    val isUser get() = file != null
}

/** The bundled handwriting and calligraphy fonts (all SIL Open Font License) plus the user's own. */
object FontCatalog {
    val bundled = listOf(
        FontInfo("caveat", "Caveat", R.font.caveat_regular, true, "Natural, quick handwriting. Best for maths."),
        FontInfo("kalam", "Kalam", R.font.kalam_regular, true, "Rounded, very legible handwriting."),
        FontInfo("patrickhand", "Patrick Hand", R.font.patrickhand_regular, true, "Neat print, like a careful student."),
        FontInfo("dancingscript", "Dancing Script", R.font.dancingscript_regular, false, "Lively calligraphy for titles and text."),
        FontInfo("greatvibes", "Great Vibes", R.font.greatvibes_regular, false, "Formal copperplate calligraphy."),
        FontInfo("allura", "Allura", R.font.allura_regular, false, "Elegant flowing script."),
        FontInfo("parisienne", "Parisienne", R.font.parisienne_regular, false, "Light, slanted script."),
        FontInfo("alexbrush", "Alex Brush", R.font.alexbrush_regular, false, "Brush-pen calligraphy."),
        FontInfo("pinyonscript", "Pinyon Script", R.font.pinyonscript_regular, false, "Classic engraved script.")
    )

    /** Fonts the user added; kept in step by [UserFonts]. */
    val user = kotlinx.coroutines.flow.MutableStateFlow<List<FontInfo>>(emptyList())

    val all: List<FontInfo> get() = bundled + user.value

    fun byKey(k: String) = all.firstOrNull { it.key == k } ?: bundled[0]
}

/** Draws [Laid] boxes on an Android canvas with a handwriting typeface. */
class TypesetPainter(private val context: Context) {
    // used from recognition threads and the UI thread
    private val typefaces = java.util.concurrent.ConcurrentHashMap<String, Typeface>()
    private val layouts = java.util.concurrent.ConcurrentHashMap<String, Laid>()

    fun typeface(key: String): Typeface = typefaces.getOrPut(key) {
        val f = FontCatalog.byKey(key)
        runCatching { if (f.file != null) Typeface.createFromFile(f.file) else ResourcesCompat.getFont(context, f.res) }.getOrNull() ?: Typeface.DEFAULT
    }

    /** Drops cached shapes for a font that was removed or replaced. */
    fun forget(key: String) {
        typefaces.remove(key)
        layouts.keys.removeAll { it.endsWith("|$key") }
    }

    private fun paintFor(font: String) = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = typeface(font) }

    fun measurer(font: String): Measurer {
        val p = paintFor(font)
        val r = Rect()
        return object : Measurer {
            override fun width(text: String, size: Float): Float { p.textSize = size; return p.measureText(text) }
            override fun capHeight(size: Float): Float { p.textSize = size; p.getTextBounds("H8", 0, 2, r); return (-r.top).toFloat().coerceAtLeast(0.55f * size) }
        }
    }

    fun layout(node: MNode, size: Float, font: String, key: String? = null): Laid {
        val k = (key ?: node.hashCode().toString()) + "|$size|$font"
        return layouts.getOrPut(k) { MathLayout(measurer(font)).layout(node, size) }.also { if (layouts.size > 400) layouts.clear() }
    }

    fun layoutLines(lines: List<MNode>, size: Float, font: String): Laid = MathLayout(measurer(font)).layoutLines(lines, size)

    /** Plain text in the chosen font, wrapped into lines no wider than [maxWidth]. */
    fun layoutText(text: String, size: Float, font: String, maxWidth: Float = Float.MAX_VALUE): Laid {
        val m = measurer(font)
        val ops = ArrayList<Op>()
        var y = 0f; var width = 0f
        val lineH = 1.3f * size
        var first = true
        for (para in text.split('\n')) {
            var line = ""
            fun flush() {
                if (!first) y += lineH
                first = false
                ops += Op.Text(line, 0f, y, size, Op.Role.TEXT)
                width = maxOf(width, m.width(line, size))
                line = ""
            }
            for (word in para.split(' ')) {
                val trial = if (line.isEmpty()) word else "$line $word"
                if (m.width(trial, size) > maxWidth && line.isNotEmpty()) { flush(); line = word } else line = trial
            }
            flush()
        }
        return Laid(width, m.capHeight(size), y + 0.3f * size, ops)
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    fun draw(canvas: Canvas, laid: Laid, x: Float, y: Float, color: Int, font: String, alpha: Int = 255) {
        fill.typeface = typeface(font); fill.color = color; fill.alpha = alpha
        pen.color = color; pen.alpha = alpha
        for (op in laid.ops) when (op) {
            is Op.Text -> { fill.textSize = op.size; canvas.drawText(op.text, x + op.x, y + op.y, fill) }
            is Op.Stroke -> {
                val p = op.points
                if (p.size < 4) continue
                path.reset(); path.moveTo(x + p[0], y + p[1])
                var i = 2
                while (i < p.size) { path.lineTo(x + p[i], y + p[i + 1]); i += 2 }
                pen.strokeWidth = op.width
                canvas.drawPath(path, pen)
            }
        }
    }
}
