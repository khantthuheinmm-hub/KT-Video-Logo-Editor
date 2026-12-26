package com.khantthuhein.ktvideo

import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.StandardOpenOption
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class ExportResult(
    val success: Boolean,
    val output: File? = null,
    val message: String = "",
    val cancelled: Boolean = false,
    val encoder: String? = null
)

private data class VideoEncoder(
    val name: String,
    val arguments: List<String>,
    val hardwareAccelerated: Boolean
)

private data class EncoderAttempt(
    val exitCode: Int,
    val errorLines: List<String>,
    val cancelled: Boolean
)

class FfmpegExporter(private val configuredPath: String) {
    private var ffmpegExecutable: File? = null
    private var hardwareEncoderChecked = false
    private var cachedHardwareEncoder: VideoEncoder? = null
    private var hardwareEncoderFailed = false

    fun resolveExecutable(): File {
        ffmpegExecutable?.takeIf(File::isFile)?.let { return it }
        val configured = configuredPath.trim()
        if (configured.isNotEmpty()) {
            val file = File(configured)
            require(file.isFile) { "ffmpeg.exe was not found at: $configured" }
            ffmpegExecutable = file
            return file
        }

        extractBundledFfmpegExecutable()?.let {
            ffmpegExecutable = it
            return it
        }

        bundledFfmpegExecutable()?.let {
            ffmpegExecutable = it
            return it
        }

        val executableName = if (isWindows()) "ffmpeg.exe" else "ffmpeg"
        val path = System.getenv("PATH").orEmpty()
            .split(File.pathSeparator)
            .map { File(it, executableName) }
            .firstOrNull(File::isFile)
            ?: error("FFmpeg was not found. Install FFmpeg or browse to ffmpeg.exe.")
        ffmpegExecutable = path
        return path
    }

    fun export(
        input: File,
        outputDirectory: File,
        options: ExportOptions,
        batchIndex: Int,
        batchTotal: Int,
        onProcess: (Process?) -> Unit,
        onProgress: (Float) -> Unit,
        onLog: (String) -> Unit,
        shouldCancel: () -> Boolean = { false }
    ): ExportResult {
        val ffmpeg = resolveExecutable()
        require(input.isFile) { "Source video is unavailable: ${input.absolutePath}" }
        require(outputDirectory.isDirectory) { "Output folder is unavailable." }
        require(options.logo == null || options.logo.isFile) { "Selected logo image is unavailable." }
        require(options.introOutroPhoto == null || options.introOutroPhoto.isFile) {
            "Selected intro/outro photo is unavailable."
        }

        val output = createOutputFile(input, outputDirectory, batchIndex)
        val staging = try {
            Files.createTempFile(outputDirectory.toPath(), ".kt-export-", ".partial.mp4").toFile()
        } catch (error: Exception) {
            return ExportResult(false, message = "Could not create output file: ${error.message}")
        }
        val temporaryTextFiles = mutableListOf<File>()
        try {
            val metadata = readMetadata(ffmpeg, input, onLog)
            val photoDuration = options.introOutroDurationSeconds.coerceIn(1, 15)
            val startsWithPhoto = options.introOutroPhoto != null &&
                options.introOutroPosition in setOf("Start", "Both")
            val endsWithPhoto = options.introOutroPhoto != null &&
                options.introOutroPosition in setOf("End", "Both")
            val hasPhoto = startsWithPhoto || endsWithPhoto
            if (hasPhoto && metadata == null) {
                error(
                    "FFprobe is required to match the intro/outro photo to the video. " +
                        "Install FFmpeg with ffprobe.exe beside it."
                )
            }

            var nextInputIndex = 1
            val logoIndex = if (options.logo != null) nextInputIndex++ else null
            val introIndex = if (startsWithPhoto) nextInputIndex++ else null
            val outroIndex = if (endsWithPhoto) nextInputIndex++ else null
            val indexes = OverlayInputIndexes(logoIndex, introIndex, outroIndex)
            val filter = FfmpegFilterGraph.build(options, metadata, indexes, temporaryTextFiles)
            val outputDuration = (metadata?.durationSeconds ?: 0.0) +
                (if (startsWithPhoto) photoDuration else 0) +
                (if (endsWithPhoto) photoDuration else 0)
            val hardwareEncoder = selectHardwareEncoder(ffmpeg, options, onLog)
            val encoders = if (hardwareEncoder == null) {
                listOf(cpuEncoder(options))
            } else {
                listOf(hardwareEncoder, cpuEncoder(options))
            }

            onLog("[$batchIndex/$batchTotal] ${input.name}")
            encoders.forEachIndexed { index, encoder ->
                if (shouldCancel()) {
                    return ExportResult(false, message = "Export was cancelled.", cancelled = true)
                }
                if (index > 0) {
                    onLog("Hardware encoding was unavailable; retrying with the CPU encoder.")
                    staging.delete()
                    onProgress(0f)
                } else if (encoder.hardwareAccelerated) {
                    onLog("Using ${encoder.name} hardware encoding.")
                } else {
                    onLog("Using ${encoder.name} CPU encoding.")
                }

                val command = buildCommand(
                    ffmpeg = ffmpeg,
                    input = input,
                    output = staging,
                    options = options,
                    filter = filter,
                    encoder = encoder,
                    outputDuration = outputDuration
                )
                val attempt = runEncoder(
                    command = command,
                    outputDuration = outputDuration,
                    onProcess = onProcess,
                    onProgress = onProgress,
                    shouldCancel = shouldCancel
                )
                if (attempt.cancelled || shouldCancel()) {
                    return ExportResult(
                        false,
                        message = "Export was cancelled.",
                        cancelled = true,
                        encoder = encoder.name
                    )
                }
                if (attempt.exitCode == 0 && staging.isFile && staging.length() > 0L) {
                    Files.move(staging.toPath(), output.toPath())
                    onProgress(1f)
                    onLog("Saved: ${output.name} · ${encoder.name}")
                    return ExportResult(true, output, encoder = encoder.name)
                }
                if (encoder.hardwareAccelerated) hardwareEncoderFailed = true
                if (!encoder.hardwareAccelerated || index == encoders.lastIndex) {
                    val details = attempt.errorLines.joinToString("\n").ifBlank {
                        "FFmpeg exited with code ${attempt.exitCode}."
                    }
                    return ExportResult(
                        false,
                        message = details.takeLast(2500),
                        encoder = encoder.name
                    )
                }
            }
            return ExportResult(false, message = "No video encoder was available.")
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            return ExportResult(false, message = "Export was cancelled.", cancelled = true)
        } catch (error: Exception) {
            return ExportResult(
                false,
                message = error.message ?: error.javaClass.simpleName
            )
        } finally {
            staging.delete()
            temporaryTextFiles.forEach(File::delete)
            onProcess(null)
        }
    }

    private fun buildCommand(
        ffmpeg: File,
        input: File,
        output: File,
        options: ExportOptions,
        filter: String,
        encoder: VideoEncoder,
        outputDuration: Double
    ): List<String> = buildList {
        add(ffmpeg.absolutePath)
        addAll(listOf("-hide_banner", "-nostdin", "-y", "-filter_complex_threads", "2", "-i", input.absolutePath))
        options.logo?.let { addAll(listOf("-i", it.absolutePath)) }
        val photoDuration = options.introOutroDurationSeconds.coerceIn(1, 15)
        val photoFrameRate = options.frameRate.takeIf { it == "30 FPS" || it == "60 FPS" }
            ?.substringBefore(' ')?.toIntOrNull() ?: 30
        val photo = options.introOutroPhoto
        if (photo != null && options.introOutroPosition in setOf("Start", "Both")) {
            addAll(listOf("-loop", "1", "-framerate", photoFrameRate.toString(), "-t", photoDuration.toString(), "-i", photo.absolutePath))
        }
        if (photo != null && options.introOutroPosition in setOf("End", "Both")) {
            addAll(listOf("-loop", "1", "-framerate", photoFrameRate.toString(), "-t", photoDuration.toString(), "-i", photo.absolutePath))
        }
        addAll(
            listOf(
                "-filter_complex", filter,
                "-map", "[outv]",
                "-map", "0:a?",
                "-c:v", encoder.name
            )
        )
        addAll(encoder.arguments)
        addAll(listOf("-threads:v", "${Runtime.getRuntime().availableProcessors().coerceIn(1, 8)}", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k"))
        if (outputDuration > 0.0 && outputDuration.isFinite()) {
            addAll(listOf("-t", outputDuration.toString()))
        }
        if (photo != null && options.introOutroPosition in setOf("Start", "Both")) {
            addAll(listOf("-af", "asetpts=PTS+${photoDuration}/TB"))
        }
        if (options.frameRate == "30 FPS" || options.frameRate == "60 FPS") {
            addAll(listOf("-r", options.frameRate.substringBefore(' ')))
        }
        addAll(
            listOf(
                "-movflags", "+faststart",
                "-progress", "pipe:1",
                "-nostats",
                output.absolutePath
            )
        )
    }

    private fun runEncoder(
        command: List<String>,
        outputDuration: Double,
        onProcess: (Process?) -> Unit,
        onProgress: (Float) -> Unit,
        shouldCancel: () -> Boolean
    ): EncoderAttempt {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .start()
        onProcess(process)
        var lastOutTime = 0.0
        val lastAdvance = AtomicLong(System.nanoTime())
        val stalled = AtomicBoolean(false)
        val watchdog = Thread({
            try {
                while (process.isAlive) {
                    Thread.sleep(1000)
                    if (shouldCancel()) {
                        process.destroyForcibly()
                    } else if (System.nanoTime() - lastAdvance.get() > TimeUnit.SECONDS.toNanos(90)) {
                        stalled.set(true)
                        process.destroyForcibly()
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }, "ffmpeg-export-watchdog").apply { isDaemon = true; start() }
        val errorLines = ArrayDeque<String>()
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { rawLine ->
                    if (shouldCancel()) {
                        process.destroyForcibly()
                        return@forEach
                    }
                    val line = rawLine.trim()
                    if (line.startsWith("out_time_ms=")) {
                        val time = line.substringAfter('=').toDoubleOrNull()?.div(1_000_000.0) ?: lastOutTime
                        if (time > lastOutTime) lastAdvance.set(System.nanoTime())
                        lastOutTime = time
                        if (outputDuration > 0.0) {
                            onProgress((lastOutTime / outputDuration).coerceIn(0.0, 0.99).toFloat())
                        }
                    } else if (line.isNotEmpty() && !line.contains('=')) {
                        errorLines.addLast(line)
                        while (errorLines.size > 40) errorLines.removeFirst()
                    }
                }
            }
            val exitCode = process.waitFor()
            if (stalled.get()) errorLines.addLast("FFmpeg stopped after 90 seconds without export progress.")
            return EncoderAttempt(exitCode, errorLines.toList(), shouldCancel())
        } finally {
            watchdog.interrupt()
            if (process.isAlive) process.destroyForcibly()
            onProcess(null)
        }
    }

    private fun selectHardwareEncoder(
        ffmpeg: File,
        options: ExportOptions,
        onLog: (String) -> Unit
    ): VideoEncoder? {
        if (options.encoderPreference == "CPU" || hardwareEncoderFailed) return null
        if (hardwareEncoderChecked) return cachedHardwareEncoder
        hardwareEncoderChecked = true
        val process = try {
            ProcessBuilder(ffmpeg.absolutePath, "-hide_banner", "-encoders")
                .redirectErrorStream(true)
                .start()
        } catch (error: Exception) {
            onLog("Could not check hardware encoders: ${error.message ?: error.javaClass.simpleName}")
            return null
        }
        val encoderOutput = CompletableFuture.supplyAsync {
            process.inputStream.bufferedReader().use { it.readText() }
        }
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            onLog("Hardware encoder detection timed out; using the CPU encoder.")
            return null
        }
        val output = encoderOutput.get(5, TimeUnit.SECONDS)
        if (process.exitValue() != 0) {
            onLog("FFmpeg could not list encoders; using the CPU encoder.")
            return null
        }
        val hardwareProfile = when (options.speedPreset) {
            "Balanced" -> Triple("p4", "medium", "balanced")
            "High quality" -> Triple("p7", "slow", "quality")
            else -> Triple("p1", "veryfast", "speed")
        }
        val quality = when (options.speedPreset) {
            "Balanced" -> 20
            "High quality" -> 18
            else -> 23
        }
        val candidates = buildList {
            if (output.contains("h264_nvenc")) add(VideoEncoder(
                "h264_nvenc",
                listOf("-preset", hardwareProfile.first, "-cq", quality.toString(), "-b:v", "0"),
                hardwareAccelerated = true
            ))
            if (output.contains("h264_qsv")) add(VideoEncoder(
                "h264_qsv",
                listOf(
                    "-preset", hardwareProfile.second,
                    "-global_quality", when (options.speedPreset) {
                        "Balanced" -> "23"
                        "High quality" -> "20"
                        else -> "26"
                    }
                ),
                hardwareAccelerated = true
            ))
            if (output.contains("h264_amf")) add(VideoEncoder(
                "h264_amf",
                listOf(
                    "-quality", hardwareProfile.third,
                    "-rc", "cqp",
                    "-qp_i", (quality - 1).toString(),
                    "-qp_p", quality.toString(),
                    "-qp_b", (quality + 2).toString()
                ),
                hardwareAccelerated = true
            ))
        }
        return candidates.firstOrNull { encoder ->
            val probe = try {
                ProcessBuilder(
                    listOf(ffmpeg.absolutePath, "-hide_banner", "-nostdin", "-loglevel", "error",
                        "-f", "lavfi", "-i", "color=size=256x144:rate=30", "-frames:v", "1", "-c:v", encoder.name) +
                        encoder.arguments + listOf("-f", "null", "-")
                ).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start()
            } catch (_: Exception) {
                return@firstOrNull false
            }
            val completed = probe.waitFor(8, TimeUnit.SECONDS)
            if (!completed) probe.destroyForcibly()
            completed && probe.exitValue() == 0
        }.also {
            cachedHardwareEncoder = it
            if (it == null) onLog("No usable hardware H.264 encoder found; using the CPU encoder.")
        }
    }

    private fun cpuEncoder(options: ExportOptions): VideoEncoder {
        val settings = when (options.speedPreset) {
            "Balanced" -> "veryfast" to "20"
            "High quality" -> "slow" to "18"
            else -> "ultrafast" to "23"
        }
        return VideoEncoder(
            "libx264",
            listOf("-preset", settings.first, "-crf", settings.second),
            hardwareAccelerated = false
        )
    }

    private fun readMetadata(
        ffmpeg: File,
        input: File,
        onLog: (String) -> Unit
    ): VideoMetadata? {
        val ffprobeName = if (isWindows()) "ffprobe.exe" else "ffprobe"
        val ffprobe = File(ffmpeg.parentFile, ffprobeName).takeIf(File::isFile)
            ?: findOnPath(ffprobeName)
        if (ffprobe == null) {
            onLog("FFprobe was not found; export progress may be unavailable.")
            return null
        }
        val process = try {
            ProcessBuilder(
                ffprobe.absolutePath,
                "-v", "error",
                "-select_streams", "v:0",
                "-show_entries",
                "stream=width,height,avg_frame_rate:stream_tags=rotate:stream_side_data=rotation:format=duration",
                "-of", "default=noprint_wrappers=1",
                input.absolutePath
            ).redirectErrorStream(true).start()
        } catch (error: Exception) {
            onLog("Could not read video metadata: ${error.message ?: error.javaClass.simpleName}")
            return null
        }
        val metadataOutput = CompletableFuture.supplyAsync {
            process.inputStream.bufferedReader().use { it.readLines() }
        }
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            onLog("FFprobe timed out; continuing without metadata.")
            return null
        }
        val lines = metadataOutput.get(5, TimeUnit.SECONDS)
        if (process.exitValue() != 0) {
            onLog("FFprobe could not read this video's metadata.")
            return null
        }
        val values = lines.mapNotNull { line ->
            val separator = line.indexOf('=')
            if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 1)
        }.toMap()
        val width = values["width"]?.toIntOrNull()
        val height = values["height"]?.toIntOrNull()
        if (width == null || height == null || width <= 0 || height <= 0) {
            onLog("FFprobe did not return valid video dimensions.")
            return null
        }
        val rotation = (values["rotation"] ?: values["TAG:rotate"])
            ?.toIntOrNull()?.let { ((it % 360) + 360) % 360 } ?: 0
        val (orientedWidth, orientedHeight) = if (rotation == 90 || rotation == 270) {
            height to width
        } else {
            width to height
        }
        val frameRate = parseFrameRate(values["avg_frame_rate"])
        return VideoMetadata(
            width = orientedWidth,
            height = orientedHeight,
            frameRate = frameRate,
            durationSeconds = values["duration"]?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        )
    }

    private fun parseFrameRate(value: String?): Double {
        if (value.isNullOrBlank()) return 30.0
        val parts = value.split('/')
        if (parts.size == 2) {
            val numerator = parts[0].toDoubleOrNull() ?: return 30.0
            val denominator = parts[1].toDoubleOrNull() ?: return 30.0
            return if (denominator > 0.0) (numerator / denominator).coerceIn(1.0, 120.0) else 30.0
        }
        return value.toDoubleOrNull()?.coerceIn(1.0, 120.0) ?: 30.0
    }

    private fun findOnPath(name: String): File? = System.getenv("PATH").orEmpty()
        .split(File.pathSeparator)
        .map { File(it, name) }
        .firstOrNull(File::isFile)

    private fun createOutputFile(input: File, directory: File, index: Int): File {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val base = input.nameWithoutExtension
        var suffix = index
        var output: File
        do {
            output = File(
                directory,
                "${base}_edited_${timestamp}_${suffix.toString().padStart(3, '0')}.mp4"
            )
            suffix++
        } while (output.exists())
        return output
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
}

internal fun bundledFfmpegExecutable(
    resourceDirectories: List<File> = applicationResourceDirectories()
): File? {
    val executableName = if (System.getProperty("os.name").startsWith("Windows", true)) {
        "ffmpeg.exe"
    } else {
        "ffmpeg"
    }
    return resourceDirectories
        .flatMap { directory ->
            listOf(
                File(directory, "FFmpeg/bin/$executableName"),
                File(directory, "bin/$executableName")
            )
        }
        .firstOrNull(File::isFile)
}

private val ffmpegExtractionMonitor = Any()

internal fun extractBundledFfmpegExecutable(): File? =
    extractBundledFfmpegExecutable(
        ffmpegDirectory = localFfmpegDirectory(),
        resource = { path -> FfmpegExporter::class.java.getResourceAsStream(path) }
    )

internal fun extractBundledFfmpegExecutable(
    ffmpegDirectory: File,
    resource: (String) -> InputStream?
): File? {
    if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return null

    val manifest = resource("/ffmpeg/manifest.properties")?.bufferedReader()?.use {
        Properties().apply { load(it) }
    } ?: return null
    val version = manifest.getProperty("version")?.takeIf(String::isNotBlank) ?: return null
    val expectedFfmpegHash = manifest.getProperty("ffmpeg.sha256")
        ?: error("Bundled FFmpeg checksum is missing.")
    val expectedFfprobeHash = manifest.getProperty("ffprobe.sha256")
        ?: error("Bundled FFprobe checksum is missing.")
    val binDirectory = File(ffmpegDirectory, "bin")
    val executable = File(binDirectory, "ffmpeg.exe")
    val ffprobe = File(binDirectory, "ffprobe.exe")
    val installedVersion = File(ffmpegDirectory, "version.txt")

    synchronized(ffmpegExtractionMonitor) {
        check(ffmpegDirectory.mkdirs() || ffmpegDirectory.isDirectory) {
            "Could not create the bundled FFmpeg folder: ${ffmpegDirectory.absolutePath}"
        }
        val lockFile = File(ffmpegDirectory, ".install.lock")
        FileChannel.open(
            lockFile.toPath(),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE
        ).use { channel ->
            channel.lock().use {
                if (installedVersion.isFile &&
                    installedVersion.readText().trim() == version &&
                    hasSha256(executable, expectedFfmpegHash) &&
                    hasSha256(ffprobe, expectedFfprobeHash)
                ) {
                    return executable
                }

                val stagingDirectory = Files.createTempDirectory(
                    ffmpegDirectory.toPath(),
                    ".ffmpeg-install-"
                ).toFile()
                try {
                    val stagedFfmpeg = File(stagingDirectory, "bin/ffmpeg.exe")
                    val stagedFfprobe = File(stagingDirectory, "bin/ffprobe.exe")
                    copyBundledResource(resource, "/ffmpeg/bin/ffmpeg.exe", stagedFfmpeg)
                    copyBundledResource(resource, "/ffmpeg/bin/ffprobe.exe", stagedFfprobe)
                    check(hasSha256(stagedFfmpeg, expectedFfmpegHash)) {
                        "Bundled ffmpeg.exe failed its integrity check."
                    }
                    check(hasSha256(stagedFfprobe, expectedFfprobeHash)) {
                        "Bundled ffprobe.exe failed its integrity check."
                    }

                    moveAtomically(stagedFfmpeg, executable)
                    moveAtomically(stagedFfprobe, ffprobe)
                    copyBundledResource(resource, "/ffmpeg/LICENSE", File(ffmpegDirectory, "LICENSE"))
                    copyBundledResource(resource, "/ffmpeg/README.txt", File(ffmpegDirectory, "README.txt"))
                    copyBundledResource(
                        resource,
                        "/ffmpeg/source/ffmpeg-9.1.tar.xz",
                        File(ffmpegDirectory, "source/ffmpeg-9.1.tar.xz")
                    )
                    val stagedVersion = File(stagingDirectory, "version.txt").apply {
                        writeText(version)
                    }
                    moveAtomically(stagedVersion, installedVersion)
                } finally {
                    stagingDirectory.deleteRecursively()
                }
            }
        }
    }
    return executable
}

private fun localFfmpegDirectory(): File {
    val localAppData = System.getenv("LOCALAPPDATA")
        ?.takeIf(String::isNotBlank)
        ?.let(::File)
        ?: File(System.getProperty("user.home"), "AppData/Local")
    return File(localAppData, "KT Video Logo Editor/FFmpeg")
}

private fun copyBundledResource(
    resource: (String) -> InputStream?,
    path: String,
    destination: File
) {
    val input = resource(path)
        ?: error("Bundled FFmpeg resource is missing: $path")
    check(destination.parentFile.mkdirs() || destination.parentFile.isDirectory) {
        "Could not create the bundled FFmpeg folder: ${destination.parentFile.absolutePath}"
    }
    input.use { Files.copy(it, destination.toPath(), StandardCopyOption.REPLACE_EXISTING) }
}

private fun hasSha256(file: File, expectedHash: String): Boolean {
    if (!file.isFile) return false
    val digest = MessageDigest.getInstance("SHA-256")
    Files.newInputStream(file.toPath()).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
    return actualHash.equals(expectedHash, ignoreCase = true)
}

private fun moveAtomically(source: File, destination: File) {
    try {
        Files.move(
            source.toPath(),
            destination.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
        )
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

private fun applicationResourceDirectories(): List<File> = buildList {
    System.getProperty("compose.application.resources.dir")
        ?.takeIf(String::isNotBlank)
        ?.let { add(File(it)) }

    val codeSource = FfmpegExporter::class.java.protectionDomain?.codeSource?.location
    if (codeSource != null) {
        val location = File(codeSource.toURI())
        val applicationDirectory = if (location.isFile) location.parentFile else location
        if (applicationDirectory != null) {
            add(applicationDirectory)
            applicationDirectory.parentFile?.let(::add)
        }
    }

    add(File(System.getProperty("user.dir")))
}.distinctBy { it.absolutePath }
