package com.khantthuhein.ktvideo

import java.io.File

data class ExportOptions(
    val logo: File?,
    val logoPosition: String,
    val logoSizePercent: Float,
    val introOutroPhoto: File? = null,
    val introOutroPosition: String = "Off",
    val introOutroDurationSeconds: Int = 5,
    val tickerText: String? = null,
    val tickerSizePercent: Float = 4f,
    val tickerDirection: String = "Right to left",
    val tickerPosition: String = "Bottom",
    val tickerSpeedSeconds: Float = 20f,
    val tickerRepeatCount: Int = 0,
    val tickerIntervalSeconds: Int = 5,
    val tickerColor: String = "White",
    val tickerStyle: String = "Background",
    val watermarkText: String? = null,
    val watermarkSizePercent: Float = 4f,
    val watermarkOpacityPercent: Float = 75f,
    val watermarkMotion: String = "Bounce",
    val watermarkFixedPosition: String = "Bottom right",
    val watermarkSpeedSeconds: Float = 5f,
    val resolution: String = "Original",
    val frameRate: String = "Original",
    val encoderPreference: String = "Auto",
    val speedPreset: String = "Fast"
)

data class VideoMetadata(
    val width: Int,
    val height: Int,
    val frameRate: Double,
    val durationSeconds: Double
)
