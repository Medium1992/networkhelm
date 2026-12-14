package com.vasmarfas.networkhelm

import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import java.awt.datatransfer.Clipboard as AwtClipboard

class FakeClipboard : Clipboard {
    var entry: ClipEntry? = null
    @Suppress("OVERRIDE_DEPRECATION")
    override val nativeClipboard = AwtClipboard("fake")

    override suspend fun getClipEntry() = entry

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        entry = clipEntry
    }
}
