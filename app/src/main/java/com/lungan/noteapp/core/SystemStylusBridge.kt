package com.lungan.noteapp.core

import android.content.Context
import android.database.ContentObserver
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Snapshot of OS-level stylus settings and vendor capabilities observed from
 * HyperOS / MIUI and standard Android system providers.
 */
data class SystemPenState(
    val xiaomiStylusGen: Int = 0,
    val stylusHoverEnabled: Boolean? = null,
    val stylusBrushPreviewEnabled: Boolean? = null,
    val effectiveHoverPreview: Boolean? = null,
    val doubleClickStatus: Int = 1,
    val pinchStatus: Int = 0,
    val doubleClickConfigured: Boolean = false,
    val pinchConfigured: Boolean = false,
    val pencilEngineVersion: String? = null,
    val hasPencilEngineFramework: Boolean = false,
    val supportsStylusGesture: Boolean = false,
    val supportsStylusBoostMode: Boolean = false,
    val systemShowTouches: Boolean = false,
    val systemPalmTouchOff: Boolean? = null,
    val aospStylusHandwritingEnabled: Boolean? = null
) {
    val isXiaomiStylusEnvironment: Boolean
        get() = xiaomiStylusGen in 1..4 ||
            supportsStylusGesture ||
            supportsStylusBoostMode ||
            hasPencilEngineFramework ||
            !pencilEngineVersion.isNullOrBlank() ||
            stylusHoverEnabled != null ||
            stylusBrushPreviewEnabled != null ||
            doubleClickConfigured ||
            pinchConfigured

    fun doubleClickActionLabel(): String = when (doubleClickStatus) {
        0 -> "Disabled (0)"
        1 -> "Switch pen / eraser (1)"
        2 -> "Switch ink / tool (2)"
        3 -> "Quick menu / text mode (3)"
        4 -> "Undo / secondary menu (4)"
        else -> "Mode $doubleClickStatus"
    }

    fun pinchActionLabel(): String = when {
        pinchStatus <= 0 || pinchStatus > 4 -> "Disabled ($pinchStatus)"
        pinchStatus == 1 -> "Switch pen / eraser (1)"
        pinchStatus == 2 -> "Switch ink / tool (2)"
        pinchStatus == 3 -> "Quick menu / text mode (3)"
        pinchStatus == 4 -> "Undo / secondary menu (4)"
        else -> "Mode $pinchStatus"
    }
}

enum class StylusShortcutAction {
    TOGGLE_ERASER,
    CYCLE_COLOR,
    TOGGLE_TEXT_MODE,
    INCREASE_STROKE_WIDTH,
    DECREASE_STROKE_WIDTH,
    UNDO_STROKE
}

data class StylusKeyResolution(
    val consumed: Boolean,
    val action: StylusShortcutAction? = null
)

/**
 * Bridges system stylus settings, live ContentObserver notifications,
 * vendor hardware detection, low-latency touch boost, and stylus key codes.
 */
object SystemStylusBridge {

    // Settings.System keys monitored by Mi Canvas (com.miui.creation)
    const val KEY_STYLUS_PINCH_STATUS = "stylus_pinch_status"
    const val KEY_STYLUS_DOUBLE_CLICK_STATUS = "stylus_double_click_status"
    const val KEY_STYLUS_HOVER_ENABLE = "stylus_hover_enable"
    const val KEY_STYLUS_BRUSH_PREVIEW_ENABLE = "stylus_brush_preview_enable"
    const val KEY_STYLUS_PENCIL_ENGINE_VERSION = "stylus_pencil_engine_version"
    const val KEY_SHOW_TOUCHES = "show_touches"

    // Settings.Secure AOSP 14+ stylus handwriting toggle
    const val KEY_AOSP_STYLUS_HANDWRITING = "stylus_handwriting_enabled"

    // Stylus key codes observed in com.miui.creation & Android framework
    const val KEYCODE_XIAOMI_STYLUS_PINCH = 194
    const val KEYCODE_XIAOMI_STYLUS_DOUBLE_CLICK = 195
    const val KEYCODE_XIAOMI_STYLUS_BRUSH_DEC = 196
    const val KEYCODE_XIAOMI_STYLUS_BRUSH_INC = 197
    const val KEYCODE_STYLUS_BUTTON_PRIMARY = 211
    const val KEYCODE_STYLUS_BUTTON_SECONDARY = 212
    const val KEYCODE_STYLUS_BUTTON_TERTIARY = 213
    const val KEYCODE_STYLUS_BUTTON_TAIL = 214

    private val XIAOMI_PALM_KEYS = listOf(
        "miui_palm_touch", "palm_touch", "status_bar_palm_touch", "pen_palm_rejection"
    )

    private const val PENCIL_ENGINE_JAR_PATH = "/system_ext/framework/xiaomi-pencilengine-pad.jar"

    @Volatile
    private var cachedGestureSupport: Boolean? = null

    @Volatile
    private var cachedBoostSupport: Boolean? = null

    fun readSnapshot(context: Context): SystemPenState {
        val cr = context.contentResolver
        val xiaomiGen = queryXiaomiStylusGeneration(context)
        val gestureSupported = supportsStylusGesture()
        val boostSupported = supportsTouchBoostMode()
        val hasJar = runCatching { File(PENCIL_ENGINE_JAR_PATH).exists() }.getOrDefault(false)
        val engineVersion = runCatching {
            Settings.System.getString(cr, KEY_STYLUS_PENCIL_ENGINE_VERSION)
        }.getOrNull()

        val hoverRaw = readSystemIntOrNull(context, KEY_STYLUS_HOVER_ENABLE)
        val previewRaw = readSystemIntOrNull(context, KEY_STYLUS_BRUSH_PREVIEW_ENABLE)
        val doubleClickRaw = readSystemIntOrNull(context, KEY_STYLUS_DOUBLE_CLICK_STATUS)
        val pinchRaw = readSystemIntOrNull(context, KEY_STYLUS_PINCH_STATUS)

        val hoverEnabled = hoverRaw?.let { it != 0 }
        val brushPreviewEnabled = previewRaw?.let { it != 0 }

        val xiaomiEnv = xiaomiGen in 1..4 || gestureSupported || boostSupported ||
            hasJar || !engineVersion.isNullOrBlank() ||
            hoverRaw != null || previewRaw != null ||
            doubleClickRaw != null || pinchRaw != null

        // Matches Creation.apk ContentObserver logic:
        // previewActive = (stylus_hover_enable != 0 && stylus_brush_preview_enable != 0), defaults to 1 when in Xiaomi pen env
        val effectiveHoverPreview = when {
            hoverRaw != null || previewRaw != null -> ((hoverRaw ?: 1) != 0) && ((previewRaw ?: 1) != 0)
            xiaomiEnv -> true
            else -> null
        }

        val showTouches = runCatching {
            Settings.System.getInt(cr, KEY_SHOW_TOUCHES, 0) != 0
        }.getOrDefault(false)

        return SystemPenState(
            xiaomiStylusGen = xiaomiGen,
            stylusHoverEnabled = hoverEnabled,
            stylusBrushPreviewEnabled = brushPreviewEnabled,
            effectiveHoverPreview = effectiveHoverPreview,
            doubleClickStatus = doubleClickRaw ?: 1,
            pinchStatus = pinchRaw ?: 0,
            doubleClickConfigured = doubleClickRaw != null,
            pinchConfigured = pinchRaw != null,
            pencilEngineVersion = engineVersion,
            hasPencilEngineFramework = hasJar,
            supportsStylusGesture = gestureSupported,
            supportsStylusBoostMode = boostSupported,
            systemShowTouches = showTouches,
            systemPalmTouchOff = readSystemPalmTouchOff(context),
            aospStylusHandwritingEnabled = readSecureIntOrNull(context, KEY_AOSP_STYLUS_HANDWRITING)?.let { it != 0 }
        )
    }

    /**
     * Emits the current [SystemPenState] immediately and updates live whenever system stylus
     * settings or connected input devices change.
     */
    fun observeSystemPenState(context: Context): Flow<SystemPenState> = callbackFlow {
        val appContext = context.applicationContext
        val cr = appContext.contentResolver
        val mainHandler = Handler(Looper.getMainLooper())

        val observer = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                trySend(readSnapshot(appContext))
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                trySend(readSnapshot(appContext))
            }
        }

        val systemKeys = listOf(
            KEY_STYLUS_PINCH_STATUS,
            KEY_STYLUS_DOUBLE_CLICK_STATUS,
            KEY_STYLUS_HOVER_ENABLE,
            KEY_STYLUS_BRUSH_PREVIEW_ENABLE,
            KEY_STYLUS_PENCIL_ENGINE_VERSION,
            KEY_SHOW_TOUCHES
        ) + XIAOMI_PALM_KEYS

        for (key in systemKeys) {
            runCatching {
                val uri = Settings.System.getUriFor(key)
                cr.registerContentObserver(uri, false, observer)
            }
        }
        runCatching {
            val uri = Settings.Secure.getUriFor(KEY_AOSP_STYLUS_HANDWRITING)
            cr.registerContentObserver(uri, false, observer)
        }

        val inputManager = appContext.getSystemService(Context.INPUT_SERVICE) as? InputManager
        val deviceListener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {
                trySend(readSnapshot(appContext))
            }

            override fun onInputDeviceRemoved(deviceId: Int) {
                trySend(readSnapshot(appContext))
            }

            override fun onInputDeviceChanged(deviceId: Int) {
                trySend(readSnapshot(appContext))
            }
        }
        runCatching { inputManager?.registerInputDeviceListener(deviceListener, mainHandler) }

        trySend(readSnapshot(appContext))

        awaitClose {
            runCatching { cr.unregisterContentObserver(observer) }
            runCatching { inputManager?.unregisterInputDeviceListener(deviceListener) }
        }
    }.distinctUntilChanged()

    /**
     * Queries Xiaomi Smart Pen generation (`1..4`) via hidden `InputDevice.isXiaomiStylus()` method.
     * Returns `0` when absent or unsupported.
     */
    fun queryXiaomiStylusGeneration(context: Context): Int {
        val im = context.getSystemService(Context.INPUT_SERVICE) as? InputManager ?: return 0
        val method = runCatching { InputDevice::class.java.getMethod("isXiaomiStylus") }.getOrNull()
            ?: return 0
        for (id in im.inputDeviceIds) {
            val dev = InputDevice.getDevice(id) ?: continue
            val gen = runCatching { (method.invoke(dev) as? Int) ?: 0 }.getOrDefault(0)
            if (gen in 1..4) return gen
        }
        return 0
    }

    /**
     * Checks `miui.util.FeatureParser.getBoolean("support_stylus_gesture", false)` safely via reflection.
     */
    fun supportsStylusGesture(): Boolean {
        cachedGestureSupport?.let { return it }
        val supported = runCatching {
            val cls = Class.forName("miui.util.FeatureParser")
            val m = cls.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
            (m.invoke(null, "support_stylus_gesture", false) as? Boolean) ?: false
        }.getOrDefault(false)
        cachedGestureSupport = supported
        return supported
    }

    /**
     * Checks whether `miui.util.ITouchFeature.TOUCH_STYLUS_BOOST_MODE` and `setTouchMode(int, int, int)`
     * are available on this ROM.
     */
    fun supportsTouchBoostMode(): Boolean {
        cachedBoostSupport?.let { return it }
        val supported = runCatching {
            val cls = Class.forName("miui.util.ITouchFeature")
            cls.getMethod("getInstance")
            cls.getField("TOUCH_STYLUS_BOOST_MODE")
            cls.getMethod(
                "setTouchMode",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            true
        }.getOrDefault(false)
        cachedBoostSupport = supported
        return supported
    }

    /**
     * Enables or disables MIUI/HyperOS low-latency stylus boost mode (`TOUCH_STYLUS_BOOST_MODE`)
     * off the main thread. Safely no-ops on non-Xiaomi devices.
     */
    suspend fun setStylusBoostMode(enabled: Boolean) {
        if (!supportsTouchBoostMode()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val cls = Class.forName("miui.util.ITouchFeature")
                val getInstance = cls.getMethod("getInstance")
                val modeField = cls.getField("TOUCH_STYLUS_BOOST_MODE")
                val modeId = modeField.getInt(null)
                val setTouchMode = cls.getMethod(
                    "setTouchMode",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                )
                val instance = getInstance.invoke(null) ?: return@runCatching
                setTouchMode.invoke(instance, 0, modeId, if (enabled) 1 else 0)
            }
        }
    }

    /**
     * Resolves a stylus hardware [KeyEvent] using Creation.apk's observed key codes (`194..197`,
     * stylus-sourced `92`/`93`) plus standard Android stylus key codes (`211..214`).
     */
    fun resolveKeyAction(
        keyCode: Int,
        event: KeyEvent,
        systemState: SystemPenState,
        settings: PenSettings
    ): StylusKeyResolution {
        val action = event.action
        val fromStylusSource = if (Build.VERSION.SDK_INT >= 18) {
            event.isFromSource(InputDevice.SOURCE_STYLUS)
        } else {
            false
        }

        // Xiaomi Smart Pen custom key codes (pinch = 194, double click = 195, brush -/+ = 196/197)
        when (keyCode) {
            KEYCODE_XIAOMI_STYLUS_PINCH -> {
                if (action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) {
                    return StylusKeyResolution(consumed = true)
                }
                val status = systemState.pinchStatus
                if (status <= 0 || status > 4) {
                    return StylusKeyResolution(consumed = true)
                }
                return StylusKeyResolution(consumed = true, action = mapStatusToAction(status))
            }

            KEYCODE_XIAOMI_STYLUS_DOUBLE_CLICK -> {
                if (action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) {
                    return StylusKeyResolution(consumed = true)
                }
                val status = systemState.doubleClickStatus
                if (status <= 0 || status > 4) {
                    return StylusKeyResolution(consumed = true)
                }
                return StylusKeyResolution(consumed = true, action = mapStatusToAction(status))
            }

            KEYCODE_XIAOMI_STYLUS_BRUSH_DEC -> {
                val resolved = if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    StylusShortcutAction.DECREASE_STROKE_WIDTH
                } else null
                return StylusKeyResolution(consumed = true, action = resolved)
            }

            KEYCODE_XIAOMI_STYLUS_BRUSH_INC -> {
                val resolved = if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    StylusShortcutAction.INCREASE_STROKE_WIDTH
                } else null
                return StylusKeyResolution(consumed = true, action = resolved)
            }

            KeyEvent.KEYCODE_PAGE_UP -> {
                // Only intercept 92/93 when originating from stylus or active Xiaomi Smart Pen
                if (!fromStylusSource && systemState.xiaomiStylusGen == 0) {
                    return StylusKeyResolution(consumed = false)
                }
                val resolved = if (action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    StylusShortcutAction.CYCLE_COLOR
                } else null
                return StylusKeyResolution(consumed = true, action = resolved)
            }

            KeyEvent.KEYCODE_PAGE_DOWN -> {
                if (!fromStylusSource && systemState.xiaomiStylusGen == 0) {
                    return StylusKeyResolution(consumed = false)
                }
                val resolved = when {
                    action == KeyEvent.ACTION_UP && !event.isCanceled && !event.isLongPress ->
                        StylusShortcutAction.TOGGLE_ERASER
                    action == KeyEvent.ACTION_DOWN && event.isLongPress ->
                        StylusShortcutAction.UNDO_STROKE
                    else -> null
                }
                return StylusKeyResolution(consumed = true, action = resolved)
            }

            KEYCODE_STYLUS_BUTTON_PRIMARY -> {
                if (!settings.sideButtonEraser) return StylusKeyResolution(consumed = false)
                val resolved = if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (systemState.doubleClickConfigured && systemState.doubleClickStatus in 1..4) {
                        mapStatusToAction(systemState.doubleClickStatus)
                    } else {
                        StylusShortcutAction.TOGGLE_ERASER
                    }
                } else null
                return StylusKeyResolution(consumed = true, action = resolved)
            }

            KEYCODE_STYLUS_BUTTON_SECONDARY -> {
                if (!settings.sideButtonEraser) return StylusKeyResolution(consumed = false)
                val resolved = if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    StylusShortcutAction.CYCLE_COLOR
                } else null
                return StylusKeyResolution(consumed = true, action = resolved)
            }

            KEYCODE_STYLUS_BUTTON_TERTIARY -> {
                val resolved = if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    StylusShortcutAction.UNDO_STROKE
                } else null
                return StylusKeyResolution(consumed = true, action = resolved)
            }

            KEYCODE_STYLUS_BUTTON_TAIL -> {
                val resolved = if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    StylusShortcutAction.TOGGLE_ERASER
                } else null
                return StylusKeyResolution(consumed = true, action = resolved)
            }
        }

        return StylusKeyResolution(consumed = false)
    }

    private fun mapStatusToAction(status: Int): StylusShortcutAction = when (status) {
        1 -> StylusShortcutAction.TOGGLE_ERASER
        2 -> StylusShortcutAction.CYCLE_COLOR
        3 -> StylusShortcutAction.TOGGLE_TEXT_MODE
        else -> StylusShortcutAction.UNDO_STROKE
    }

    private fun readSystemIntOrNull(context: Context, key: String): Int? = try {
        Settings.System.getInt(context.contentResolver, key)
    } catch (_: Exception) {
        null
    }

    private fun readSecureIntOrNull(context: Context, key: String): Int? = try {
        Settings.Secure.getInt(context.contentResolver, key)
    } catch (_: Exception) {
        null
    }

    private fun readSystemPalmTouchOff(context: Context): Boolean? {
        for (k in XIAOMI_PALM_KEYS) {
            val v = runCatching { Settings.System.getString(context.contentResolver, k) }.getOrNull()
            if (v != null) {
                return when (v.lowercase()) {
                    "0", "false", "off" -> true
                    "1", "true", "on" -> false
                    else -> null
                }
            }
        }
        return null
    }
}
