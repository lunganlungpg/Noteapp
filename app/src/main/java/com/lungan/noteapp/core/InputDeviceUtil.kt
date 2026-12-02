package com.lungan.noteapp.core

import android.content.Context
import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.File

/**
 * Helpers for inspecting the system's input devices so the app can adapt to
 * what hardware is actually present (stylus, pressure axis, tilt axis, eraser
 * tool, hover support, Xiaomi Smart Pen generation & vendor touch features).
 */
object InputDeviceUtil {

    data class PenCapabilities(
        val hasStylus: Boolean,
        val hasPressure: Boolean,
        val hasTilt: Boolean,
        val hasOrientation: Boolean,
        val hasSideButton: Boolean,
        val hasHover: Boolean,
        val deviceName: String?,
        val xiaomiStylusGen: Int = 0,
        val supportsStylusGesture: Boolean = false,
        val supportsStylusBoost: Boolean = false,
        val hasPencilEngine: Boolean = false
    )

    /** Inspect every input device and aggregate stylus capabilities. */
    fun capabilities(context: Context? = null): PenCapabilities {
        var stylus = false
        var pressure = false
        var tilt = false
        var orient = false
        var sideButton = false
        var hover = false
        var name: String? = null
        var xiaomiGen = 0

        val xiaomiMethod = runCatching {
            InputDevice::class.java.getMethod("isXiaomiStylus")
        }.getOrNull()

        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            val devGen = if (xiaomiMethod != null) {
                runCatching { (xiaomiMethod.invoke(dev) as? Int) ?: 0 }.getOrDefault(0)
            } else 0
            if (devGen in 1..4) {
                xiaomiGen = maxOf(xiaomiGen, devGen)
            }

            val sources = dev.sources
            val isStylusSource = (sources and InputDevice.SOURCE_STYLUS) != 0
            if (!isStylusSource && (sources and InputDevice.SOURCE_TOUCHSCREEN) == 0 && devGen == 0) {
                continue
            }
            if (isStylusSource || devGen in 1..4) {
                stylus = true
                if (name == null || devGen in 1..4) {
                    name = dev.name
                }
                if (dev.getMotionRange(MotionEvent.AXIS_PRESSURE) != null) pressure = true
                if (Build.VERSION.SDK_INT >= 21 &&
                    dev.getMotionRange(MotionEvent.AXIS_TILT) != null) tilt = true
                if (Build.VERSION.SDK_INT >= 21 &&
                    dev.getMotionRange(MotionEvent.AXIS_ORIENTATION) != null) orient = true
                if (Build.VERSION.SDK_INT >= 21 &&
                    dev.getMotionRange(MotionEvent.AXIS_DISTANCE) != null) hover = true

                val hasButtonKeys = runCatching {
                    dev.hasKeys(
                        KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY,
                        SystemStylusBridge.KEYCODE_XIAOMI_STYLUS_DOUBLE_CLICK,
                        SystemStylusBridge.KEYCODE_XIAOMI_STYLUS_PINCH
                    ).any { it }
                }.getOrDefault(false)
                // BUTTON_STYLUS_PRIMARY support is implicit on SOURCE_STYLUS devices
                sideButton = sideButton || isStylusSource || hasButtonKeys || devGen in 1..4
            }
        }

        if (xiaomiGen == 0 && context != null) {
            xiaomiGen = SystemStylusBridge.queryXiaomiStylusGeneration(context)
            if (xiaomiGen in 1..4) stylus = true
        }

        val supportsGesture = SystemStylusBridge.supportsStylusGesture()
        val supportsBoost = SystemStylusBridge.supportsTouchBoostMode()
        val hasPencilJar = runCatching {
            File("/system_ext/framework/xiaomi-pencilengine-pad.jar").exists()
        }.getOrDefault(false)

        return PenCapabilities(
            hasStylus = stylus,
            hasPressure = pressure,
            hasTilt = tilt,
            hasOrientation = orient,
            hasSideButton = sideButton,
            hasHover = hover,
            deviceName = name,
            xiaomiStylusGen = xiaomiGen,
            supportsStylusGesture = supportsGesture,
            supportsStylusBoost = supportsBoost,
            hasPencilEngine = hasPencilJar
        )
    }
}
