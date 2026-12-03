package com.lungan.noteapp.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

private val Context.penSettingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "pen_settings"
)

/**
 * Pen behaviour + typography settings.
 */
data class PenSettings(
    val palmRejection: Boolean = true,
    val showHoverCursor: Boolean = false,
    val pressureMultiplier: Float = 1.0f,
    val tiltEnabled: Boolean = true,
    val sideButtonEraser: Boolean = true,
    val systemGestureExclusion: Boolean = true,
    val minPenWidthPx: Float = 2f,
    val maxPenWidthPx: Float = 18f,
    val handwritingModel: String = "en",
    // New: typography + beautification
    val handwrittenFont: String = FontCatalog.DEFAULT_KEY,
    /** Math-aware recognition: fixes operator confusions such as x+y → "xty". */
    val mathRecognition: Boolean = true,
    val strokeSmoothing: Float = 0.5f,
    val beautifyEnabled: Boolean = true,
    val textModeTimeoutMs: Long = 800L,
    // System pen sync (Mi Canvas / HyperOS stylus settings & boost)
    val followSystemPenSettings: Boolean = true
)

class PenSettingsRepository(private val context: Context) {

    private object Keys {
        val PALM_REJECTION = booleanPreferencesKey("palm_rejection")
        val SHOW_HOVER = booleanPreferencesKey("show_hover")
        val PRESSURE_MULT = floatPreferencesKey("pressure_multiplier")
        val TILT_ENABLED = booleanPreferencesKey("tilt_enabled")
        val SIDE_BUTTON_ERASER = booleanPreferencesKey("side_button_eraser")
        val GESTURE_EXCLUSION = booleanPreferencesKey("gesture_exclusion")
        val MIN_PEN_WIDTH = floatPreferencesKey("min_pen_width")
        val MAX_PEN_WIDTH = floatPreferencesKey("max_pen_width")
        val HANDWRITING_MODEL = stringPreferencesKey("handwriting_model")
        val HANDWRITTEN_FONT = stringPreferencesKey("handwritten_font")
        val STROKE_SMOOTHING = floatPreferencesKey("stroke_smoothing")
        val BEAUTIFY_ENABLED = booleanPreferencesKey("beautify_enabled")
        val TEXT_MODE_TIMEOUT = longPreferencesKey("text_mode_timeout")
        val FOLLOW_SYSTEM_PEN = booleanPreferencesKey("follow_system_pen_settings")
        val MATH_RECOGNITION = booleanPreferencesKey("math_recognition")
    }

    /** Live stream of OS/Xiaomi stylus settings and hardware capabilities. */
    val systemPenState: Flow<SystemPenState> =
        SystemStylusBridge.observeSystemPenState(context)

    val settings: Flow<PenSettings> = combine(
        context.penSettingsStore.data,
        systemPenState
    ) { p, sys ->
        val followSystem = p[Keys.FOLLOW_SYSTEM_PEN] ?: true
        val systemHover = sys.effectiveHoverPreview ?: sys.systemShowTouches
        val systemSideButtonDefault = if (sys.isXiaomiStylusEnvironment) {
            (sys.doubleClickStatus != 0) || (sys.pinchStatus in 1..4) || !sys.doubleClickConfigured
        } else {
            true
        }

        PenSettings(
            palmRejection = if (followSystem && sys.systemPalmTouchOff != null) {
                p[Keys.PALM_REJECTION] ?: sys.systemPalmTouchOff
            } else {
                p[Keys.PALM_REJECTION] ?: sys.systemPalmTouchOff ?: true
            },
            showHoverCursor = if (followSystem) {
                p[Keys.SHOW_HOVER] ?: systemHover
            } else {
                p[Keys.SHOW_HOVER] ?: sys.systemShowTouches
            },
            pressureMultiplier = p[Keys.PRESSURE_MULT] ?: 1.0f,
            tiltEnabled = p[Keys.TILT_ENABLED] ?: true,
            sideButtonEraser = if (followSystem) {
                p[Keys.SIDE_BUTTON_ERASER] ?: systemSideButtonDefault
            } else {
                p[Keys.SIDE_BUTTON_ERASER] ?: true
            },
            systemGestureExclusion = p[Keys.GESTURE_EXCLUSION] ?: true,
            minPenWidthPx = p[Keys.MIN_PEN_WIDTH] ?: 2f,
            maxPenWidthPx = p[Keys.MAX_PEN_WIDTH] ?: 18f,
            handwritingModel = p[Keys.HANDWRITING_MODEL] ?: "en",
            handwrittenFont = p[Keys.HANDWRITTEN_FONT] ?: FontCatalog.DEFAULT_KEY,
            mathRecognition = p[Keys.MATH_RECOGNITION] ?: true,
            strokeSmoothing = p[Keys.STROKE_SMOOTHING] ?: 0.5f,
            beautifyEnabled = p[Keys.BEAUTIFY_ENABLED] ?: true,
            textModeTimeoutMs = p[Keys.TEXT_MODE_TIMEOUT] ?: 800L,
            followSystemPenSettings = followSystem
        )
    }

    suspend fun setPalmRejection(v: Boolean) = update(Keys.PALM_REJECTION, v)
    suspend fun setShowHoverCursor(v: Boolean) = update(Keys.SHOW_HOVER, v)
    suspend fun setPressureMultiplier(v: Float) =
        update(Keys.PRESSURE_MULT, v.coerceIn(0.1f, 3f))
    suspend fun setTiltEnabled(v: Boolean) = update(Keys.TILT_ENABLED, v)
    suspend fun setSideButtonEraser(v: Boolean) = update(Keys.SIDE_BUTTON_ERASER, v)
    suspend fun setGestureExclusion(v: Boolean) = update(Keys.GESTURE_EXCLUSION, v)
    suspend fun setMinPenWidth(v: Float) =
        update(Keys.MIN_PEN_WIDTH, v.coerceIn(0.5f, 10f))
    suspend fun setMaxPenWidth(v: Float) =
        update(Keys.MAX_PEN_WIDTH, v.coerceIn(5f, 40f))
    suspend fun setHandwritingModel(v: String) = update(Keys.HANDWRITING_MODEL, v)
    suspend fun setHandwrittenFont(v: String) = update(Keys.HANDWRITTEN_FONT, v)
    suspend fun setMathRecognition(v: Boolean) = update(Keys.MATH_RECOGNITION, v)
    suspend fun setStrokeSmoothing(v: Float) =
        update(Keys.STROKE_SMOOTHING, v.coerceIn(0f, 1f))
    suspend fun setBeautifyEnabled(v: Boolean) = update(Keys.BEAUTIFY_ENABLED, v)
    suspend fun setTextModeTimeout(v: Long) =
        update(Keys.TEXT_MODE_TIMEOUT, v.coerceIn(200L, 3000L))

    /**
     * Enables or disables syncing stylus defaults from the OS. When enabled, clears
     * local overrides for hover cursor, side-button eraser, and palm rejection so live
     * system changes take effect immediately.
     */
    suspend fun setFollowSystemPenSettings(v: Boolean) {
        context.penSettingsStore.edit { prefs ->
            prefs[Keys.FOLLOW_SYSTEM_PEN] = v
            if (v) {
                prefs.remove(Keys.SHOW_HOVER)
                prefs.remove(Keys.SIDE_BUTTON_ERASER)
                prefs.remove(Keys.PALM_REJECTION)
            }
        }
    }

    private suspend fun <T> update(key: Preferences.Key<T>, value: T) {
        context.penSettingsStore.edit { it[key] = value }
    }
}
