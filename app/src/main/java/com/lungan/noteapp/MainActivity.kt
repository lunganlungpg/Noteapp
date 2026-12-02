package com.lungan.noteapp

import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.lungan.noteapp.ui.navigation.NoteAppNavigation
import com.lungan.noteapp.ui.theme.NoteappTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Request the highest available refresh rate so 144Hz tablets
        // (e.g. Xiaomi Pad 8) render ink smoothly.
        requestHighRefreshRate()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            NoteappTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    NoteAppNavigation()
                }
            }
        }
    }

    /**
     * Pick the highest-refresh-rate display mode available.
     * Safe on API < 23 (no Display.getSupportedModes).
     */
    private fun requestHighRefreshRate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val display: Display = display ?: return
        val modes = display.supportedModes
        if (modes.isEmpty()) return
        // Prefer the mode with the highest refresh rate at the current resolution.
        val current = display.mode
        val best = modes
            .filter { it.physicalWidth == current.physicalWidth &&
                      it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate }
            ?: modes.maxByOrNull { it.refreshRate }
            ?: return
        val params = window.attributes
        params.preferredDisplayModeId = best.modeId
        window.attributes = params
    }
}
