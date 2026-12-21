package com.khantthuhein.ktvideo

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ExportOptions(
    val logo: File?,
    val logoPosition: String,
    val logoSizePercent: Float,
    val tickerText: String?,
    val tickerSizePercent: Float,
    val watermarkText: String?,
    val watermarkSizePercent: Float,
    val watermarkOpacityPercent: Float,
    val resolution: String
)

data class ExportResult(
    val success: Boolean,
    val output: File? = null,
    val message: String = ""
)

class FfmpegExporter(private val configuredPath: String) {
    private var ffmpegExecutable: File? = null

    fun resolveExecutable(): File {
        ffmpegExecutable?.takeIf(File::isFile)?.let { return it }
        val configured = configuredPath.trim()
        if (configured.isNotEmpty()) {
            val file = File(configured)
            require(file.isFile) { "ffmpeg.exe was not found at: $configured" }
            ffmpegExecutable = file
            return file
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
        onLog: (String) -> Unit
    ): ExportResult {
        val ffmpeg = resolveExecutable()
        require(input.isFile) { "Source video is unavailable: ${input.absolutePath}" }
        require(outputDirectory.isDirectory) { "Output folder is unavailable." }
        require(options.logo == null || options.logo.isFile) { "Selected logo image is unavailable." }

        val output = createOutputFile(input, outputDirectory, batchIndex)
        val temporaryTextFiles = mutableListOf<File>()
        try {
            val durationSeconds = readDuration(ffmpeg, input)
            val filter = buildFilterGraph(
                logo = options.logo,
                logoPosition = options.logoPosition,
                logoSizePercent = options.logoSizePercent,
                tickerText = options.tickerText,
                tickerSizePercent = options.tickerSizePercent,
                watermarkText = options.watermarkText,
                watermarkSizePercent = options.watermarkSizePercent,
                watermarkOpacityPercent = options.watermarkOpacityPercent,
                resolution = options.resolution,
                temporaryTextFiles = temporaryTextFiles
            )
            val command = buildList {
                add(ffmpeg.absolutePath)
                addAll(listOf("-hide_banner", "-y", "-i", input.absolutePath))
                if (options.logo != null) addAll(listOf("-i", options.logo.absolutePath))
                addAll(
                    listOf(
                        "-filter_complex", filter,
                        "-map", "[outv]",
                        "-map", "0:a?",
                        "-c:v", "libx264",
                        "-preset", "veryfast",
                        "-crf", "19",
                        "-pix_fmt", "yuv420p",
                        "-c:a", "aac",
                        "-b:a", "192k",
                        "-movflags", "+faststart",
                        "-progress", "pipe:1",
                        "-nostats",
                        output.absolutePath
                    )
                )
            }

            onLog("[$batchIndex/$batchTotal] ${input.name}")
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            onProcess(process)
            var lastOutTime = 0.0
            val errorLines = ArrayDeque<String>()
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { rawLine ->
                    val line = rawLine.trim()
                    if (line.startsWith("out_time_ms=")) {
                        lastOutTime = line.substringAfter('=').toDoubleOrNull()
                            ?.div(1_000_000.0) ?: lastOutTime
                        if (durationSeconds > 0) {
                            onProgress((lastOutTime / durationSeconds).coerceIn(0.0, 0.99).toFloat())
                        }
                    } else if (line.isNotEmpty() && !line.contains('=')) {
                        errorLines.addLast(line)
                        while (errorLines.size > 40) errorLines.removeFirst()
                    }
                }
            }
            val exitCode = process.waitFor()
            onProcess(null)
            if (exitCode != 0 || !output.isFile || output.length() == 0L) {
                output.delete()
                val detail = errorLines.joinToString("\n").ifBlank {
                    "FFmpeg exited with code $exitCode."
                }
                return ExportResult(false, message = detail.takeLast(2500))
            }
            onProgress(1f)
            onLog("Saved: ${output.name}")
            return ExportResult(true, output)
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            output.delete()
            return ExportResult(false, message = "Export was cancelled.")
        } catch (error: Exception) {
            output.delete()
            return ExportResult(
                false,
                message = error.message ?: error.javaClass.simpleName
            )
        } finally {
            temporaryTextFiles.forEach(File::delete)
            onProcess(null)
        }
    }

    private fun readDuration(ffmpeg: File, input: File): Double {
        val ffprobeName = if (isWindows()) "ffprobe.exe" else "ffprobe"
        val ffprobe = File(ffmpeg.parentFile, ffprobeName).takeIf(File::isFile)
            ?: findOnPath(ffprobeName)
            ?: return 0.0
        return try {
            val process = ProcessBuilder(
                ffprobe.absolutePath,
                "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                input.absolutePath
            ).redirectErrorStream(true).start()
            val value = process.inputStream.bufferedReader().readText().trim().toDoubleOrNull()
            if (process.waitFor(10, TimeUnit.SECONDS)) value ?: 0.0 else {
                process.destroyForcibly()
                0.0
            }
        } catch (_: Exception) {
            0.0
        }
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
            output = File(directory, "${base}_edited_${timestamp}_${suffix.toString().padStart(3, '0')}.mp4")
            suffix++
        } while (output.exists())
        return output
    }

    companion object {
        internal fun buildFilterGraph(
            logo: File?,
            logoPosition: String,
            logoSizePercent: Float,
            tickerText: String?,
            tickerSizePercent: Float,
            watermarkText: String?,
            watermarkSizePercent: Float,
            watermarkOpacityPercent: Float,
            resolution: String,
            temporaryTextFiles: MutableList<File>
        ): String {
            val filters = mutableListOf<String>()
            val edge = when (resolution) {
                "1080p" -> 1920
                "720p" -> 1280
                else -> 0
            }
            val scaleFilter = if (edge > 0) {
                "scale=w=$edge:h=$edge:force_original_aspect_ratio=decrease:" +
                    "force_divisible_by=2:flags=lanczos"
            } else {
                "null"
            }

            if (logo == null) {
                filters.add("[0:v]$scaleFilter[base]")
            } else {
                filters.add("[0:v]$scaleFilter[base0]")
                val size = (logoSizePercent.coerceIn(5f, 30f) / 100f)
                filters.add(
                    "[1:v][base0]scale2ref=w='min(iw,main_w*$size)':" +
                        "h='min(ih,main_h*0.30)':" +
                        "force_original_aspect_ratio=decrease:flags=lanczos[logo][base]"
                )
                filters.add("[base][logo]overlay=${logoCoordinates(logoPosition)}[logoout]")
            }

            var videoLabel = if (logo == null) "base" else "logoout"
            if (!tickerText.isNullOrBlank()) {
                val textFile = createTextFile("kt_ticker_", tickerText)
                temporaryTextFiles.add(textFile)
                val size = (tickerSizePercent.coerceIn(1f, 10f) / 100f)
                filters.add(
                    "[$videoLabel]drawtext=${drawTextBase(textFile)}:" +
                        "fontsize=h*$size:fontcolor=white:borderw=2:bordercolor=black:" +
                        "box=1:boxcolor=black@0.60:boxborderw=6:" +
                        "x=w-mod(t*150\\,w+text_w):y=h-th-h*0.025[tickerout]"
                )
                videoLabel = "tickerout"
            }
            if (!watermarkText.isNullOrBlank()) {
                val textFile = createTextFile("kt_watermark_", watermarkText)
                temporaryTextFiles.add(textFile)
                val size = (watermarkSizePercent.coerceIn(1f, 8f) / 100f)
                val opacity = (watermarkOpacityPercent.coerceIn(15f, 100f) / 100f)
                filters.add(
                    "[$videoLabel]drawtext=${drawTextBase(textFile)}:" +
                        "fontsize=h*$size:fontcolor=white@$opacity:borderw=2:" +
                        "bordercolor=black@0.7:x=w-tw-24:y=h-th-24[outv]"
                )
                videoLabel = "outv"
            }
            if (videoLabel != "outv") filters.add("[$videoLabel]null[outv]")
            return filters.joinToString(";")
        }

        private fun drawTextBase(file: File): String {
            val font = File("C:/Windows/Fonts/arial.ttf")
            val fontOption = if (font.isFile) {
                "fontfile='${escapeFilterPath(font)}':"
            } else {
                ""
            }
            return "${fontOption}textfile='${escapeFilterPath(file)}':reload=0:expansion=none"
        }

        private fun escapeFilterPath(file: File): String = file.absolutePath
            .replace("\\", "/")
            .replace(":", "\\:")
            .replace("'", "\\'")
            .replace(",", "\\,")
            .replace("[", "\\[")
            .replace("]", "\\]")

        private fun logoCoordinates(position: String): String = when (position) {
            "Top left" -> "x=main_w*0.025:y=main_h*0.025"
            "Bottom left" -> "x=main_w*0.025:y=main_h-overlay_h-main_h*0.025"
            "Bottom right" -> "x=main_w-overlay_w-main_w*0.025:y=main_h-overlay_h-main_h*0.025"
            else -> "x=main_w-overlay_w-main_w*0.025:y=main_h*0.025"
        }

        private fun createTextFile(prefix: String, text: String): File {
            val file = Files.createTempFile(prefix, ".txt").toFile()
            file.writeText(text, StandardCharsets.UTF_8)
            return file
        }

        private fun isWindows(): Boolean =
            System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    }
}
