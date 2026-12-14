package com.vasmarfas.networkhelm.ui.main

import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.ui.table.SavedSort
import com.vasmarfas.networkhelm.ui.table.TableLayout
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ContainerColumnsTest {
    private val path = MenuPath.parse("container")
    private val schema = MenuSchema(path, NodeKind.List, emptyList(), listOf("print"), emptyList())
    private val tables = TableLayouts(MemoryStorage())
    private val old = TableLayout(columns = listOf(
        "auto-restart-interval", "check-certificate", "cmd", "cpu-list", "cpu-usage",
        "default-healthcheck-cmd", "default-healthcheck-interval", "name",
    ))
    private val standard = listOf(
        "name", "root-dir", "interface", "mounts", "mountlists", "envlists", "devices", "tag", "env-current", "cpu-usage", "memory-current",
        "swap-current", "app-size", "data-size",
    )

    @Test
    fun keepsTheRouterColumnsAndFallsBackToTheBundledWindow() {
        val described = standard - "devices"
        assertEquals(described, listColumns("container", PackPath(columns = described), schema, emptySet()))
        assertEquals(standard, listColumns("container", PackPath(columns = old.columns), schema, emptySet()))
        assertEquals(standard, listColumns("container", null, schema, emptySet()))
        assertEquals(standard, listColumns("container", PackPath(), schema, emptySet()))
        val earlier = listColumns("container", null, schema, setOf("mount", "envlist"))
        assertEquals("mount", earlier[3])
        assertEquals("envlist", earlier[5])
    }

    @Test
    fun nativeContainerSkipsTheSameObsoleteLayout() {
        val native = "native/146/1/container/container"
        val nativePath = MenuPath.parse(native)
        tables[native] = old
        assertNull(tables.listLayout(native, nativePath, null, schema).second)
        assertEquals(standard, listColumns(native, null, schema, emptySet()))
        tables[native] = old.copy(detail = true)
        assertEquals(old.copy(detail = true), tables.listLayout(native, nativePath, null, schema).second)
    }

    @Test
    fun skipsTheOldEightColumnsOnlyUntilTheUserChoosesThemAgain() {
        tables["container"] = old
        val (key, saved) = tables.listLayout("container", path, null, schema)
        assertNull(saved)
        assertEquals(old, tables["container"])
        tables[key] = old
        assertEquals(old, tables.listLayout("container", path, null, schema).second)
        tables[key] = TableLayout()
        assertEquals(emptyList(), tables.listLayout("container", path, null, schema).second?.columns)
    }

    @Test
    fun keepsManualOrderVisibilitySizeAndSort() {
        for (manual in listOf(
            old.copy(columns = old.columns.reversed()),
            old.copy(columns = listOf("interface", "name")),
            old.copy(widths = mapOf("name" to 220f)),
            old.copy(sort = listOf(SavedSort("name", true))),
            old.copy(detail = true),
        )) {
            tables["container"] = manual
            assertEquals(manual, tables.listLayout("container", path, null, schema).second)
        }
    }

    @Test
    fun linuxContainerKeepsItsOwnLayout() {
        val linux = PackPath(columns = listOf("name", "image"))
        tables["container"] = old
        assertNull(tables.listLayout("ssh:container", path, linux, schema).second)
        val custom = TableLayout(columns = listOf("image"))
        tables["ssh:container"] = custom
        assertEquals("ssh:container" to custom, tables.listLayout("ssh:container", path, linux, schema))
        assertEquals(linux.columns, listColumns("ssh:container", linux, schema, emptySet()))
    }
}
