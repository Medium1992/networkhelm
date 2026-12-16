@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.HTMLDivElement
import org.w3c.dom.HTMLIFrameElement
import kotlin.math.round

@Composable
internal actual fun LuciWeb(url: String, allowUntrusted: Boolean, modifier: Modifier, onFailure: (LuciFailure) -> Unit) {
    val sameOrigin = url.startsWith(window.location.origin + "/")
    val service = window.location.protocol == "http:" && url in setOf(
        "http://${window.location.hostname}:8080/", "http://${window.location.hostname}:9090/ui/#/overview",
    )
    if (allowUntrusted || !sameOrigin && !service) {
        LaunchedEffect(url) { onFailure(LuciFailure.Blocked) }
        return
    }
    val host = remember(url) {
        (document.createElement("div") as HTMLDivElement).apply {
            style.cssText = "position:fixed;left:0;top:0;overflow:hidden;contain:strict;visibility:hidden"
        }
    }
    val frame = remember(url) {
        (document.createElement("iframe") as HTMLIFrameElement).apply {
            title = "LuCI"
            style.cssText = "display:block;border:0;width:100%;height:100%;margin:0;padding:0"
            setAttribute("referrerpolicy", "no-referrer")
            setAttribute("sandbox", "allow-scripts allow-same-origin allow-forms allow-downloads")
        }
    }
    DisposableEffect(frame) {
        frame.onload = {
            if (sameOrigin && frame.contentDocument == null) onFailure(LuciFailure.Blocked)
        }
        frame.src = url
        host.appendChild(frame)
        document.body?.appendChild(host)
        onDispose {
            frame.onload = null
            host.parentNode?.removeChild(host)
        }
    }
    Spacer(modifier.onGloballyPositioned { coordinates ->
        val rect = coordinates.boundsInWindow(clipBounds = false)
        val visible = coordinates.boundsInWindow()
        val scale = window.devicePixelRatio
        fun px(value: Float) = "${round(value / scale)}px"
        with(host.style) {
            transform = "translate3d(${px(rect.left)},${px(rect.top)},0)"
            width = px(rect.width)
            height = px(rect.height)
            setProperty("clip-path", "inset(${px(visible.top - rect.top)} ${px(rect.right - visible.right)} ${px(rect.bottom - visible.bottom)} ${px(visible.left - rect.left)})")
            visibility = if (visible.isEmpty) "hidden" else "visible"
        }
    })
}
