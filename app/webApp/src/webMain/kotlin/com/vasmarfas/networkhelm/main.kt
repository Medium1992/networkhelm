package com.vasmarfas.networkhelm

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.vasmarfas.networkhelm.app.WebApp
import com.vasmarfas.networkhelm.ui.terminal.LocalTerminal
import com.vasmarfas.networkhelm.ui.terminal.WebTerminal
import kotlinx.browser.document
import org.jetbrains.compose.resources.configureWebResources

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val revision = document.querySelector("meta[name=nh-build]")?.getAttribute("content")
    if (revision != null) configureWebResources {
        resourcePathMapping { path -> if (path.endsWith(".cvr")) "./$path?v=$revision" else "./$path" }
    }
    ComposeViewport {
        CompositionLocalProvider(LocalTerminal provides { channel, modifier -> WebTerminal(channel, modifier) }) {
            WebApp()
        }
    }
}
