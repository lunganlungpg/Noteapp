package com.lungan.noteapp

import android.os.Bundle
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
}
