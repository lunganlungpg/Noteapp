package com.lungan.noteapp.core

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import com.google.mlkit.vision.digitalink.RecognitionContext
import com.google.mlkit.vision.digitalink.WritingArea
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlin.math.max

/**
 * Wraps ML Kit Digital Ink Recognition.
 *
 * Pipeline per call:
 *  1. make sure the language model is on the device (downloads on first use —
 *     previously it was never downloaded, so recognition silently returned "");
 *  2. split the ink into lines ([MathInk.splitLines]) and recognise each line
 *     with its own writing area and the text before the cursor as pre-context;
 *  3. in math mode, rank all ML Kit candidates with [MathCandidateRanker],
 *     using plus-sign geometry to fix confusions such as x+y → "xty";
 *  4. map symbols/words to evaluator tokens ([HandwritingPostProcessor]).
 */
class HandwritingRecognizer(
    context: Context,
    initialLanguage: String = "en"
) {

    enum class ModelState { UNKNOWN, DOWNLOADING, READY, FAILED }

    private val _modelState = MutableStateFlow(ModelState.UNKNOWN)
    val modelState: StateFlow<ModelState> = _modelState.asStateFlow()

    @Volatile var mathMode: Boolean = true

    @Volatile private var currentTag: String = initialLanguage
    @Volatile private var model: DigitalInkRecognitionModel
    @Volatile private var recognizer: DigitalInkRecognizer

    private val remoteManager = RemoteModelManager.getInstance()
    private val downloadLock = Mutex()

    init {
        val mid = DigitalInkRecognitionModelIdentifier.fromLanguageTag(initialLanguage)
            ?: DigitalInkRecognitionModelIdentifier.fromLanguageTag("en")
            ?: error("No ML Kit model for language tag '$initialLanguage'")
        model = DigitalInkRecognitionModel.builder(mid).build()
        recognizer = DigitalInkRecognition.getClient(
            DigitalInkRecognizerOptions.builder(model).build()
        )
    }

    /** Switch the recognition language at runtime. The next call downloads it if needed. */
    fun setLanguage(tag: String) {
        if (tag == currentTag) return
        val mid = runCatching { DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag) }
            .getOrNull() ?: return
        val newModel = DigitalInkRecognitionModel.builder(mid).build()
        val newRec = DigitalInkRecognition.getClient(
            DigitalInkRecognizerOptions.builder(newModel).build()
        )
        synchronized(this) {
            runCatching { recognizer.close() }
            recognizer = newRec
            model = newModel
            currentTag = tag
            _modelState.value = ModelState.UNKNOWN
        }
    }

    /**
     * Ensures the current model is downloaded. Safe to call repeatedly and
     * concurrently; returns true when the model is ready.
     */
    suspend fun ensureModelDownloaded(requireWifi: Boolean = false): Boolean = downloadLock.withLock {
        val m = model
        if (_modelState.value == ModelState.READY) return@withLock true
        val present = runCatching { remoteManager.isModelDownloaded(m).await() }.getOrDefault(false)
        if (present) {
            _modelState.value = ModelState.READY
            return@withLock true
        }
        _modelState.value = ModelState.DOWNLOADING
        val conditions = DownloadConditions.Builder().also { b -> if (requireWifi) b.requireWifi() }.build()
        val ok = runCatching { remoteManager.download(m, conditions).await() }.isSuccess
        _modelState.value = if (ok) ModelState.READY else ModelState.FAILED
        ok
    }

    suspend fun isModelDownloaded(): Boolean =
        runCatching { remoteManager.isModelDownloaded(model).await() }.getOrDefault(false)

    /**
     * Recognise [strokes]; multiple lines are joined with '\n'.
     * @param preContext text immediately before the insertion point (helps ML Kit).
     */
    suspend fun recognize(strokes: List<Stroke>, preContext: String = ""): String {
        val usable = strokes.filter { it.points.size >= 1 && !it.isEraser }
        if (usable.isEmpty()) return ""
        if (!ensureModelDownloaded()) return ""

        val lines = MathInk.splitLines(usable)
        val out = StringBuilder()
        var ctx = preContext
        for (line in lines) {
            val text = recognizeLine(line, ctx)
            if (text.isBlank()) continue
            if (out.isNotEmpty()) out.append('\n')
            out.append(text)
            ctx = text
        }
        return out.toString()
    }

    private suspend fun recognizeLine(line: List<Stroke>, preContext: String): String {
        val box = MathInk.bounds(line)
        // Writing area ≈ the line's band; height padded so ML Kit can judge
        // letter case / superscripts relative to the line.
        val lineHeight = max(box.height, 1f)
        val area = WritingArea(max(box.width, lineHeight) + lineHeight, lineHeight * 1.5f)
        val ctx = RecognitionContext.builder()
            .setPreContext(preContext.takeLast(20))
            .setWritingArea(area)
            .build()
        val rec = recognizer // capture volatile read
        val result = runCatching { rec.recognize(inkFromStrokes(line), ctx).await() }
            .getOrNull() ?: return ""
        val candidates = result.candidates.map { it.text }
        val plusFlags = MathInk.symbolClusters(line).map { MathInk.isPlusSign(it) }
        val best = MathCandidateRanker.choose(candidates, plusFlags, mathMode)
        return if (mathMode) HandwritingPostProcessor.process(best) else best
    }

    private fun inkFromStrokes(strokes: List<Stroke>): Ink {
        val builder = Ink.builder()
        for (s in strokes) {
            if (s.points.isEmpty()) continue
            val sb = Ink.Stroke.builder()
            for (p in s.points) sb.addPoint(Ink.Point.create(p.x, p.y, p.t))
            builder.addStroke(sb.build())
        }
        return builder.build()
    }
}
