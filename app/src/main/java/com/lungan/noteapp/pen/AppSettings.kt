package com.lungan.noteapp.pen

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lungan.noteapp.ink.PenAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.store: DataStore<Preferences> by preferencesDataStore(name = "noteapp_settings_v2")

data class AppSettings(
    // pen feel
    val stylusOnly: Boolean = true,
    val pressureGamma: Float = 0.75f,
    val minWidthFactor: Float = 0.35f,
    val tiltShading: Boolean = true,
    val smoothing: Float = 0.35f,
    val predictInk: Boolean = true,
    val hoverCursor: Boolean = true,
    val haptics: Boolean = true,
    // pen buttons and gestures
    val followSystem: Boolean = true,
    val doubleTapAction: PenAction = PenAction.TOGGLE_ERASER,
    val squeezeAction: PenAction = PenAction.LASSO,
    val sideButtonAction: PenAction = PenAction.HOLD_ERASER,
    val eraserEndErases: Boolean = true,
    val twoFingerTap: PenAction = PenAction.UNDO,
    val threeFingerTap: PenAction = PenAction.REDO,
    val learnedKeys: Map<Int, PenAction> = emptyMap(),
    // smart ink
    val liveMath: Boolean = true,
    val liveMathDelayMs: Int = 900,
    val scribbleErase: Boolean = true,
    val holdToShape: Boolean = true,
    val holdMs: Int = 550,
    /** Gemini model id, e.g. gemini-3.8-flash. The API key itself is kept encrypted elsewhere. */
    val geminiModel: String = com.lungan.noteapp.ai.GeminiClient.DEFAULT_MODEL,
    // look
    val mathFont: String = "caveat",
    val textFont: String = "dancingscript",
    val paper: String = "GRID",
    val eraserRadius: Float = 22f
)

class SettingsRepository(private val context: Context) {
    private object K {
        val STYLUS_ONLY = booleanPreferencesKey("stylus_only")
        val GAMMA = floatPreferencesKey("pressure_gamma")
        val MIN_W = floatPreferencesKey("min_width_factor")
        val TILT = booleanPreferencesKey("tilt_shading")
        val SMOOTH = floatPreferencesKey("smoothing")
        val PREDICT = booleanPreferencesKey("predict_ink")
        val HOVER = booleanPreferencesKey("hover_cursor")
        val HAPTICS = booleanPreferencesKey("haptics")
        val FOLLOW = booleanPreferencesKey("follow_system")
        val DOUBLE = stringPreferencesKey("double_tap")
        val SQUEEZE = stringPreferencesKey("squeeze")
        val SIDE = stringPreferencesKey("side_button")
        val ERASER_END = booleanPreferencesKey("eraser_end")
        val TWO = stringPreferencesKey("two_finger_tap")
        val THREE = stringPreferencesKey("three_finger_tap")
        val LEARNED = stringPreferencesKey("learned_keys")
        val LIVE = booleanPreferencesKey("live_math")
        val LIVE_DELAY = intPreferencesKey("live_math_delay")
        val SCRIBBLE = booleanPreferencesKey("scribble_erase")
        val HOLD = booleanPreferencesKey("hold_to_shape")
        val HOLD_MS = intPreferencesKey("hold_ms")
        val MODEL = stringPreferencesKey("gemini_model_v2")
        val MATH_FONT = stringPreferencesKey("math_font")
        val TEXT_FONT = stringPreferencesKey("text_font")
        val PAPER = stringPreferencesKey("paper")
        val ERASER_R = floatPreferencesKey("eraser_radius")
    }

    private fun action(s: String?, d: PenAction) = s?.let { runCatching { PenAction.valueOf(it) }.getOrNull() } ?: d

    private fun decodeLearned(s: String?): Map<Int, PenAction> = s.orEmpty().split(',').mapNotNull { e ->
        val (k, v) = e.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
        val code = k.toIntOrNull() ?: return@mapNotNull null
        code to action(v, PenAction.NONE)
    }.toMap()

    val settings: Flow<AppSettings> = context.store.data.map { p ->
        val d = AppSettings()
        AppSettings(
            stylusOnly = p[K.STYLUS_ONLY] ?: d.stylusOnly,
            pressureGamma = p[K.GAMMA] ?: d.pressureGamma,
            minWidthFactor = p[K.MIN_W] ?: d.minWidthFactor,
            tiltShading = p[K.TILT] ?: d.tiltShading,
            smoothing = p[K.SMOOTH] ?: d.smoothing,
            predictInk = p[K.PREDICT] ?: d.predictInk,
            hoverCursor = p[K.HOVER] ?: d.hoverCursor,
            haptics = p[K.HAPTICS] ?: d.haptics,
            followSystem = p[K.FOLLOW] ?: d.followSystem,
            doubleTapAction = action(p[K.DOUBLE], d.doubleTapAction),
            squeezeAction = action(p[K.SQUEEZE], d.squeezeAction),
            sideButtonAction = action(p[K.SIDE], d.sideButtonAction),
            eraserEndErases = p[K.ERASER_END] ?: d.eraserEndErases,
            twoFingerTap = action(p[K.TWO], d.twoFingerTap),
            threeFingerTap = action(p[K.THREE], d.threeFingerTap),
            learnedKeys = decodeLearned(p[K.LEARNED]),
            liveMath = p[K.LIVE] ?: d.liveMath,
            liveMathDelayMs = p[K.LIVE_DELAY] ?: d.liveMathDelayMs,
            scribbleErase = p[K.SCRIBBLE] ?: d.scribbleErase,
            holdToShape = p[K.HOLD] ?: d.holdToShape,
            holdMs = p[K.HOLD_MS] ?: d.holdMs,
            geminiModel = p[K.MODEL] ?: d.geminiModel,
            mathFont = p[K.MATH_FONT] ?: d.mathFont,
            textFont = p[K.TEXT_FONT] ?: d.textFont,
            paper = p[K.PAPER] ?: d.paper,
            eraserRadius = p[K.ERASER_R] ?: d.eraserRadius
        )
    }

    suspend fun update(f: (AppSettings) -> AppSettings, current: AppSettings) {
        val s = f(current)
        context.store.edit { p ->
            p[K.STYLUS_ONLY] = s.stylusOnly; p[K.GAMMA] = s.pressureGamma; p[K.MIN_W] = s.minWidthFactor
            p[K.TILT] = s.tiltShading; p[K.SMOOTH] = s.smoothing; p[K.PREDICT] = s.predictInk
            p[K.HOVER] = s.hoverCursor; p[K.HAPTICS] = s.haptics; p[K.FOLLOW] = s.followSystem
            p[K.DOUBLE] = s.doubleTapAction.name; p[K.SQUEEZE] = s.squeezeAction.name; p[K.SIDE] = s.sideButtonAction.name
            p[K.ERASER_END] = s.eraserEndErases; p[K.TWO] = s.twoFingerTap.name; p[K.THREE] = s.threeFingerTap.name
            p[K.LEARNED] = s.learnedKeys.entries.joinToString(",") { "${it.key}:${it.value.name}" }
            p[K.LIVE] = s.liveMath; p[K.LIVE_DELAY] = s.liveMathDelayMs; p[K.SCRIBBLE] = s.scribbleErase
            p[K.HOLD] = s.holdToShape; p[K.HOLD_MS] = s.holdMs; p[K.MODEL] = s.geminiModel
            p[K.MATH_FONT] = s.mathFont; p[K.TEXT_FONT] = s.textFont; p[K.PAPER] = s.paper; p[K.ERASER_R] = s.eraserRadius
        }
    }
}
