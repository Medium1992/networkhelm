package com.vasmarfas.networkhelm.uidefs

import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.Stages
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun gzipped(text: String): ByteArray {
    val data = text.encodeToByteArray()
    val header = byteArrayOf(0x1F, 0x8B.toByte(), 8, 0, 0, 0, 0, 0, 0, 0xFF.toByte())
    val block = byteArrayOf(1, data.size.toByte(), (data.size shr 8).toByte(), data.size.inv().toByte(), (data.size.inv() shr 8).toByte())
    return header + block + data + ByteArray(8)
}

class UiLoaderTest {

    private class Server(private val files: Map<String, String>) {
        fun web() = WebAccess("router") { connect() }

        private fun connect() = object : ByteStream {
            private var pending = ByteArray(0)

            override suspend fun write(bytes: ByteArray) {
                val request = bytes.decodeToString()
                val body = files[request.substringAfter(' ').substringBefore(' ')]
                pending = when {
                    "Accept-Encoding: gzip" !in request -> "HTTP/1.1 406 Not Acceptable\r\nContent-Length: 0\r\n\r\n".encodeToByteArray()
                    body == null -> "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".encodeToByteArray()
                    else -> gzipped(body).let { "HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: ${it.size}\r\n\r\n".encodeToByteArray() + it }
                }
            }

            override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (pending.isEmpty()) return -1
                val count = minOf(length, pending.size)
                pending.copyInto(buffer, offset, 0, count)
                pending = pending.copyOfRange(count, pending.size)
                return count
            }

            override fun close() = Unit
        }
    }

    private val list = "{ crc: 1, size: 120, name: \"roteros.jg\", unique: \"roteros-aa.jg\", version: \"7.99\" },\n" +
        "{ crc: 2, size: 80, name: \"wave2.jg\", unique: \"wave2-bb.jg\", version: \"7.99\" },\n" +
        "{ crc: 3, size: 0, name: \"empty.jg\", unique: \"empty-cc.jg\", version: \"7.99\" },\n" +
        "{ crc: 4, size: 9, name: \"broken.jg\", unique: \"broken-dd.jg\", version: \"7.99\" },\n" +
        "{ crc: 5, size: 9, name: \"gone.jg\", unique: \"gone-ee.jg\", version: \"7.99\" },\n" +
        "{ crc: 6, size: 9, name: \"icons.png\", unique: \"icons-ff.png\", version: \"7.99\" },\n"

    private val server = Server(
        mapOf(
            "/webfig/list" to list,
            "/webfig/roteros-aa.jg" to "[{name:'Main',group:'IP',c:[]}]",
            "/webfig/wave2-bb.jg" to "[{name:'Wave',group:'WiFi',c:[]}]",
            "/webfig/broken-dd.jg" to "[{name:",
        ),
    )

    @Test
    fun theListKeepsTheFilesOfDescriptionsThatHaveContent() = runTest {
        val files = assertNotNull(loadUiList(server.web().files(80)))
        assertEquals(listOf("roteros.jg", "wave2.jg", "broken.jg", "gone.jg"), files.map { it.name })
        assertEquals(listOf(1L, 2L, 4L, 5L), files.map { it.crc })
        assertEquals(files.joinToString(",") { it.revision }, uiState(files))
    }

    @Test
    fun aPartialMenuRetriesOnlyTheMissingDescriptionOnTheSameDevice() = runTest {
        val saved = mutableMapOf<String, String>()
        val store = object : TextStore {
            override suspend fun read(name: String) = saved[name]
            override suspend fun write(name: String, text: String) {
                saved[name] = text
            }
        }
        val files = assertNotNull(loadUiList(server.web().files(80))).take(2)
        val asked = mutableListOf<String>()
        var broken = true
        val read: UiFiles = { name ->
            asked += name
            if (broken && name == "wave2-bb.jg") "[".encodeToByteArray() else "[{name:'$name'}]".encodeToByteArray()
        }
        val partial = loadUiDescriptions(read, files, store, "a")
        assertFalse(partial.complete)
        assertEquals(listOf("roteros-aa.jg"), partial.entries.map { it.name })
        broken = false
        asked.clear()
        val full = loadUiDescriptions(read, files.reversed(), store, "a")
        assertTrue(full.complete)
        assertEquals(listOf("roteros-aa.jg", "wave2-bb.jg"), full.entries.map { it.name })
        assertEquals(listOf("wave2-bb.jg"), asked)
        for (replacement in listOf(
            UiFile("wave2.jg", "wave2-bb.jg", 2, 81),
            UiFile("wave2.jg", "wave2-bb.jg", 3, 81),
            UiFile("wave2.jg", "wave2-cc.jg", 3, 81),
        )) {
            asked.clear()
            val changed = listOf(files.first(), replacement)
            assertTrue(loadUiDescriptions(read, changed, store, "a").complete)
            assertEquals(listOf(replacement.unique), asked)
            assertEquals(2, saved.size)
        }
        asked.clear()
        assertTrue(loadUiDescriptions(read, files, store, "b").complete)
        assertEquals(files.map { it.unique }, asked)
        for (key in saved.keys.toList()) saved[key] = saved.getValue(key).substringBefore('\n') + "\n["
        asked.clear()
        assertTrue(loadUiDescriptions(read, files, store, "b").complete)
        assertEquals(files.map { it.unique }, asked)
    }

    @Test
    fun aBrokenStoreDoesNotHideTheMenuOrMakeAnEmptyMainDescriptionComplete() = runTest {
        val store = object : TextStore {
            override suspend fun read(name: String): String = error("read")
            override suspend fun write(name: String, text: String): Unit = error("write")
        }
        val files = assertNotNull(loadUiList(server.web().files(80))).take(1)
        assertFalse(loadUiDescriptions({ "[]".encodeToByteArray() }, files, store, "a").complete)
        val read = loadUiDescriptions(server.web().files(80), files, store, "a")
        assertTrue(read.complete)
        assertEquals("Main", read.entries.single().name)
    }

    @Test
    fun aRouterThatServesNoMainFileOrNoListGivesNone() = runTest {
        assertNull(loadUiList(Server(mapOf("/webfig/list" to "{ crc: 2, size: 80, name: \"wave2.jg\", unique: \"wave2-bb.jg\", version: \"7.99\" },\n")).web().files(80)))
        assertNull(loadUiList(Server(emptyMap()).web().files(80)))
        assertNull(loadUiList(Server(mapOf("/webfig/list" to "not a list")).web().files(80)))
    }

    @Test
    fun theEntriesOfEveryFileComeMainFirstAndAFileThatDoesNotReadIsLeftOut() = runTest {
        val web = server.web()
        val entries = loadUiEntries(web.files(80), assertNotNull(loadUiList(web.files(80))))
        assertEquals(listOf("Main", "Wave"), entries.map { it.name })
    }

    @Test
    fun theWinBoxPortGivesTheListAsItIsAndEachDescriptionGzippedUnderItsUniqueName() = runTest {
        val asked = ArrayList<String>()
        val resources = mapOf(
            "list" to list.encodeToByteArray(),
            "roteros-aa.jg.gz" to gzipped("[{name:'Main',group:'IP',c:[]}]"),
            "wave2-bb.jg.gz" to "not gzipped".encodeToByteArray(),
        )
        val files = nativeUiFiles { name -> asked += name; resources[name] }
        val entries = loadUiEntries(files, assertNotNull(loadUiList(files)))
        assertEquals(listOf("Main"), entries.map { it.name })
        assertEquals(listOf("list", "roteros-aa.jg.gz"), asked.take(2))
    }

    @Test
    fun theDescriptionsCountTheirBytesToTheStagesOfTheContext() = runTest {
        val seen = mutableListOf<Stage>()
        val files: UiFiles = { name -> if (name == "missing.jg") null else "{}".encodeToByteArray() }
        val list = listOf(UiFile("roteros.jg", "roteros.jg", 1, 300), UiFile("missing.jg", "missing.jg", 2, 200), UiFile("ip.jg", "ip.jg", 3, 524))
        withContext(Stages { seen += it }) { loadUiEntries(files, list) }
        assertEquals(3, seen.size)
        assertEquals(Stage.Descriptions(1024, 1024), seen.last())
    }
}
