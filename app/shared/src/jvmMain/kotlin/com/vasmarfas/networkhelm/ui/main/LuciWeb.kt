package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.awt.LocalAwtWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.UnplacedAwareModifierNode
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.awt.Canvas
import java.awt.Component
import java.awt.EventQueue
import java.awt.Rectangle
import java.io.File
import java.io.IOException
import javax.swing.JLayeredPane
import javax.swing.JPanel
import javax.swing.RootPaneContainer
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.math.roundToInt

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun LuciWeb(url: String, allowUntrusted: Boolean, modifier: Modifier, onFailure: (LuciFailure) -> Unit) {
    val window = LocalAwtWindow.current as? RootPaneContainer
    val panel = remember(window, url, allowUntrusted) {
        if (System.getProperty("os.name").startsWith("Mac")) MacPanel(url, allowUntrusted, onFailure)
        else panelCommand()?.let { PanelCanvas(it, url, allowUntrusted, onFailure) }
    }
    if (window == null || panel == null) {
        LaunchedEffect(url) { onFailure(LuciFailure.Unavailable) }
        return
    }
    LuciFrame(window, panel, modifier)
}

@Composable
internal fun LuciFrame(window: RootPaneContainer, panel: Component, modifier: Modifier) {
    Box(modifier) {
        Spacer(Modifier.fillMaxSize().then(PanelFrame(window, panel)))
    }
}

private data class PanelFrame(val window: RootPaneContainer, val panel: Component) : ModifierNodeElement<PanelNode>() {
    override fun create() = PanelNode(this)

    override fun update(node: PanelNode) {
        node.frame = this
    }
}

private class PanelNode(frame: PanelFrame) : Modifier.Node(), GlobalPositionAwareModifierNode, UnplacedAwareModifierNode {
    var frame = frame
        set(value) {
            field.panel.parent?.remove(field.panel)
            field = value
        }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val (window, panel) = frame
        val bounds = coordinates.boundsInWindow()
        val content = window.contentPane
        val scale = content.graphicsConfiguration?.defaultTransform
        if (scale == null || bounds.isEmpty) {
            onUnplaced()
            return
        }
        val left = (bounds.left / scale.scaleX).roundToInt()
        val top = (bounds.top / scale.scaleY).roundToInt()
        val width = (bounds.right / scale.scaleX).roundToInt() - left
        val height = (bounds.bottom / scale.scaleY).roundToInt() - top
        val layer = window.layeredPane
        val origin = SwingUtilities.convertPoint(content, left, top, layer)
        panel.setBounds(origin.x, origin.y, width, height)
        if (panel.parent == null) layer.add(panel, JLayeredPane.PALETTE_LAYER, 0)
        panel.isVisible = true
    }

    override fun onUnplaced() {
        frame.panel.isVisible = false
    }

    override fun onDetach() {
        frame.panel.parent?.remove(frame.panel)
    }
}

private interface WebKit : Library {
    fun luciOpen(window: Long, url: String, allowUntrusted: Int): Pointer
    fun luciResize(panel: Pointer, x: Int, y: Int, width: Int, height: Int)
    fun luciFailed(panel: Pointer): Int
    fun luciClose(panel: Pointer)
}

private class MacPanel(private val url: String, private val allowUntrusted: Boolean, private val failure: (LuciFailure) -> Unit) : JPanel() {
    private val timer = Timer(80) { updateFrame() }
    private var native: WebKit? = null
    private var panel: Pointer? = null
    private var frame: Rectangle? = null

    override fun addNotify() {
        super.addNotify()
        timer.start()
    }

    private fun updateFrame() {
        if (!isShowing) {
            if (frame != null) panel?.let { native?.luciResize(it, 0, 0, 0, 0) }
            frame = null
            return
        }
        val window = SwingUtilities.getWindowAncestor(this) as? ComposeWindow
        val resources = System.getProperty("compose.application.resources.dir")
        val file = resources?.let { File(it, "luci/libLuciWeb.dylib") }
        if (window == null || file == null || !file.isFile) {
            timer.stop()
            failure(LuciFailure.Unavailable)
            return
        }
        try {
            val kit = native ?: Native.load(file.absolutePath, WebKit::class.java).also { native = it }
            val view = panel ?: kit.luciOpen(window.windowHandle, url, if (allowUntrusted) 1 else 0).also { panel = it }
            if (kit.luciFailed(view) != 0) {
                timer.stop()
                failure(LuciFailure.Failed)
                return
            }
            val point = SwingUtilities.convertPoint(this, 0, 0, window)
            val bounds = Rectangle(point, size)
            if (bounds != frame) {
                frame = bounds
                kit.luciResize(view, point.x, point.y, width, height)
            }
        } catch (e: LinkageError) {
            timer.stop()
            failure(LuciFailure.Unavailable)
        }
    }

    override fun removeNotify() {
        close()
        super.removeNotify()
    }

    private fun close() {
        timer.stop()
        panel?.let { native?.luciClose(it) }
        panel = null
        frame = null
    }
}

private fun panelCommand(): List<String>? {
    val resources = System.getProperty("compose.application.resources.dir") ?: return null
    val folder = File(resources, "luci")
    val windows = File(folder, "LuciWeb.exe")
    val linux = File(folder, "LuciWeb.py")
    return when {
        windows.isFile && System.getProperty("os.name").startsWith("Windows") -> listOf(windows.absolutePath)
        linux.isFile && !System.getenv("DISPLAY").isNullOrEmpty() -> listOf("/usr/bin/python3", "-I", linux.absolutePath)
        else -> null
    }
}

private class PanelCanvas(
    private val command: List<String>,
    private val url: String,
    private val allowUntrusted: Boolean,
    private val failure: (LuciFailure) -> Unit,
) : Canvas() {
    private var child: Process? = null

    override fun addNotify() {
        super.addNotify()
        EventQueue.invokeLater {
            if (!isDisplayable || child != null) return@invokeLater
            try {
                val handle = Native.getComponentID(this)
                val args = command + listOf(handle.toString(), ProcessHandle.current().pid().toString())
                val process = ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                child = process
                process.onExit().thenRun {
                    EventQueue.invokeLater {
                        if (child === process) failure(if (process.exitValue() == 2) LuciFailure.Unavailable else LuciFailure.Failed)
                    }
                }
                process.outputStream.bufferedWriter().use { it.write("$url\n$allowUntrusted\n") }
            } catch (e: IOException) {
                failure(LuciFailure.Unavailable)
            } catch (e: LinkageError) {
                failure(LuciFailure.Unavailable)
            } catch (e: IllegalStateException) {
                failure(LuciFailure.Unavailable)
            }
        }
    }

    override fun removeNotify() {
        close()
        super.removeNotify()
    }

    private fun close() {
        val process = child
        child = null
        process?.destroy()
    }
}
