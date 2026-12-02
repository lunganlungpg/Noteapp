package com.lungan.noteapp.core

import android.content.Context
import com.google.mlkit.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.digitalink.recognition.Ink
import com.google.mlkit.digitalink.recognition.RecognitionContext
import com.google.mlkit.digitalink.recognition.RecognitionResult
import com.google.mlkit.digitalink.model.DownloadConditions
import com.google.mlkit.digitalink.model.InkRecognitionModel
import com.google.mlkit.digitalink.model.InkRecognitionModelIdentifier
import com.google.mlkit.digitalink.model.InkRecognizerOptions
import com.google.mlkit.digitalink.model.RemoteModelManager
import kotlinx.coroutines.tasks.await

/**
 * Wraps ML Kit Digital Ink Recognition.
 *
 * Models must be downloaded before recognition works. We default to the English
 * model ("en"), but the user can switch to a math-aware model. To install a
 * model, call [ensureModelDownloaded] once at app start or before first use.
 */
class HandwritingRecognizer(context: Context) {

    private val modelIdentifier: InkRecognitionModelIdentifier =
        InkRecognitionModelIdentifier.fromLanguageTag("en")
            ?: error("No model for en")

    private val model: InkRecognitionModel = InkRecognitionModel.builder(modelIdentifier).build()
    private val recognizer: DigitalInkRecognizer =
        DigitalInkRecognizer.getClient(
            DigitalInkRecognizerOptions.builder(model).build()
        )

    private val remoteManager = RemoteModelManager.getInstance()

    /** Triggers a background download of the English handwriting model. */
    suspend fun ensureModelDownloaded(requireWifi: Boolean = false) {
        val conditions = DownloadConditions.Builder()
            .requireWifi().takeIf { requireWifi }?.let { requireWifi() } ?: DownloadConditions.Builder().build()
        runCatching {
            remoteManager.download(model, DownloadConditions.Builder().build()).await()
        }
    }

    /** True if the model is already on-device. */
    suspend fun isModelDownloaded(): Boolean =
        remoteManager.isModelDownloaded(model).await()

    /**
     * Convert a list of [Stroke]s into a recognized string.
     * Returns "" if nothing was recognized.
     */
    suspend fun recognize(strokes: List<Stroke>): String {
        if (strokes.isEmpty()) return ""
        val ink = inkFromStrokes(strokes)
        val context = RecognitionContext.builder()
            .setPreContext("")
            .setWritingArea(
                com.google.mlkit.digitalink.recognition.WritingArea
                    .builder(/* width */ 1024f, /* height */ 1024f)
                    .build()
            )
            .build()
        val result = recognizer.recognize(ink).await()
        return result.text.trim()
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
