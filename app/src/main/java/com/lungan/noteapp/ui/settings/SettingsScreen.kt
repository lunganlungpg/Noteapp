package com.lungan.noteapp.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lungan.noteapp.BuildConfig
import com.lungan.noteapp.NoteApp
import com.lungan.noteapp.ink.PenAction
import com.lungan.noteapp.pen.AppSettings
import com.lungan.noteapp.pen.PenKeys
import com.lungan.noteapp.pen.SettingRead
import com.lungan.noteapp.pen.SystemPen
import com.lungan.noteapp.pen.SystemPenInfo
import com.lungan.noteapp.ai.GeminiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.lungan.noteapp.ui.fonts.FontGallery
import com.lungan.noteapp.ui.fonts.FontSample
import com.lungan.noteapp.ui.math.MathText
import com.lungan.noteapp.math.TextParser
import kotlinx.coroutines.launch

/** The editor's gear button: Gemini key and model in a dialog, without leaving the note. */
@Composable
fun GeminiSettingsDialog(onDismiss: () -> Unit) {
    val (s, update) = rememberSettings()
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Live maths settings") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) { GeminiSettings(s.geminiModel) { m -> update { it.copy(geminiModel = m) } } } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}

@Composable
internal fun rememberSettings(): Pair<AppSettings, ((AppSettings) -> AppSettings) -> Unit> {
    val repo = NoteApp.instance.settings
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    return s to { f -> scope.launch { repo.update(f, s) } }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun SwitchRow(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            sub?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(value, onChange)
    }
}

@Composable
private fun SliderRow(title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: String, onChange: (Float) -> Unit) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row { Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f)); Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Slider(value, onChange, valueRange = range)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionRow(title: String, value: PenAction, options: List<PenAction> = PenAction.entries.toList(), onChange: (PenAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        ExposedDropdownMenuBox(open, { open = it }) {
            OutlinedTextField(value.label, {}, readOnly = true, modifier = Modifier.menuAnchor().width(260.dp), singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
            ExposedDropdownMenu(open, { open = false }) {
                for (o in options) DropdownMenuItem({ Text(o.label) }, { onChange(o); open = false })
            }
        }
    }
}

private fun describe(r: SettingRead) = when (r) {
    is SettingRead.Value -> "set to ${r.v}"
    SettingRead.Missing -> "not present on this device"
    SettingRead.Blocked -> "blocked by Android for third-party apps"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onPenLab: () -> Unit) {
    val ctx = LocalContext.current
    val (s, update) = rememberSettings()
    val sys by remember { SystemPen.observe(ctx) }.collectAsStateWithLifecycle(SystemPenInfo())
    val scope = rememberCoroutineScope()
    Scaffold(topBar = {
        TopAppBar(title = { Text("Settings", style = MaterialTheme.typography.headlineMedium) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Section("Gemini") { GeminiSettings(s.geminiModel) { m -> update { it.copy(geminiModel = m) } } }
            Section("Your pen") {
                Text(if (sys.stylusConnected) "Connected: ${sys.stylusNames.joinToString()}" else "No pen detected yet. Write on the screen with it once, or pair it in system Bluetooth settings.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                SwitchRow("Palm rejection: only the pen writes", "Fingers scroll and zoom; two-finger tap undoes", s.stylusOnly) { v -> update { it.copy(stylusOnly = v) } }
                SliderRow("Pressure response", s.pressureGamma, 0.35f..1.6f, if (s.pressureGamma < 0.8f) "soft" else if (s.pressureGamma > 1.15f) "firm" else "natural") { v -> update { it.copy(pressureGamma = v) } }
                SliderRow("Thinnest line at light pressure", s.minWidthFactor, 0.1f..1f, "${(s.minWidthFactor * 100).toInt()}%") { v -> update { it.copy(minWidthFactor = v) } }
                SliderRow("Smoothing", s.smoothing, 0f..1f, "${(s.smoothing * 100).toInt()}%") { v -> update { it.copy(smoothing = v) } }
                SwitchRow("Tilt shading", "Tilting the pen widens the line, like a pencil", s.tiltShading) { v -> update { it.copy(tiltShading = v) } }
                SwitchRow("Predict ink", "Draws slightly ahead of the pen tip to hide lag", s.predictInk) { v -> update { it.copy(predictInk = v) } }
                SwitchRow("Hover cursor", "Show where the pen will land", s.hoverCursor) { v -> update { it.copy(hoverCursor = v) } }
                SwitchRow("Haptic feedback", if (sys.systemHaptics) "Follows the system touch-feedback setting" else "System touch feedback is off, so there will be no vibration", s.haptics) { v -> update { it.copy(haptics = v) } }
                SliderRow("Eraser size", s.eraserRadius, 8f..60f, "${s.eraserRadius.toInt()}") { v -> update { it.copy(eraserRadius = v) } }
            }
            Section("Pen buttons and gestures") {
                SwitchRow("Follow system pen settings", "Use the double-tap and squeeze actions chosen in HyperOS settings when Android lets the app read them", s.followSystem) { v -> update { it.copy(followSystem = v) } }
                Text("System double tap: ${describe(sys.xiaomiDoubleTap)}.  Squeeze: ${describe(sys.xiaomiSqueeze)}.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (sys.anyBlocked) Text("Android blocks apps from reading these private Xiaomi settings, so the choices below are used instead. Set them to match your system settings.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                ActionRow("Double tap", s.doubleTapAction) { v -> update { it.copy(doubleTapAction = v) } }
                ActionRow("Squeeze", s.squeezeAction) { v -> update { it.copy(squeezeAction = v) } }
                ActionRow("Side button", s.sideButtonAction) { v -> update { it.copy(sideButtonAction = v) } }
                SwitchRow("Eraser end erases", "Flip the pen to erase, on pens that have an eraser end", s.eraserEndErases) { v -> update { it.copy(eraserEndErases = v) } }
                ActionRow("Two-finger tap", s.twoFingerTap) { v -> update { it.copy(twoFingerTap = v) } }
                ActionRow("Three-finger tap", s.threeFingerTap) { v -> update { it.copy(threeFingerTap = v) } }
                if (s.learnedKeys.isNotEmpty()) Text("Learned: " + s.learnedKeys.entries.joinToString { "key ${it.key} → ${it.value.label}" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(onClick = onPenLab) { Text("Open Pen Lab: test and teach pen buttons") }
            }
            Section("Smart ink") {
                SwitchRow("Live maths", "Write 12 × 7 = and Gemini writes the answer; tap it to keep it", s.liveMath) { v -> update { it.copy(liveMath = v) } }
                SliderRow("Pause before live maths", s.liveMathDelayMs.toFloat(), 400f..2500f, "${s.liveMathDelayMs} ms") { v -> update { it.copy(liveMathDelayMs = v.toInt()) } }
                SwitchRow("Scribble to erase", "Scrub back and forth over ink to delete it", s.scribbleErase) { v -> update { it.copy(scribbleErase = v) } }
                SwitchRow("Hold to snap shapes", "Draw a line, circle, triangle or box and keep the pen still", s.holdToShape) { v -> update { it.copy(holdToShape = v) } }
            }
            Section("Handwriting fonts") {
                Text("Maths is rewritten in", style = MaterialTheme.typography.titleMedium)
                Text("Add your own .ttf / .otf fonts with the last card; turn on \"Use for maths\" to see them here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FontPicker(s.mathFont, mathOnly = true) { v -> update { it.copy(mathFont = v) } }
                Text("Text is rewritten in", style = MaterialTheme.typography.titleMedium)
                FontPicker(s.textFont, mathOnly = false) { v -> update { it.copy(textFont = v) } }
            }
            Text("Noteapp ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** API key (kept encrypted on this device), model choice and a connection test. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeminiSettings(model: String, onModel: (String) -> Unit) {
    val app = NoteApp.instance
    val saved by app.keys.key.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun test() = scope.launch {
        busy = true; status = "Checking…"
        val list = withContext(Dispatchers.IO) { runCatching { app.gemini.listModels() }.getOrDefault(emptyList()) }
        models = list
        val r = withContext(Dispatchers.IO) { runCatching { app.gemini.selfTest() } }
        busy = false
        status = r.getOrElse { "Not working: " + (it.message ?: "could not reach Gemini") }
    }
    Text("All reading of your handwriting and all solving is done by Google Gemini. Get a free key at aistudio.google.com → Get API key. " +
        "The key is stored encrypted on this tablet only. Images of the ink you ask about are sent to Google.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (saved.isNullOrBlank()) {
        OutlinedTextField(draft, { draft = it }, label = { Text("Gemini API key") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show") } })
        Button(enabled = draft.isNotBlank(), onClick = { app.keys.save(draft); draft = ""; test() }) { Text("Save key") }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Key saved  ••••" + saved!!.takeLast(4), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            OutlinedButton(enabled = !busy, onClick = { test() }) { Text("Test") }
            TextButton(onClick = { app.keys.save(null); status = null; models = emptyList() }) { Text("Remove") }
        }
    }
    status?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
    Text("Model", style = MaterialTheme.typography.titleMedium)
    val choices = listOf(
        GeminiClient.DEFAULT_MODEL to "Fast (default) · quickest answers, light on the free quota",
        GeminiClient.ACCURATE_MODEL to "Accurate · better for calculus and matrices; slower and may need a paid key"
    )
    for ((id, label) in choices) Row(Modifier.fillMaxWidth().clickable { onModel(id) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(model == id, { onModel(id) })
        Column { Text(id, style = MaterialTheme.typography.titleSmall); Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    val others = models.filter { m -> choices.none { it.first == m } }
    val custom = choices.none { it.first == model }
    if (others.isNotEmpty() || custom) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(custom, { open = true })
        Text("Other", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 12.dp))
        ExposedDropdownMenuBox(open, { open = it }) {
            OutlinedTextField(if (custom) model else "", {}, readOnly = true, placeholder = { Text("Press Test to list models") },
                modifier = Modifier.menuAnchor().width(280.dp), singleLine = true, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
            ExposedDropdownMenu(open, { open = false }) {
                for (m in others) DropdownMenuItem({ Text(m) }, { onModel(m); open = false })
            }
        }
    }
    Text("Live maths uses this model. Tapping a \"?\" retries with the Accurate model and the whole page as context.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun FontPicker(selected: String, mathOnly: Boolean, onPick: (String) -> Unit) {
    val sample = remember(mathOnly) {
        if (mathOnly) FontSample.Maths(TextParser.parse("x = \\frac{-b \\pm \\sqrt{b^2-4ac}}{2a}")) else FontSample.Words("The quick brown fox")
    }
    FontGallery(selected, sample, mathOnly, onPick)
}

// ---- Pen Lab ---------------------------------------------------------------------------------

/** Shows exactly what the pen sends, so any button or gesture can be mapped. */
@SuppressLint("ViewConstructor")
private class PenProbeView(ctx: Context, val onInfo: (String) -> Unit) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; color = 0xFF1D2B44.toInt() }
    private val dots = ArrayList<FloatArray>()
    private fun tool(t: Int) = when (t) { MotionEvent.TOOL_TYPE_STYLUS -> "pen"; MotionEvent.TOOL_TYPE_ERASER -> "eraser end"; MotionEvent.TOOL_TYPE_FINGER -> "finger"; MotionEvent.TOOL_TYPE_MOUSE -> "mouse"; else -> "other ($t)" }
    private fun report(e: MotionEvent, what: String) {
        val b = buildList {
            if (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) add("side button")
            if (e.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY != 0) add("second button")
        }.joinToString().ifEmpty { "none" }
        onInfo("$what · ${tool(e.getToolType(0))} · pressure ${"%.2f".format(e.pressure)} · tilt ${"%.0f".format(Math.toDegrees(e.getAxisValue(MotionEvent.AXIS_TILT).toDouble()))}° · buttons: $b")
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        requestUnbufferedDispatch(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) dots.clear()
        dots.add(floatArrayOf(e.x, e.y, 2f + 14f * e.pressure))
        report(e, "touch"); invalidate(); return true
    }
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        val what = when (e.actionMasked) { MotionEvent.ACTION_BUTTON_PRESS -> "button press"; MotionEvent.ACTION_BUTTON_RELEASE -> "button release"; else -> "hover" }
        report(e, what); return true
    }
    override fun onDraw(c: Canvas) {
        c.drawColor(0xFFFFFDF8.toInt())
        for (d in dots) { paint.strokeWidth = d[2]; c.drawPoint(d[0], d[1], paint) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PenLabScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val (s, update) = rememberSettings()
    val log by PenKeys.log.collectAsStateWithLifecycle()
    var info by remember { mutableStateOf("Touch, hover and press buttons in the box") }
    var teaching by remember { mutableStateOf<PenAction?>(null) }
    var taught by remember { mutableStateOf<String?>(null) }
    val sys = remember { SystemPen.read(ctx) }

    LaunchedEffect(teaching) {
        val action = teaching ?: return@LaunchedEffect
        PenKeys.learning = true
        try {
            PenKeys.events.collect { e ->
                if (e.action == android.view.KeyEvent.ACTION_DOWN) {
                    update { it.copy(learnedKeys = it.learnedKeys + (e.keyCode to action)) }
                    taught = "Key ${e.keyCode} (${android.view.KeyEvent.keyCodeToString(e.keyCode)}) now does: ${action.label}"
                    teaching = null
                }
            }
        } finally { PenKeys.learning = false }
    }
    DisposableEffect(Unit) { onDispose { PenKeys.learning = false } }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Pen Lab", style = MaterialTheme.typography.headlineMedium) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (sys.stylusConnected) "Pens: ${sys.stylusNames.joinToString()}" else "No pen input device reported yet", style = MaterialTheme.typography.titleMedium)
            AndroidView(factory = { PenProbeView(it) { s -> info = s } }, modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(20.dp)))
            Text(info, fontFamily = FontFamily.Monospace)
            Text("Teach a pen gesture", style = MaterialTheme.typography.headlineSmall)
            Text("Pick an action, then double-tap, squeeze or press the pen button. Whatever key the pen sends is mapped to that action.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in PenAction.entries.filter { it != PenAction.NONE && it != PenAction.HOLD_ERASER })
                    FilterChip(teaching == a, { teaching = if (teaching == a) null else a }, { Text(a.label) })
            }
            teaching?.let { Text("Waiting for the pen… (${it.label})", color = MaterialTheme.colorScheme.secondary) }
            taught?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
            if (s.learnedKeys.isNotEmpty()) OutlinedButton(onClick = { update { it.copy(learnedKeys = emptyMap()) } }) { Text("Forget learned keys") }
            Text("What the pen sent", style = MaterialTheme.typography.headlineSmall)
            if (log.isEmpty()) Text("Nothing yet. Some pens only send gestures while the screen is being written on, or after pairing in system settings.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (l in log.take(15)) Text("${if (l.down) "↓" else "↑"} ${l.keyCode}  ${l.name}  · ${l.source}", fontFamily = FontFamily.Monospace)
        }
    }
}
