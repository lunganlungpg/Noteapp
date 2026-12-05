package com.lungan.noteapp.pen

import android.content.Context
import android.database.ContentObserver
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import com.lungan.noteapp.ink.PenAction
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Result of reading one system setting: a value, absent, or blocked by Android. */
sealed class SettingRead {
    data class Value(val v: Int) : SettingRead()
    object Missing : SettingRead()
    /** Android 12+ refuses vendor-private settings to apps targeting API 31 or later. */
    object Blocked : SettingRead()
}

data class SystemPenInfo(
    val stylusConnected: Boolean = false,
    val stylusNames: List<String> = emptyList(),
    val systemHaptics: Boolean = true,
    val xiaomiDoubleTap: SettingRead = SettingRead.Missing,
    val xiaomiSqueeze: SettingRead = SettingRead.Missing,
    val xiaomiHover: SettingRead = SettingRead.Missing,
    val animationsScale: Float = 1f
) {
    /** HyperOS codes: 1 pen/eraser, 2 previous tool, 3 quick menu, 4 undo. */
    fun doubleTapAction(): PenAction? = (xiaomiDoubleTap as? SettingRead.Value)?.v?.let { hyperOsAction(it) }
    fun squeezeAction(): PenAction? = (xiaomiSqueeze as? SettingRead.Value)?.v?.let { hyperOsAction(it) }

    private fun hyperOsAction(v: Int) = when (v) {
        0 -> PenAction.NONE
        1 -> PenAction.TOGGLE_ERASER
        2 -> PenAction.PREVIOUS_TOOL
        3 -> PenAction.LASSO
        4 -> PenAction.UNDO
        else -> null
    }

    val anyBlocked get() = listOf(xiaomiDoubleTap, xiaomiSqueeze, xiaomiHover).any { it is SettingRead.Blocked }
}

/** Reads stylus-related system settings and watches them for changes. */
object SystemPen {
    private const val KEY_DOUBLE = "stylus_double_click_status"
    private const val KEY_SQUEEZE = "stylus_pinch_status"
    private const val KEY_HOVER = "stylus_hover_enable"

    private fun readSystemInt(ctx: Context, key: String): SettingRead = try {
        SettingRead.Value(Settings.System.getInt(ctx.contentResolver, key))
    } catch (e: Settings.SettingNotFoundException) {
        SettingRead.Missing
    } catch (e: SecurityException) {
        SettingRead.Blocked
    } catch (e: Exception) {
        SettingRead.Missing
    }

    fun stylusDevices(): List<String> = InputDevice.getDeviceIds().toList().mapNotNull { id ->
        val d = InputDevice.getDevice(id) ?: return@mapNotNull null
        if (d.supportsSource(InputDevice.SOURCE_STYLUS) || d.supportsSource(InputDevice.SOURCE_BLUETOOTH_STYLUS)) d.name else null
    }

    fun read(ctx: Context): SystemPenInfo {
        val cr = ctx.contentResolver
        val haptics = runCatching { Settings.System.getInt(cr, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0 }.getOrDefault(true)
        val anim = runCatching { Settings.Global.getFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
        val pens = stylusDevices()
        return SystemPenInfo(
            stylusConnected = pens.isNotEmpty(),
            stylusNames = pens,
            systemHaptics = haptics,
            xiaomiDoubleTap = readSystemInt(ctx, KEY_DOUBLE),
            xiaomiSqueeze = readSystemInt(ctx, KEY_SQUEEZE),
            xiaomiHover = readSystemInt(ctx, KEY_HOVER),
            animationsScale = anim
        )
    }

    fun observe(ctx: Context): Flow<SystemPenInfo> = callbackFlow {
        val app = ctx.applicationContext
        val handler = Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(handler) { override fun onChange(selfChange: Boolean) { trySend(read(app)) } }
        val uris = listOf(
            Settings.System.getUriFor(Settings.System.HAPTIC_FEEDBACK_ENABLED),
            Settings.System.getUriFor(KEY_DOUBLE), Settings.System.getUriFor(KEY_SQUEEZE), Settings.System.getUriFor(KEY_HOVER)
        )
        for (u in uris) runCatching { app.contentResolver.registerContentObserver(u, false, observer) }
        val im = app.getSystemService(Context.INPUT_SERVICE) as InputManager
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) { trySend(read(app)) }
            override fun onInputDeviceRemoved(id: Int) { trySend(read(app)) }
            override fun onInputDeviceChanged(id: Int) { trySend(read(app)) }
        }
        im.registerInputDeviceListener(listener, handler)
        trySend(read(app))
        awaitClose {
            runCatching { app.contentResolver.unregisterContentObserver(observer) }
            im.unregisterInputDeviceListener(listener)
        }
    }.distinctUntilChanged()
}

/** A pen key event seen by the app, kept for the Pen Lab diagnostics screen. */
data class PenKeyLog(val keyCode: Int, val name: String, val source: String, val down: Boolean, val time: Long)

/**
 * Receives key events from [com.lungan.noteapp.MainActivity.dispatchKeyEvent], so pen
 * buttons and pen gestures work whatever view has focus (the v1 bug: keys only reached
 * the canvas when it happened to be focused).
 */
object PenKeys {
    /** Key codes that pens send: Xiaomi Focus Pen gestures and Android's stylus buttons. */
    const val XIAOMI_SQUEEZE = 194
    const val XIAOMI_DOUBLE_TAP = 195
    const val XIAOMI_BRUSH_DOWN = 196
    const val XIAOMI_BRUSH_UP = 197
    const val STYLUS_PRIMARY = 211
    const val STYLUS_SECONDARY = 212
    const val STYLUS_TERTIARY = 213
    const val STYLUS_TAIL = 214

    private val known = setOf(XIAOMI_SQUEEZE, XIAOMI_DOUBLE_TAP, XIAOMI_BRUSH_DOWN, XIAOMI_BRUSH_UP, STYLUS_PRIMARY, STYLUS_SECONDARY, STYLUS_TERTIARY, STYLUS_TAIL)

    private val _events = MutableSharedFlow<KeyEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<KeyEvent> = _events.asSharedFlow()

    private val _log = MutableStateFlow<List<PenKeyLog>>(emptyList())
    val log: StateFlow<List<PenKeyLog>> = _log.asStateFlow()

    /** Key codes the user taught in Pen Lab, mapped to actions. */
    @Volatile var learned: Map<Int, PenAction> = emptyMap()

    /** While true (Pen Lab "learn" mode) every key is captured, not only pen keys. */
    @Volatile var learning = false

    @Volatile var editorActive = false

    fun isPenKey(e: KeyEvent): Boolean {
        val fromStylus = e.isFromSource(InputDevice.SOURCE_STYLUS) || e.isFromSource(InputDevice.SOURCE_BLUETOOTH_STYLUS)
        return e.keyCode in known || e.keyCode in learned || (fromStylus && e.keyCode != KeyEvent.KEYCODE_BACK)
    }

    /** Called for every key event; returns true when the event was consumed. */
    fun dispatch(e: KeyEvent): Boolean {
        val pen = isPenKey(e)
        if (pen || learning) {
            val src = buildList {
                if (e.isFromSource(InputDevice.SOURCE_STYLUS)) add("stylus")
                if (e.isFromSource(InputDevice.SOURCE_BLUETOOTH_STYLUS)) add("bluetooth stylus")
                if (e.isFromSource(InputDevice.SOURCE_KEYBOARD)) add("keyboard")
            }.joinToString().ifEmpty { "0x" + e.source.toString(16) }
            _log.value = (listOf(PenKeyLog(e.keyCode, KeyEvent.keyCodeToString(e.keyCode), src, e.action == KeyEvent.ACTION_DOWN, e.eventTime)) + _log.value).take(40)
        }
        if (learning) { _events.tryEmit(e); return e.keyCode != KeyEvent.KEYCODE_BACK }
        if (pen && editorActive) { _events.tryEmit(e); return true }
        return false
    }
}

enum class HapticKind { TICK, CONFIRM, REJECT, SNAP, ERASE, TOGGLE_ON, TOGGLE_OFF, LONG }

/** Haptic feedback that follows the system "touch feedback" setting and the app's own switch. */
object Haptics {
    @Volatile var enabled = true

    fun perform(view: View?, kind: HapticKind) {
        if (!enabled || view == null) return
        val c = when (kind) {
            HapticKind.TICK -> HapticFeedbackConstants.CLOCK_TICK
            HapticKind.CONFIRM -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
            HapticKind.REJECT -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            HapticKind.SNAP -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.CONTEXT_CLICK
            HapticKind.ERASE -> HapticFeedbackConstants.CONTEXT_CLICK
            HapticKind.TOGGLE_ON -> if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.CLOCK_TICK
            HapticKind.TOGGLE_OFF -> if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CLOCK_TICK
            HapticKind.LONG -> HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(c)
    }
}
