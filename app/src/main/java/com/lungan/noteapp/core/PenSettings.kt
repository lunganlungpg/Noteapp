package com.lungan.noteapp.core

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.MotionEvent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.penSettingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "pen_settings"
)

/**
 * Pen behaviour settings. Defaults are chosen to "just work" on a stylus-
 * equipped tablet (e.g. Xiaomi Pad 8 + Focus Pen Pro) but read from system
 * settings where possible:
 *   - showHoverCursor defaults to Settings.System.SHOW_TOUCHES
 *   - palmRejection defaults to true (matches HyperOS "palm touch" off, which
 *     is the recommended state for serious inking)
 *
 * Users can override any of these in the Settings screen.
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
    val handwritingModel: String = "en"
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
    }

    val settings: Flow<PenSettings> = context.penSettingsStore.data.map { p ->
        val systemShowTouches = readSystemShowTouches()
        val systemPalmTouch = readSystemPalmTouchOff()
        PenSettings(
            palmRejection = p[Keys.PALM_REJECTION]
                ?: systemPalmTouch   // if HyperOS palm-touch is off, we honour it
                ?: true,
            showHoverCursor = p[Keys.SHOW_HOVER] ?: systemShowTouches,
            pressureMultiplier = p[Keys.PRESSURE_MULT] ?: 1.0f,
            tiltEnabled = p[Keys.TILT_ENABLED] ?: true,
            sideButtonEraser = p[Keys.SIDE_BUTTON_ERASER] ?: true,
            systemGestureExclusion = p[Keys.GESTURE_EXCLUSION] ?: true,
            minPenWidthPx = p[Keys.MIN_PEN_WIDTH] ?: 2f,
            maxPenWidthPx = p[Keys.MAX_PEN_WIDTH] ?: 18f,
            handwritingModel = p[Keys.HANDWRITING_MODEL] ?: "en"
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
    suspend fun setHandwritingModel(v: String) =
        update(Keys.HANDWRITING_MODEL, v)

    private suspend fun <T> update(key: Preferences.Key<T>, value: T) {
        context.penSettingsStore.edit { it[key] = value }
    }

    /** Android System → Developer Options → Show touches. */
    private fun readSystemShowTouches(): Boolean = try {
        Settings.System.getInt(context.contentResolver, Settings.System.SHOW_TOUCHES, 0) != 0
    } catch (e: Exception) {
        false
    }

    /**
     * MIUI / HyperOS stores a "palm touch" toggle. Returns true if palm touch
     * is OFF (i.e. user wants palm rejection), false if palm touch is ON,
     * null if the setting can't be read (other OEMs).
     *
     * The key name is undocumented and may differ between MIUI versions; we
     * try several known keys and tolerate failure.
     */
    private fun readSystemPalmTouchOff(): Boolean? {
        val keys = listOf(
            "miui_palm_touch",
            "palm_touch",
            "status_bar_palm_touch",
            "pen_palm_rejection"
        )
        for (k in keys) {
            val v = try {
                Settings.System.getString(context.contentResolver, k)
            } catch (e: Exception) { null }
            if (v != null) {
                return when (v.lowercase()) {
                    "0", "false", "off" -> true   // palm touch OFF → user wants rejection
                    "1", "true", "on"  -> false
                    else -> null
                }
            }
        }
        return null
    }
}
