package com.lungan.noteapp

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lungan.noteapp.pen.PenKeys
import com.lungan.noteapp.ui.AppNavigation
import com.lungan.noteapp.ui.theme.NoteappTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        requestHighRefreshRate()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { NoteappTheme { AppNavigation() } }
    }

    /**
     * Pen buttons and pen gestures (double tap, squeeze) arrive as key events. Catching them
     * here means they work whichever view has focus.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        PenKeys.dispatch(event) || super.dispatchKeyEvent(event)

    /** 144 Hz on the Xiaomi Pad 8: pick the fastest mode at the current resolution. */
    private fun requestHighRefreshRate() {
        val d = display ?: return
        val cur = d.mode
        val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.also { it.preferredDisplayModeId = best.modeId }
    }
}
