package com.khantthuhein.ktvideo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

private val WindowBg = Color(0xFF0D1117)
private val PanelBg = Color(0xFF161D27)
private val Border = Color(0xFF2A3442)
private val Accent = Color(0xFF7967F7)
private val TextMuted = Color(0xFF9AA7B7)
private val Success = Color(0xFF50D890)

fun main() = application {
    Window(
        title = "KT Video Logo Editor",
        state = rememberWindowState(width = 1320.dp, height = 860.dp),
        onCloseRequest = ::exitApplication
    ) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = Accent,
                background = WindowBg,
                surface = PanelBg,
                onBackground = Color.White,
                onSurface = Color.White
            )
        ) {
            EditorWindow()
        }
    }
}

@Composable
private fun EditorWindow() {
    val scope = rememberCoroutineScope()
    var videos by remember { mutableStateOf<List<File>>(emptyList()) }
    var logo by remember { mutableStateOf<File?>(null) }
    var ffmpegPath by remember { mutableStateOf("") }
    var outputFolder by remember { mutableStateOf(defaultOutputFolder().absolutePath) }
    var logoEnabled by remember { mutableStateOf(false) }
    var logoPosition by remember { mutableStateOf("Top right") }
    var logoSize by remember { mutableFloatStateOf(14f) }
    var tickerEnabled by remember { mutableStateOf(false) }
    var tickerText by remember { mutableStateOf("") }
    var tickerSize by remember { mutableFloatStateOf(4f) }
    var watermarkEnabled by remember { mutableStateOf(false) }
    var watermarkText by remember { mutableStateOf("") }
    var watermarkSize by remember { mutableFloatStateOf(4f) }
    var watermarkOpacity by remember { mutableFloatStateOf(80f) }
    var resolution by remember { mutableStateOf("Original") }
    var isExporting by remember { mutableStateOf(false) }
    val cancelSignal = remember { AtomicBoolean(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var activeVideo by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Add videos to create a batch.") }
    var logs by remember { mutableStateOf(listOf<String>()) }
    var runningProcess by remember { mutableStateOf<Process?>(null) }

    val exportOptions = {
        ExportOptions(
            logo = logo.takeIf { logoEnabled },
            logoPosition = logoPosition,
            logoSizePercent = logoSize,
            tickerText = tickerText.takeIf { tickerEnabled && it.isNotBlank() },
            tickerSizePercent = tickerSize,
            watermarkText = watermarkText.takeIf { watermarkEnabled && it.isNotBlank() },
            watermarkSizePercent = watermarkSize,
            watermarkOpacityPercent = watermarkOpacity,
            resolution = resolution
        )
    }

    Row(
        modifier = Modifier.fillMaxSize().background(WindowBg).padding(22.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(
            modifier = Modifier.weight(0.43f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Header()
            Panel(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Batch queue", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("${videos.size} video${if (videos.size == 1) "" else "s"} selected",
                            color = TextMuted, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            chooseFiles(multiple = true, extensions = arrayOf("mp4", "mov", "mkv", "avi", "webm", "m4v"))
                                ?.let { picked -> videos = (videos + picked).distinctBy(File::getAbsolutePath) }
                        },
                        enabled = !isExporting
                    ) { Text("＋  Add videos") }
                }
                Spacer(Modifier.height(8.dp))
                if (videos.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("🎬", fontSize = 40.sp)
                            Text("Choose one or more video files", color = TextMuted)
                            Text("MP4 · MOV · MKV · AVI · WebM", color = TextMuted, fontSize = 12.sp)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        itemsIndexed(videos, key = { _, file -> file.absolutePath }) { index, file ->
                            QueueItem(
                                index = index + 1,
                                file = file,
                                status = if (isExporting && index + 1 == activeVideo) "Exporting" else null,
                                enabled = !isExporting,
                                onRemove = { videos = videos.filterNot { it == file } }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { videos = emptyList() },
                            enabled = !isExporting
                        ) { Text("Clear queue") }
                        Text("Videos are processed one at a time.", color = TextMuted,
                            fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }
            }
            Panel {
                Text("Export progress", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isExporting) {
                        CircularProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 3.dp
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(status, fontSize = 13.sp)
                        if (isExporting) {
                            Text(
                                "Video $activeVideo of ${videos.size}  ·  ${(progress * 100).toInt()}%",
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                    if (isExporting) {
                        OutlinedButton(onClick = {
                            cancelSignal.set(true)
                            runningProcess?.destroyForcibly()
                            status = "Cancelling export…"
                        }) { Text("Cancel") }
                    }
                }
                if (logs.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Column(
                        Modifier.fillMaxWidth().height(100.dp)
                            .background(WindowBg, RoundedCornerShape(8.dp))
                            .verticalScroll(rememberScrollState()).padding(10.dp)
                    ) {
                        logs.takeLast(8).forEach { line ->
                            Text(line, color = TextMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier.weight(0.57f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Panel {
                SectionTitle("01", "Logo overlay", "Keep your brand visible in every video")
                ToggleSetting("Enable logo", logoEnabled, !isExporting) { logoEnabled = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            logo = chooseFiles(multiple = false, extensions = arrayOf("png", "jpg", "jpeg", "webp", "bmp"))?.firstOrNull()
                        },
                        enabled = !isExporting
                    ) { Text(if (logo == null) "Choose logo image" else "Change logo image") }
                    Text(
                        logo?.name ?: "Transparent PNG recommended",
                        color = TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
                if (logo != null) {
                    Text("Position: $logoPosition")
                    ChoiceRow(listOf("Top left", "Top right", "Bottom left", "Bottom right"),
                        logoPosition, !isExporting) { logoPosition = it }
                    Text("Logo width: ${logoSize.toInt()}%", color = TextMuted, fontSize = 12.sp)
                    Slider(value = logoSize, onValueChange = { logoSize = it },
                        valueRange = 5f..30f, steps = 24, enabled = !isExporting)
                }
            }

            Panel {
                SectionTitle("02", "Scrolling text", "Animated ticker with a clear bottom margin")
                ToggleSetting("Enable scrolling text", tickerEnabled, !isExporting) { tickerEnabled = it }
                if (tickerEnabled) {
                    OutlinedTextField(
                        value = tickerText,
                        onValueChange = { tickerText = it },
                        label = { Text("Message") },
                        placeholder = { Text("Your message scrolls across the video") },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isExporting,
                        singleLine = true
                    )
                    Text("Text size: ${tickerSize.toInt()}% of video height", color = TextMuted, fontSize = 12.sp)
                    Slider(value = tickerSize, onValueChange = { tickerSize = it },
                        valueRange = 1f..10f, steps = 8, enabled = !isExporting)
                }
            }

            Panel {
                SectionTitle("03", "Watermark", "A subtle brand mark over the footage")
                ToggleSetting("Enable text watermark", watermarkEnabled, !isExporting) {
                    watermarkEnabled = it
                }
                if (watermarkEnabled) {
                    OutlinedTextField(
                        value = watermarkText,
                        onValueChange = { watermarkText = it },
                        label = { Text("Watermark text") },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isExporting,
                        singleLine = true
                    )
                    Text("Size: ${watermarkSize.toInt()}%  ·  Opacity: ${watermarkOpacity.toInt()}%",
                        color = TextMuted, fontSize = 12.sp)
                    Slider(value = watermarkSize, onValueChange = { watermarkSize = it },
                        valueRange = 1f..8f, steps = 6, enabled = !isExporting)
                    Slider(value = watermarkOpacity, onValueChange = { watermarkOpacity = it },
                        valueRange = 15f..100f, steps = 16, enabled = !isExporting)
                }
            }

            Panel {
                SectionTitle("04", "Output", "Choose quality and save location")
                Text("Resolution", color = TextMuted, fontSize = 12.sp)
                ChoiceRow(listOf("Original", "1080p", "720p"), resolution, !isExporting) {
                    resolution = it
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { chooseFolder()?.let { outputFolder = it.absolutePath } },
                        enabled = !isExporting
                    ) { Text("Choose output folder") }
                    Text(outputFolder, color = TextMuted, fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.CenterVertically))
                }
            }

            Panel {
                SectionTitle("05", "FFmpeg engine", "Required for reliable local video encoding")
                OutlinedTextField(
                    value = ffmpegPath,
                    onValueChange = { ffmpegPath = it },
                    label = { Text("ffmpeg.exe path (blank = search PATH)") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isExporting,
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            chooseFiles(multiple = false, extensions = arrayOf("exe"))
                                ?.firstOrNull()?.let { ffmpegPath = it.absolutePath }
                        },
                        enabled = !isExporting
                    ) { Text("Browse…") }
                    Text("Install FFmpeg or point to ffmpeg.exe. See setup notes below.",
                        color = TextMuted, fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.CenterVertically))
                }
            }

            Button(
                onClick = {
                    isExporting = true
                    cancelSignal.set(false)
                    progress = 0f
                    activeVideo = 0
                    logs = emptyList()
                    val options = exportOptions()
                    scope.launch {
                        val exporter = FfmpegExporter(ffmpegPath)
                        try {
                            withContext(Dispatchers.IO) { exporter.resolveExecutable() }
                            val output = File(outputFolder)
                            withContext(Dispatchers.IO) {
                                if (!output.exists() && !output.mkdirs()) {
                                    error("Could not create output folder: ${output.absolutePath}")
                                }
                            }
                            var successes = 0
                            var failures = 0
                            videos.forEachIndexed { index, input ->
                                if (cancelSignal.get()) return@forEachIndexed
                                activeVideo = index + 1
                                status = "Preparing ${input.name}"
                                val result = withContext(Dispatchers.IO) {
                                    exporter.export(
                                        input = input,
                                        outputDirectory = output,
                                        options = options,
                                        batchIndex = index + 1,
                                        batchTotal = videos.size,
                                        onProcess = { process ->
                                            scope.launch(Dispatchers.Main) {
                                                runningProcess = process
                                            }
                                        },
                                        onProgress = { fraction ->
                                            scope.launch(Dispatchers.Main) {
                                                progress = ((index + fraction) / videos.size.coerceAtLeast(1))
                                                    .coerceIn(0f, 0.99f)
                                                status = "Exporting ${input.name}"
                                            }
                                        },
                                        onLog = { line ->
                                            scope.launch(Dispatchers.Main) {
                                                logs = (logs + line).takeLast(120)
                                            }
                                        }
                                    )
                                }
                                if (result.success) {
                                    successes++
                                    logs = (logs + "Saved: ${result.output?.name}").takeLast(120)
                                } else {
                                    failures++
                                    logs = (logs + "Failed: ${input.name} — ${result.message}").takeLast(120)
                                }
                                runningProcess = null
                            }
                            progress = 1f
                            status = if (cancelSignal.get()) {
                                "Cancelled · $successes saved · $failures failed"
                            } else {
                                "Batch complete · $successes saved · $failures failed"
                            }
                        } catch (error: Exception) {
                            status = "Export could not start: ${error.message ?: error.javaClass.simpleName}"
                            logs = (logs + status).takeLast(120)
                        } finally {
                            runningProcess = null
                            isExporting = false
                        }
                    }
                },
                enabled = videos.isNotEmpty() && !isExporting &&
                    (!logoEnabled || logo != null) &&
                    (!tickerEnabled || tickerText.isNotBlank()) &&
                    (!watermarkEnabled || watermarkText.isNotBlank()),
                modifier = Modifier.fillMaxWidth().height(54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (isExporting) "Exporting batch…" else "Export ${videos.size} video${if (videos.size == 1) "" else "s"}",
                    fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Header() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(color = Accent, shape = RoundedCornerShape(12.dp), modifier = Modifier.size(48.dp)) {
            Box(contentAlignment = Alignment.Center) { Text("KT", fontWeight = FontWeight.Black, fontSize = 18.sp) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("KT VIDEO", fontWeight = FontWeight.Black, fontSize = 21.sp)
            Text("LOGO & WATERMARK EDITOR", color = TextMuted, fontSize = 11.sp)
        }
        Surface(color = Color(0xFF1F2D28), shape = RoundedCornerShape(20.dp)) {
            Text("WINDOWS DESKTOP", color = Success, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
        }
    }
}

@Composable
private fun Panel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PanelBg),
        border = BorderStroke(1.dp, Border)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            content = content
        )
    }
}

@Composable
private fun SectionTitle(number: String, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(color = Color(0xFF292548), shape = CircleShape, modifier = Modifier.size(30.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text(number, color = Color(0xFFB7ACFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, fontWeight = FontWeight.Bold)
            Text(subtitle, color = TextMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ToggleSetting(title: String, enabled: Boolean, active: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Switch(checked = enabled, onCheckedChange = onChange, enabled = active)
    }
}

@Composable
private fun ChoiceRow(options: List<String>, selected: String, enabled: Boolean, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        options.forEach { option ->
            val chosen = option == selected
            OutlinedButton(
                onClick = { onSelect(option) },
                enabled = enabled,
                border = BorderStroke(1.dp, if (chosen) Accent else Border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (chosen) Color(0xFF292548) else Color.Transparent,
                    contentColor = if (chosen) Color.White else TextMuted
                ),
                shape = RoundedCornerShape(9.dp)
            ) { Text(option, fontSize = 11.sp) }
        }
    }
}

@Composable
private fun QueueItem(index: Int, file: File, status: String?, enabled: Boolean, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().background(WindowBg, RoundedCornerShape(9.dp)).padding(9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(index.toString().padStart(2, '0'), color = Accent, fontSize = 11.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, fontSize = 12.sp, maxLines = 1)
            Text(formatBytes(file.length()), color = TextMuted, fontSize = 10.sp)
        }
        status?.let { Text(it, color = Success, fontSize = 10.sp) }
        OutlinedButton(onClick = onRemove, enabled = enabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
            Text("Remove", fontSize = 10.sp)
        }
    }
}

private fun chooseFiles(multiple: Boolean, extensions: Array<String>): List<File>? {
    val chooser = javax.swing.JFileChooser().apply {
        dialogTitle = if (multiple) "Select video files" else "Select a file"
        isMultiSelectionEnabled = multiple
        isAcceptAllFileFilterUsed = false
        fileFilter = javax.swing.filechooser.FileNameExtensionFilter(
            extensions.joinToString("/") { it.uppercase() } + " files",
            *extensions
        )
    }
    if (chooser.showOpenDialog(null) != javax.swing.JFileChooser.APPROVE_OPTION) return null
    return if (multiple) chooser.selectedFiles.toList() else listOf(chooser.selectedFile)
}

private fun chooseFolder(): File? {
    val chooser = javax.swing.JFileChooser().apply {
        dialogTitle = "Choose export folder"
        fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
    }
    return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

private fun defaultOutputFolder(): File =
    File(System.getProperty("user.home"), "Videos/KT-Video-Logo-Editor")

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else -> "${bytes / 1024} KB"
}
