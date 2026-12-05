package com.lungan.noteapp.ui.fonts

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lungan.noteapp.NoteApp
import com.lungan.noteapp.math.MNode
import com.lungan.noteapp.typeset.FontCatalog
import com.lungan.noteapp.typeset.FontInfo
import com.lungan.noteapp.ui.math.MathText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What each font card shows: the user's own words, or their maths. */
sealed class FontSample {
    data class Words(val text: String) : FontSample()
    data class Maths(val lines: List<MNode>) : FontSample()
}

/** The font as a Compose family (works for bundled and user fonts alike). */
@Composable
fun rememberFontFamily(key: String): FontFamily {
    val painter = NoteApp.instance.painter
    return remember(key) { FontFamily(painter.typeface(key)) }
}

/**
 * Every handwriting font as a card previewing [sample], plus "Add my font" to import a .ttf / .otf.
 * With [mathOnly], fonts not marked as good for maths are hidden.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FontGallery(selected: String, sample: FontSample, mathOnly: Boolean = false, onPick: (String) -> Unit) {
    val user by FontCatalog.user.collectAsStateWithLifecycle()
    val fonts = (FontCatalog.bundled + user).filter { !mathOnly || it.mathFriendly || it.key == selected }
    var pending by remember { mutableStateOf<Uri?>(null) }
    var removing by remember { mutableStateOf<FontInfo?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) pending = uri }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (f in fonts) FontCard(f, f.key == selected, sample, onClick = { onPick(f.key) }, onRemove = if (f.isUser) ({ removing = f }) else null)
        OutlinedCard(onClick = { picker.launch(arrayOf("font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/vnd.ms-opentype", "application/octet-stream")) },
            shape = RoundedCornerShape(16.dp), modifier = Modifier.width(250.dp).heightIn(min = 110.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Add, null)
                Text("Add my font", style = MaterialTheme.typography.titleMedium)
                Text("Any .ttf or .otf: your own handwriting font or a calligraphy font you downloaded", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    pending?.let { uri -> AddFontDialog(uri, onDone = { key -> pending = null; key?.let(onPick) }) }
    removing?.let { f ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remove ${f.name}?") },
            text = { Text("Writing that uses it will switch to Caveat.") },
            confirmButton = { TextButton(onClick = { NoteApp.instance.fonts.remove(f.key); if (f.key == selected) onPick(FontCatalog.bundled[0].key); removing = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } })
    }
}

@Composable
private fun FontCard(f: FontInfo, chosen: Boolean, sample: FontSample, onClick: () -> Unit, onRemove: (() -> Unit)?) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp),
        color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp).width(250.dp)) {
            when (sample) {
                is FontSample.Maths -> MathText(sample.lines, sizeSp = 24f, font = f.key)
                is FontSample.Words -> Text(sample.text, fontFamily = rememberFontFamily(f.key), fontSize = 26.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.name, style = MaterialTheme.typography.titleMedium)
                    Text(f.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove font") }
            }
        }
    }
}

@Composable
private fun AddFontDialog(uri: Uri, onDone: (String?) -> Unit) {
    val app = NoteApp.instance
    var name by remember(uri) { mutableStateOf(app.fonts.suggestedName(uri)) }
    var math by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onDone(null) }, title = { Text("Add font") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Use for maths too", style = MaterialTheme.typography.titleMedium)
                        Text("Turn on if its digits and symbols are clear", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(math, { math = it })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) { app.fonts.add(uri, name, math) }
                    busy = false
                    r.onSuccess { onDone(it) }.onFailure { error = it.message ?: "Couldn't add this font" }
                }
            }) { Text(if (busy) "Adding…" else "Add") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { onDone(null) }) { Text("Cancel") } })
}
