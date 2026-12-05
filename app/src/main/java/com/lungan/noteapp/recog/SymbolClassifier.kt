package com.lungan.noteapp.recog

import kotlin.math.*

data class Candidate(val label: String, val score: Float, val source: String)

/** A handwriting sample the user wrote on the calibration screen or by correcting a symbol. */
data class Sample(val label: String, val strokes: List<RStroke>)

/** Optional second opinion (ML Kit Digital Ink on Android): candidate strings, best first. */
fun interface ExternalRecognizer {
    fun recognize(strokes: List<RStroke>): List<String>
}

class SymbolClassifier(personal: List<Sample> = emptyList(), private val external: ExternalRecognizer? = null) {

    private class Template(val label: String, val cloud: PointCloud.Cloud, val aspect: Float, val strokes: Int, val personal: Boolean)

    private val templates: List<Template>

    init {
        val list = ArrayList<Template>()
        for ((label, programs) in Templates.SOURCE) for (p in programs) list += make(label, Templates.strokes(p), false)
        for (s in personal) if (s.strokes.isNotEmpty()) list += make(s.label, s.strokes, true)
        templates = list
    }

    val personalLabels: Set<String> = personal.map { it.label }.toSet()

    private fun make(label: String, strokes: List<RStroke>, personal: Boolean): Template {
        val box = Box.ofStrokes(strokes)
        return Template(label, PointCloud.normalize(strokes), aspectOf(box), strokes.size, personal)
    }

    private fun aspectOf(b: Box) = (max(b.width, 1e-3f) / max(b.height, 1e-3f)).coerceIn(0.05f, 20f)

    /**
     * Ranked candidates for one symbol. [refHeight] is the typical height of a
     * character in this piece of writing, which separates dots, dashes and bars.
     */
    fun classify(strokes: List<RStroke>, refHeight: Float): List<Candidate> {
        val box = Box.ofStrokes(strokes)
        val size = max(box.width, box.height)
        val scores = HashMap<String, Float>()
        val sources = HashMap<String, String>()
        fun vote(label: String, s: Float, src: String) {
            if (s > (scores[label] ?: 0f)) { scores[label] = s; sources[label] = src }
        }

        // 1. geometry that templates handle poorly
        val geo = geometric(strokes, box, refHeight)
        geo?.let { (label, s) -> vote(label, s, "shape") }

        // 2. template matching
        if (size > 0.12f * refHeight || strokes.size > 1) {
            val cloud = PointCloud.normalize(strokes)
            val aspect = aspectOf(box)
            val best = HashMap<String, Float>()
            var bestPersonal = HashMap<String, Float>()
            for (t in templates) {
                var d = PointCloud.distance(cloud, t.cloud)
                // aspect ratio matters for c/(, −/|, 0/o but not much for x/×
                d += 0.5f * (abs(ln(aspect / t.aspect)) - 0.35f).coerceIn(0f, 1.2f)
                if (!t.personal) d += 0.25f * abs(t.strokes - strokes.size)
                else d *= 0.8f
                val map = if (t.personal) bestPersonal else best
                if (d < (map[t.label] ?: Float.MAX_VALUE)) map[t.label] = d
            }
            for ((l, d) in best) vote(l, exp(-d / 1.3f), "template")
            for ((l, d) in bestPersonal) vote(l, min(1f, 1.15f * exp(-d / 1.3f)), "you")
        }

        // 3. second opinion for letters and digits
        external?.let { ext ->
            val alts = runCatching { ext.recognize(strokes) }.getOrDefault(emptyList())
            alts.take(5).forEachIndexed { rank, text ->
                val label = normalizeExternal(text) ?: return@forEachIndexed
                val s = 0.85f - 0.12f * rank
                // combine rather than replace: agreement between the two sources wins
                val prev = scores[label] ?: 0f
                scores[label] = max(prev, s) + 0.25f * min(prev, s)
                sources[label] = if (prev > 0) "both" else "ml"
            }
        }

        // integral signs are tall; a short stroke that happens to look like one is something else
        if (box.height < 1.5f * refHeight) scores.remove("∫")
        // confident geometry (a clean +, =, ×, bracket, root…) is not overruled by letter guesses
        if (geo != null && geo.second >= 0.9f) {
            val best = scores.values.maxOrNull() ?: 0f
            scores[geo.first] = max(best + 0.01f, scores[geo.first] ?: 0f); sources[geo.first] = "shape"
        }
        return scores.entries.sortedByDescending { it.value }.take(6).map { Candidate(it.key, it.value, sources[it.key] ?: "") }
    }

    private fun normalizeExternal(t: String): String? {
        val s = t.trim()
        if (s.isEmpty()) return null
        if (s.length > 1) return when (s) { "<=" -> "≤"; ">=" -> "≥"; "->" -> "→"; "+-" -> "±"; else -> null }
        return when (val c = s[0]) {
            'X' -> "x"; '*' -> "×"; '-', '—', '–', '_' -> "−"; 'O' -> "0"; 'o' -> "o"; '|' -> "|"; 'I' -> "1"; 'l' -> "1"; 'S' -> "s"; 'Z' -> "z"
            else -> if (c.isLetterOrDigit() || c in "+=<>()[]{}/!.,π√∫∑Σ∞θαβλμσ÷×±") c.toString() else null
        }
    }

    private fun geometric(strokes: List<RStroke>, box: Box, ref: Float): Pair<String, Float>? {
        val w = box.width; val h = box.height; val size = max(w, h)
        if (strokes.size == 1) {
            val s = strokes[0]
            if (size < 0.16f * ref) return "." to 0.95f
            val straight = Geo.straightness(Geo.simplify(s, 0.08f * size))
            if (straight > 0.9f && h < 0.28f * w && w > 0.25f * ref) return "−" to 0.95f
            // a slash leans well away from upright; a "1" stands nearly straight
            if (straight > 0.9f && h > 0.8f * ref) {
                val lean = Math.toDegrees(atan2(abs(s.last().x - s.first().x).toDouble(), abs(s.last().y - s.first().y).toDouble()))
                if (lean in 15.0..65.0) return "/" to 0.92f
            }
            if (straight > 0.9f && w < 0.3f * h) return "1" to 0.7f
            radical(s, box)?.let { return "√" to it }
            if (h > 1.8f * w) bracket(s, box)?.let { return it }
            if (h > 2.2f * w && h > 1.3f * ref && straight < 0.92f) {
                // ∫: the top bends right and the bottom bends left
                val top = if (s.first().y < s.last().y) s.first() else s.last()
                val bottom = if (top === s.first()) s.last() else s.first()
                if (top.x > box.cx && bottom.x < box.cx) return "∫" to 0.85f
            }
        }
        if (strokes.size == 2) cross(strokes)?.let { return it }
        if (strokes.size in 2..3) divide(strokes, ref)?.let { return it }
        if (strokes.size in 2..4 && h > 1.8f * w && h > 1.3f * ref) multiBracket(strokes, box)?.let { return it }
        if (strokes.size == 2) {
            val a = Box.of(strokes[0]); val b = Box.of(strokes[1])
            val flatA = a.height < 0.3f * a.width && Geo.straightness(Geo.simplify(strokes[0], 0.08f * a.width)) > 0.88f
            val flatB = b.height < 0.3f * b.width && Geo.straightness(Geo.simplify(strokes[1], 0.08f * b.width)) > 0.88f
            if (flatA && flatB && a.xOverlap(b) > 0.5f * min(a.width, b.width) && abs(a.cy - b.cy) < 1.2f * max(a.width, b.width)) return "=" to 0.95f
        }
        return null
    }

    private fun straight(s: RStroke): Boolean {
        val b = Box.of(s)
        return Geo.straightness(Geo.simplify(s, 0.1f * max(b.width, b.height))) > 0.86f
    }

    /** Direction of a stroke in degrees from horizontal, 0..180. */
    private fun angle(s: RStroke): Float {
        val a = s.first(); val b = s.last()
        var d = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
        if (d < 0) d += 180f
        return d
    }

    /**
     * Two straight crossing strokes: "+" when one is horizontal and one vertical and they
     * cross near their middles; "×" when both are diagonal. A "t" has its bar near the top
     * and usually a curved tail, so it does not pass these tests.
     */
    private fun cross(strokes: List<RStroke>): Pair<String, Float>? {
        val (s1, s2) = strokes
        if (!straight(s1) || !straight(s2) || !Geo.crosses(s1, s2)) return null
        val a1 = angle(s1); val a2 = angle(s2)
        fun horiz(a: Float) = a < 25f || a > 155f
        fun vert(a: Float) = abs(a - 90f) < 25f
        val (hs, vs) = when {
            horiz(a1) && vert(a2) -> s1 to s2
            horiz(a2) && vert(a1) -> s2 to s1
            else -> null to null
        }
        if (hs != null && vs != null) {
            val hb = Box.of(hs); val vb = Box.of(vs)
            // where the bar crosses the upright, as a fraction of the upright's height
            val at = (hb.cy - vb.top) / max(vb.height, 1f)
            val mid = (vb.cx - hb.left) / max(hb.width, 1f)
            return if (at in 0.2f..0.8f && mid in 0.15f..0.85f && hb.width > 0.45f * vb.height) "+" to 0.97f else null
        }
        // a diagonal cross is ambiguous (x or ×); the layout decides from its neighbours
        return null
    }

    /** ÷: a short flat bar with a dot above and/or below it. */
    private fun divide(strokes: List<RStroke>, ref: Float): Pair<String, Float>? {
        val boxes = strokes.map { Box.of(it) }
        val bar = boxes.firstOrNull { it.height < 0.3f * it.width && it.width > 0.3f * ref } ?: return null
        val dots = boxes.filter { it !== bar }
        if (dots.isEmpty() || dots.any { max(it.width, it.height) > 0.35f * ref || it.cx < bar.left - 0.1f * ref || it.cx > bar.right + 0.1f * ref }) return null
        val above = dots.any { it.cy < bar.cy }; val below = dots.any { it.cy > bar.cy }
        return if (above && below) "÷" to 0.97f else null
    }

    /** A bracket drawn as an upright plus separate serifs at its ends. */
    private fun multiBracket(strokes: List<RStroke>, box: Box): Pair<String, Float>? {
        val stem = strokes.maxByOrNull { Box.of(it).height } ?: return null
        val sb = Box.of(stem)
        if (sb.height < 0.8f * box.height) return null
        val others = strokes.filter { it !== stem }
        if (others.any { val b = Box.of(it); b.height > 0.35f * box.height }) return null
        val rightOfStem = others.flatten().count { it.x > sb.cx }
        val leftOfStem = others.flatten().size - rightOfStem
        return when {
            rightOfStem > 2 * leftOfStem -> "[" to 0.9f
            leftOfStem > 2 * rightOfStem -> "]" to 0.9f
            else -> null
        }
    }

    /**
     * Tall single strokes: brackets have both ends bent to the same side; square brackets
     * have a straight middle, round ones a curved middle. Uniform scaling in $P hides this.
     */
    private fun bracket(s: RStroke, box: Box): Pair<String, Float>? {
        val top = if (s.first().y < s.last().y) s.first() else s.last()
        val bottom = if (top === s.first()) s.last() else s.first()
        val mid = s.filter { it.y > box.top + 0.25f * box.height && it.y < box.bottom - 0.25f * box.height }
        if (mid.size < 3) return null
        val mx = mid.map { it.x }.sorted()[mid.size / 2]
        val w = max(box.width, 1f)
        val dTop = (top.x - mx) / w; val dBot = (bottom.x - mx) / w
        if (abs(dTop) < 0.3f || abs(dBot) < 0.3f || dTop * dBot < 0) return null
        val spread = (mid.maxOf { it.x } - mid.minOf { it.x }) / w
        val opens = dTop > 0
        return if (spread < 0.3f) (if (opens) "[" else "]") to 0.85f else (if (opens) "(" else ")") to 0.85f
    }

    /** A check mark followed by a long bar along the top. Returns a confidence or null. */
    private fun radical(s: RStroke, box: Box): Float? {
        if (box.width < 0.6f * box.height) return null
        val p = Geo.simplify(s, 0.08f * max(box.width, box.height))
        if (p.size < 3) return null
        val last = p[p.size - 1]; val prev = p[p.size - 2]
        val barLen = last.x - prev.x
        val barFlat = abs(last.y - prev.y) < 0.2f * box.height
        val barTop = max(last.y, prev.y) < box.top + 0.25f * box.height
        if (!(barFlat && barTop && barLen > 0.3f * box.width)) return null
        // the segment before the bar climbs steeply from the bottom
        val k = p.size - 3
        val climbFrom = p[k]
        val climbs = prev.y < climbFrom.y - 0.5f * box.height && abs(prev.x - climbFrom.x) < 1.2f * (climbFrom.y - prev.y)
        return if (climbs) 0.9f else null
    }
}
