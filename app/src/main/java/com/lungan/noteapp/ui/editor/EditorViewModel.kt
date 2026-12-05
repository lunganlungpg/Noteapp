package com.lungan.noteapp.ui.editor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lungan.noteapp.NoteApp
import com.lungan.noteapp.data.NoteEntity
import com.lungan.noteapp.data.PageEntity
import com.lungan.noteapp.ink.Ghost
import com.lungan.noteapp.ink.InkCanvasView
import com.lungan.noteapp.ink.InkCodec
import com.lungan.noteapp.ink.PageItem
import com.lungan.noteapp.ink.Stroke
import com.lungan.noteapp.ai.AiResult
import com.lungan.noteapp.ai.Box
import com.lungan.noteapp.ai.Expressions
import com.lungan.noteapp.ai.GeminiClient
import com.lungan.noteapp.ai.GeminiException
import com.lungan.noteapp.ai.InkImage
import com.lungan.noteapp.ai.InkStroke
import com.lungan.noteapp.ai.MathAi
import com.lungan.noteapp.ai.Part
import com.lungan.noteapp.ai.Pt
import com.lungan.noteapp.ai.RStroke
import com.lungan.noteapp.ink.PAGE_H
import com.lungan.noteapp.ink.PAGE_W
import com.lungan.noteapp.math.MNode
import com.lungan.noteapp.math.MathResult
import com.lungan.noteapp.math.TextParser
import com.lungan.noteapp.math.toLatex
import com.lungan.noteapp.math.toPlain
import com.lungan.noteapp.pen.AppSettings
import com.lungan.noteapp.typeset.Laid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The maths sheet: what Gemini read from the ink, what can be done next, and the last answer. */
data class MathSession(
    val page: Int,
    val strokeIds: Set<Long>,
    val box: Box? = null,
    val refHeight: Float = 40f,
    /** LaTeX of what Gemini read. */
    val reading: String = "",
    /** The user's typed correction of the reading, if any. */
    val typed: String? = null,
    val lines: List<MNode> = emptyList(),
    val error: String? = null,
    val actions: List<String> = emptyList(),
    val result: MathResult? = null,
    val running: Boolean = false,
    val itemId: Long? = null
)

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val g = app as NoteApp
    val settings: StateFlow<AppSettings> = g.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val note = MutableStateFlow<NoteEntity?>(null)
    val pages = MutableStateFlow<List<PageEntity>>(emptyList())
    val paper = MutableStateFlow("GRID")
    val session = MutableStateFlow<MathSession?>(null)
    val toast = MutableStateFlow<String?>(null)

    var view: InkCanvasView? = null
    private var saveJob: Job? = null


    fun load(noteId: Long, onLoaded: (List<InkCanvasView.Page>) -> Unit) = viewModelScope.launch {
        val n = g.repo.noteOnce(noteId) ?: return@launch
        note.value = n
        paper.value = g.repo.notebook(n.notebookId)?.paperStyle ?: "GRID"
        val ps = g.repo.ensurePages(n).sortedBy { it.pageNumber }
        pages.value = ps
        val docs = withContext(Dispatchers.Default) {
            ps.map { p -> InkCanvasView.Page(InkCodec.decodeStrokes(p.strokesJson).map { s -> if (s.id == 0L) s.copy(id = nextLegacyId++) else s }, InkCodec.decodeItems(p.itemsJson)) }
        }
        onLoaded(docs)
        docs.forEachIndexed { i, d -> layoutItems(i, d.items) }
    }

    private var nextLegacyId = 1L

    fun rename(title: String) {
        val n = note.value ?: return
        note.value = n.copy(title = title)
        scheduleSave()
    }

    fun setPaper(p: String) = viewModelScope.launch {
        paper.value = p
        val n = note.value ?: return@launch
        g.repo.notebook(n.notebookId)?.let { g.repo.upsertNotebook(it.copy(paperStyle = p)) }
    }

    /** Lays out typeset items in their handwriting fonts and hands the boxes to the canvas. */
    fun layoutItems(page: Int, items: List<PageItem>) = viewModelScope.launch {
        val map = withContext(Dispatchers.Default) {
            items.associate { item ->
                item.id to runCatching {
                    if (item.kind == "text") g.painter.layoutText(item.source, item.size, item.font, 1400f)
                    else g.painter.layoutLines(TextParser.parse(item.source), item.size, item.font)
                }.getOrElse { g.painter.layoutText(item.source, item.size, item.font) }
            }
        }
        view?.setItemLayouts(page, map)
    }

    fun onPageChanged(page: Int) {
        val v = view ?: return
        layoutItems(page, v.pages[page].items)
        pruneGhosts(page)
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch { delay(600); saveNow() }
    }

    suspend fun saveNow() {
        val n = note.value ?: return
        val v = view ?: return
        val existing = pages.value
        val docs = v.pages.toList()
        val entities = withContext(Dispatchers.Default) {
            docs.mapIndexed { i, d ->
                val base = existing.getOrNull(i) ?: PageEntity(noteId = n.id, pageNumber = i)
                base.copy(pageNumber = i, strokesJson = InkCodec.encodeStrokes(d.strokes), itemsJson = InkCodec.encodeItems(d.items))
            }
        }
        val preview = docs.flatMap { it.items }.joinToString("  ") { it.source }
        g.repo.savePages(n, entities, preview)
        pages.value = g.repo.listPages(n.id).sortedBy { it.pageNumber }
    }

    fun saveOnExit() = viewModelScope.launch { saveNow() }

    // ---- Gemini ------------------------------------------------------------------------------

    /** One request at a time keeps us inside the free tier's per-minute limit. */
    private val geminiLock = Mutex()

    private suspend fun ask(parts: List<Part>, system: String): AiResult = geminiLock.withLock {
        withContext(Dispatchers.IO) { MathAi.parse(g.gemini.generate(parts, system, MathAi.schema)) }
    }

    private fun toR(strokes: List<Stroke>): List<RStroke> = strokes.map { s -> s.points.map { Pt(it.x, it.y, it.t) } }
    private fun inkOf(strokes: List<Stroke>) = strokes.filter { it.tool != "highlighter" && it.points.isNotEmpty() }.map { InkStroke(it.id, toR(listOf(it))[0]) }

    /** The crop of [strokes] plus the whole page (with the crop outlined) as context. */
    private fun images(page: Int, strokes: List<Stroke>): List<Part> {
        val v = view ?: return emptyList()
        if (strokes.isEmpty()) return emptyList()
        val r = toR(strokes)
        val ref = Expressions.localRef(inkOf(v.pages[page].strokes), strokes.map { it.id }.toSet())
        val pageInk = toR(v.pages[page].strokes.filter { it.tool != "highlighter" })
        return listOf(
            Part.Text("Image 1: the handwriting to work on."), Part.Png(InkImage.crop(r, ref)),
            Part.Text("Image 2: the whole page for context; the handwriting is outlined in orange."), Part.Png(InkImage.page(pageInk, Box.ofStrokes(r), PAGE_W, PAGE_H))
        )
    }

    private fun friendly(e: Throwable): String = when (e) {
        is GeminiException -> e.message ?: "Gemini error"
        is java.net.UnknownHostException, is java.net.ConnectException -> "No internet connection: Gemini can't be reached."
        is java.net.SocketTimeoutException -> "Gemini took too long to answer. Try again."
        else -> e.message ?: "Something went wrong"
    }

    private fun needKey(): Boolean {
        if (g.keys.hasKey) return false
        toast.value = "Add your Gemini API key in Settings → Gemini to read and solve handwriting."
        return true
    }

    // ---- the maths sheet -------------------------------------------------------------------------

    /** Opens the maths sheet for a lasso selection (or any strokes): Gemini reads and solves it. */
    fun openMath(page: Int, strokes: List<Stroke>) {
        val r = toR(strokes)
        val box = if (r.isEmpty()) null else Box.ofStrokes(r)
        val ref = if (r.isEmpty()) 40f else Expressions.referenceHeight(r)
        session.value = MathSession(page, strokes.map { it.id }.toSet(), box, ref, running = true)
        runTask(null)
    }

    /** Opens the sheet for an existing typeset item. */
    fun openItem(page: Int, item: PageItem) {
        session.value = MathSession(page, emptySet(), Box(item.x, item.y - item.size, item.x + 10, item.y), item.size,
            reading = item.latex.ifBlank { item.source }, typed = item.source, lines = MathAi.lines(item.latex.ifBlank { item.source }), running = true, itemId = item.id)
        runTask(null)
    }

    /** The user typed a correction of the reading; it is used for the next task. */
    fun editSource(text: String) {
        val s = session.value ?: return
        session.value = s.copy(typed = text.ifBlank { null }, lines = MathAi.lines(text.ifBlank { s.reading }))
    }

    /** Runs a follow-up task ("Solve for x", "Plot", a free question) or, with null, the most useful thing. */
    fun runTask(task: String?) = viewModelScope.launch {
        val s = session.value ?: return@launch
        if (needKey()) { session.value = s.copy(running = false, error = "Add your Gemini API key in Settings → Gemini."); return@launch }
        session.value = s.copy(running = true, error = null)
        val v = view
        val strokes = if (v != null && s.strokeIds.isNotEmpty()) v.strokesById(s.page, s.strokeIds) else emptyList()
        val parts = withContext(Dispatchers.Default) { images(s.page, strokes) } + Part.Text(MathAi.taskPrompt(task, s.typed))
        val r = runCatching { ask(parts, MathAi.SOLVE_SYSTEM) }
        val cur = session.value ?: return@launch
        r.onSuccess { a ->
            val reading = cur.typed ?: a.reading
            session.value = cur.copy(running = false, reading = a.reading.ifBlank { cur.reading },
                lines = MathAi.lines(reading.ifBlank { cur.reading }),
                actions = a.actions.ifEmpty { cur.actions }, result = MathAi.toResult(a),
                error = if (a.kind == "unreadable") (a.note ?: "Gemini couldn't read this. Try writing a little larger, or edit it as text.") else null)
        }.onFailure { e -> session.value = cur.copy(running = false, error = friendly(e)) }
    }

    fun closeSession() { session.value = null }

    /** Writes [node] onto the page in calligraphy, under the ink it came from. */
    fun insertOnPage(node: MNode, below: Boolean = true) {
        val s = session.value ?: return
        val v = view ?: return
        val size = (s.refHeight * 1.15f).coerceIn(32f, 90f)
        val box = s.box
        val x = box?.left ?: 120f
        val y = if (box != null) (if (below) box.bottom + size * 1.6f else box.bottom) else 200f
        v.addItem(s.page, PageItem(v.newId(), "math", node.toPlain(), node.toLatex(), x, y, size, font = settings.value.mathFont))
    }

    /** Replaces the handwritten strokes with a neat typeset version of what Gemini read. */
    fun replaceInkWithNeat() {
        val s = session.value ?: return
        val v = view ?: return
        val box = s.box ?: return
        if (s.lines.isEmpty() || s.strokeIds.isEmpty()) return
        val size = (s.refHeight * 1.2f).coerceIn(28f, 110f)
        val source = s.lines.joinToString("\n") { it.toPlain() }
        val latex = s.lines.joinToString(" \\\\ ") { it.toLatex() }
        v.replaceStrokes(s.page, s.strokeIds, PageItem(v.newId(), "math", source, latex, box.left, box.top + size * 0.85f, size, font = settings.value.mathFont))
        closeSession()
    }

    /** Handwritten words → typed text in the chosen calligraphy font, read by Gemini. */
    fun writeNeatText(page: Int, strokes: List<Stroke>) = viewModelScope.launch {
        val v = view ?: return@launch
        if (strokes.isEmpty() || needKey()) return@launch
        val r = toR(strokes)
        val ref = Expressions.referenceHeight(r)
        toast.value = "Reading your handwriting…"
        val text = runCatching {
            geminiLock.withLock {
                withContext(Dispatchers.IO) {
                    g.gemini.generate(listOf(Part.Png(withContext(Dispatchers.Default) { InkImage.crop(r, ref) })), MathAi.TRANSCRIBE_SYSTEM)["text"]
                        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
                }
            }
        }.getOrElse { toast.value = friendly(it); return@launch }.trim()
        if (text.isBlank()) { toast.value = "Gemini couldn't read that text."; return@launch }
        toast.value = null
        val b = Box.ofStrokes(r)
        val size = (ref * 1.35f).coerceIn(28f, 120f)
        v.replaceStrokes(page, strokes.map { it.id }.toSet(), PageItem(v.newId(), "text", text, "", b.left, b.top + size * 0.85f, size, font = settings.value.textFont))
    }

    // ---- doodle → calligraphy ----------------------------------------------------------------

    /** Handwriting being turned into a calligraphy font: what was read, and the chosen font. */
    data class CalligraphyDraft(
        val page: Int,
        val strokeIds: Set<Long>,
        val box: Box?,
        val refHeight: Float,
        val font: String,
        val maths: Boolean = false,
        val text: String = "",
        val corrected: String = "",
        val latex: String = "",
        val useCorrected: Boolean = true,
        val reading: Boolean = false,
        val error: String? = null,
        val itemId: Long? = null,
        val color: Long = 0xFF1D2B44
    ) {
        /** What will be written: the corrected or original words, or the maths. */
        val output: String get() = if (maths) latex else if (useCorrected) corrected.ifBlank { text } else text
    }

    val calligraphy = MutableStateFlow<CalligraphyDraft?>(null)

    /** Lasso → Calligraphy: Gemini reads the doodle, then the user picks a font (bundled or their own). */
    fun startCalligraphy(page: Int, strokes: List<Stroke>) = viewModelScope.launch {
        if (strokes.isEmpty()) return@launch
        val r = toR(strokes)
        val ref = Expressions.referenceHeight(r)
        val color = strokes.groupingBy { it.colorArgb }.eachCount().maxByOrNull { it.value }?.key ?: 0xFF1D2B44
        val start = CalligraphyDraft(page, strokes.map { it.id }.toSet(), Box.ofStrokes(r), ref, settings.value.textFont, reading = true, color = color)
        calligraphy.value = start
        if (needKey()) { calligraphy.value = start.copy(reading = false, error = "Add your Gemini API key in Settings → Gemini, or type the words below."); return@launch }
        val res = runCatching {
            val png = withContext(Dispatchers.Default) { InkImage.crop(r, ref) }
            geminiLock.withLock { withContext(Dispatchers.IO) { MathAi.transcript(g.gemini.generate(listOf(Part.Png(png)), MathAi.CALLIGRAPHY_SYSTEM, MathAi.calligraphySchema)) } }
        }
        val cur = calligraphy.value ?: return@launch
        res.onSuccess { tr ->
            calligraphy.value = cur.copy(reading = false, maths = tr.maths, text = tr.text, corrected = tr.corrected, latex = tr.latex,
                font = if (tr.maths) settings.value.mathFont else settings.value.textFont)
        }.onFailure { calligraphy.value = cur.copy(reading = false, error = friendly(it)) }
    }

    /** Choose a new font (or fix the words) for writing that is already typeset. */
    fun restyleItem(page: Int, item: PageItem) {
        val maths = item.kind == "math"
        calligraphy.value = CalligraphyDraft(page, emptySet(), Box(item.x, item.y - item.size, item.x + 10, item.y), item.size / 1.2f, item.font,
            maths = maths, text = item.source, corrected = item.source, latex = if (maths) item.latex.ifBlank { item.source } else "",
            useCorrected = false, itemId = item.id, color = item.colorArgb)
    }

    fun updateCalligraphy(f: (CalligraphyDraft) -> CalligraphyDraft) { calligraphy.value = calligraphy.value?.let(f) }

    fun closeCalligraphy() { calligraphy.value = null }

    /** Writes the draft on the page in its font, replacing the doodle (or keeping it, with the neat copy below). */
    fun applyCalligraphy(keepInk: Boolean) {
        val d = calligraphy.value ?: return
        val v = view ?: return
        val out = d.output.trim()
        if (out.isEmpty()) return
        val kind = if (d.maths) "math" else "text"
        val latex = if (d.maths) out else ""
        if (d.itemId != null) {
            val item = v.pages.getOrNull(d.page)?.items?.firstOrNull { it.id == d.itemId } ?: return
            v.updateItem(d.page, item.copy(kind = kind, source = out, latex = latex, font = d.font))
            layoutItems(d.page, v.pages[d.page].items)
        } else {
            val box = d.box ?: return
            val size = (d.refHeight * (if (d.maths) 1.2f else 1.35f)).coerceIn(24f, 140f)
            val y = if (keepInk) box.bottom + size * 1.1f else box.top + size * 0.85f
            val item = PageItem(v.newId(), kind, out, latex, box.left, y, size, colorArgb = d.color, font = d.font)
            if (keepInk) v.addItem(d.page, item) else v.replaceStrokes(d.page, d.strokeIds, item)
            layoutItems(d.page, v.pages[d.page].items)
        }
        if (d.maths) viewModelScope.launch { g.settings.update({ it.copy(mathFont = d.font) }, settings.value) }
        else viewModelScope.launch { g.settings.update({ it.copy(textFont = d.font) }, settings.value) }
        calligraphy.value = null
    }

    // ---- live maths -------------------------------------------------------------------------

    val ghosts = MutableStateFlow<List<Ghost>>(emptyList())

    /** What a ghost on the page stands for. [node] is the answer; [problem] explains a "?". */
    data class GhostTag(val ids: Set<Long>, val node: MNode?, val size: Float, val problem: String? = null, val pending: Boolean = false,
                        val retry: Boolean = false, val triedAccurate: Boolean = false)

    /** Answers already given, by the exact set of strokes they were read from. */
    private val answered = HashMap<Set<Long>, MNode>()
    private val inFlight = HashSet<Set<Long>>()
    private var keyHintShown = false
    private var lastLiveError: String? = null

    /** Forget answers whose ink was erased or changed: erasing the "=" or any stroke removes its preview. */
    private fun pruneGhosts(page: Int) {
        val v = view ?: return
        val alive = v.pages.getOrNull(page)?.strokes?.map { it.id }?.toSet() ?: return
        answered.keys.removeAll { ids -> ids.any { it !in alive } && v.pages.none { p -> p.strokes.any { s -> s.id in ids } } }
        ghosts.value = ghosts.value.filter { g -> g.page != page || (g.tag as? GhostTag)?.ids?.let { alive.containsAll(it) } != false }
    }

    /** An equation is locked once a kept answer sits right after its "=": it never triggers again. */
    private fun locked(page: Int, q: List<InkStroke>, ref: Float): Boolean {
        val v = view ?: return false
        val eq = equalsBox(q)
        return v.pages.getOrNull(page)?.items?.any { it.kind == "math" && it.x >= eq.left && it.x < eq.right + 3f * ref && kotlin.math.abs((it.y - it.size * 0.35f) - eq.cy) < 1.2f * ref } == true
    }

    private fun equalsBox(q: List<InkStroke>): Box {
        val box = Box.union(q.map { it.box })
        val bars = q.filter { it.box.height < 0.4f * it.box.width }.sortedByDescending { it.box.right }.take(2)
        return if (bars.isEmpty()) box else Box.union(bars.map { it.box })
    }

    private fun liveReady(): Boolean {
        if (g.keys.hasKey) return true
        if (!keyHintShown) { keyHintShown = true; toast.value = "Add your Gemini API key (gear button → Live maths settings) and every \"=\" gets an answer." }
        return false
    }

    /** The core trigger: the last two strokes form an "=" and the pen has rested 800 ms. */
    fun onEqualsWritten(page: Int, top: Long, bottom: Long) = viewModelScope.launch {
        val v = view ?: return@launch
        pruneGhosts(page)
        val all = inkOf(v.pages.getOrNull(page)?.strokes ?: return@launch)
        val (q, ref) = withContext(Dispatchers.Default) { Expressions.questionFor(all, top, bottom) } ?: return@launch
        question(page, q, ref)
    }

    /**
     * Fallback after any pause in writing: an expression touched by the new ink that ends in "="
     * (for example when the "=" was written before a ÷ dot or a missing bracket) is answered too.
     */
    fun onInkIdle(page: Int, recent: List<Stroke>) = viewModelScope.launch {
        val v = view ?: return@launch
        pruneGhosts(page)
        val all = inkOf(v.pages[page].strokes)
        val (questions, ref) = withContext(Dispatchers.Default) { Expressions.questions(all, recent.map { it.id }.toSet()) }
        for (q in questions) question(page, q, ref)
    }

    private fun question(page: Int, q: List<InkStroke>, ref: Float) {
        if (!liveReady()) return
        val ids = q.map { it.id }.toSet()
        if (ids in inFlight || locked(page, q, ref)) return
        // an unchanged equation with unchanged context is answered from the fingerprint cache, without a request
        viewModelScope.launch { answer(page, q, ref, accurate = false) }
    }

    private fun size(ref: Float) = (ref * 1.15f).coerceIn(28f, 100f)

    /** The two strokes of the "=" that ends [q]. */
    private fun equalsIds(q: List<InkStroke>): Set<Long> =
        q.filter { it.box.height < 0.4f * it.box.width }.sortedByDescending { it.box.right }.take(2).map { it.id }.toSet()

    /** Answers by fingerprint: the equation plus everything above it, so editing a definition gives a fresh answer. */
    private val solvedByPrint = HashMap<String, MNode>()

    private fun fingerprint(page: Int, q: List<InkStroke>, cut: Float): String {
        val v = view ?: return ""
        val sb = StringBuilder("EQ:").append(equalsIds(q).sorted()).append('|')
        for (s in v.pages[page].strokes.filter { it.tool != "highlighter" }.sortedBy { it.id }) {
            val b = com.lungan.noteapp.ink.InkGeometry.bounds(s)
            if (b[1] > cut) continue
            sb.append(s.id).append(':').append((b[0] / 4).toInt()).append(',').append((b[1] / 4).toInt()).append(',')
                .append((b[2] / 4).toInt()).append(',').append((b[3] / 4).toInt()).append(';')
        }
        for (it in v.pages[page].items.filter { it.y - it.size <= cut }.sortedBy { it.id }) sb.append("ITEM:").append(it.source).append('|')
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray())
        return d.take(12).joinToString("") { "%02x".format(it) }
    }

    /** The single picture Gemini gets: the page down to the equation (all of it when [full]), target "=" in red, kept answers drawn in. */
    private fun contextImage(page: Int, q: List<InkStroke>, ref: Float, full: Boolean): ByteArray {
        val v = view!!
        val box = Box.union(q.map { it.box })
        val cut = if (full) Float.MAX_VALUE else box.bottom + 0.6f * ref
        val ink = v.pages[page].strokes.filter { it.tool != "highlighter" && it.points.isNotEmpty() }.map { it.id to toR(listOf(it))[0] }
        val items = v.pages[page].items.mapNotNull { item -> v.pages[page].mathItems[item.id]?.let { item to it } }
        val boxes = items.map { (it, laid) -> Box(it.x, it.y - laid.ascent, it.x + laid.width, it.y + laid.descent) }
        return InkImage.context(ink, equalsIds(q), cut, boxes) { c ->
            for ((item, laid) in items) if (item.y - laid.ascent <= cut) g.painter.draw(c, laid, item.x, item.y, android.graphics.Color.BLACK, item.font)
        }
    }

    /**
     * Sends the page picture (target "=" in red) to Gemini and shows the reply. The chosen model is tried first
     * (25 s); a timeout or a temporary error falls back to the other model (35 s). [accurate] (the "?" retry)
     * uses gemini-4-hydrogen with the whole page.
     */
    private suspend fun answer(page: Int, q: List<InkStroke>, ref: Float, accurate: Boolean) {
        val v = view ?: return
        val ids = q.map { it.id }.toSet()
        val box = Box.union(q.map { it.box })
        val print = fingerprint(page, q, if (accurate) Float.MAX_VALUE else box.bottom + 0.6f * ref)
        if (!accurate) solvedByPrint[print]?.let { node -> answered[ids] = node; showGhost(page, q, ref, GhostTag(ids, node, size(ref))); return }
        inFlight += ids
        showGhost(page, q, ref, GhostTag(ids, null, size(ref), pending = true))
        val chosen = settings.value.geminiModel.ifBlank { GeminiClient.DEFAULT_MODEL }
        val primary = if (accurate) GeminiClient.ACCURATE_MODEL else chosen
        val fallback = if (primary == GeminiClient.ACCURATE_MODEL) GeminiClient.DEFAULT_MODEL else GeminiClient.ACCURATE_MODEL
        val result = runCatching {
            val png = withContext(Dispatchers.Default) { contextImage(page, q, ref, full = accurate) }
            val parts = listOf(Part.Png(png), Part.Text(MathAi.LIVE_USER))
            suspend fun call(model: String, timeout: Int) = geminiLock.withLock {
                withContext(Dispatchers.IO) {
                    MathAi.live(g.gemini.generate(parts, MathAi.LIVE_SYSTEM, MathAi.liveSchema, temperature = 0.0, modelId = model,
                        thinking = GeminiClient.thinkingFor(model), timeoutMs = timeout))
                }
            }
            try { call(primary, 25_000) } catch (e: Exception) {
                val transient = e is java.net.SocketTimeoutException || (e is GeminiException && (e.rateLimited || e.code >= 500 || e.code == 404))
                if (!transient) throw e
                call(fallback, 35_000)
            }
        }
        inFlight -= ids
        // the ink may have changed while Gemini was thinking
        val still = v.pages.getOrNull(page)?.strokes?.map { it.id }?.toSet()?.containsAll(ids) == true
        if (!still) { ghosts.value = ghosts.value.filter { (it.tag as? GhostTag)?.ids != ids }; return }
        result.onSuccess { a ->
            lastLiveError = null
            if (a.ok) {
                val node = MathAi.liveNode(a)
                answered[ids] = node
                solvedByPrint[print] = node
                showGhost(page, q, ref, GhostTag(ids, node, size(ref)))
            } else showGhost(page, q, ref, GhostTag(ids, null, size(ref), a.error ?: "Gemini couldn't solve this. Tap ? to retry with the accurate model.", retry = !accurate, triedAccurate = accurate))
        }.onFailure { e ->
            val why = friendly(e)
            // say why once, so a page full of "?" is never a mystery
            if (why != lastLiveError) { lastLiveError = why; toast.value = why }
            val transient = e is GeminiException && (e.rateLimited || e.code >= 500) || e is java.io.IOException
            showGhost(page, q, ref, GhostTag(ids, null, size(ref), why, retry = transient || !accurate, triedAccurate = accurate && !transient))
        }
    }

    private fun showGhost(page: Int, q: List<InkStroke>, ref: Float, tag: GhostTag) {
        val v = view ?: return
        val box = Box.union(q.map { it.box })
        // the answer sits just right of the "=", on its baseline
        val eq = equalsBox(q)
        val sz = tag.size
        val node = tag.node ?: MNode.Tok("?", MNode.Kind.OP)
        // light grey preview; tap to keep it in dark ink
        val color = if (tag.node != null) 0xFF9AA0A6.toInt() else 0xFF8A8F98.toInt()
        val font = settings.value.mathFont
        val laid: Laid = runCatching { g.painter.layout(node, sz, font, "ghost-${node.toPlain()}-$color") }.getOrNull() ?: return
        val x = maxOf(eq.right, box.right) + sz * 0.35f
        val y = eq.bottom + 0.1f * sz
        ghosts.value = ghosts.value.filter { (it.tag as? GhostTag)?.ids?.none { id -> id in tag.ids } != false } +
            Ghost(v.newId(), page, x, y, laid, color, font, tag, pulse = tag.pending)
    }

    /** Tap a preview to keep it as dark ink (and lock the equation); tap "?" to retry with the accurate model, then to fix. */
    fun acceptGhost(gh: Ghost) {
        val v = view ?: return
        val tag = gh.tag as? GhostTag ?: return
        if (tag.pending) return
        val strokes = v.pages[gh.page].strokes.filter { it.id in tag.ids }
        if (tag.node == null) {
            if (tag.retry || !tag.triedAccurate) {
                val q = inkOf(strokes)
                if (q.isEmpty()) return
                val ref = Expressions.localRef(inkOf(v.pages[gh.page].strokes), tag.ids)
                toast.value = "Retrying with ${GeminiClient.ACCURATE_MODEL} and the whole page…"
                viewModelScope.launch { answer(gh.page, q, ref, accurate = true) }
            } else if (strokes.isNotEmpty()) {
                // the accurate model couldn't either: open the sheet to fix the reading
                toast.value = tag.problem
                ghosts.value = ghosts.value.filter { it.id != gh.id }
                openMath(gh.page, strokes)
            }
            return
        }
        ghosts.value = ghosts.value.filter { it.id != gh.id }
        answered.remove(tag.ids)
        v.addItem(gh.page, PageItem(v.newId(), "math", tag.node.toLatex(), tag.node.toLatex(), gh.x, gh.y, tag.size, colorArgb = 0xFF1D2B44, font = gh.font))
    }
}
