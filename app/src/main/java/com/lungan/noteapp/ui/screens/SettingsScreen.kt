package com.lungan.noteapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lungan.noteapp.core.FontCatalog
import com.lungan.noteapp.core.InputDeviceUtil
import com.lungan.noteapp.core.PenSettings
import com.lungan.noteapp.core.PenSettingsRepository
import com.lungan.noteapp.core.SystemPenState
import com.lungan.noteapp.core.SystemStylusBridge
import com.lungan.noteapp.ui.theme.HandwrittenBody
import com.lungan.noteapp.ui.theme.HandwrittenTitle
import com.lungan.noteapp.ui.theme.Paper
import kotlinx.coroutines.launch

private data class LangOption(val tag: String, val label: String)
private val LANGS = listOf(
    LangOption("en", "English"),
    LangOption("es", "Spanish"),
    LangOption("fr", "French"),
    LangOption("de", "German"),
    LangOption("it", "Italian"),
    LangOption("pt", "Portuguese"),
    LangOption("nl", "Dutch"),
    LangOption("ja", "Japanese"),
    LangOption("ko", "Korean"),
    LangOption("zh-Hans", "Chinese (Simplified)"),
    LangOption("zh-Hant", "Chinese (Traditional)"),
    LangOption("hi", "Hindi"),
    LangOption("ru", "Russian"),
    LangOption("ar", "Arabic")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { PenSettingsRepository(context) }
    val settings by repo.settings.collectAsState(initial = PenSettings())
    val systemPenState by repo.systemPenState.collectAsState(
        initial = SystemStylusBridge.readSnapshot(context)
    )
    val scope = rememberCoroutineScope()
    val caps = remember(systemPenState) { InputDeviceUtil.capabilities(context) }
    val availableFonts = remember { FontCatalog.availableEntries(context) }

    Scaffold(
        containerColor = Paper,
        topBar = {
            TopAppBar(
                title = { Text("Pen settings", style = HandwrittenTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            item { DetectedDeviceCard(caps, systemPenState) }
            item { SectionHeader("System pen integration") }
            item {
                SwitchRow(
                    title = "Follow system pen settings",
                    subtitle = "Sync Xiaomi Smart Pen / Android hover preview and button defaults live",
                    checked = settings.followSystemPenSettings,
                    onChange = { scope.launch { repo.setFollowSystemPenSettings(it) } }
                )
            }
            item { SystemPenStatusCard(systemPenState) }
            item { SectionHeader("Input behaviour") }
            item {
                SwitchRow(
                    title = "Palm rejection",
                    subtitle = "Ignore finger / palm events while the pen is in contact",
                    checked = settings.palmRejection,
                    onChange = { scope.launch { repo.setPalmRejection(it) } }
                )
            }
            item {
                SwitchRow(
                    title = "Show hover cursor",
                    subtitle = "Draw a ring under the pen while it hovers above the glass",
                    checked = settings.showHoverCursor,
                    onChange = { scope.launch { repo.setShowHoverCursor(it) } }
                )
            }
            item {
                SwitchRow(
                    title = "Side button = eraser",
                    subtitle = "Hold the pen barrel button to erase strokes",
                    checked = settings.sideButtonEraser,
                    onChange = { scope.launch { repo.setSideButtonEraser(it) } }
                )
            }
            item {
                SwitchRow(
                    title = "Tilt-aware strokes",
                    subtitle = "Use AXIS_TILT to widen the stroke calligraphically",
                    checked = settings.tiltEnabled,
                    onChange = { scope.launch { repo.setTiltEnabled(it) } }
                )
            }
            item {
                SwitchRow(
                    title = "System gesture exclusion",
                    subtitle = "Prevent back-swipe from firing while drawing near edges",
                    checked = settings.systemGestureExclusion,
                    onChange = { scope.launch { repo.setGestureExclusion(it) } }
                )
            }
            item { SectionHeader("Stroke width") }
            item {
                SliderRow(
                    title = "Pressure multiplier",
                    value = settings.pressureMultiplier,
                    range = 0.1f..3f,
                    steps = 28,
                    valueText = "%.2fx".format(settings.pressureMultiplier),
                    onChange = { scope.launch { repo.setPressureMultiplier(it) } }
                )
            }
            item {
                SliderRow(
                    title = "Minimum pen width",
                    value = settings.minPenWidthPx,
                    range = 0.5f..10f,
                    steps = 18,
                    valueText = "%.1f px".format(settings.minPenWidthPx),
                    onChange = { scope.launch { repo.setMinPenWidth(it) } }
                )
            }
            item {
                SliderRow(
                    title = "Maximum pen width",
                    value = settings.maxPenWidthPx,
                    range = 5f..40f,
                    steps = 34,
                    valueText = "%.1f px".format(settings.maxPenWidthPx),
                    onChange = { scope.launch { repo.setMaxPenWidth(it) } }
                )
            }
            item { SectionHeader("Beautification") }
            item {
                SwitchRow(
                    title = "Stroke beautification",
                    subtitle = "Smooth + subdivide strokes on commit for cleaner curves",
                    checked = settings.beautifyEnabled,
                    onChange = { scope.launch { repo.setBeautifyEnabled(it) } }
                )
            }
            item {
                SliderRow(
                    title = "Smoothing strength",
                    value = settings.strokeSmoothing,
                    range = 0f..1f,
                    steps = 19,
                    valueText = "%.0f%%".format(settings.strokeSmoothing * 100),
                    onChange = { scope.launch { repo.setStrokeSmoothing(it) } }
                )
            }
            item { SectionHeader("Typography") }
            item {
                FontRow(
                    currentKey = settings.handwrittenFont,
                    available = availableFonts,
                    onPick = { key -> scope.launch { repo.setHandwrittenFont(key) } }
                )
            }
            item { SectionHeader("Handwriting recognition") }
            item {
                SwitchRow(
                    title = "Math-aware recognition",
                    subtitle = "Reads crossed strokes as + (fixes x+y → xty) and prefers maths over words",
                    checked = settings.mathRecognition,
                    onChange = { scope.launch { repo.setMathRecognition(it) } }
                )
            }
            item {
                LanguageRow(
                    current = settings.handwritingModel,
                    onPick = { tag -> scope.launch { repo.setHandwritingModel(tag) } }
                )
            }
            item {
                SliderRow(
                    title = "Text-mode recognition delay",
                    value = settings.textModeTimeoutMs.toFloat(),
                    range = 200f..3000f,
                    steps = 27,
                    valueText = "%d ms".format(settings.textModeTimeoutMs),
                    onChange = { scope.launch { repo.setTextModeTimeout(it.toLong()) } }
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun DetectedDeviceCard(
    caps: InputDeviceUtil.PenCapabilities,
    systemPenState: SystemPenState
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Paper.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("Detected input device", style = HandwrittenTitle, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text("Device: ${caps.deviceName ?: "No stylus found"}", style = HandwrittenBody)
            if (caps.xiaomiStylusGen in 1..4) {
                Text("Xiaomi Smart Pen: Gen ${caps.xiaomiStylusGen}", style = HandwrittenBody)
            }
            Text("Pressure: ${yesNo(caps.hasPressure)}", style = HandwrittenBody)
            Text("Tilt: ${yesNo(caps.hasTilt)}", style = HandwrittenBody)
            Text("Azimuth: ${yesNo(caps.hasOrientation)}", style = HandwrittenBody)
            Text("Side button: ${yesNo(caps.hasSideButton)}", style = HandwrittenBody)
            Text("Hover: ${yesNo(caps.hasHover)}", style = HandwrittenBody)
            if (caps.supportsStylusGesture || caps.supportsStylusBoost || caps.hasPencilEngine) {
                Text(
                    "HyperOS/MIUI features: gesture=${yesNo(caps.supportsStylusGesture)}, " +
                        "boost=${yesNo(caps.supportsStylusBoost)}, engine=${yesNo(caps.hasPencilEngine)}",
                    style = HandwrittenBody.copy(fontSize = 14.sp)
                )
            }
            systemPenState.pencilEngineVersion?.takeIf { it.isNotBlank() }?.let { ver ->
                Text("Pencil engine version: $ver", style = HandwrittenBody.copy(fontSize = 14.sp))
            }
        }
    }
}

@Composable
private fun SystemPenStatusCard(sys: SystemPenState) {
    val hoverText = when {
        sys.effectiveHoverPreview == true -> "Enabled (system)"
        sys.effectiveHoverPreview == false -> "Disabled (system)"
        sys.systemShowTouches -> "Show touches enabled"
        else -> "Not exposed by ROM"
    }
    val hoverDetail = if (sys.stylusHoverEnabled != null || sys.stylusBrushPreviewEnabled != null) {
        "hover=${sys.stylusHoverEnabled?.let(::yesNo) ?: "default"}, " +
            "brush_preview=${sys.stylusBrushPreviewEnabled?.let(::yesNo) ?: "default"}"
    } else null

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Paper.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("System stylus telemetry", style = HandwrittenBody, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text("Hover preview: $hoverText", style = HandwrittenBody.copy(fontSize = 14.sp))
            hoverDetail?.let {
                Text("  ($it)", style = HandwrittenBody.copy(fontSize = 13.sp))
            }
            Text(
                "Double-tap (key 195): ${if (sys.doubleClickConfigured) sys.doubleClickActionLabel() else "Default (${sys.doubleClickActionLabel()})"}",
                style = HandwrittenBody.copy(fontSize = 14.sp)
            )
            Text(
                "Pinch gesture (key 194): ${if (sys.pinchConfigured) sys.pinchActionLabel() else "Not set / disabled"}",
                style = HandwrittenBody.copy(fontSize = 14.sp)
            )
            Text(
                "Low-latency boost (ITouchFeature): ${if (sys.supportsStylusBoostMode) "Supported (active while editing)" else "Unavailable"}",
                style = HandwrittenBody.copy(fontSize = 14.sp)
            )
            sys.aospStylusHandwritingEnabled?.let { enabled ->
                Text("Android stylus handwriting: ${yesNo(enabled)}", style = HandwrittenBody.copy(fontSize = 14.sp))
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = HandwrittenTitle.copy(fontWeight = FontWeight.Medium),
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
    HorizontalDivider()
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = HandwrittenBody, fontWeight = FontWeight.Medium)
            Text(subtitle, style = HandwrittenBody.copy(fontSize = 14.sp))
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = HandwrittenBody, modifier = Modifier.weight(1f))
            Text(valueText, style = HandwrittenBody.copy(fontWeight = FontWeight.Bold))
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps
        )
    }
}

@Composable
private fun FontRow(
    currentKey: String,
    available: List<FontCatalog.FontEntry>,
    onPick: (String) -> Unit
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val currentEntry = available.firstOrNull { it.key == currentKey }
    val currentFamily = remember(currentKey) { FontCatalog.resolve(context, currentKey) }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("Recognised-text font", style = HandwrittenBody, fontWeight = FontWeight.Medium)
        Text(
            "Words and maths you write are shown in this font. Calligraphy fonts are bundled.",
            style = HandwrittenBody.copy(fontSize = 14.sp)
        )
        Spacer(Modifier.height(4.dp))
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text(currentEntry?.displayName ?: currentKey)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                FontCatalog.Category.values().forEach { category ->
                    val group = available.filter { it.category == category }
                    if (group.isEmpty()) return@forEach
                    Text(
                        category.label,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = HandwrittenBody.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    )
                    group.forEach { entry ->
                        val family = remember(entry.key) { FontCatalog.resolve(context, entry.key) }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "${entry.displayName} — x + y = 12",
                                    fontFamily = family,
                                    fontSize = 22.sp
                                )
                            },
                            onClick = { onPick(entry.key); expanded = false }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "The quick brown fox • x + y = 2πr",
            fontFamily = currentFamily,
            fontSize = 26.sp
        )
    }
}

@Composable
private fun LanguageRow(current: String, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = LANGS.firstOrNull { it.tag == current }?.label ?: current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("Recognition language", style = HandwrittenBody, fontWeight = FontWeight.Medium)
        Text("The model downloads automatically on first use (about 20 MB).", style = HandwrittenBody.copy(fontSize = 14.sp))
        Spacer(Modifier.height(4.dp))
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text(label)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                LANGS.forEach { opt ->
                    DropdownMenuItem(
                        text = { Text(opt.label) },
                        onClick = { onPick(opt.tag); expanded = false }
                    )
                }
            }
        }
    }
}

private fun yesNo(b: Boolean) = if (b) "yes" else "no"
