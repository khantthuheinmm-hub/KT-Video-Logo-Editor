package com.khantthuhein.ktvideo

import java.awt.Color
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import javax.swing.SwingUtilities

/** Keeps the editor composition alive while its window is hidden. */
internal class DesktopBackgroundController {
    private var icon: TrayIcon? = null

    fun show(restore: () -> Unit): Boolean {
        if (icon != null) return true
        if (!SystemTray.isSupported()) return false
        return try {
            val menu = PopupMenu().apply {
                add(MenuItem("Open KT Video Logo Editor").apply {
                    addActionListener { SwingUtilities.invokeLater(restore) }
                })
            }
            val trayIcon = TrayIcon(createIcon(), "KT Video Logo Editor", menu).apply {
                isImageAutoSize = true
                addActionListener { SwingUtilities.invokeLater(restore) }
            }
            SystemTray.getSystemTray().add(trayIcon)
            icon = trayIcon
            true
        } catch (_: Exception) {
            false
        }
    }

    fun notifyFinished() {
        icon?.displayMessage("KT Video Logo Editor", "Batch finished. Open the editor for results.", TrayIcon.MessageType.INFO)
    }

    fun close() {
        icon?.let { SystemTray.getSystemTray().remove(it) }
        icon = null
    }

    private fun createIcon(): BufferedImage {
        val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            graphics.color = Color(0x79, 0x67, 0xF7)
            graphics.fillRoundRect(1, 1, 30, 30, 8, 8)
            graphics.color = Color.WHITE
            graphics.fillPolygon(intArrayOf(12, 12, 23), intArrayOf(8, 24, 16), 3)
        } finally {
            graphics.dispose()
        }
        return image
    }
}
