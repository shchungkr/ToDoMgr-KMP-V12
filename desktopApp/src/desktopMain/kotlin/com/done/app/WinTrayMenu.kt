package com.done.app

import java.awt.Font
import java.awt.TrayIcon
import java.awt.Window
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JDialog
import javax.swing.JMenu
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.SwingUtilities
import javax.swing.event.PopupMenuEvent
import javax.swing.event.PopupMenuListener

/**
 * Windows 트레이 우클릭 메뉴 (Swing).
 * AWT 네이티브 메뉴(PopupMenu)는 Windows 에서 실제 글꼴 지정을 무시하고 자바 논리 글꼴로만 그려서
 * 한글이 네모(□)로 나옴 → Swing JPopupMenu 로 직접 띄워 "맑은 고딕"으로 그림.
 * 메뉴 내용은 [build] 를 최신 상태로 바꿔 두면 우클릭할 때마다 새로 만듦.
 */
object WinTrayMenu {
    sealed class Entry {
        data class Item(val text: String, val onClick: () -> Unit) : Entry()
        data class Sub(val text: String, val items: List<Item>) : Entry()
        object Separator : Entry()
    }

    @Volatile var build: () -> List<Entry> = { emptyList() }
    private var attachedTo: TrayIcon? = null
    private val font by lazy { Font("Malgun Gothic", Font.PLAIN, 12) }

    /** 트레이 아이콘에 우클릭 처리기를 한 번만 붙이고, 네이티브 메뉴는 떼어 냄 */
    fun attach(ti: TrayIcon) {
        if (ti.popupMenu != null) ti.popupMenu = null
        if (attachedTo === ti) return
        attachedTo = ti
        ti.addMouseListener(object : MouseAdapter() {
            override fun mouseReleased(e: MouseEvent) {
                if (e.isPopupTrigger || SwingUtilities.isRightMouseButton(e)) show(e.xOnScreen, e.yOnScreen)
            }
        })
    }

    /**
     * 트레이 이벤트 좌표는 Windows 화면 배율(125%·150% 등)이 적용되지 않은 실제 픽셀이라
     * Swing 좌표(배율 적용)와 어긋나 메뉴가 화면 오른쪽 아래 끝으로 밀림 →
     * 현재 마우스 위치(MouseInfo, Swing 좌표)를 쓰고, 못 얻으면 배율로 나눠 보정
     */
    private fun cursorPoint(rawX: Int, rawY: Int): java.awt.Point {
        runCatching { java.awt.MouseInfo.getPointerInfo()?.location }.getOrNull()?.let { return it }
        val gc = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val t = gc.defaultTransform
        return java.awt.Point((rawX / t.scaleX).toInt(), (rawY / t.scaleY).toInt())
    }

    private fun show(rawX: Int, rawY: Int) = SwingUtilities.invokeLater {
        val p = cursorPoint(rawX, rawY)
        val x = p.x; val y = p.y
        val popup = JPopupMenu()
        build().forEach { en ->
            when (en) {
                is Entry.Item -> popup.add(item(en))
                is Entry.Sub -> popup.add(JMenu(en.text).apply { font = this@WinTrayMenu.font; en.items.forEach { add(item(it)) } })
                Entry.Separator -> popup.addSeparator()
            }
        }
        // 팝업을 띄울 보이지 않는 창 (포커스를 잃으면 메뉴가 닫히도록)
        val host = JDialog().apply {
            isUndecorated = true
            type = Window.Type.UTILITY
            isAlwaysOnTop = true
            setSize(1, 1)
            setLocation(x, y)
        }
        popup.addPopupMenuListener(object : PopupMenuListener {
            override fun popupMenuWillBecomeVisible(e: PopupMenuEvent?) {}
            override fun popupMenuWillBecomeInvisible(e: PopupMenuEvent?) { host.dispose() }
            override fun popupMenuCanceled(e: PopupMenuEvent?) { host.dispose() }
        })
        host.isVisible = true
        host.toFront()
        // Windows 트레이 메뉴처럼 커서의 왼쪽 위로 펼침 (화면 밖이면 Swing 이 안쪽으로 맞춤)
        val sz = popup.preferredSize
        popup.show(host, -sz.width, -sz.height)
    }

    private fun item(it: Entry.Item) = JMenuItem(it.text).apply {
        font = this@WinTrayMenu.font
        addActionListener { _ -> it.onClick() }
    }
}
