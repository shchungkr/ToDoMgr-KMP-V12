package com.done.app.data

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage

/** 트레이 아이콘 그리기: 앱 아이콘 + 오른쪽 위 숫자 배지 (지연 있으면 빨강, 임박만 있으면 주황) */
object TrayIcons {
    private const val SIZE = 64

    fun base(): BufferedImage {
        val src = runCatching {
            Thread.currentThread().contextClassLoader?.getResourceAsStream("AppIcon.png")?.use { javax.imageio.ImageIO.read(it) }
        }.getOrNull()
        val img = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        if (src != null) g.drawImage(src, 0, 0, SIZE, SIZE, null)
        else { g.color = Color(0x4A, 0x90, 0xE2); g.fillRoundRect(4, 4, SIZE - 8, SIZE - 8, 16, 16) }
        g.dispose()
        return img
    }

    /** count>0 이면 배지, highlight 면 깜빡임용으로 아이콘 전체를 강조색으로 덮음 */
    fun withBadge(base: BufferedImage, count: Int, overdue: Boolean, highlight: Boolean): ImageBitmap {
        val img = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.drawImage(base, 0, 0, null)
        if (highlight) {
            g.color = Color(0xE5, 0x39, 0x35, 150)
            g.fillOval(0, 0, SIZE, SIZE)
        }
        if (count > 0) {
            val d = 38
            g.color = if (overdue) Color(0xE5, 0x39, 0x35) else Color(0xFB, 0x8C, 0x00)
            g.fillOval(SIZE - d, 0, d, d)
            g.color = Color.WHITE
            val txt = if (count > 9) "9+" else count.toString()
            g.font = Font(Font.SANS_SERIF, Font.BOLD, if (txt.length > 1) 20 else 26)
            val fm = g.fontMetrics
            g.drawString(txt, SIZE - d + (d - fm.stringWidth(txt)) / 2, (d - fm.height) / 2 + fm.ascent)
        }
        g.dispose()
        return img.toComposeImageBitmap()
    }
}
