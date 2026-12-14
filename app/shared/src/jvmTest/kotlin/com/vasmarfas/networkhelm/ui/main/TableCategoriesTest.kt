package com.vasmarfas.networkhelm.ui.main

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.table.CommentMode
import com.vasmarfas.networkhelm.ui.table.TableLayout
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.NetworkHelmTheme
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json

@OptIn(ExperimentalTestApi::class)
class TableCategoriesTest {
    private val path = MenuPath.parse("ip/firewall/address-list")
    private val schema = MenuSchema(
        path, NodeKind.List, emptyList(), listOf("print"),
        listOf(Argument("address", ValueType.Text()), Argument("list", ValueType.Text()), Argument("pin", ValueType.Secret)),
        lacks = setOf("removed"),
    )

    @Test
    fun onlySafeColumnsCanBecomeHeaders() {
        val fields = listOf(".id", "list", "address", "password", "pin", "removed", "comment", "address")
        assertEquals(listOf("address", "list"), categoryFields(fields, schema, "address", CommentMode.Hidden))
        assertEquals(listOf("list", "address", "comment"), categoryFields(fields, schema, "pin", CommentMode.Above))
    }

    @Test
    fun environmentValuesAreNotGroupLabelsEvenWhenTheRouterCallsThemText() {
        val fields = listOf("name", "key", "value", "env-current", "Env Current", "secret-env", "api-key", "access_token")
        for (path in listOf("container/envs", "native/20/1/container/envs")) {
            val variables = MenuSchema(MenuPath.parse(path), NodeKind.List, emptyList(), emptyList(), emptyList())
            assertEquals(listOf("name", "key"), categoryFields(fields, variables, "value", CommentMode.Above))
        }
        assertEquals(listOf("value"), categoryFields(listOf("value"), schema, null, CommentMode.Above))
    }

    @Test
    fun layoutsFromBeforeTheFieldPickerStillUseThePreset() {
        val layout = Json.decodeFromString<TableLayout>("""{"categories":true}""")
        assertTrue(layout.categories)
        assertNull(layout.categoryField)
        val chosen = layout.copy(categoryField = "list")
        assertEquals(chosen, Json.decodeFromString<TableLayout>(Json.encodeToString(TableLayout.serializer(), chosen)))
    }

    @Test
    fun aLargeTableGroupsOnceAfterTheLastPage() = runDesktopComposeUiTest(950, 560) {
        val rows = List(50_000) {
            Item("*$it", mapOf("address" to "row $it", "list" to if (it % 2 == 0) "office" else "lab"))
        }
        val complete = CompletableDeferred<Unit>()
        var watches = 0
        val session = object : DeviceSession by FakeRouter(schemas = mapOf(path.toString() to schema)) {
            override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
                watches++
                emit(ListEvent.Progress(2500, rows.size, rows.take(2500)))
                complete.await()
                emit(ListEvent.Snapshot(rows))
            }
        }
        val storage = MemoryStorage()
        val tables = TableLayouts(storage)
        tables[path.toString()] = TableLayout(categories = true, categoryField = "list")
        val tab = RouterTab(session, "192.0.2.1", bundledPacks().values, storage, tables)
        val spec = WindowSpec("Firewall", listOf(WindowTab("Addresses", path, PackPath(columns = listOf("address")))), 0)
        setContent { NetworkHelmTheme { PathWindow(session, spec, tables, tab::openItem, tab::open) {} } }
        waitUntil(timeoutMillis = 5000) { onAllNodes(hasText("row 0")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("office").assertDoesNotExist()
        complete.complete(Unit)
        waitUntil(timeoutMillis = 10000) {
            onAllNodes(hasText("lab")).fetchSemanticsNodes().size == 1 &&
                onAllNodes(hasText("row 0")).fetchSemanticsNodes().isEmpty()
        }
        onNodeWithText("row 1").assertExists()
        assertEquals(1, watches)
    }

    @Test
    fun chooseAFieldOutsideTheVisibleColumnsAndKeepItWithTheView() = runDesktopComposeUiTest(950, 560) {
        Locale.setDefault(Locale.ENGLISH)
        val rows = listOf(
            Item("*1", mapOf("address" to "192.0.2.1", "list" to "office", "pin" to "hidden")),
            Item("*2", mapOf("address" to "192.0.2.2", "list" to "lab")),
            Item("*3", mapOf("address" to "192.0.2.3", "list" to "office")),
        )
        val router = FakeRouter(mapOf(path.toString() to rows), schemas = mapOf(path.toString() to schema))
        val storage = MemoryStorage()
        val tables = TableLayouts(storage)
        val tab = RouterTab(router, "192.0.2.1", bundledPacks().values, storage, tables)
        val spec = WindowSpec("Firewall", listOf(WindowTab("Addresses", path, PackPath(columns = listOf("address")))), 0)
        setContent { NetworkHelmTheme { PathWindow(router, spec, tables, tab::openItem, tab::open) {} } }
        waitUntil(timeoutMillis = 5000) { onAllNodes(hasText("192.0.2.2")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("office").assertDoesNotExist()
        onNodeWithTag("categories").performClick()
        onNodeWithTag("category-pin").assertDoesNotExist()
        onNodeWithTag("category-search").performTextInput("lis")
        onNodeWithTag("category-list").performClick()
        waitUntil(timeoutMillis = 5000) {
            tables[path.toString()]?.categoryField == "list" && onAllNodes(hasText("office")).fetchSemanticsNodes().size == 1
        }
        onNodeWithText("lab").assertExists()
        onNodeWithText("hidden").assertDoesNotExist()
        onNodeWithTag("table-tools").performClick()
        onNodeWithText("Saved views").performClick()
        onNodeWithTag("view-name").performTextInput("by-list")
        onNodeWithTag("save-view").performClick()
        assertEquals("list", tables["views:$path"]?.views?.get("by-list")?.categoryField)
        onNodeWithTag("close-tool").performClick()
        onNodeWithTag("categories").performClick()
        onNodeWithTag("category-off").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodes(hasText("office")).fetchSemanticsNodes().isEmpty() }
        onNodeWithTag("table-tools").performClick()
        onNodeWithText("Saved views").performClick()
        onNodeWithTag("apply-view-by-list").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodes(hasText("office")).fetchSemanticsNodes().size == 1 }
    }
}
