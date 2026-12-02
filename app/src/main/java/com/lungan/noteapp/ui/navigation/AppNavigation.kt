package com.lungan.noteapp.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lungan.noteapp.ui.screens.GraphScreen
import com.lungan.noteapp.ui.screens.MatrixSolverScreen
import com.lungan.noteapp.ui.screens.NoteEditorScreen
import com.lungan.noteapp.ui.screens.NotebookListScreen
import com.lungan.noteapp.ui.screens.NotesListScreen
import com.lungan.noteapp.ui.screens.SettingsScreen
import com.lungan.noteapp.ui.state.NoteEditorViewModel
import com.lungan.noteapp.ui.state.NotebookListViewModel
import java.net.URLEncoder

object Routes {
    const val NOTEBOOKS = "notebooks"
    const val NOTES = "notes/{notebookId}"
    const val EDITOR = "editor/{notebookId}/{noteId}"
    const val GRAPH = "graph/{expr}"
    const val SETTINGS = "settings"
    const val MATRIX_SOLVER = "matrix-solver"

    fun notes(nbId: Long) = "notes/$nbId"
    fun editor(nbId: Long, noteId: Long = 0L) = "editor/$nbId/$noteId"
    fun graph(expr: String) =
        "graph/${URLEncoder.encode(expr, "UTF-8")}"
}

@Composable
fun NoteAppNavigation(
    nav: NavHostController = rememberNavController()
) {
    val context = LocalContext.current
    val notebookVm: NotebookListViewModel = viewModel(
        factory = remember { NotebookListViewModel.Factory(context) }
    )
    val editorVm: NoteEditorViewModel = viewModel(
        factory = remember { NoteEditorViewModel.Factory(context) }
    )

    NavHost(navController = nav, startDestination = Routes.NOTEBOOKS) {
        composable(Routes.NOTEBOOKS) {
            NotebookListScreen(
                vm = notebookVm,
                onOpenNotebook = { nb -> nav.navigate(Routes.notes(nb.id)) },
                onCreateNotebook = { name, paperStyle ->
                    notebookVm.createNotebook(name, paperStyle)
                },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                onOpenMatrixSolver = { nav.navigate(Routes.MATRIX_SOLVER) }
            )
        }
        composable(
            Routes.NOTES,
            arguments = listOf(navArgument("notebookId") { type = NavType.LongType })
        ) { backStack ->
            val nbId = backStack.arguments?.getLong("notebookId") ?: 0L
            NotesListScreen(
                notebookId = nbId,
                onOpenNote = { n -> nav.navigate(Routes.editor(nbId, n.id)) },
                onNewNote = { nav.navigate(Routes.editor(nbId, 0L)) },
                onBack = { nav.popBackStack() }
            )
        }
        composable(
            Routes.EDITOR,
            arguments = listOf(
                navArgument("notebookId") { type = NavType.LongType },
                navArgument("noteId") { type = NavType.LongType }
            )
        ) { backStack ->
            val nbId = backStack.arguments?.getLong("notebookId") ?: 0L
            val noteId = backStack.arguments?.getLong("noteId") ?: 0L
            NoteEditorScreen(
                vm = editorVm,
                notebookId = nbId,
                noteId = noteId,
                onBack = { nav.popBackStack() },
                onGraph = { expr -> nav.navigate(Routes.graph(expr)) },
                onPersist = { editorVm.persist() }
            )
        }
        composable(
            Routes.GRAPH,
            arguments = listOf(navArgument("expr") { type = NavType.StringType })
        ) { backStack ->
            val expr = backStack.arguments?.getString("expr") ?: "x"
            GraphScreen(
                expression = expr,
                onBack = { nav.popBackStack() }
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.MATRIX_SOLVER) {
            MatrixSolverScreen(onBack = { nav.popBackStack() })
        }
    }
}
