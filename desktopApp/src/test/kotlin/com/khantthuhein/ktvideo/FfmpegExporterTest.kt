package com.khantthuhein.ktvideo

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

class FfmpegExporterTest {
    @Test
    fun buildsBrandingAndIntroOutroGraphWithEscapedTextFiles() {
        val textFiles = mutableListOf<File>()
        try {
            val graph = FfmpegFilterGraph.build(
                options = ExportOptions(
                    logo = File("brand.png"),
                    logoPosition = "Bottom right",
                    logoSizePercent = 18f,
                    introOutroPhoto = File("title-card.png"),
                    introOutroPosition = "Both",
                    introOutroDurationSeconds = 5,
                    tickerText = "Hello, world",
                    tickerSizePercent = 6f,
                    tickerDirection = "Left to right",
                    tickerPosition = "Top",
                    tickerSpeedSeconds = 12f,
                    tickerRepeatCount = 3,
                    tickerIntervalSeconds = 2,
                    tickerColor = "Yellow",
                    tickerStyle = "Outline",
                    watermarkText = "KT Studio",
                    watermarkSizePercent = 3f,
                    watermarkOpacityPercent = 70f,
                    watermarkMotion = "Corner to Corner",
                    watermarkSpeedSeconds = 4f,
                    resolution = "1080p"
                ),
                metadata = VideoMetadata(3840, 2160, 30.0, 24.0),
                inputIndexes = OverlayInputIndexes(1, 2, 3),
                temporaryTextFiles = textFiles
            )

            assertContains(graph, "[0:v]scale=1920:1080")
            assertContains(graph, "overlay=x=main_w-overlay_w-main_w*0.025")
            assertContains(graph, "fontcolor=yellow")
            assertContains(graph, "borderw=3:bordercolor=black@0.95")
            assertContains(graph, "mod(t\\,14.0)")
            assertContains(graph, "floor(t/4.0)")
            assertContains(graph, "concat=n=3:v=1:a=0[outv]")
            assertEquals(2, textFiles.size)
            assertTrue(textFiles.all(File::isFile))
            assertEquals(listOf("Hello, world", "KT Studio"), textFiles.map(File::readText))
            assertTrue(!graph.contains("Hello, world"))
        } finally {
            textFiles.forEach(File::delete)
        }
    }

    @Test
    fun supportsVideoWithoutOverlaysOrProbeMetadata() {
        val graph = FfmpegFilterGraph.build(
            options = ExportOptions(logo = null, logoPosition = "Top right", logoSizePercent = 14f),
            metadata = null,
            inputIndexes = OverlayInputIndexes(logo = null, introPhoto = null, outroPhoto = null),
            temporaryTextFiles = mutableListOf()
        )

        assertEquals("[0:v]null[base];[base]format=yuv420p[outv]", graph)
    }

    @Test
    fun scalesWithoutUpscalingAndPreservesPortraitOrientation() {
        assertEquals(1920 to 1080, FfmpegFilterGraph.outputDimensions(3840, 2160, "1080p"))
        assertEquals(1080 to 1920, FfmpegFilterGraph.outputDimensions(1080, 1920, "1080p"))
        assertEquals(640 to 480, FfmpegFilterGraph.outputDimensions(640, 480, "720p"))
    }

    @Test
    fun avoidsRescalingOriginalVideoAndBoundsLogoToFrame() {
        val graph = FfmpegFilterGraph.build(
            options = ExportOptions(
                logo = File("logo.png"), logoPosition = "Bottom right", logoSizePercent = 15f
            ),
            metadata = VideoMetadata(1280, 720, 30.0, 10.0),
            inputIndexes = OverlayInputIndexes(1, null, null),
            temporaryTextFiles = mutableListOf()
        )
        assertContains(graph, "[0:v]setsar=1[base]")
        assertContains(graph, "scale=w='max(1,min(192,216*iw/ih))'")
        assertContains(graph, "[base][logo]overlay=")
    }

    @Test
    fun rendersSelectedLogoThroughoutVideoWhenConfigured() {
        val binary = System.getenv("FFMPEG_TEST_BINARY")
        assumeTrue(!binary.isNullOrBlank() && File(binary).isFile)
        val ffmpeg = File(binary!!).absoluteFile
        val directory = Files.createTempDirectory("kt-logo-pixels-").toFile()
        try {
            val input = File(directory, "black.mp4")
            val logo = File(directory, "small-logo.png")
            val output = File(directory, "output").apply { mkdirs() }
            val image = java.awt.image.BufferedImage(12, 12, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            val graphics = image.createGraphics()
            graphics.color = java.awt.Color.RED
            graphics.fillRect(0, 0, 12, 12)
            graphics.dispose()
            javax.imageio.ImageIO.write(image, "png", logo)
            runProcess(listOf(ffmpeg.absolutePath, "-hide_banner", "-loglevel", "error", "-y",
                "-f", "lavfi", "-i", "color=black:size=320x180:rate=30:duration=2",
                "-c:v", "libx264", "-preset", "ultrafast", "-threads:v", "4", "-pix_fmt", "yuv420p", input.absolutePath))
            val result = FfmpegExporter(ffmpeg.absolutePath).export(
                input, output, ExportOptions(logo, "Top right", 20f, encoderPreference = "CPU"),
                1, 1, {}, {}, {}
            )
            assertTrue(result.success, result.message)
            for (time in listOf("0.1", "1.5")) {
                val frame = File(directory, "frame-$time.png")
                runProcess(listOf(ffmpeg.absolutePath, "-hide_banner", "-loglevel", "error", "-y",
                    "-ss", time, "-i", result.output!!.absolutePath, "-frames:v", "1", "-threads:v", "1", frame.absolutePath))
                val pixel = java.awt.Color(javax.imageio.ImageIO.read(frame).getRGB(285, 31))
                assertTrue(pixel.red > 150 && pixel.red > pixel.green * 2, "Logo missing at $time seconds: $pixel")
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun findsFfmpegInPackagedApplicationResources() {
        val appDirectory = Files.createTempDirectory("kt-video-app-resources-").toFile()
        try {
            val executableName = if (System.getProperty("os.name").startsWith("Windows", true)) {
                "ffmpeg.exe"
            } else {
                "ffmpeg"
            }
            val bundledExecutable = File(appDirectory, "FFmpeg/bin/$executableName")
            bundledExecutable.parentFile.mkdirs()
            bundledExecutable.writeText("test")

            assertEquals(bundledExecutable, bundledFfmpegExecutable(listOf(appDirectory)))
        } finally {
            appDirectory.deleteRecursively()
        }
    }

    @Test
    fun repairsIncompleteBundledFfmpegInstallation() {
        assumeTrue(
            System.getProperty("os.name").startsWith("Windows", ignoreCase = true),
            "The bundled Windows executables can only be verified on Windows."
        )
        val installDirectory = Files.createTempDirectory("kt-video-ffmpeg-install-").toFile()
        try {
            val binDirectory = File(installDirectory, "bin").apply { mkdirs() }
            File(binDirectory, "ffmpeg.exe").writeBytes(ByteArray(1024) { 0x4D })
            File(binDirectory, "ffprobe.exe").writeText("incomplete")
            File(installDirectory, "version.txt").writeText("9.1")

            val executable = extractBundledFfmpegExecutable(installDirectory) { path ->
                FfmpegExporter::class.java.getResourceAsStream(path)
            }
            assertTrue(executable?.isFile == true)

            val process = ProcessBuilder(executable!!.absolutePath, "-version")
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals(0, process.waitFor(), output)
            assertContains(output, "ffmpeg version 9.1")
            assertTrue(File(binDirectory, "ffprobe.exe").length() > 100L * 1024 * 1024)
        } finally {
            installDirectory.deleteRecursively()
        }
    }

    @Test
    fun rendersBatchCompositionWithFfmpegWhenConfigured() {
        val ffmpegPath = System.getenv("FFMPEG_TEST_BINARY")
        assumeTrue(
            !ffmpegPath.isNullOrBlank() && File(ffmpegPath).isFile,
            "Set FFMPEG_TEST_BINARY to run the local FFmpeg integration test."
        )
        val ffmpeg = File(ffmpegPath!!).absoluteFile
        val workDirectory = Files.createTempDirectory("kt-video-export-test-").toFile()
        try {
            val input = File(workDirectory, "sample.mp4")
            val logo = File(workDirectory, "logo.png")
            val photo = File(workDirectory, "title-card.png")
            val outputDirectory = File(workDirectory, "output").apply { mkdirs() }

            runProcess(
                listOf(
                    ffmpeg.absolutePath, "-hide_banner", "-loglevel", "error", "-y",
                    "-f", "lavfi", "-i", "testsrc2=size=320x180:rate=30:duration=2",
                    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=2",
                    "-shortest", "-c:v", "libx264", "-preset", "ultrafast", "-crf", "30",
                    "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "64k", input.absolutePath
                )
            )
            runProcess(
                listOf(
                    ffmpeg.absolutePath, "-hide_banner", "-loglevel", "error", "-y",
                    "-f", "lavfi", "-i", "color=c=red@0.8:s=48x48:d=1,format=rgba",
                    "-frames:v", "1", logo.absolutePath
                )
            )
            runProcess(
                listOf(
                    ffmpeg.absolutePath, "-hide_banner", "-loglevel", "error", "-y",
                    "-f", "lavfi", "-i", "color=c=blue:s=240x240:d=1",
                    "-frames:v", "1", photo.absolutePath
                )
            )
            assertNotNull(loadVideoPreview(ffmpeg, input), "The selected video should show a frame preview.")

            val result = FfmpegExporter(ffmpeg.absolutePath).export(
                input = input,
                outputDirectory = outputDirectory,
                options = ExportOptions(
                    logo = logo,
                    logoPosition = "Bottom right",
                    logoSizePercent = 14f,
                    introOutroPhoto = photo,
                    introOutroPosition = "Both",
                    introOutroDurationSeconds = 1,
                    tickerText = "Export test",
                    tickerSizePercent = 6f,
                    tickerSpeedSeconds = 2f,
                    tickerRepeatCount = 1,
                    tickerIntervalSeconds = 0,
                    watermarkText = "KT",
                    watermarkSizePercent = 4f,
                    watermarkMotion = "Bounce",
                    watermarkSpeedSeconds = 2f,
                    resolution = "720p",
                    encoderPreference = "CPU",
                    speedPreset = "Fast"
                ),
                batchIndex = 1,
                batchTotal = 1,
                onProcess = {},
                onProgress = {},
                onLog = {}
            )

            assertTrue(result.success, result.message)
            assertEquals("libx264", result.encoder)
            val ffprobeName = if (System.getProperty("os.name").startsWith("Windows", true)) {
                "ffprobe.exe"
            } else {
                "ffprobe"
            }
            val ffprobe = File(ffmpeg.parentFile, ffprobeName)
            assertTrue(ffprobe.isFile, "ffprobe must be next to the configured FFmpeg binary.")
            val probeProcess = ProcessBuilder(
                ffprobe.absolutePath,
                "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                result.output!!.absolutePath
            ).redirectErrorStream(true).start()
            val duration = probeProcess.inputStream.bufferedReader().readText().trim().toDouble()
            assertEquals(0, probeProcess.waitFor())
            assertTrue(duration >= 3.8, "Expected intro and outro segments, got $duration seconds.")
            val audioProbeProcess = ProcessBuilder(
                ffprobe.absolutePath,
                "-v", "error",
                "-select_streams", "a:0",
                "-show_entries", "stream=start_time",
                "-of", "default=noprint_wrappers=1:nokey=1",
                result.output.absolutePath
            ).redirectErrorStream(true).start()
            val audioStart = audioProbeProcess.inputStream.bufferedReader().readText().trim().toDouble()
            assertEquals(0, audioProbeProcess.waitFor())
            assertTrue(audioStart >= 0.9, "Expected source audio to start after the intro, got $audioStart seconds.")
        } finally {
            workDirectory.deleteRecursively()
        }
    }

    private fun runProcess(command: List<String>) {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), output)
    }
}
