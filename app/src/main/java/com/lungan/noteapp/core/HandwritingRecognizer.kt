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
import kotlinx.coroutines.tasks.await

/**
 * Wraps ML Kit Digital Ink Recognition. Language can be switched at runtime
 * via [setLanguage] — handy when the user changes the handwriting model in
 * Settings. Output is piped through [HandwritingPostProcessor].
 */
class HandwritingRecognizer(
    context: Context,
    initialLanguage: String = "en"
) {

    @Volatile private var currentTag: String = initialLanguage
    @Volatile private var model: DigitalInkRecognitionModel
    @Volatile private var recognizer: DigitalInkRecognizer

    private val remoteManager = RemoteModelManager.getInstance()

    init {
        val mid = DigitalInkRecognitionModelIdentifier.fromLanguageTag(initialLanguage)
            ?: error("No ML Kit model for language tag '$initialLanguage'")
        model = DigitalInkRecognitionModel.builder(mid).build()
        recognizer = DigitalInkRecognition.getClient(
            DigitalInkRecognizerOptions.builder(model).build()
        )
    }

    /**
     * Switch the recognition language at runtime. Safe to call from any thread;
     * the next [recognize] call uses the new language.
     */
    fun setLanguage(tag: String) {
        if (tag == currentTag) return
        val mid = DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag) ?: return
        val newModel = DigitalInkRecognitionModel.builder(mid).build()
        val newRec = DigitalInkRecognition.getClient(
            DigitalInkRecognizerOptions.builder(newModel).build()
        )
        synchronized(this) {
            runCatching { recognizer.close() }
            recognizer = newRec
            model = newModel
            currentTag = tag
        }
    }

    suspend fun ensureModelDownloaded(requireWifi: Boolean = false) {
        val builder = DownloadConditions.Builder()
        if (requireWifi) builder.requireWifi()
        runCatching { remoteManager.download(model, builder.build()).await() }
    }

    suspend fun isModelDownloaded(): Boolean =
        runCatching { remoteManager.isModelDownloaded(model).await() }
            .getOrDefault(false)

    suspend fun recognize(strokes: List<Stroke>): String {
        if (strokes.isEmpty()) return ""
        val ink = inkFromStrokes(strokes)
        val ctx = RecognitionContext.builder()
            .setPreContext("")
            .setWritingArea(WritingArea(1024f, 1024f))
            .build()
        val rec = recognizer  // capture volatile read
        val result = runCatching { rec.recognize(ink, ctx).await() }
            .getOrNull() ?: return ""
        val text = result.candidates.firstOrNull()?.text?.trim().orEmpty()
        return HandwritingPostProcessor.process(text)
    }

    private fun inkFromStrokes(strokes: List<Stroke>): Ink {
        val builder = Ink.builder()
        for (s in strokes) {
            val sb = Ink.Stroke.builder()
            for (p in s.points) {
                sb.addPoint(Ink.Point.create(p.x, p.y, p.t))
            }
            builder.addStroke(sb.build())
        }
        return builder.build()
    }
}
