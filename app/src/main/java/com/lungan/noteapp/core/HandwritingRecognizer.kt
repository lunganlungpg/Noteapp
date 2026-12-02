package com.lungan.noteapp.core

import android.content.Context
import com.google.mlkit.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.digitalink.recognition.Ink
import com.google.mlkit.digitalink.recognition.RecognitionContext
import com.google.mlkit.digitalink.recognition.WritingArea
import com.google.mlkit.digitalink.model.DownloadConditions
import com.google.mlkit.digitalink.model.InkRecognitionModel
import com.google.mlkit.digitalink.model.InkRecognitionModelIdentifier
import com.google.mlkit.digitalink.model.RemoteModelManager
import kotlinx.coroutines.tasks.await

/**
 * Wraps ML Kit Digital Ink Recognition and pipes the result through
 * [HandwritingPostProcessor] so that symbols like √, ×, π get mapped to
 * sqrt, *, pi — making the output directly usable by [ExpressionEvaluator].
 */
class HandwritingRecognizer(context: Context) {

    private val modelIdentifier: InkRecognitionModelIdentifier =
        InkRecognitionModelIdentifier.fromLanguageTag("en")
            ?: error("No model for language tag 'en'")

    private val model: InkRecognitionModel =
        InkRecognitionModel.builder(modelIdentifier).build()

    private val recognizer: DigitalInkRecognizer =
        DigitalInkRecognizer.getClient(
            DigitalInkRecognizerOptions.builder(model).build()
        )

    private val remoteManager = RemoteModelManager.getInstance()

    /** Triggers a background download of the English handwriting model. */
    suspend fun ensureModelDownloaded(requireWifi: Boolean = false) {
        val builder = DownloadConditions.Builder()
        if (requireWifi) builder.requireWifi()
        runCatching { remoteManager.download(model, builder.build()).await() }
    }

    /** True if the model is already on-device. */
    suspend fun isModelDownloaded(): Boolean =
        runCatching { remoteManager.isModelDownloaded(model).await() }
            .getOrDefault(false)

    /**
     * Convert a list of [Stroke]s into a recognized, post-processed string.
     * Returns "" if nothing was recognized.
     */
    suspend fun recognize(strokes: List<Stroke>): String {
        if (strokes.isEmpty()) return ""
        val ink = inkFromStrokes(strokes)
        val ctx = RecognitionContext.builder()
            .setPreContext("")
            .setWritingArea(WritingArea.builder(1024f, 1024f).build())
            .build()
        val result = runCatching { recognizer.recognize(ink).await() }
            .getOrNull() ?: return ""
        return HandwritingPostProcessor.process(result.text.trim())
    }

    private fun inkFromStrokes(strokes: List<Stroke>): Ink {
        val builder = Ink.builder()
        for (s in strokes) {
            val sb = Ink.Stroke.builder()
            for (p in s.points) {
                sb.addPoint(Ink.Point.create(p.x, p.y))
            }
            builder.addStroke(sb.build())
        }
        return builder.build()
    }
}
