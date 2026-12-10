package com.shintopc.cinova.desktop.player

import com.sun.jna.Native
import com.sun.jna.Pointer
import java.awt.Canvas
import java.awt.Component
import java.lang.reflect.Method
import java.util.logging.Logger

object WindowsHwndExtractor {
    fun hwndOf(component: Canvas): Long {
        check(System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
            "HWND extraction is supported on Windows only"
        }
        check(component.isDisplayable) { "Canvas is not displayable; SwingPanel must attach it first" }
        // Prefer JNA's JAWT-backed getComponentID (no JDK module --add-opens required); fall back to AWT peer reflection.
        val jawtHwnd = runCatching { Native.getComponentID(component) }.getOrDefault(0L)
        if (jawtHwnd != 0L) {
            log.info("Resolved Canvas via JNA JAWT to HWND=0x${jawtHwnd.toString(16)}")
            return jawtHwnd
        }
        val peerField = Component::class.java.getDeclaredField("peer")
        peerField.isAccessible = true
        val peer = peerField.get(component) ?: throw IllegalStateException("Canvas peer not available")
        val method: Method = peer.javaClass.getMethod("getHWnd")
        val hwnd = (method.invoke(peer) as Number).toLong()
        check(hwnd != 0L) { "AWT peer returned a null HWND" }
        log.info("Resolved Canvas peer ${peer.javaClass.name} to HWND=0x${hwnd.toString(16)}")
        return hwnd
    }

    private val log = Logger.getLogger(WindowsHwndExtractor::class.java.name)
}
