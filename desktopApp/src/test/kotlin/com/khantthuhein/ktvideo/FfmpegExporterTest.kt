package com.khantthuhein.ktvideo

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue

class FfmpegExporterTest {
    @Test
    fun createsSafeOverlayGraphForLogoTickerAndWatermark() {
        val textFiles = mutableListOf<File>()
        try {
            val graph = FfmpegExporter.buildFilterGraph(
                logo = File("brand.png"),
                logoPosition = "Bottom right",
                logoSizePercent = 18f,
                tickerText = "Hello, world",
                tickerSizePercent = 6f,
                watermarkText = "KT Studio",
                watermarkSizePercent = 3f,
                watermarkOpacityPercent = 70f,
                resolution = "1080p",
                temporaryTextFiles = textFiles
            )

            assertContains(graph, "scale2ref=")
            assertContains(graph, "overlay=x=main_w-overlay_w-main_w*0.025")
            assertContains(graph, "fontsize=h*0.06")
            assertContains(graph, "y=h-th-h*0.025")
            assertContains(graph, "fontsize=h*0.03")
            assertContains(graph, "[outv]")
            assertTrue(textFiles.size == 2)
            assertTrue(textFiles.all(File::isFile))
            assertEquals(listOf("Hello, world", "KT Studio"), textFiles.map(File::readText))
            assertTrue(!graph.contains("Hello, world"))
        } finally {
            textFiles.forEach(File::delete)
        }
    }

    @Test
    fun supportsVideoWithoutAnyOverlays() {
        val graph = FfmpegExporter.buildFilterGraph(
            logo = null,
            logoPosition = "Top right",
            logoSizePercent = 14f,
            tickerText = null,
            tickerSizePercent = 4f,
            watermarkText = null,
            watermarkSizePercent = 4f,
            watermarkOpacityPercent = 80f,
            resolution = "Original",
            temporaryTextFiles = mutableListOf()
        )

        assertTrue(graph.contains("[0:v]null[base]"))
        assertTrue(graph.endsWith("[base]null[outv]"))
    }
}
