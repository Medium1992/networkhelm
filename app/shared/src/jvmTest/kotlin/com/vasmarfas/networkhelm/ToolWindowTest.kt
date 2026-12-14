package com.vasmarfas.networkhelm

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.assistant.ModelProvider
import com.vasmarfas.networkhelm.assistant.ModelSettings
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.assistant.Permission
import com.vasmarfas.networkhelm.ui.assistant.PlanModel
import com.vasmarfas.networkhelm.ui.assistant.Profile
import com.vasmarfas.networkhelm.ui.assistant.Profiles
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ToolWindowTest {
    private val scope = TestScope()
    private val shell = Shell(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null), scope)

    private fun prepareChat() = runBlocking {
        shell.add(FakeRouter(), "lab")
        shell.assistant.load()
        val profile = Profile("test", "Lab", ModelSettings(ModelProvider.OpenAi), "fixture", models = listOf(PlanModel("mini", "Mini")))
        check(shell.assistant.update(Profiles().save(profile)))
    }

    @Test
    fun chatUsesTheWorkspaceAndKeepsItsDraft() = runDesktopComposeUiTest(1360, 850) {
        prepareChat()
        val space = shell.routers.single().workspace
        setContent { App(shell) }
        runOnIdle { shell.showAssistant() }
        onNodeWithTag("assistant-input").performTextReplacement("MTU")
        onNodeWithTag("tool-placement").performClick()
        runOnIdle { scope.runCurrent() }
        onNodeWithTag("assistant-input").assertTextEquals("MTU")
        val chat = checkNotNull(space.tool)
        assertTrue(chat.position.x > 300.dp)
        runOnIdle { chat.maximized = true }
        val bounds = onNodeWithTag("tool-window").fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.left >= onNodeWithTag("left-menu").fetchSemanticsNode().boundsInRoot.right)
        assertTrue(bounds.bottom <= onNodeWithTag("resource-bar").fetchSemanticsNode().boundsInRoot.top)
        runOnIdle {
            val other = space.open("Ping", DpOffset.Zero, DpSize(280.dp, 200.dp))
            assertSame(other, space.active)
            shell.back()
            assertSame(chat, space.active)
            assertTrue(shell.assistantShown)
            space.minimize(chat)
            assertFalse(shell.canGoBack)
        }
        onNodeWithTag("tool-restore").performClick()
        onNodeWithTag("assistant-input").assertTextEquals("MTU")
        onNodeWithTag("tool-placement").performClick()
        runOnIdle { scope.runCurrent() }
        onNodeWithTag("tool-dock").assertExists()
        onNodeWithTag("assistant-input").assertTextEquals("MTU")
        runOnIdle { assertNull(space.tool) }
    }

    @Test
    fun phoneCanReturnFromResultsWithoutClosingThem() = runDesktopComposeUiTest(390, 844) {
        prepareChat()
        val space = shell.routers.single().workspace
        setContent { App(shell) }
        runOnIdle { shell.showAssistant() }
        onNodeWithTag("tool-dock").assertDoesNotExist()
        onNodeWithTag("tool-placement").assertDoesNotExist()
        onNodeWithTag("tool-window").assertExists()
        assertFalse(shell.settings.current.assistantWindow)
        onNodeWithTag("assistant-input").performTextReplacement("Ping")
        runOnIdle { space.open("Ping", DpOffset.Zero, DpSize(280.dp, 200.dp)) }
        onNodeWithTag("tool-return").performClick()
        onNodeWithTag("assistant-input").assertTextEquals("Ping")
        runOnIdle {
            assertSame(checkNotNull(space.tool), space.active)
            assertTrue(space.windows.any { it.title == "Ping" })
        }
    }

    @Test
    fun chatInSeparateWindowUsesItsOwnRouter() = runDesktopComposeUiTest(1360, 850) {
        prepareChat()
        val main = shell.routers.single()
        shell.add(FakeRouter(id = "next"), "second")
        val second = shell.routers.last()
        shell.separate(second)
        val chat = shell.assistant
        chat.configure(Permission.Confirm)
        chat.configure(Permission.Auto)
        assertSame(main, chat.target)
        setContent { ApartRouter(shell, second) }
        onNodeWithTag("router-assistant").performClick()
        onNodeWithTag("assistant-input").performTextReplacement("MTU")
        assertSame(second, chat.target)
        assertSame(Permission.Confirm, chat.permission)
        onNodeWithTag("tool-placement").performClick()
        runOnIdle { scope.runCurrent() }
        onNodeWithTag("tool-window").assertExists()
        onNodeWithTag("assistant-input").assertTextEquals("MTU")
        runOnIdle {
            assertNull(main.workspace.tool)
            assertSame(checkNotNull(second.workspace.tool), second.workspace.active)
            shell.selected = shell.routers.size
            assertSame(second, chat.target)
            shell.selected = 0
            shell.showAssistant()
        }
        onNodeWithTag("assistant-input").assertDoesNotExist()
        runOnIdle {
            assertSame(main, chat.target)
            assertNull(second.workspace.tool)
        }
    }

    @Test
    fun devicesFollowTheCurrentTabAndCloseFromTheWindowList() = runDesktopComposeUiTest(1360, 850) {
        shell.add(FakeRouter(), "first")
        shell.add(FakeRouter(id = "next"), "second")
        val first = shell.routers.first().workspace
        val second = shell.routers.last().workspace
        setContent { App(shell) }
        runOnIdle { shell.showFleet() }
        onNodeWithTag("tool-window").assertExists()
        runOnIdle {
            assertSame(checkNotNull(second.tool), second.active)
            shell.selected = 0
        }
        onNodeWithTag("tool-window").assertExists()
        runOnIdle {
            assertNull(second.tool)
            val window = checkNotNull(first.tool)
            assertSame(window, first.active)
            first.close(window)
        }
        onNodeWithTag("tool-window").assertDoesNotExist()
        runOnIdle { assertFalse(shell.fleetShown) }
    }
}
