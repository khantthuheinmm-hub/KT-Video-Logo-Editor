/*
THESIS: A batch branding workstation, not a single-clip mobile form.
OWN-WORLD: Slate work surfaces, restrained violet selection, compact Windows controls.
STORY: Queue local footage, configure visible treatments, then review export progress.
FIRST VIEWPORT: Queue and progress left; branding and output controls scroll on the right.
FORM: Windows desktop split-pane editor, extending BZVideoEditor's dark Compose language.
*/
package com.khantthuhein.ktvideo

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.nio.file.Files
import java.util.prefs.Preferences
import javax.imageio.ImageIO
import org.jetbrains.skia.Image as SkiaImage
import java.util.concurrent.atomic.AtomicBoolean

private val WindowBg = Color(0xFF0D1117)
private val PanelBg = Color(0xFF161D27)
private val Border = Color(0xFF2A3442)
private val Accent = Color(0xFF7967F7)
private val TextMuted = Color(0xFF9AA7B7)
private val Success = Color(0xFF50D890)
private val Error = Color(0xFFFF7B72)
private val editorPreferences = Preferences.userNodeForPackage(FfmpegExporter::class.java)
private const val OUTPUT_FOLDER_PREFERENCE_KEY = "outputFolder"

fun main() = application {
    var exporting by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(false) }
    val windowState = rememberWindowState(width = 1320.dp, height = 860.dp)
    val background = remember { DesktopBackgroundController() }
    DisposableEffect(background) {
        onDispose { background.close() }
    }
    val runInBackground = {
        if (background.show { hidden = false }) {
            hidden = true
        } else {
            windowState.isMinimized = true
        }
    }
    Window(
        title = "KT Video Logo Editor",
        state = windowState,
        onCloseRequest = { if (exporting) runInBackground() else exitApplication() }
    ) {
        LaunchedEffect(hidden) {
            window.isVisible = !hidden
            if (!hidden) {
                background.close()
                windowState.isMinimized = false
                window.toFront()
            }
        }
        LaunchedEffect(exporting) {
            if (!exporting && hidden) background.notifyFinished()
        }
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = Accent,
                background = WindowBg,
                surface = PanelBg,
                onBackground = Color.White,
                onSurface = Color.White
            )
        ) {
            EditorWindow(exporting, { exporting = it }, runInBackground)
        }
    }
}

@Composable
private fun EditorWindow(
    isExporting: Boolean,
    onExportingChange: (Boolean) -> Unit,
    onBackground: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var videos by remember { mutableStateOf<List<File>>(emptyList()) }
    var videoPreviews by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var logo by remember { mutableStateOf<File?>(null) }
    var logoPreview by remember { mutableStateOf<ImageBitmap?>(null) }
    var introOutroPhoto by remember { mutableStateOf<File?>(null) }
    var introOutroPreview by remember { mutableStateOf<ImageBitmap?>(null) }
    var introOutroPosition by remember { mutableStateOf("Off") }
    var introOutroDuration by remember { mutableIntStateOf(5) }
    var outputFolder by remember { mutableStateOf(preferredOutputFolder().absolutePath) }
    var logoEnabled by remember { mutableStateOf(false) }
    var logoPosition by remember { mutableStateOf("Top right") }
    var logoSize by remember { mutableFloatStateOf(14f) }
    var tickerEnabled by remember { mutableStateOf(false) }
    var tickerText by remember { mutableStateOf("") }
    var tickerSize by remember { mutableFloatStateOf(4f) }
    var tickerDirection by remember { mutableStateOf("Right to left") }
    var tickerPosition by remember { mutableStateOf("Bottom") }
    var tickerSpeed by remember { mutableFloatStateOf(20f) }
    var tickerRepeatCount by remember { mutableIntStateOf(0) }
    var tickerInterval by remember { mutableIntStateOf(5) }
    var tickerColor by remember { mutableStateOf("White") }
    var tickerStyle by remember { mutableStateOf("Background") }
    var watermarkEnabled by remember { mutableStateOf(false) }
    var watermarkText by remember { mutableStateOf("") }
    var watermarkSize by remember { mutableFloatStateOf(4f) }
    var watermarkOpacity by remember { mutableFloatStateOf(80f) }
    var watermarkMotion by remember { mutableStateOf("Bounce") }
    var watermarkFixedPosition by remember { mutableStateOf("Bottom right") }
    var watermarkSpeed by remember { mutableFloatStateOf(5f) }
    var resolution by remember { mutableStateOf("Original") }
    var frameRate by remember { mutableStateOf("Original") }
    var encoderPreference by remember { mutableStateOf("Auto") }
    var speedPreset by remember { mutableStateOf("Fast") }
    var isPreparingFfmpeg by remember { mutableStateOf(true) }
    var ffmpegSetupError by remember { mutableStateOf<String?>(null) }
    val cancelSignal = remember { AtomicBoolean(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var activeVideo by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Add videos to create a batch.") }
    var logs by remember { mutableStateOf(listOf<String>()) }
    var itemResults by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var runningProcess by remember { mutableStateOf<Process?>(null) }

    LaunchedEffect(Unit) {
        try {
            withContext(Dispatchers.IO) { extractBundledFfmpegExecutable() }
        } catch (error: Exception) {
            ffmpegSetupError = error.message ?: error.javaClass.simpleName
        } finally {
            isPreparingFfmpeg = false
        }
    }

    LaunchedEffect(logo) {
        val selectedLogo = logo
        logoPreview = selectedLogo?.let { file ->
            withContext(Dispatchers.IO) { loadImagePreview(file) }
        }
    }

    LaunchedEffect(introOutroPhoto) {
        val selectedPhoto = introOutroPhoto
        introOutroPreview = selectedPhoto?.let { file ->
            withContext(Dispatchers.IO) { loadImagePreview(file) }
        }
    }

    LaunchedEffect(videos, isPreparingFfmpeg) {
        val selectedVideos = videos
        val selectedPaths = selectedVideos.mapTo(mutableSetOf(), File::getAbsolutePath)
        videoPreviews = videoPreviews.filterKeys { it in selectedPaths }
        if (isPreparingFfmpeg || selectedVideos.isEmpty()) return@LaunchedEffect

        val cachedPaths = videoPreviews.keys
        val pendingVideos = selectedVideos.filterNot { it.absolutePath in cachedPaths }
        if (pendingVideos.isEmpty()) return@LaunchedEffect

        try {
            val ffmpeg = withContext(Dispatchers.IO) { FfmpegExporter("").resolveExecutable() }
            for (video in pendingVideos) {
                val preview = withContext(Dispatchers.IO) { loadVideoPreview(ffmpeg, video) }
                if (preview != null && video in videos) {
                    videoPreviews = videoPreviews + (video.absolutePath to preview)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            status = "Video preview could not be loaded: ${error.message ?: error.javaClass.simpleName}"
        }
    }

    val exportOptions = {
        ExportOptions(
            logo = logo.takeIf { logoEnabled },
            logoPosition = logoPosition,
            logoSizePercent = logoSize,
            introOutroPhoto = introOutroPhoto.takeIf { introOutroPosition != "Off" },
            introOutroPosition = introOutroPosition,
            introOutroDurationSeconds = introOutroDuration,
            tickerText = tickerText.takeIf { tickerEnabled && it.isNotBlank() },
            tickerSizePercent = tickerSize,
            tickerDirection = tickerDirection,
            tickerPosition = tickerPosition,
            tickerSpeedSeconds = tickerSpeed,
            tickerRepeatCount = tickerRepeatCount,
            tickerIntervalSeconds = tickerInterval,
            tickerColor = tickerColor,
            tickerStyle = tickerStyle,
            watermarkText = watermarkText.takeIf { watermarkEnabled && it.isNotBlank() },
            watermarkSizePercent = watermarkSize,
            watermarkOpacityPercent = watermarkOpacity,
            watermarkMotion = watermarkMotion,
            watermarkFixedPosition = watermarkFixedPosition,
            watermarkSpeedSeconds = watermarkSpeed,
            resolution = resolution,
            frameRate = frameRate,
            encoderPreference = encoderPreference,
            speedPreset = speedPreset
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
                        Text("Use Ctrl or Shift to select multiple videos.",
                            color = TextMuted, fontSize = 11.sp)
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
                            Text("Add videos to start a batch", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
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
                                preview = videoPreviews[file.absolutePath],
                                status = when {
                                    isExporting && index + 1 == activeVideo -> "Exporting"
                                    else -> itemResults[file.absolutePath]
                                },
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
                        OutlinedButton(onClick = onBackground) { Text("Background") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = {
                            cancelSignal.set(true)
                            runningProcess?.destroyForcibly()
                            status = "Cancelling export…"
                        }) { Text("Cancel") }
                    }
                }
                if (logs.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Export log", color = TextMuted, fontSize = 11.sp,
                            modifier = Modifier.weight(1f))
                        OutlinedButton(
                            onClick = {
                                Toolkit.getDefaultToolkit().systemClipboard.setContents(
                                    StringSelection(logs.joinToString("\n")),
                                    null
                                )
                            }
                        ) { Text("Copy logs") }
                    }
                    SelectionContainer {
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
        }

        Column(
            modifier = Modifier.weight(0.57f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Panel {
                SectionTitle("Logo overlay", "Keep your brand visible in every video")
                ToggleSetting("Enable logo", logoEnabled, !isExporting) { logoEnabled = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            chooseFiles(multiple = false, extensions = arrayOf("png", "jpg", "jpeg", "webp", "bmp"))
                                ?.firstOrNull()?.let {
                                    logo = it
                                    logoEnabled = true
                                }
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
                logoPreview?.let { image ->
                    Image(
                        bitmap = image,
                        contentDescription = "Logo preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth()
                            .height(110.dp)
                            .background(WindowBg, RoundedCornerShape(8.dp))
                    )
                }
                if (logo != null) {
                    Text("Position: $logoPosition")
                    ChoiceGrid(listOf("Top left", "Top right", "Bottom left", "Bottom right", "Center"),
                        logoPosition, !isExporting) { logoPosition = it }
                    Text("Logo width: ${logoSize.toInt()}%", color = TextMuted, fontSize = 12.sp)
                    Slider(value = logoSize, onValueChange = { logoSize = it },
                        valueRange = 3f..30f, steps = 26, enabled = !isExporting)
                }
            }

            Panel {
                SectionTitle("Intro / outro photo", "Add a still image before or after each clip")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            introOutroPhoto = chooseFiles(
                                multiple = false,
                                extensions = arrayOf("png", "jpg", "jpeg", "webp", "bmp")
                            )?.firstOrNull()
                        },
                        enabled = !isExporting
                    ) { Text(if (introOutroPhoto == null) "Choose photo" else "Change photo") }
                    Text(
                        introOutroPhoto?.name ?: "No photo selected",
                        color = TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
                introOutroPreview?.let { image ->
                    Image(
                        bitmap = image,
                        contentDescription = "Intro and outro photo preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth()
                            .height(130.dp)
                            .background(WindowBg, RoundedCornerShape(8.dp))
                    )
                }
                if (introOutroPhoto != null) {
                    OutlinedButton(
                        onClick = {
                            introOutroPhoto = null
                            introOutroPosition = "Off"
                        },
                        enabled = !isExporting
                    ) { Text("Remove photo") }
                }
                Text("Placement", color = TextMuted, fontSize = 12.sp)
                ChoiceRow(
                    listOf("Off", "Start", "End", "Both"),
                    introOutroPosition,
                    !isExporting
                ) { introOutroPosition = it }
                Text("Duration: $introOutroDuration seconds", color = TextMuted, fontSize = 12.sp)
                Slider(
                    value = introOutroDuration.toFloat(),
                    onValueChange = { introOutroDuration = it.toInt() },
                    valueRange = 1f..15f,
                    steps = 13,
                    enabled = !isExporting && introOutroPhoto != null && introOutroPosition != "Off"
                )
            }

            Panel {
                SectionTitle("Scrolling text", "A repeating ticker with adjustable movement and style")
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
                    Text("Color", color = TextMuted, fontSize = 12.sp)
                    ChoiceGrid(
                        listOf("White", "Yellow", "Red", "Green", "Blue", "Black"),
                        tickerColor,
                        !isExporting
                    ) { tickerColor = it }
                    Text("Style", color = TextMuted, fontSize = 12.sp)
                    ChoiceRow(listOf("Plain", "Background", "Outline"), tickerStyle, !isExporting) {
                        tickerStyle = it
                    }
                    Text("Direction", color = TextMuted, fontSize = 12.sp)
                    ChoiceRow(listOf("Right to left", "Left to right"), tickerDirection, !isExporting) {
                        tickerDirection = it
                    }
                    Text("Position", color = TextMuted, fontSize = 12.sp)
                    ChoiceRow(listOf("Top", "Center", "Bottom"), tickerPosition, !isExporting) {
                        tickerPosition = it
                    }
                    Text("One crossing: ${tickerSpeed.toInt()} seconds", color = TextMuted, fontSize = 12.sp)
                    Slider(
                        value = tickerSpeed,
                        onValueChange = { tickerSpeed = it },
                        valueRange = 2f..120f,
                        enabled = !isExporting
                    )
                    Text("Repeat count", color = TextMuted, fontSize = 12.sp)
                    ChoiceGrid(
                        listOf("Unlimited", "1", "2", "3", "5", "10"),
                        if (tickerRepeatCount == 0) "Unlimited" else tickerRepeatCount.toString(),
                        !isExporting
                    ) { tickerRepeatCount = if (it == "Unlimited") 0 else it.toInt() }
                    Text("Pause between crossings (seconds)", color = TextMuted, fontSize = 12.sp)
                    ChoiceGrid(
                        listOf("0", "2", "5", "10", "15", "30"),
                        tickerInterval.toString(),
                        !isExporting
                    ) { tickerInterval = it.toInt() }
                }
            }

            Panel {
                SectionTitle("Text watermark", "A subtle moving or fixed brand mark")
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
                        valueRange = 0f..100f, enabled = !isExporting)
                    Text("Movement", color = TextMuted, fontSize = 12.sp)
                    ChoiceGrid(
                        listOf("Bounce", "Corner to Corner", "Horizontal", "Vertical", "Diagonal", "Fixed"),
                        watermarkMotion,
                        !isExporting
                    ) { watermarkMotion = it }
                    if (watermarkMotion == "Fixed") {
                        Text("Fixed position", color = TextMuted, fontSize = 12.sp)
                        ChoiceGrid(
                            listOf(
                                "Top left", "Top center", "Top right",
                                "Middle left", "Center", "Middle right",
                                "Bottom left", "Bottom center", "Bottom right"
                            ),
                            watermarkFixedPosition,
                            !isExporting
                        ) { watermarkFixedPosition = it }
                    } else {
                        Text("Movement cycle: ${watermarkSpeed.toInt()} seconds", color = TextMuted, fontSize = 12.sp)
                        Slider(
                            value = watermarkSpeed,
                            onValueChange = { watermarkSpeed = it },
                            valueRange = 1f..60f,
                            enabled = !isExporting
                        )
                    }
                }
            }

            Panel {
                SectionTitle("Output", "Choose frame rate, resolution, and save location")
                Text("Frame rate", color = TextMuted, fontSize = 12.sp)
                ChoiceRow(listOf("Original", "30 FPS", "60 FPS"), frameRate, !isExporting) {
                    frameRate = it
                }
                Text(
                    if (frameRate == "Original") "Keep the source frame rate."
                    else "Output at ${frameRate.substringBefore(' ')} frames per second.",
                    color = TextMuted,
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(4.dp))
                Text("Resolution", color = TextMuted, fontSize = 12.sp)
                ChoiceRow(listOf("Original", "1080p", "720p"), resolution, !isExporting) {
                    resolution = it
                }
                Text(
                    when (resolution) {
                        "1080p" -> "Limit the longest side to 1920 pixels; smaller videos are not enlarged."
                        "720p" -> "Limit the longest side to 1280 pixels; smaller videos are not enlarged."
                        else -> "Keep the source resolution."
                    },
                    color = TextMuted,
                    fontSize = 11.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            chooseFolder()?.let {
                                outputFolder = it.absolutePath
                                editorPreferences.put(OUTPUT_FOLDER_PREFERENCE_KEY, it.absolutePath)
                            }
                        },
                        enabled = !isExporting
                    ) { Text("Choose output folder") }
                    Text(
                        outputFolder,
                        color = TextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).align(Alignment.CenterVertically)
                    )
                }
                Text(
                    "Your export folder choice is remembered on this PC.",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }

            Panel {
                SectionTitle("Export performance", "Use an available H.264 hardware encoder, or CPU fallback")
                Text("Encoder", color = TextMuted, fontSize = 12.sp)
                ChoiceRow(listOf("Auto", "CPU"), encoderPreference, !isExporting) {
                    encoderPreference = it
                }
                Text(
                    if (encoderPreference == "Auto") {
                        "Auto tries NVENC, Quick Sync, or AMF when available, then falls back to CPU."
                    } else {
                        "CPU encoding is compatible but can be slower on large videos."
                    },
                    color = TextMuted,
                    fontSize = 11.sp
                )
                Text("Encoding speed / quality", color = TextMuted, fontSize = 12.sp)
                ChoiceRow(listOf("Fast", "Balanced", "High quality"), speedPreset, !isExporting) {
                    speedPreset = it
                }
                Text(
                    "Fast uses the quickest available preset. Balanced and High quality trade speed for detail.",
                    color = TextMuted,
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        isPreparingFfmpeg -> "Preparing included FFmpeg on first launch…"
                        ffmpegSetupError != null -> "FFmpeg setup failed: $ffmpegSetupError"
                        else -> "FFmpeg 9.1 is included and ready."
                    },
                    color = if (ffmpegSetupError == null) TextMuted else Error,
                    fontSize = 11.sp
                )
            }

            Button(
                onClick = {
                    onExportingChange(true)
                    cancelSignal.set(false)
                    progress = 0f
                    activeVideo = 0
                    logs = emptyList()
                    itemResults = emptyMap()
                    val options = exportOptions()
                    scope.launch {
                        val exporter = FfmpegExporter("")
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
                            for ((index, input) in videos.withIndex()) {
                                if (cancelSignal.get()) break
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
                                        },
                                        shouldCancel = cancelSignal::get
                                    )
                                }
                                if (result.success) {
                                    successes++
                                    itemResults = itemResults + (input.absolutePath to "Saved")
                                    logs = (logs + "Saved: ${result.output?.name}").takeLast(120)
                                } else if (result.cancelled) {
                                    itemResults = itemResults + (input.absolutePath to "Cancelled")
                                    logs = (logs + "Cancelled: ${input.name}").takeLast(120)
                                    break
                                } else {
                                    failures++
                                    itemResults = itemResults + (input.absolutePath to "Failed")
                                    logs = (logs + "Failed: ${input.name} — ${result.message}").takeLast(120)
                                }
                                runningProcess = null
                            }
                            progress = if (cancelSignal.get()) progress else 1f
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
                            onExportingChange(false)
                        }
                    }
                },
                enabled = videos.isNotEmpty() && !isExporting &&
                    !isPreparingFfmpeg &&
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
private fun SectionTitle(title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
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
private fun ChoiceGrid(
    options: List<String>,
    selected: String,
    enabled: Boolean,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.chunked(3).forEach { rowOptions ->
            ChoiceRow(rowOptions, selected, enabled, onSelect)
        }
    }
}

@Composable
private fun QueueItem(
    index: Int,
    file: File,
    preview: ImageBitmap?,
    status: String?,
    enabled: Boolean,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().background(WindowBg, RoundedCornerShape(9.dp)).padding(9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(index.toString().padStart(2, '0'), color = Accent, fontSize = 11.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(10.dp))
        if (preview != null) {
            Image(
                bitmap = preview,
                contentDescription = "Preview of ${file.name}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 84.dp, height = 48.dp)
                    .background(PanelBg, RoundedCornerShape(6.dp))
            )
        } else {
            Box(
                modifier = Modifier.size(width = 84.dp, height = 48.dp)
                    .background(PanelBg, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(file.extension.uppercase().ifBlank { "VIDEO" },
                    color = TextMuted, fontSize = 10.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatBytes(file.length()), color = TextMuted, fontSize = 10.sp)
        }
        status?.let {
            val color = when (it) {
                "Failed" -> Error
                "Saved" -> Success
                "Exporting" -> Accent
                else -> TextMuted
            }
            Text(it, color = color, fontSize = 10.sp)
        }
        OutlinedButton(onClick = onRemove, enabled = enabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
            Text("Remove", fontSize = 10.sp)
        }
    }
}

private fun chooseFiles(multiple: Boolean, extensions: Array<String>): List<File>? {
    val chooser = javax.swing.JFileChooser().apply {
        dialogTitle = if (multiple) "Select videos (Ctrl/Shift for multiple)" else "Select a file"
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

internal fun loadVideoPreview(ffmpeg: File, video: File): ImageBitmap? {
    val previewFile = Files.createTempFile("kt-video-preview-", ".png").toFile()
    try {
        val process = ProcessBuilder(
            ffmpeg.absolutePath,
            "-hide_banner", "-loglevel", "error",
            "-i", video.absolutePath,
            "-frames:v", "1",
            "-vf", "scale=320:180:force_original_aspect_ratio=decrease,pad=320:180:(ow-iw)/2:(oh-ih)/2",
            "-y", previewFile.absolutePath
        ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        if (!process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return null
        }
        if (process.exitValue() != 0 || !previewFile.isFile || previewFile.length() == 0L) {
            return null
        }
        return loadImagePreview(previewFile)
    } finally {
        previewFile.delete()
    }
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

private fun preferredOutputFolder(): File {
    val savedPath = editorPreferences.get(OUTPUT_FOLDER_PREFERENCE_KEY, "")
    return savedPath.takeIf(String::isNotBlank)?.let(::File) ?: defaultOutputFolder()
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else -> "${bytes / 1024} KB"
}

private fun loadImagePreview(file: File): ImageBitmap? {
    val imageInput = ImageIO.createImageInputStream(file) ?: return null
    return try {
        imageInput.use { input ->
            val readers = ImageIO.getImageReaders(input)
            if (!readers.hasNext()) return null
            val reader = readers.next()
            try {
                reader.input = input
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                val sampleSize = maxOf(1, (maxOf(width, height) + 999) / 1000)
                val readParameters = reader.defaultReadParam.apply {
                    setSourceSubsampling(sampleSize, sampleSize, 0, 0)
                }
                val sampledImage = reader.read(0, readParameters) ?: return null
                val encodedPreview = ByteArrayOutputStream().use { output ->
                    if (!ImageIO.write(sampledImage, "png", output)) return null
                    output.toByteArray()
                }
                SkiaImage.makeFromEncoded(encodedPreview).toComposeImageBitmap()
            } finally {
                reader.dispose()
            }
        }
    } catch (_: IOException) {
        null
    }
}
