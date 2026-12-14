package com.vasmarfas.networkhelm.ui.table

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import com.vasmarfas.networkhelm.ui.theme.Evangelion
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import com.vasmarfas.networkhelm.ui.theme.Palette
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DataTableViewportTest {

    @Test
    fun partialColumnsAndTheirNeighboursStayInTheRow() {
        val ends = intArrayOf(178, 278, 378, 478, 578, 678)
        assertEquals(0..5, columnRange(ends, 0, 0))
        assertEquals(0..5, columnRange(ends, 0, 800))
        assertEquals(0..1, columnRange(ends, 0, 178))
        assertEquals(0..2, columnRange(ends, 0, 179))
        assertEquals(1..4, columnRange(ends, 278, 200))
        assertEquals(0..5, columnRange(ends, 277, 202))
        assertEquals(3..5, columnRange(ends, 478, 240))
        assertTrue(columnRange(intArrayOf(), 0, 240).isEmpty())
    }

    @Test
    fun sortFollowsTheFieldRulesThatArriveAfterTheFirstRows() = runDesktopComposeUiTest(360, 240) {
        val rows = listOf("A", "FWD")
        val state = TableState<String>()
        state.toggle("forward-to", false)
        var described by mutableStateOf(false)
        setContent {
            NetworkHelmTheme {
                val ready = described
                val column = TableColumn<String>("forward-to", "Forward To", 120.dp) {
                    if (it == "FWD") "a" else if (ready) "" else "z"
                }
                DataTable(rows, listOf(column), key = { it }, state = state, sortRevision = ready)
            }
        }
        waitUntil(timeoutMillis = 5_000) { state.displayed == listOf("FWD", "A") }
        runOnIdle { described = true }
        waitUntil(timeoutMillis = 5_000) { state.displayed == rows }
    }

    @Test
    fun originalRowNumbersAreLookedUpOnlyAfterSortingOrForDuplicateKeys() = runDesktopComposeUiTest(360, 240) {
        val columns = listOf(TableColumn<String>("name", "Name", 120.dp) { it })
        val state = TableState<String>()
        var rows by mutableStateOf(listOf("c", "a", "b"))
        var lookups = 0
        setContent {
            NetworkHelmTheme {
                DataTable(
                    rows, columns, key = { it }, modifier = Modifier.fillMaxSize(), state = state,
                    numbers = { lookups++; rows.lastIndexOf(it).toString() }, numberByIndex = true,
                )
            }
        }
        fun numbers() = onAllNodes(hasTestTag("number")).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].single().text }
        assertEquals(listOf("0", "1", "2"), numbers())
        assertEquals(0, lookups)
        runOnIdle { state.toggle("name", false) }
        waitUntil(timeoutMillis = 5_000) { state.displayed == listOf("a", "b", "c") }
        assertEquals(listOf("1", "2", "0"), numbers())
        runOnIdle {
            state.sort = emptyList()
            rows = listOf("a", "b", "a")
        }
        assertEquals(listOf("2", "1", "2"), numbers())
    }

    @Test
    fun offscreenTextStaysMaskedAndTheLastColumnStillOpens() = runDesktopComposeUiTest(270, 200) {
        var lastDrawn = false
        val columns = List(6) { i ->
            TableColumn<String>("c$i", "Header $i", 100.dp, shown = { if (i == 5) "masked" else it }, icon = { _, _ ->
                if (i == 5) lastDrawn = true
                null
            }) { "value $i" }
        }
        var opened: String? = null
        val state = TableState<String>()
        setContent {
            NetworkHelmTheme {
                DataTable(
                    listOf("row"), columns, key = { it }, modifier = Modifier.fillMaxSize(), state = state,
                    numbers = { "1" }, flags = { "D" }, highlight = "ask", onOpenColumn = { _, key -> opened = key },
                )
            }
        }
        waitForIdle()
        assertFalse(lastDrawn)
        val before = onNodeWithText("masked").fetchSemanticsNode().config
        assertFalse(SemanticsActions.GetTextLayoutResult in before)
        assertEquals(1, before[SemanticsProperties.Text].single().spanStyles.size)
        onNodeWithText("value 5").assertDoesNotExist()
        repeat(5) { onNodeWithTag("scroll-right").performClick() }
        waitForIdle()
        val last = onNodeWithText("masked").assertIsDisplayed()
        assertTrue(lastDrawn)
        assertTrue(SemanticsActions.GetTextLayoutResult in last.fetchSemanticsNode().config)
        assertFalse(SemanticsActions.GetTextLayoutResult in onNodeWithText("value 0").fetchSemanticsNode().config)
        last.performMouseInput {
            moveTo(center)
            press()
            release()
            advanceEventTime(70)
            press()
            release()
        }
        waitForIdle()
        assertEquals(setOf("row"), state.selected)
        assertEquals("c5", opened)
        repeat(5) { onNodeWithTag("scroll-left").performClick() }
        waitForIdle()
        onNodeWithText("value 0").assertIsDisplayed()
        onNodeWithText("value 5").assertDoesNotExist()
    }

    @Test
    fun aPlainCellNeedsNoSpansAndMatchesUseTheOriginalCase() {
        val style = SpanStyle()
        val text = "aBcdAB"
        assertTrue(marked(text, "", style).spanStyles.isEmpty())
        assertTrue(marked(text, "z", style).spanStyles.isEmpty())
        val result = marked(text, "ab", style)
        assertEquals(text, result.text)
        assertEquals(listOf(0 to 2, 4 to 6), result.spanStyles.map { it.start to it.end })
    }

    @Test
    fun evaFramesTheHeaderAndKeepsTheOriginalStateText() {
        for (dark in listOf(false, true)) {
            runDesktopComposeUiTest(400, 200) {
                lateinit var palette: Palette
                setContent {
                    NetworkHelmTheme(Evangelion, dark = dark) {
                        palette = Theme.palette
                        DataTable(
                            listOf("established", "time-wait"),
                            listOf(TableColumn<String>("tcp-state", "TCP State", 140.dp) { it }),
                            key = { it }, modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                waitForIdle()
                assertEquals(palette.accent, captureToImage().toPixelMap()[40, 0])
                onNodeWithText("established").assertIsDisplayed()
                onNodeWithText("time-wait").assertIsDisplayed()
            }
        }
    }
}
