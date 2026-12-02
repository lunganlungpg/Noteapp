package com.lungan.noteapp.core

import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent

/**
 * Helpers for inspecting the system's input devices so the app can adapt to
 * what hardware is actually present (stylus, pressure axis, tilt axis, eraser
 * tool, hover support).
 */
object InputDeviceUtil {

    data class PenCapabilities(
        val hasStylus: Boolean,
        val hasPressure: Boolean,
        val hasTilt: Boolean,
        val hasOrientation: Boolean,
        val hasSideButton: Boolean,
        val hasHover: Boolean,
        val deviceName: String?
    )

    /** Inspect every input device and aggregate stylus capabilities. */
    fun capabilities(): PenCapabilities {
        var stylus = false
        var pressure = false
        var tilt = false
        var orient = false
        var sideButton = false
        var hover = false
        var name: String? = null
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            val sources = dev.sources
            if (sources and InputDevice.SOURCE_STYLUS == 0 &&
                sources and InputDevice.SOURCE_TOUCHSCREEN == 0) continue
            if (sources and InputDevice.SOURCE_STYLUS != 0) {
                stylus = true
                name = dev.name
                if (dev.getMotionRange(MotionEvent.AXIS_PRESSURE) != null) pressure = true
                if (Build.VERSION.SDK_INT >= 21 &&
                    dev.getMotionRange(MotionEvent.AXIS_TILT) != null) tilt = true
                if (Build.VERSION.SDK_INT >= 21 &&
                    dev.getMotionRange(MotionEvent.AXIS_ORIENTATION) != null) orient = true
                if (Build.VERSION.SDK_INT >= 21 &&
                    dev.getMotionRange(MotionEvent.AXIS_DISTANCE) != null) hover = true
                // BUTTON_STYLUS_PRIMARY support is implicit if SOURCE_STYLUS
                sideButton = true
            }
        }
        return PenCapabilities(
            hasStylus = stylus,
            hasPressure = pressure,
            hasTilt = tilt,
            hasOrientation = orient,
            hasSideButton = sideButton,
            hasHover = hover,
            deviceName = name
        )
    }
}
