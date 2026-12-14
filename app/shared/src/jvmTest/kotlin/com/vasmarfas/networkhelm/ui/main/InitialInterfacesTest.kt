package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class InitialInterfacesTest {
    @Test
    fun interfacesAreAvailableDuringASlowMenuRead() = runDesktopComposeUiTest(1140, 740) {
        val storage = MemoryStorage()
        val ready = CompletableDeferred<List<Pack>>()
        val reads = AtomicInteger()
        val router = object : DeviceSession by FakeRouter() {
            override suspend fun ownWindows() = true
            override suspend fun packs(store: TextStore?) = ready.await()
            override suspend fun initialInterfaces(): List<Item> {
                reads.incrementAndGet()
                return listOf(Item("*1", mapOf("name" to "ether9", "rx-bits-per-second" to "24300")))
            }
        }
        val tab = RouterTab(router, "192.0.2.1", emptyList(), storage, TableLayouts(storage))
        setContent { NetworkHelmTheme { MainScreen(tab, onDisconnect = {}) } }
        mainClock.advanceTimeBy(900)
        waitUntil(timeoutMillis = 5000) { reads.get() == 1 }
        waitForIdle()
        onNodeWithText("ether9").assertExists()
        assertEquals(null, tab.menu)
        ready.complete(emptyList())
        waitUntil(timeoutMillis = 5000) { tab.menu != null }
        waitForIdle()
        onNodeWithTag("initial-interfaces").assertDoesNotExist()
        assertEquals(1, reads.get())
    }
}
