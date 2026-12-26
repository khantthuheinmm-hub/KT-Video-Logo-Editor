package com.khantthuhein.ktvideo

import java.io.File
import kotlin.math.roundToInt

internal data class OverlayInputIndexes(
    val logo: Int?,
    val introPhoto: Int?,
    val outroPhoto: Int?
)

internal object FfmpegFilterGraph {
    fun build(
        options: ExportOptions,
        metadata: VideoMetadata?,
        inputIndexes: OverlayInputIndexes,
        temporaryTextFiles: MutableList<File>
    ): String {
        val filters = mutableListOf<String>()
        val frameSize = metadata?.let { outputDimensions(it.width, it.height, options.resolution) }
        val baseScale = if (frameSize != null) {
            if (frameSize.first == metadata.width && frameSize.second == metadata.height) {
                "setsar=1"
            } else {
                "scale=${frameSize.first}:${frameSize.second}:flags=lanczos,setsar=1"
            }
        } else {
            val maximumSide = resolutionMaxSide(options.resolution)
            if (maximumSide == null) "null" else {
                "scale=w=$maximumSide:h=$maximumSide:" +
                    "force_original_aspect_ratio=decrease:force_divisible_by=2:flags=lanczos"
            }
        }
        filters.add("[0:v]$baseScale[base]")

        var videoLabel = "base"
        inputIndexes.logo?.let { logoIndex ->
            val size = options.logoSizePercent.coerceIn(3f, 30f) / 100f
            if (frameSize != null) {
                val maxWidth = (frameSize.first * size).roundToInt().coerceAtLeast(2)
                val maxHeight = (frameSize.second * 0.30f).roundToInt().coerceAtLeast(2)
                filters.add(
                    "[$logoIndex:v]format=rgba,scale=w='max(1,min($maxWidth,$maxHeight*iw/ih))':" +
                        "h=-1:flags=lanczos,format=rgba[logo]"
                )
                filters.add("[base][logo]overlay=${logoCoordinates(options.logoPosition)}:eof_action=repeat:repeatlast=1[logoout]")
            } else {
                filters.add(
                    "[$logoIndex:v][base]scale2ref=w='min(iw,main_w*$size)':" +
                        "h='min(ih,main_h*0.30)':" +
                        "force_original_aspect_ratio=decrease:flags=lanczos[logo][logobase]"
                )
                filters.add("[logobase][logo]overlay=${logoCoordinates(options.logoPosition)}[logoout]")
            }
            videoLabel = "logoout"
        }

        if (!options.tickerText.isNullOrBlank()) {
            val textFile = createTextFile("kt_ticker_", options.tickerText)
            temporaryTextFiles.add(textFile)
            val size = options.tickerSizePercent.coerceIn(1f, 10f) / 100f
            val travel = options.tickerSpeedSeconds.coerceIn(2f, 120f)
            val interval = options.tickerIntervalSeconds.coerceIn(0, 60).toFloat()
            val cycle = travel + interval
            val localTime = "mod(t\\,$cycle)"
            val progress = "($localTime/$travel)"
            val x = if (options.tickerDirection == "Left to right") {
                "-text_w+(w+text_w)*$progress"
            } else {
                "w-(w+text_w)*$progress"
            }
            val y = when (options.tickerPosition) {
                "Top" -> "h*0.025"
                "Center" -> "(h-th)/2"
                else -> "h-th-h*0.025"
            }
            val repeatLimit = options.tickerRepeatCount.coerceIn(0, 100)
            val enable = if (repeatLimit == 0) {
                "lt($localTime\\,$travel)"
            } else {
                "lt(floor(t/$cycle)\\,$repeatLimit)*lt($localTime\\,$travel)"
            }
            val color = tickerColor(options.tickerColor)
            val borderColor = if (options.tickerColor == "Black") "white" else "black"
            val backgroundColor = if (options.tickerColor == "Black") "white@0.75" else "black@0.60"
            val textStyle = when (options.tickerStyle) {
                "Plain" -> "borderw=2:bordercolor=$borderColor@0.9"
                "Outline" -> "borderw=3:bordercolor=$borderColor@0.95"
                else -> "box=1:boxcolor=$backgroundColor:boxborderw=6:borderw=1:bordercolor=$borderColor@0.7"
            }
            filters.add(
                "[$videoLabel]drawtext=${drawTextBase(textFile)}:" +
                    "fontsize=h*$size:fontcolor=$color:$textStyle:" +
                    "x='$x':y='$y':enable='$enable'[tickerout]"
            )
            videoLabel = "tickerout"
        }

        if (!options.watermarkText.isNullOrBlank()) {
            val textFile = createTextFile("kt_watermark_", options.watermarkText)
            temporaryTextFiles.add(textFile)
            val size = options.watermarkSizePercent.coerceIn(1f, 8f) / 100f
            val opacity = options.watermarkOpacityPercent.coerceIn(0f, 100f) / 100f
            val movement = watermarkCoordinates(
                options.watermarkMotion,
                options.watermarkFixedPosition,
                options.watermarkSpeedSeconds
            )
            filters.add(
                "[$videoLabel]drawtext=${drawTextBase(textFile)}:" +
                    "fontsize=h*$size:fontcolor=white@$opacity:" +
                    "borderw=2:bordercolor=black@0.7:" +
                    "x='${movement.first}':y='${movement.second}'[watermarkout]"
            )
            videoLabel = "watermarkout"
        }

        val photoInputs = listOfNotNull(
            inputIndexes.introPhoto?.let { it to "intro" },
            inputIndexes.outroPhoto?.let { it to "outro" }
        )
        val photoDuration = options.introOutroDurationSeconds.coerceIn(1, 15)
        val photoFrameRate = options.frameRate.takeIf { it == "30 FPS" || it == "60 FPS" }
            ?.substringBefore(' ')?.toIntOrNull()
            ?: metadata?.frameRate?.roundToInt()?.coerceIn(1, 120)
            ?: 30

        photoInputs.forEach { (inputIndex, label) ->
            val (width, height) = frameSize ?: throw IllegalArgumentException(
                "FFprobe is required to match the intro/outro photo to the video. " +
                    "Install FFmpeg with ffprobe.exe beside it."
            )
            filters.add(
                "[$inputIndex:v]scale=$width:$height:force_original_aspect_ratio=decrease:" +
                    "flags=lanczos,pad=$width:$height:(ow-iw)/2:(oh-ih)/2:color=black," +
                    "setsar=1,fps=$photoFrameRate,format=yuv420p," +
                    "trim=duration=$photoDuration,setpts=PTS-STARTPTS[${label}frame]"
            )
        }

        val includeIntro = inputIndexes.introPhoto != null
        val includeOutro = inputIndexes.outroPhoto != null
        when {
            includeIntro && includeOutro -> {
                filters.add("[$videoLabel]format=yuv420p,setpts=PTS-STARTPTS[mainclip]")
                filters.add("[introframe][mainclip][outroframe]concat=n=3:v=1:a=0[outv]")
            }
            includeIntro -> {
                filters.add("[$videoLabel]format=yuv420p,setpts=PTS-STARTPTS[mainclip]")
                filters.add("[introframe][mainclip]concat=n=2:v=1:a=0[outv]")
            }
            includeOutro -> {
                filters.add("[$videoLabel]format=yuv420p,setpts=PTS-STARTPTS[mainclip]")
                filters.add("[mainclip][outroframe]concat=n=2:v=1:a=0[outv]")
            }
            else -> filters.add("[$videoLabel]format=yuv420p[outv]")
        }
        return filters.joinToString(";")
    }

    fun outputDimensions(width: Int, height: Int, resolution: String): Pair<Int, Int> {
        val safeWidth = width.coerceAtLeast(2)
        val safeHeight = height.coerceAtLeast(2)
        val maximumSide = resolutionMaxSide(resolution)
        val scale = if (maximumSide == null) {
            1.0
        } else {
            minOf(1.0, maximumSide.toDouble() / maxOf(safeWidth, safeHeight))
        }
        val outputWidth = ((safeWidth * scale).toInt() / 2) * 2
        val outputHeight = ((safeHeight * scale).toInt() / 2) * 2
        return outputWidth.coerceAtLeast(2) to outputHeight.coerceAtLeast(2)
    }

    private fun resolutionMaxSide(resolution: String): Int? = when (resolution) {
        "1080p" -> 1920
        "720p" -> 1280
        else -> null
    }

    private fun logoCoordinates(position: String): String = when (position) {
        "Top left" -> "x=main_w*0.025:y=main_h*0.025"
        "Bottom left" -> "x=main_w*0.025:y=main_h-overlay_h-main_h*0.025"
        "Bottom right" -> "x=main_w-overlay_w-main_w*0.025:y=main_h-overlay_h-main_h*0.025"
        "Center" -> "x=(main_w-overlay_w)/2:y=(main_h-overlay_h)/2"
        else -> "x=main_w-overlay_w-main_w*0.025:y=main_h*0.025"
    }

    private fun tickerColor(color: String): String = when (color) {
        "Yellow" -> "yellow"
        "Red" -> "red"
        "Green" -> "lime"
        "Blue" -> "blue"
        "Black" -> "black"
        else -> "white"
    }

    private fun watermarkCoordinates(
        motion: String,
        fixedPosition: String,
        speedSeconds: Float
    ): Pair<String, String> {
        val speed = speedSeconds.coerceIn(1f, 60f)
        val left = "w*0.025"
        val right = "w-tw-w*0.025"
        val top = "h*0.025"
        val bottom = "h-th-h*0.025"
        val centerX = "(w-tw)/2"
        val centerY = "(h-th)/2"
        val point = when (fixedPosition) {
            "Top left" -> left to top
            "Top center" -> centerX to top
            "Top right" -> right to top
            "Middle left" -> left to centerY
            "Middle right" -> right to centerY
            "Bottom left" -> left to bottom
            "Bottom center" -> centerX to bottom
            "Bottom right" -> right to bottom
            else -> centerX to centerY
        }
        if (motion == "Fixed") return point

        val phase = "2*PI*t/$speed"
        val horizontal = "($left+(w-tw-w*0.05)*(0.5+0.5*sin($phase)))"
        val vertical = "($top+(h-th-h*0.05)*(0.5+0.5*cos($phase)))"
        return when (motion) {
            "Horizontal" -> horizontal to centerY
            "Vertical" -> centerX to vertical
            "Diagonal" -> {
                val diagonal = "($top+(h-th-h*0.05)*(0.5+0.5*sin($phase)))"
                horizontal to diagonal
            }
            "Corner to Corner" -> {
                val corner = "mod(floor(t/$speed)\\,4)"
                val x = "if(eq($corner\\,0)\\,$left\\,if(eq($corner\\,1)\\,$right\\,if(eq($corner\\,2)\\,$right\\,$left)))"
                val y = "if(eq($corner\\,0)\\,$top\\,if(eq($corner\\,1)\\,$top\\,if(eq($corner\\,2)\\,$bottom\\,$bottom)))"
                x to y
            }
            else -> horizontal to vertical
        }
    }

    private fun drawTextBase(file: File): String {
        val font = listOf(
            File("C:/Windows/Fonts/mmrtext.ttf"),
            File("C:/Windows/Fonts/segoeui.ttf"),
            File("C:/Windows/Fonts/arial.ttf")
        ).firstOrNull(File::isFile)
        val fontOption = font?.let { "fontfile='${escapeFilterPath(it)}':" }.orEmpty()
        return "${fontOption}textfile='${escapeFilterPath(file)}':reload=0:expansion=none"
    }

    private fun escapeFilterPath(file: File): String = file.absolutePath
        .replace("\\", "/")
        .replace(":", "\\:")
        .replace("'", "\\'")
        .replace(",", "\\,")
        .replace("[", "\\[")
        .replace("]", "\\]")

    private fun createTextFile(prefix: String, text: String): File {
        val file = java.nio.file.Files.createTempFile(prefix, ".txt").toFile()
        file.writeText(text, Charsets.UTF_8)
        return file
    }
}
