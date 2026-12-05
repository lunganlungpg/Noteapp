package com.lungan.noteapp.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lungan.noteapp.ui.editor.EditorScreen
import com.lungan.noteapp.ui.lab.MathLabScreen
import com.lungan.noteapp.ui.library.LibraryScreen
import com.lungan.noteapp.ui.library.NotebookScreen
import com.lungan.noteapp.ui.settings.CalibrationScreen
import com.lungan.noteapp.ui.settings.PenLabScreen
import com.lungan.noteapp.ui.settings.SettingsScreen

@Composable
fun AppNavigation() {
    val nav = rememberNavController()
    fun lab(src: String) = nav.navigate("lab?src=" + Uri.encode(src))
    NavHost(nav, startDestination = "library") {
        composable("library") {
            LibraryScreen(
                onOpenNote = { nav.navigate("editor/$it") },
                onOpenNotebook = { nav.navigate("notebook/$it") },
                onLab = { lab("") },
                onCalibrate = { nav.navigate("calibrate") },
                onSettings = { nav.navigate("settings") }
            )
        }
        composable("notebook/{id}", listOf(navArgument("id") { type = NavType.LongType })) { e ->
            NotebookScreen(e.arguments!!.getLong("id"), onBack = { nav.popBackStack() }, onOpenNote = { nav.navigate("editor/$it") })
        }
        composable("editor/{id}", listOf(navArgument("id") { type = NavType.LongType })) { e ->
            EditorScreen(e.arguments!!.getLong("id"), onBack = { nav.popBackStack() }, onOpenLab = { lab(it) })
        }
        composable("lab?src={src}", listOf(navArgument("src") { type = NavType.StringType; defaultValue = "" })) { e ->
            MathLabScreen(e.arguments?.getString("src") ?: "", onBack = { nav.popBackStack() })
        }
        composable("calibrate") { CalibrationScreen(onBack = { nav.popBackStack() }) }
        composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }, onPenLab = { nav.navigate("penlab") }, onCalibrate = { nav.navigate("calibrate") }) }
        composable("penlab") { PenLabScreen(onBack = { nav.popBackStack() }) }
    }
}
