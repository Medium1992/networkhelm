package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.table.SavedView
import com.vasmarfas.networkhelm.ui.table.TableLayout
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.theme.Theme
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.connect_save
import networkhelm.app.shared.generated.resources.form_apply
import networkhelm.app.shared.generated.resources.list_cancel
import networkhelm.app.shared.generated.resources.list_remove
import networkhelm.app.shared.generated.resources.table_view_delete
import networkhelm.app.shared.generated.resources.table_view_exists
import networkhelm.app.shared.generated.resources.table_view_local
import networkhelm.app.shared.generated.resources.table_view_missing
import networkhelm.app.shared.generated.resources.table_view_name
import networkhelm.app.shared.generated.resources.table_view_secret

@Composable
internal fun ColumnScope.TableViews(
    tables: TableLayouts,
    name: String,
    current: SavedView?,
    available: List<String>,
    quick: String?,
    apply: (SavedView) -> Unit,
) {
    val key = "views:$name"
    val views = tables[key]?.views.orEmpty()
    val field = remember { TextFieldState() }
    val title = field.text.toString().trim()
    var removing by remember { mutableStateOf<String?>(null) }
    val message = when {
        current == null -> Res.string.table_view_secret
        title in views -> Res.string.table_view_exists
        else -> Res.string.table_view_local
    }
    Text(stringResource(message), style = Theme.type.small, color = Theme.palette.muted)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextField(field, Modifier.weight(1f).testTag("view-name"), placeholder = stringResource(Res.string.table_view_name))
        Button(stringResource(Res.string.connect_save), {
            if (current != null) {
                tables[key] = TableLayout(views = views + (title to current))
                field.clearText()
            }
        }, Modifier.testTag("save-view"), enabled = current != null && title.isNotEmpty() && title !in views)
    }
    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(views.keys.sorted(), key = { it }) { id ->
            val view = views.getValue(id)
            val usable = view.conditions.all { it.column in available } && (view.choice == null || view.quick == quick) &&
                (!view.categories || view.categoryField == null || view.categoryField in available)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (removing == id) {
                    Text(stringResource(Res.string.table_view_delete, id), Modifier.weight(1f))
                    Button(stringResource(Res.string.list_cancel), { removing = null })
                    Button(stringResource(Res.string.list_remove), {
                        tables[key] = TableLayout(views = views - id)
                        removing = null
                    }, danger = true)
                } else {
                    Text(id, Modifier.weight(1f))
                    Button(stringResource(Res.string.form_apply), { apply(view) }, Modifier.testTag("apply-view-$id"), enabled = usable)
                    Button(stringResource(Res.string.list_remove), { removing = id })
                }
            }
            if (!usable) Text(stringResource(Res.string.table_view_missing), style = Theme.type.small, color = Theme.palette.warning)
        }
    }
}
