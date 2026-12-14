package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextLayoutResult
import com.vasmarfas.networkhelm.FakeClipboard
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import kotlinx.coroutines.runBlocking
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SecretFieldTest {

    @Test
    fun theTreeGetsDotsUntilTheEyeShowsThePassword() = runDesktopComposeUiTest(400, 120) {
        Locale.setDefault(Locale.ENGLISH)
        val state = TextFieldState()
        setContent { NetworkHelmTheme { SecretField(state, Modifier.testTag("secret")) } }
        onNodeWithTag("secret").performTextInput("rd-test-pw")
        waitForIdle()
        assertEquals("rd-test-pw", state.text.toString())
        fun tree() = onNodeWithTag("secret").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("\u2022".repeat(10), tree())
        assertEquals(tree(), onNodeWithTag("secret").fetchSemanticsNode().config[SemanticsProperties.InputText].text)
        onNodeWithContentDescription("Show the value").performClick()
        waitForIdle()
        assertEquals("rd-test-pw", tree())
    }

    @Test
    fun aTypedCharacterIsMaskedAtOnce() = runDesktopComposeUiTest(400, 120) {
        val state = TextFieldState()
        setContent { NetworkHelmTheme { SecretField(state, Modifier.testTag("secret")) } }
        onNodeWithTag("secret").performTextInput("p")
        val drawn = mutableListOf<TextLayoutResult>()
        onNodeWithTag("secret").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { val _ = it(drawn) }
        assertEquals("\u2022", drawn.single().layoutInput.text.text)
    }

    @Test
    fun aShownPasswordCanBeCopiedFromMenuAndKeyboardWhileAHiddenOneCannot() = runDesktopComposeUiTest(400, 200) {
        Locale.setDefault(Locale.ENGLISH)
        val clip = FakeClipboard()
        val state = TextFieldState("i8i3sryp")
        val copy = hasText("Copy") or hasText("Копировать")
        val copyKey = if ("mac" in System.getProperty("os.name").lowercase()) Key.MetaLeft else Key.CtrlLeft
        setContent {
            CompositionLocalProvider(LocalClipboard provides clip) {
                NetworkHelmTheme(dark = true) {
                    TextMenus(dark = true) {
                        HintHost { SecretField(state, Modifier.testTag("secret")) }
                    }
                }
            }
        }
        runOnIdle { state.edit { selectAll() } }
        onNodeWithTag("secret").performClick()
        runOnIdle { state.edit { selectAll() } }
        onNodeWithTag("secret").performKeyInput { withKeyDown(copyKey) { pressKey(Key.C) } }
        waitForIdle()
        assertNull(clip.entry, "a hidden password was copied")
        onNodeWithTag("secret").performMouseInput { rightClick(center) }
        waitForIdle()
        assertTrue(onAllNodes(copy).fetchSemanticsNodes().isEmpty(), "a hidden password offered Copy")

        onNodeWithContentDescription("Show the value").performClick()
        waitForIdle()
        onNodeWithTag("secret").performKeyInput { withKeyDown(copyKey) { pressKey(Key.C) } }
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("i8i3sryp", runBlocking { clip.readText() })
        clip.entry = null
        onNodeWithTag("secret").performMouseInput { rightClick(center) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(copy).fetchSemanticsNodes().isNotEmpty() }
        onNode(copy).performClick()
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("i8i3sryp", runBlocking { clip.readText() })

        clip.entry = null
        onNodeWithTag("secret").performClick()
        runOnIdle { state.edit { selectAll() } }
        onNodeWithTag("secret").performKeyInput { withKeyDown(copyKey) { pressKey(Key.C) } }
        waitUntil(timeoutMillis = 5_000) { clip.entry != null }
        assertEquals("i8i3sryp", runBlocking { clip.readText() })
    }

    @Test
    fun aDisabledFieldStaysMasked() = runDesktopComposeUiTest(400, 120) {
        Locale.setDefault(Locale.ENGLISH)
        val state = TextFieldState("secret")
        setContent { NetworkHelmTheme { SecretField(state, Modifier.testTag("secret"), enabled = false) } }
        onNodeWithContentDescription("Show the value").performClick()
        val tree = onNodeWithTag("secret").fetchSemanticsNode().config
        assertEquals("\u2022".repeat(6), tree[SemanticsProperties.InputText].text)
        assertEquals(tree[SemanticsProperties.InputText], tree[SemanticsProperties.EditableText])
    }
}
