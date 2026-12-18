package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.routeros.RouterComments
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.runBlocking
import java.nio.charset.Charset
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CommentMigrationTest {
    private val path = "ip/dhcp-server/lease"
    private val korean = "서울 사무실"
    private val original = korean.toByteArray(Charset.forName("x-windows-949")).toHexString()
    private val edit = CommentEdit(path, "*F", original, 949, korean)
    private val comments = object : RouterComments {
        var current = original

        override suspend fun read(path: String) = if (path == edit.path) {
            mapOf("*F" to current, "*A" to "Москва".encodeToByteArray().toHexString(), "*B" to "4869")
        } else emptyMap()

        override suspend fun replace(path: String, id: String, expected: String, replacement: String): Boolean {
            assertEquals(edit.path, path)
            assertEquals(edit.id, id)
            if (current != expected) return false
            current = replacement
            return true
        }
    }

    @Test
    fun legacyBytesAndBrokenSequences() = runBlocking {
        val pages = codePages()
        for ((cp, name, text) in listOf(
            Triple(1251, "windows-1251", "Принтер 22"),
            Triple(1250, "windows-1250", "Łódź"),
            Triple(1252, "windows-1252", "München"),
            Triple(949, "x-windows-949", "한글 뷁"),
            Triple(932, "windows-31j", "東京都 123"),
            Triple(936, "GBK", "网络"),
            Triple(950, "Big5", "網路"),
        )) {
            assertEquals(text, pages.decode(text.toByteArray(Charset.forName(name)), cp))
        }
        assertNull(pages.decode(byteArrayOf(0x81.toByte()), 949))
        assertNull(pages.decode(byteArrayOf(0, 1), 1251))
        assertNull(pages.decode(byteArrayOf(0x81.toByte(), 0x20), 932))
        assertEquals(13, pages.pages.size)
    }

    @Test
    fun verifiedBackupBeforeWriteAndConflictOnRestore() = runBlocking {
        val pages = codePages()
        val store = MemoryStorage()
        val tool = CommentMigration(store, "test")
        val scanned = scanComments(comments, listOf(path)) {}
        assertEquals(original, scanned.first.single().hex)
        assertTrue(scanned.second.isEmpty())
        tool.apply(comments, listOf(edit), false, pages) { _, ok -> assertTrue(ok) }
        assertEquals(korean.encodeToByteArray().toHexString(), comments.current)
        assertTrue(scanComments(comments, listOf(path)) {}.first.isEmpty())
        val backup = CommentMigration(store, "test").backups().single()
        assertTrue(CommentMigration(store, "other").backups().isEmpty())
        comments.current = "666f6f"
        tool.apply(comments, backup.edits, true, pages) { _, ok -> assertEquals(false, ok) }
        assertEquals("666f6f", comments.current)
        comments.current = korean.encodeToByteArray().toHexString()
        tool.apply(comments, backup.edits, true, pages) { _, ok -> assertTrue(ok) }
        assertEquals(original, comments.current)
    }

    @Test
    fun unreadableBackupRefusesToWrite() = runBlocking {
        val pages = codePages()
        val store = object : TextStore {
            override suspend fun read(name: String): String? = null
            override suspend fun write(name: String, text: String) = Unit
        }
        assertFailsWith<IllegalStateException> {
            CommentMigration(store, "test").apply(comments, listOf(edit), false, pages) { _, _ -> error("unexpected write") }
        }
        assertEquals(original, comments.current)
    }

    @Test
    fun previewAndConfirmation() = runDesktopComposeUiTest(430, 680) {
        Locale.setDefault(Locale.ENGLISH)
        val store = MemoryStorage()
        val session = object : DeviceSession by FakeRouter() {
            override val routerComments = comments
        }
        val tab = RouterTab(session, "192.0.2.1", emptyList(), store, TableLayouts(store))
        setContent { NetworkHelmTheme { CommentMigrationView(tab) } }
        waitUntil(timeoutMillis = 10000) { runCatching { onNodeWithTag("migration-scan").assertIsEnabled() }.isSuccess }
        onNodeWithTag("migration-scan").performClick()
        waitUntil(timeoutMillis = 10000) { onAllNodesWithText("/$path *F").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("migration-write").assertIsNotEnabled()
        onNodeWithTag("migration-page").performClick()
        onNodeWithText("CP949", substring = true).performClick()
        onNodeWithText(korean).assertIsDisplayed()
        onNodeWithTag("migration-check-$path *F").performClick()
        onNodeWithTag("migration-write").performClick()
        assertEquals(original, comments.current)
        onNodeWithTag("migration-confirm").performClick()
        waitUntil(timeoutMillis = 5000) { comments.current != original }
        assertEquals(korean.encodeToByteArray().toHexString(), comments.current)
    }
}
