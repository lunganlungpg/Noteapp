package com.lungan.noteapp.recog

import android.content.Context
import com.google.android.gms.tasks.Tasks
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * ML Kit Digital Ink (on-device, ~20 MB model downloaded once). Used as a second opinion
 * for letters and digits, and to turn handwritten text into typed text.
 */
class InkTextRecognizer(private val tag: String = "en-US") {
    enum class State { UNKNOWN, DOWNLOADING, READY, FAILED }

    private val _state = MutableStateFlow(State.UNKNOWN)
    val state: StateFlow<State> = _state

    private val model: DigitalInkRecognitionModel? = runCatching {
        DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag)?.let { DigitalInkRecognitionModel.builder(it).build() }
    }.getOrNull()
    private var recognizer: DigitalInkRecognizer? = null

    suspend fun prepare(allowMobileData: Boolean = true) {
        val m = model ?: run { _state.value = State.FAILED; return }
        val mgr = RemoteModelManager.getInstance()
        val have = runCatching { mgr.isModelDownloaded(m).await() }.getOrDefault(false)
        if (!have) {
            _state.value = State.DOWNLOADING
            val cond = DownloadConditions.Builder().apply { if (!allowMobileData) requireWifi() }.build()
            val ok = runCatching { mgr.download(m, cond).await(); true }.getOrDefault(false)
            if (!ok) { _state.value = State.FAILED; return }
        }
        recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(m).build())
        _state.value = State.READY
    }

    private fun ink(strokes: List<RStroke>): Ink {
        val b = Ink.builder()
        for (s in strokes) {
            val sb = Ink.Stroke.builder()
            for (p in s) sb.addPoint(Ink.Point.create(p.x, p.y, p.t))
            b.addStroke(sb.build())
        }
        return b.build()
    }

    /** Blocking; call off the main thread. Candidate strings, best first. */
    fun candidatesBlocking(strokes: List<RStroke>, writingWidth: Float = 0f, writingHeight: Float = 0f): List<String> {
        val r = recognizer ?: return emptyList()
        val ctx = RecognitionContext.builder().setPreContext("").apply {
            if (writingWidth > 0 && writingHeight > 0) setWritingArea(WritingArea(writingWidth, writingHeight))
        }.build()
        return runCatching { Tasks.await(r.recognize(ink(strokes), ctx), 3, TimeUnit.SECONDS).candidates.map { it.text } }.getOrDefault(emptyList())
    }

    /** As a per-symbol oracle for the maths recogniser. */
    fun asSymbolOracle(): ExternalRecognizer? = if (recognizer == null) null else ExternalRecognizer { strokes ->
        val b = Box.ofStrokes(strokes)
        // a single symbol: give ML Kit a writing area a few characters wide so it does not guess words
        candidatesBlocking(strokes, b.height * 6, b.height * 1.5f)
    }

    /** Handwritten text → typed text, line by line. */
    suspend fun text(strokes: List<RStroke>): String = withContext(Dispatchers.Default) {
        if (strokes.isEmpty()) return@withContext ""
        val ref = MathRecognizer.referenceHeight(strokes)
        // split into lines by vertical position
        val sorted = strokes.sortedBy { Box.of(it).cy }
        val lines = ArrayList<MutableList<RStroke>>()
        var lineBottom = Float.NEGATIVE_INFINITY
        for (s in sorted) {
            val b = Box.of(s)
            if (lines.isEmpty() || b.top > lineBottom - 0.2f * ref) { lines.add(mutableListOf(s)); lineBottom = b.bottom }
            else { lines.last().add(s); lineBottom = maxOf(lineBottom, b.bottom) }
        }
        lines.map { l -> l.sortedBy { it.first().t } }.joinToString("\n") { line ->
            val bb = Box.ofStrokes(line)
            candidatesBlocking(line, bb.width, bb.height * 1.3f).firstOrNull().orEmpty()
        }
    }
}

@Serializable private data class SampleJson(val label: String, val strokes: List<List<FloatArray>>)

/** Personal handwriting samples from the calibration screen and from corrections. */
class CalibrationStore(context: Context) {
    private val file = File(context.filesDir, "handwriting_samples.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val _samples = MutableStateFlow(load())
    val samples: StateFlow<List<Sample>> = _samples

    private fun load(): List<Sample> = runCatching {
        json.decodeFromString<List<SampleJson>>(file.readText()).map { s ->
            Sample(s.label, s.strokes.map { st -> st.map { Pt(it[0], it[1], it.getOrElse(2) { 0f }.toLong()) } })
        }
    }.getOrDefault(emptyList())

    private fun save(list: List<Sample>) {
        val out = list.map { s -> SampleJson(s.label, s.strokes.map { st -> st.map { floatArrayOf(it.x, it.y, it.t.toFloat()) } }) }
        file.writeText(json.encodeToString(out))
        _samples.value = list
    }

    /** Keeps at most [perLabel] samples per symbol, newest first. */
    fun add(sample: Sample, perLabel: Int = 6) {
        val others = _samples.value.filter { it.label != sample.label }
        val same = (listOf(sample) + _samples.value.filter { it.label == sample.label }).take(perLabel)
        save(others + same)
    }

    fun remove(label: String) = save(_samples.value.filter { it.label != label })
    fun clear() = save(emptyList())
    fun count(label: String) = _samples.value.count { it.label == label }
}
