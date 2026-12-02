package com.lungan.noteapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lungan.noteapp.data.NotebookEntity
import com.lungan.noteapp.ui.state.NotebookListViewModel
import com.lungan.noteapp.ui.theme.AccentOrange
import com.lungan.noteapp.ui.theme.HandwrittenTitle
import com.lungan.noteapp.ui.theme.Paper

private data class PaperChoice(val key: String, val label: String)
private val PAPER_CHOICES = listOf(
    PaperChoice("RULED", "Ruled"),
    PaperChoice("GRID", "Grid"),
    PaperChoice("DOTTED", "Dotted"),
    PaperChoice("BLANK", "Blank")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotebookListScreen(
    vm: NotebookListViewModel,
    onOpenNotebook: (NotebookEntity) -> Unit,
    onCreateNotebook: (String, String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMatrixSolver: () -> Unit
) {
    val notebooks by vm.notebooks.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var paperStyle by remember { mutableStateOf("RULED") }

    Scaffold(
        containerColor = Paper,
        topBar = {
            TopAppBar(
                title = { Text("Notebooks", style = HandwrittenTitle) },
                actions = {
                    IconButton(onClick = onOpenMatrixSolver) {
                        Icon(Icons.Filled.Calculate, contentDescription = "Matrix Solver")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Pen settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreate = true; newName = ""; paperStyle = "RULED" },
                icon = { Icon(Icons.Filled.Add, contentDescription = "New notebook") },
                text = { Text("New notebook") },
                containerColor = AccentOrange,
                contentColor = Color.White
            )
        }
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(notebooks, key = { it.id }) { nb ->
                NotebookCard(
                    notebook = nb,
                    onClick = { onOpenNotebook(nb) },
                    onDelete = { vm.deleteNotebook(nb) }
                )
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("New notebook") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Name") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Paper style",
                        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
                        style = HandwrittenTitle.copy(fontWeight = FontWeight.Medium)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PAPER_CHOICES.forEach { choice ->
                            FilterChip(
                                selected = paperStyle == choice.key,
                                onClick = { paperStyle = choice.key },
                                label = { Text(choice.label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank())
                        onCreateNotebook(newName.trim(), paperStyle)
                    showCreate = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun NotebookCard(
    notebook: NotebookEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val color = runCatching { Color(android.graphics.Color.parseColor(notebook.colorHex)) }
        .getOrDefault(AccentOrange)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.2f)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Paper),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .width(8.dp)
                    .height(80.dp)
                    .background(color, RoundedCornerShape(4.dp))
            )
            Column(modifier = Modifier.align(Alignment.Center).padding(start = 16.dp)) {
                Text(
                    notebook.name,
                    style = HandwrittenTitle,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    notebook.paperStyle.lowercase(),
                    style = HandwrittenTitle.copy(fontSize = 16.sp),
                    color = color
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete notebook")
            }
        }
    }
}
