package com.lungan.noteapp.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.lungan.noteapp.pen.AppSettings
import com.lungan.noteapp.pen.HapticKind
import com.lungan.noteapp.pen.Haptics
import com.lungan.noteapp.typeset.Laid
import com.lungan.noteapp.typeset.TypesetPainter
import kotlin.math.*

/** A transient overlay drawn by the canvas: live maths answers and hints. */
data class Ghost(val id: Long, val page: Int, val x: Float, val y: Float, val laid: Laid, val color: Int, val font: String, val tag: Any? = null, val pulse: Boolean = false)

data class Selection(val page: Int, val strokeIds: Set<Long>, val itemIds: Set<Long>, val screen: RectF)

interface InkListener {
    fun onPageChanged(page: Int) {}
    fun onInkIdle(page: Int, recent: List<Stroke>) {}
    fun onSelection(sel: Selection?) {}
    fun onItemTapped(page: Int, item: PageItem, x: Float, y: Float) {}
    fun onGhostTapped(g: Ghost) {}
    /** The last two strokes on [page] form an "=" and the pen has rested for 800 ms. */
    fun onEqualsWritten(page: Int, top: Long, bottom: Long) {}
    fun onPenAction(a: PenAction) {}
    fun onToolChanged(t: Tool) {}
    fun onHistory(canUndo: Boolean, canRedo: Boolean) {}
    fun onVisiblePage(page: Int, count: Int) {}
}

/**
 * The writing surface: continuous vertical pages, pressure ink, palm rejection,
 * finger pan/zoom, two/three-finger taps, hover cursor, eraser end and side button,
 * scribble-to-erase, hold-to-snap shapes, lasso selection and typeset items.
 */
@SuppressLint("ViewConstructor")
class InkCanvasView(context: Context, private val painter: TypesetPainter) : View(context) {

    class Page(var strokes: List<Stroke>, var items: List<PageItem>, var mathItems: Map<Long, Laid> = emptyMap())

    var listener: InkListener? = null
    var pages: MutableList<Page> = mutableListOf(Page(emptyList(), emptyList()))
        private set
    var settings = AppSettings()
        set(v) { field = v; Haptics.enabled = v.haptics; invalidateCache() }
    var paper: String = "GRID"
        set(v) { field = v; invalidateCache() }

    var tool: Tool = Tool.PEN
        set(v) {
            if (field != v) { if (v != Tool.ERASER) lastInkTool = v; previousTool = field; field = v; clearSelection(); listener?.onToolChanged(v); invalidate() }
        }
    var previousTool: Tool = Tool.PEN
        private set
    private var lastInkTool = Tool.PEN
    var color: Int = 0xFF1D2B44.toInt()
    var penWidth: Float = 5f

    var ghosts: List<Ghost> = emptyList()
        set(v) { field = v; invalidate() }

    // ---- viewport -----------------------------------------------------------------

    private val density = resources.displayMetrics.density
    private val gap = 60f
    private var zoom = 1f
    private var offX = 0f
    private var offY = 24f * density
    private val margin get() = 16f * density
    private fun baseScale() = if (getWidth() == 0) 1f else (getWidth() - 2 * margin) / PAGE_W
    val scale get() = baseScale() * zoom
    private fun pageTop(i: Int) = i * (PAGE_H + gap)

    fun toPage(sx: Float, sy: Float): Triple<Int, Float, Float> {
        val s = scale
        val gy = (sy - offY) / s
        val i = floor(gy / (PAGE_H + gap)).toInt().coerceIn(0, pages.size - 1)
        return Triple(i, (sx - offX) / s, gy - pageTop(i))
    }

    fun toScreen(page: Int, x: Float, y: Float) = floatArrayOf(offX + x * scale, offY + (pageTop(page) + y) * scale)

    private fun clampViewport() {
        val s = scale
        val contentW = PAGE_W * s
        offX = if (contentW <= getWidth()) (getWidth() - contentW) / 2 else offX.coerceIn(getWidth() - contentW - margin, margin)
        val contentH = (pages.size * (PAGE_H + gap) - gap) * s
        offY = offY.coerceIn(min(24f * density, getHeight() - contentH - 120f * density), 24f * density)
        val center = toPage(getWidth() / 2f, getHeight() / 2f).first
        listener?.onVisiblePage(center, pages.size)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        clampViewport(); invalidateCache()
    }

    fun scrollToPage(i: Int) { offY = -pageTop(i) * scale + 24f * density; clampViewport(); invalidateCache() }

    // ---- document ------------------------------------------------------------------

    fun setDocument(newPages: List<Page>) {
        pages = newPages.ifEmpty { listOf(Page(emptyList(), emptyList())) }.toMutableList()
        undo.clear(); redo.clear(); notifyHistory()
        clearSelection(); strokePaths.clear(); invalidateCache(); clampViewport()
    }

    fun addPage(): Int {
        pages.add(Page(emptyList(), emptyList()))
        clampViewport(); invalidateCache()
        return pages.size - 1
    }

    fun setItemLayouts(page: Int, m: Map<Long, Laid>) {
        if (page in pages.indices) { pages[page].mathItems = m; invalidateCache() }
    }

    private class Snap(val page: Int, val strokes: List<Stroke>, val items: List<PageItem>)
    private class Edit(val before: Snap, val after: Snap)
    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()

    private fun snap(p: Int) = Snap(p, pages[p].strokes, pages[p].items)

    private fun commit(page: Int, strokes: List<Stroke>, items: List<PageItem> = pages[page].items, rebuild: Boolean = true) {
        val before = snap(page)
        pages[page].strokes = strokes; pages[page].items = items
        undo.addLast(Edit(before, snap(page))); if (undo.size > 200) undo.removeFirst()
        redo.clear(); notifyHistory()
        listener?.onPageChanged(page)
        if (rebuild) invalidateCache() else invalidate()
    }

    fun undo(): Boolean {
        val e = undo.removeLastOrNull() ?: return false
        restore(e.before); redo.addLast(e); notifyHistory(); Haptics.perform(this, HapticKind.TICK); return true
    }

    fun redo(): Boolean {
        val e = redo.removeLastOrNull() ?: return false
        restore(e.after); undo.addLast(e); notifyHistory(); Haptics.perform(this, HapticKind.TICK); return true
    }

    private fun restore(s: Snap) {
        pages[s.page].strokes = s.strokes; pages[s.page].items = s.items
        clearSelection(); listener?.onPageChanged(s.page); invalidateCache()
    }

    private fun notifyHistory() = listener?.onHistory(undo.isNotEmpty(), redo.isNotEmpty())

    private var nextId = SystemClock.uptimeMillis() * 1000
    fun newId() = ++nextId

    // ---- public editing API used by the editor screen -------------------------------

    fun addItem(page: Int, item: PageItem) = commit(page, pages[page].strokes, pages[page].items + item)

    fun updateItem(page: Int, item: PageItem) = commit(page, pages[page].strokes, pages[page].items.map { if (it.id == item.id) item else it })

    fun removeItem(page: Int, id: Long) = commit(page, pages[page].strokes, pages[page].items.filter { it.id != id })

    fun strokesById(page: Int, ids: Set<Long>) = pages[page].strokes.filter { it.id in ids }

    /** Replace ink with a typeset item: the "handwriting correction". */
    fun replaceStrokes(page: Int, ids: Set<Long>, item: PageItem?) {
        commit(page, pages[page].strokes.filter { it.id !in ids }, if (item != null) pages[page].items + item else pages[page].items)
        clearSelection()
    }

    fun deleteSelection() {
        val s = selection ?: return
        commit(s.page, pages[s.page].strokes.filter { it.id !in s.strokeIds }, pages[s.page].items.filter { it.id !in s.itemIds })
        clearSelection(); Haptics.perform(this, HapticKind.ERASE)
    }

    fun recolorSelection(c: Int) {
        val s = selection ?: return
        commit(s.page, pages[s.page].strokes.map { if (it.id in s.strokeIds) it.copy(colorArgb = c.toLong() and 0xFFFFFFFFL) else it },
            pages[s.page].items.map { if (it.id in s.itemIds) it.copy(colorArgb = c.toLong() and 0xFFFFFFFFL) else it })
        strokePaths.clear(); updateSelectionRect()
    }

    fun duplicateSelection() {
        val s = selection ?: return
        val off = 40f
        val ns = pages[s.page].strokes.filter { it.id in s.strokeIds }.map { st -> st.copy(id = newId(), points = st.points.map { it.copy(x = it.x + off, y = it.y + off) }) }
        val ni = pages[s.page].items.filter { it.id in s.itemIds }.map { it.copy(id = newId(), x = it.x + off, y = it.y + off) }
        commit(s.page, pages[s.page].strokes + ns, pages[s.page].items + ni)
        selection = s.copy(strokeIds = ns.map { it.id }.toSet(), itemIds = ni.map { it.id }.toSet()); updateSelectionRect()
    }

    var selection: Selection? = null
        private set

    fun clearSelection() { if (selection != null) { selection = null; listener?.onSelection(null); invalidate() } }

    fun selectionBoundsPage(): RectF? {
        val s = selection ?: return null
        val r = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (st in pages[s.page].strokes) if (st.id in s.strokeIds) { val b = InkGeometry.bounds(st); r.union(b[0], b[1], b[2], b[3]) }
        for (it in pages[s.page].items) if (it.id in s.itemIds) itemBounds(s.page, it)?.let { r.union(it) }
        return if (r.left > r.right) null else r
    }

    private fun updateSelectionRect() {
        val s = selection ?: return
        val b = selectionBoundsPage() ?: return clearSelection()
        val a = toScreen(s.page, b.left, b.top); val c = toScreen(s.page, b.right, b.bottom)
        selection = s.copy(screen = RectF(a[0], a[1], c[0], c[1]))
        listener?.onSelection(selection); invalidate()
    }

    fun itemBounds(page: Int, item: PageItem): RectF? {
        val laid = pages[page].mathItems[item.id] ?: return null
        return RectF(item.x, item.y - laid.ascent, item.x + laid.width, item.y + laid.descent)
    }

    // ---- input -----------------------------------------------------------------------

    private val active = ArrayList<Point>()
    private var activeTool: Tool? = null
    private var activePage = 0
    private var erasedThisGesture = false
    private var lastMoveAt = 0L
    private var holdSnapped = false
    private var lassoLoop = ArrayList<Point>()
    private var moving = false
    private var moveStart: Point? = null
    private var moveDx = 0f; private var moveDy = 0f
    private var hoverX = Float.NaN; private var hoverY = Float.NaN; private var hoverEraser = false
    private var stylusSeen = false
    private var recent = ArrayList<Stroke>()
    private val handler = Handler(Looper.getMainLooper())
    /** The last two strokes form an "=": answer 800 ms after the pen stops (reset by any new stroke). */
    private var equalsPair: Pair<Long, Long>? = null
    private val equalsRunnable = Runnable {
        val eq = equalsPair ?: return@Runnable
        equalsPair = null
        listener?.onEqualsWritten(activePage, eq.first, eq.second)
    }
    private val idleRunnable = Runnable {
        val r = recent.toList(); recent.clear()
        if (r.isNotEmpty()) listener?.onInkIdle(activePage, r)
    }
    private val holdRunnable = object : Runnable {
        override fun run() {
            if (active.isEmpty() || holdSnapped || !settings.holdToShape || activeTool == null || activeTool == Tool.ERASER || activeTool == Tool.LASSO) return
            if (SystemClock.uptimeMillis() - lastMoveAt >= settings.holdMs) trySnap() else handler.postDelayed(this, 60)
        }
    }

    private fun isStylus(e: MotionEvent, i: Int = 0): Boolean {
        val t = e.getToolType(i)
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER
    }

    private fun canceledByPalm(e: MotionEvent) = Build.VERSION.SDK_INT >= 33 && (e.flags and MotionEvent.FLAG_CANCELED) != 0

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val stylusDown = (0 until e.pointerCount).any { isStylus(e, it) }
        if (stylusDown) stylusSeen = true
        val fingerDraws = !settings.stylusOnly && !stylusSeen
        if (stylusDown || activeTool != null || (fingerDraws && e.pointerCount == 1 && !fingerGesture)) {
            if (!stylusDown && activeTool == null && !fingerDraws) return true
            return penEvent(e, if (stylusDown) (0 until e.pointerCount).first { isStylus(e, it) } else 0)
        }
        return fingerEvent(e)
    }

    private fun penEvent(e: MotionEvent, idx: Int): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (activeTool != null) return true
                requestUnbufferedDispatch(e)
                parent?.requestDisallowInterceptTouchEvent(true)
                val (page, px, py) = toPage(e.getX(idx), e.getY(idx))
                activePage = page
                val eraserEnd = e.getToolType(idx) == MotionEvent.TOOL_TYPE_ERASER && settings.eraserEndErases
                val sideHeld = (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                activeTool = when {
                    eraserEnd -> Tool.ERASER
                    sideHeld && settings.sideButtonAction == PenAction.HOLD_ERASER -> Tool.ERASER
                    sideHeld && settings.sideButtonAction == PenAction.LASSO -> Tool.LASSO
                    else -> tool
                }
                // tap inside a selection: move it
                val sel = selection
                if (sel != null && sel.page == page && sel.screen.contains(e.getX(idx), e.getY(idx))) {
                    moving = true; moveStart = Point(px, py, e.eventTime); moveDx = 0f; moveDy = 0f
                    return true
                } else clearSelection()
                active.clear(); lassoLoop.clear(); holdSnapped = false; erasedThisGesture = false
                lastMoveAt = SystemClock.uptimeMillis()
                handler.removeCallbacks(idleRunnable)
                handler.removeCallbacks(equalsRunnable)
                addPoint(e, idx, -1)
                if (activeTool == Tool.ERASER) eraseAt(px, py)
                handler.postDelayed(holdRunnable, settings.holdMs.toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                if (canceledByPalm(e)) { cancelActive(); return true }
                if (moving) {
                    val (_, px, py) = toPage(e.getX(idx), e.getY(idx))
                    val st = moveStart ?: return true
                    moveDx = px - st.x; moveDy = py - st.y; invalidate(); return true
                }
                if (activeTool == null) return true
                for (h in 0 until e.historySize) addPoint(e, idx, h)
                addPoint(e, idx, -1)
                if (activeTool == Tool.ERASER) {
                    val (_, px, py) = toPage(e.getX(idx), e.getY(idx)); eraseAt(px, py)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && e.actionIndex != idx) return true
                handler.removeCallbacks(holdRunnable)
                if (moving) { finishMove(); return true }
                if (canceledByPalm(e)) { cancelActive(); return true }
                finishStroke(e.eventTime)
            }
            MotionEvent.ACTION_CANCEL -> { handler.removeCallbacks(holdRunnable); moving = false; cancelActive() }
        }
        return true
    }

    private fun addPoint(e: MotionEvent, idx: Int, h: Int) {
        val sx = if (h < 0) e.getX(idx) else e.getHistoricalX(idx, h)
        val sy = if (h < 0) e.getY(idx) else e.getHistoricalY(idx, h)
        val t = if (h < 0) e.eventTime else e.getHistoricalEventTime(h)
        val pr = if (h < 0) e.getPressure(idx) else e.getHistoricalPressure(idx, h)
        val tilt = if (h < 0) e.getAxisValue(MotionEvent.AXIS_TILT, idx) else e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, idx, h)
        val ori = if (h < 0) e.getAxisValue(MotionEvent.AXIS_ORIENTATION, idx) else e.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, idx, h)
        val s = scale
        val px = (sx - offX) / s; val py = (sy - offY) / s - pageTop(activePage)
        val last = active.lastOrNull()
        if (last != null && hypot(px - last.x, py - last.y) * s < 0.5f) return
        if (last != null && hypot(px - last.x, py - last.y) * s > 3f) lastMoveAt = SystemClock.uptimeMillis()
        val pressure = if (isStylus(e, idx)) pr.coerceIn(0.02f, 1f) else 0.6f
        if (activeTool == Tool.LASSO) lassoLoop.add(Point(px, py, t)) else active.add(Point(px, py, t, pressure, tilt, ori))
    }

    private fun cancelActive() {
        active.clear(); lassoLoop.clear(); activeTool = null; invalidate()
    }

    private fun currentStrokeStyle(t: Tool): Triple<Long, Float, String> {
        val c = color.toLong() and 0xFFFFFFFFL
        return when (t) {
            Tool.HIGHLIGHTER -> Triple((c and 0x00FFFFFFL) or 0x66000000L, penWidth * 4.5f, "highlighter")
            Tool.PENCIL -> Triple((c and 0x00FFFFFFL) or 0xDD000000L, penWidth * 0.8f, "pencil")
            else -> Triple(c, penWidth, "pen")
        }
    }

    private fun finishStroke(time: Long) {
        val t = activeTool ?: return
        activeTool = null
        val page = activePage
        when (t) {
            Tool.ERASER -> {
                if (erasedThisGesture) Haptics.perform(this, HapticKind.ERASE)
                active.clear(); invalidate(); return
            }
            Tool.LASSO -> { finishLasso(); return }
            else -> {}
        }
        if (active.isEmpty()) return
        var pts: List<Point> = InkGeometry.smooth(active.toList(), settings.smoothing)
        val (c, w, name) = currentStrokeStyle(t)
        var stroke = Stroke(points = pts, colorArgb = c, widthPx = w, tool = name, id = newId())
        active.clear()
        // scribble over existing ink erases it
        if (settings.scribbleErase && t != Tool.HIGHLIGHTER && InkGeometry.isScribble(stroke)) {
            val b = InkGeometry.bounds(stroke)
            val victims = pages[page].strokes.filter { s ->
                val sb = InkGeometry.bounds(s)
                sb[0] < b[2] && sb[2] > b[0] && sb[1] < b[3] && sb[3] > b[1] && stroke.points.any { p -> InkGeometry.hits(s, p.x, p.y, 4f) }
            }
            if (victims.isNotEmpty()) {
                val ids = victims.map { it.id }.toSet()
                val itemsLeft = pages[page].items.filterNot { item -> itemBounds(page, item)?.let { r -> stroke.points.count { r.contains(it.x, it.y) } > stroke.points.size / 2 } == true }
                commit(page, pages[page].strokes.filter { it.id !in ids }, itemsLeft)
                Haptics.perform(this, HapticKind.ERASE)
                invalidate(); return
            }
        }
        if (t == Tool.SHAPE && !holdSnapped) InkGeometry.snapShape(pts)?.let { stroke = stroke.copy(points = it.points); Haptics.perform(this, HapticKind.SNAP) }
        // a new stroke is painted onto the cached page image instead of redrawing the page
        val incremental = cacheValid && cacheOffX == offX && cacheOffY == offY && cacheScale == scale
        commit(page, pages[page].strokes + stroke, rebuild = !incremental)
        if (incremental) drawIntoCache(page, stroke)
        if (t == Tool.PEN || t == Tool.PENCIL) {
            recent.add(stroke)
            if (settings.liveMath) {
                val pens = pages[page].strokes.filter { it.tool != "highlighter" }
                val a = pens.getOrNull(pens.size - 2); val b = pens.lastOrNull()
                if (a != null && b != null && isEqualsPair(a, b)) {
                    equalsPair = a.id to b.id
                    handler.postDelayed(equalsRunnable, 800)
                } else handler.postDelayed(idleRunnable, settings.liveMathDelayMs.toLong())
            }
        }
        invalidate()
    }

    private fun isEqualsPair(a: Stroke, b: Stroke): Boolean {
        fun box(s: Stroke): com.lungan.noteapp.ai.Box { val r = InkGeometry.bounds(s); return com.lungan.noteapp.ai.Box(r[0], r[1], r[2], r[3]) }
        return com.lungan.noteapp.ai.Expressions.isEqualsPair(box(a), box(b))
    }

    private fun trySnap() {
        val s = InkGeometry.snapShape(active.toList()) ?: return
        active.clear(); active.addAll(s.points)
        holdSnapped = true
        Haptics.perform(this, HapticKind.SNAP)
        invalidate()
    }

    private fun eraseAt(x: Float, y: Float) {
        val r = settings.eraserRadius / scale.coerceAtLeast(0.2f) * 1.4f
        val page = activePage
        val hit = pages[page].strokes.filter { InkGeometry.hits(it, x, y, r) }
        val hitItems = pages[page].items.filter { item -> itemBounds(page, item)?.contains(x, y) == true }
        if (hit.isEmpty() && hitItems.isEmpty()) return
        val ids = hit.map { it.id }.toSet(); val itemIds = hitItems.map { it.id }.toSet()
        commit(page, pages[page].strokes.filter { it.id !in ids }, pages[page].items.filter { it.id !in itemIds })
        erasedThisGesture = true
        Haptics.perform(this, HapticKind.TICK)
    }

    private fun finishLasso() {
        val loop = lassoLoop.toList(); lassoLoop.clear()
        if (loop.size < 3) { invalidate(); return }
        val page = activePage
        val strokes = pages[page].strokes.filter { InkGeometry.lassoed(it, loop) }.map { it.id }.toSet()
        val items = pages[page].items.filter { item -> itemBounds(page, item)?.let { InkGeometry.inPolygon(loop, it.centerX(), it.centerY()) } == true }.map { it.id }.toSet()
        if (strokes.isEmpty() && items.isEmpty()) { invalidate(); return }
        selection = Selection(page, strokes, items, RectF())
        updateSelectionRect()
        Haptics.perform(this, HapticKind.CONFIRM)
    }

    private fun finishMove() {
        moving = false
        val s = selection ?: return
        if (abs(moveDx) < 1 && abs(moveDy) < 1) { moveDx = 0f; moveDy = 0f; invalidate(); return }
        val dx = moveDx; val dy = moveDy
        moveDx = 0f; moveDy = 0f
        commit(s.page, pages[s.page].strokes.map { st -> if (st.id in s.strokeIds) st.copy(points = st.points.map { it.copy(x = it.x + dx, y = it.y + dy) }) else st },
            pages[s.page].items.map { if (it.id in s.itemIds) it.copy(x = it.x + dx, y = it.y + dy) else it })
        strokePaths.clear()
        updateSelectionRect()
    }

    // fingers: pan, pinch, taps
    private var fingerGesture = false
    private var maxPointers = 0
    private var downAt = 0L
    private var downX = 0f; private var downY = 0f
    private var lastX = 0f; private var lastY = 0f
    private var travelled = 0f
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val old = scale
            zoom = (zoom * d.scaleFactor).coerceIn(0.4f, 6f)
            val k = scale / old
            offX = d.focusX - (d.focusX - offX) * k
            offY = d.focusY - (d.focusY - offY) * k
            clampViewport(); invalidate()
            return true
        }
    })

    private fun fingerEvent(e: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(e)
        val cx = (0 until e.pointerCount).map { e.getX(it) }.average().toFloat()
        val cy = (0 until e.pointerCount).map { e.getY(it) }.average().toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fingerGesture = true; maxPointers = 1; downAt = e.eventTime; travelled = 0f
                downX = cx; downY = cy; lastX = cx; lastY = cy
            }
            MotionEvent.ACTION_POINTER_DOWN -> { maxPointers = max(maxPointers, e.pointerCount); lastX = cx; lastY = cy }
            MotionEvent.ACTION_POINTER_UP -> {
                // recompute the centroid without the lifted finger to avoid a jump
                val rest = (0 until e.pointerCount).filter { it != e.actionIndex }
                lastX = rest.map { e.getX(it) }.average().toFloat(); lastY = rest.map { e.getY(it) }.average().toFloat()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = cx - lastX; val dy = cy - lastY
                travelled += hypot(dx, dy)
                offX += dx; offY += dy
                lastX = cx; lastY = cy
                clampViewport(); invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                fingerGesture = false
                val quick = e.eventTime - downAt < 300 && travelled < 24 * density
                if (quick && e.actionMasked == MotionEvent.ACTION_UP) {
                    when (maxPointers) {
                        2 -> listener?.onPenAction(settings.twoFingerTap)
                        3 -> listener?.onPenAction(settings.threeFingerTap)
                        1 -> tapAt(downX, downY)
                    }
                }
                invalidateCache()
            }
        }
        return true
    }

    private fun tapAt(x: Float, y: Float): Boolean {
        for (g in ghosts) {
            val a = toScreen(g.page, g.x, g.y); val s = scale
            val r = RectF(a[0], a[1] - g.laid.ascent * s, a[0] + g.laid.width * s, a[1] + g.laid.descent * s)
            r.inset(-12 * density, -12 * density)
            if (r.contains(x, y)) { Haptics.perform(this, HapticKind.TICK); listener?.onGhostTapped(g); return true }
        }
        val (page, px, py) = toPage(x, y)
        for (item in pages[page].items.reversed()) {
            val b = itemBounds(page, item) ?: continue
            b.inset(-10f, -10f)
            if (b.contains(px, py)) { Haptics.perform(this, HapticKind.TICK); listener?.onItemTapped(page, item, x, y); return true }
        }
        clearSelection()
        return false
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (!isStylus(e)) return super.onGenericMotionEvent(e)
        stylusSeen = true
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                hoverX = e.x; hoverY = e.y
                val side = (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                hoverEraser = tool == Tool.ERASER || e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                    (side && settings.sideButtonAction == PenAction.HOLD_ERASER)
                if (settings.hoverCursor) invalidate()
            }
            MotionEvent.ACTION_HOVER_EXIT -> { hoverX = Float.NaN; invalidate() }
            MotionEvent.ACTION_BUTTON_PRESS -> {
                // a click of the side button while hovering (not "hold to erase")
                if (e.actionButton == MotionEvent.BUTTON_STYLUS_PRIMARY && settings.sideButtonAction != PenAction.HOLD_ERASER) {
                    listener?.onPenAction(settings.sideButtonAction); return true
                }
                if (e.actionButton == MotionEvent.BUTTON_STYLUS_SECONDARY) { listener?.onPenAction(PenAction.UNDO); return true }
            }
        }
        return true
    }

    // ---- rendering ---------------------------------------------------------------------

    private val deskPaint = Paint().apply { color = 0xFFE9E6DF.toInt() }
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFDF8.toInt() }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22000000 }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6DECF.toInt(); strokeWidth = 1.2f }
    private val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF0B9A6.toInt(); strokeWidth = 2f }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val hiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.ROUND }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * density }
    private val lassoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * density; color = 0xFF3F6FD8.toInt(); pathEffect = DashPathEffect(floatArrayOf(10f * density, 6f * density), 0f)
    }
    private val selFill = Paint().apply { color = 0x143F6FD8 }
    private val strokePaths = HashMap<Long, Path>()

    private var cache: Bitmap? = null
    private var cacheValid = false
    private var cacheOffX = 0f; private var cacheOffY = 0f; private var cacheScale = 1f
    private val rebuild = Runnable { if (!fingerGesture && activeTool == null) { cacheValid = false; invalidate() } }

    fun invalidateCache() {
        if (fingerGesture) { handler.removeCallbacks(rebuild); handler.postDelayed(rebuild, 120); invalidate(); return }
        cacheValid = false; invalidate()
    }

    private fun pathFor(s: Stroke): Path = strokePaths.getOrPut(s.id) {
        val p = Path()
        if (s.tool == "highlighter") {
            // quadratic Bézier through the midpoints: smooth, no corners between samples
            val q = s.points
            if (q.isNotEmpty()) p.moveTo(q[0].x, q[0].y)
            for (i in 1 until q.size - 1) p.quadTo(q[i].x, q[i].y, (q[i].x + q[i + 1].x) / 2, (q[i].y + q[i + 1].y) / 2)
            if (q.size > 1) p.lineTo(q.last().x, q.last().y)
        } else {
            val o = InkGeometry.outline(s.points, s.widthPx, settings.minWidthFactor, settings.pressureGamma, if (settings.tiltShading) 0.6f else 0f)
            val n = o.size / 2
            if (n >= 3) {
                // closed outline drawn as quadratic Bézier curves through edge midpoints
                fun x(i: Int): Float = o[2 * ((i + n) % n)]
                fun y(i: Int): Float = o[2 * ((i + n) % n) + 1]
                p.moveTo((x(-1) + x(0)) / 2, (y(-1) + y(0)) / 2)
                for (i in 0 until n) p.quadTo(x(i), y(i), (x(i) + x(i + 1)) / 2, (y(i) + y(i + 1)) / 2)
                p.close()
            }
        }
        p
    }

    private fun drawStroke(c: Canvas, s: Stroke) {
        if (s.tool == "highlighter") {
            hiPaint.color = s.colorArgb.toInt(); hiPaint.strokeWidth = s.widthPx
            c.drawPath(pathFor(s), hiPaint)
        } else {
            inkPaint.color = s.colorArgb.toInt()
            c.drawPath(pathFor(s), inkPaint)
        }
    }

    private fun visiblePages(): IntRange {
        val first = toPage(0f, 0f).first; val last = toPage(0f, getHeight().toFloat()).first
        return first..last
    }

    private fun drawPaper(c: Canvas, i: Int) {
        val top = pageTop(i)
        c.drawRect(6f, top + 8f, PAGE_W + 6f, top + PAGE_H + 8f, shadowPaint)
        c.drawRect(0f, top, PAGE_W, top + PAGE_H, paperPaint)
        when (paper) {
            "RULED" -> {
                var y = top + 180f
                while (y < top + PAGE_H - 40f) { c.drawLine(40f, y, PAGE_W - 40f, y, linePaint); y += 64f }
                c.drawLine(170f, top, 170f, top + PAGE_H, marginPaint)
            }
            "GRID" -> {
                var x = 50f; while (x < PAGE_W) { c.drawLine(x, top, x, top + PAGE_H, linePaint); x += 50f }
                var y = top + 50f; while (y < top + PAGE_H) { c.drawLine(0f, y, PAGE_W, y, linePaint); y += 50f }
            }
            "DOTTED" -> {
                linePaint.strokeWidth = 4f; linePaint.strokeCap = Paint.Cap.ROUND
                var y = top + 50f
                while (y < top + PAGE_H) { var x = 50f; while (x < PAGE_W) { c.drawPoint(x, y, linePaint); x += 50f }; y += 50f }
                linePaint.strokeWidth = 1.2f
            }
        }
    }

    private fun drawPageContent(c: Canvas, i: Int, skipSelected: Boolean) {
        val pg = pages[i]
        val top = pageTop(i)
        c.save(); c.translate(0f, top)
        val sel = selection?.takeIf { it.page == i && skipSelected }
        for (s in pg.strokes) if (sel == null || s.id !in sel.strokeIds) drawStroke(c, s)
        for (item in pg.items) {
            if (sel != null && item.id in sel.itemIds) continue
            val laid = pg.mathItems[item.id] ?: continue
            painter.draw(c, laid, item.x, item.y, item.colorArgb.toInt(), item.font)
        }
        c.restore()
    }

    private fun buildCache() {
        val w = getWidth(); val h = getHeight()
        if (w == 0 || h == 0) return
        val bmp = cache?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { cache?.recycle(); cache = it }
        bmp.eraseColor(Color.TRANSPARENT)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), deskPaint)
        c.save(); c.translate(offX, offY); c.scale(scale, scale)
        for (i in visiblePages()) { drawPaper(c, i); drawPageContent(c, i, skipSelected = moving) }
        c.restore()
        cacheOffX = offX; cacheOffY = offY; cacheScale = scale; cacheValid = true
    }

    /** Adds one finished stroke to the cached layer without redrawing everything. */
    private fun drawIntoCache(page: Int, s: Stroke) {
        val bmp = cache ?: return
        if (!cacheValid || cacheOffX != offX || cacheOffY != offY || cacheScale != scale) return
        val c = Canvas(bmp)
        c.translate(offX, offY); c.scale(scale, scale); c.translate(0f, pageTop(page))
        drawStroke(c, s)
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = cache
        if (!cacheValid && !fingerGesture) buildCache()
        val b = cache
        if (b != null) {
            if (cacheValid && cacheOffX == offX && cacheOffY == offY && cacheScale == scale) canvas.drawBitmap(b, 0f, 0f, null)
            else {
                canvas.drawRect(0f, 0f, getWidth().toFloat(), getHeight().toFloat(), deskPaint)
                val k = scale / cacheScale
                canvas.save(); canvas.translate(offX - cacheOffX * k, offY - cacheOffY * k); canvas.scale(k, k)
                canvas.drawBitmap(b, 0f, 0f, null); canvas.restore()
            }
        } else if (bmp == null) canvas.drawRect(0f, 0f, getWidth().toFloat(), getHeight().toFloat(), deskPaint)

        canvas.save(); canvas.translate(offX, offY); canvas.scale(scale, scale)
        // the in-progress stroke
        if (active.isNotEmpty() && activeTool != null && activeTool != Tool.ERASER) {
            canvas.save(); canvas.translate(0f, pageTop(activePage))
            val (c, w, name) = currentStrokeStyle(activeTool!!)
            val pts = if (settings.predictInk && active.size > 2) active + predicted() else active
            val temp = Stroke(points = pts, colorArgb = c, widthPx = w, tool = name, id = -1)
            strokePaths.remove(-1L)
            drawStroke(canvas, temp)
            strokePaths.remove(-1L)
            canvas.restore()
        }
        // lasso loop
        if (lassoLoop.size > 1) {
            val p = Path(); val top = pageTop(activePage)
            p.moveTo(lassoLoop[0].x, top + lassoLoop[0].y); for (q in lassoLoop) p.lineTo(q.x, top + q.y)
            lassoPaint.strokeWidth = 1.5f * density / scale
            canvas.drawPath(p, lassoPaint)
        }
        // moving selection
        val sel = selection
        if (sel != null && moving) {
            canvas.save(); canvas.translate(moveDx, pageTop(sel.page) + moveDy)
            for (s in pages[sel.page].strokes) if (s.id in sel.strokeIds) drawStroke(canvas, s)
            for (item in pages[sel.page].items) if (item.id in sel.itemIds) pages[sel.page].mathItems[item.id]?.let { painter.draw(canvas, it, item.x, item.y, item.colorArgb.toInt(), item.font) }
            canvas.restore()
        }
        // live maths ghosts
        var pulsing = false
        for (g in ghosts) if (g.page in pages.indices) {
            val alpha = if (g.pulse) { pulsing = true; (140 + 110 * kotlin.math.sin(SystemClock.uptimeMillis() / 180.0)).toInt().coerceIn(30, 250) } else 230
            painter.draw(canvas, g.laid, g.x, pageTop(g.page) + g.y, g.color, g.font, alpha)
        }
        if (pulsing) postInvalidateOnAnimation()
        canvas.restore()

        if (sel != null) {
            val r = RectF(sel.screen)
            if (moving) r.offset(moveDx * scale, moveDy * scale)
            r.inset(-8 * density, -8 * density)
            canvas.drawRect(r, selFill); canvas.drawRect(r, lassoPaint.apply { strokeWidth = 1.5f * density })
        }
        // hover cursor
        if (settings.hoverCursor && !hoverX.isNaN() && activeTool == null) {
            val r = if (hoverEraser) settings.eraserRadius * 1.4f else max(2.5f * density, penWidth * scale / 2)
            cursorPaint.color = if (hoverEraser) 0xFFC0392B.toInt() else (color and 0x00FFFFFF) or 0xAA000000.toInt()
            canvas.drawCircle(hoverX, hoverY, r, cursorPaint)
        }
    }

    /** Draws slightly ahead of the pen to hide display latency. */
    private fun predicted(): List<Point> {
        val n = active.size
        val a = active[n - 2]; val b = active[n - 1]
        val dt = (b.t - a.t).coerceAtLeast(1)
        val vx = (b.x - a.x) / dt; val vy = (b.y - a.y) / dt
        val ahead = 14f
        return listOf(b.copy(x = b.x + vx * ahead, y = b.y + vy * ahead, t = b.t + ahead.toLong()))
    }

    /** Renders one page (paper + ink + items) to a bitmap for thumbnails and PDF export. */
    fun renderPage(i: Int, widthPx: Int, withPaper: Boolean = true): Bitmap {
        val k = widthPx / PAGE_W
        val bmp = Bitmap.createBitmap(widthPx, (PAGE_H * k).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(k, k); c.translate(0f, -pageTop(i))
        if (withPaper) drawPaper(c, i) else c.drawColor(Color.WHITE)
        drawPageContent(c, i, skipSelected = false)
        return bmp
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
    }
}
