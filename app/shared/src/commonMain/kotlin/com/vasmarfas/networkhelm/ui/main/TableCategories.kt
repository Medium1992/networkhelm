package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.model.ABOUT
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.sensitive
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.table.CommentMode
import com.vasmarfas.networkhelm.ui.theme.Theme
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.table_category_default
import networkhelm.app.shared.generated.resources.table_category_off
import networkhelm.app.shared.generated.resources.table_category_order
import networkhelm.app.shared.generated.resources.table_category_search

private val credentials = setOf("env-current", "env", "secret-env", "environment", "api-key", "api-secret", "token", "access-token", "refresh-token")

internal fun categoryFields(available: List<String>, schema: MenuSchema, preset: String?, comments: CommentMode): List<String> {
    val arguments = schema.arguments.associateBy { it.name }
    val variables = schema.path.segments.lastOrNull() == "envs"
    return (listOfNotNull(preset) + available).distinct().filter { key ->
        key.isNotBlank() && key != ABOUT && (!key.startsWith('.') || key == ".name") && key !in schema.lacks &&
            key.lowercase().replace('_', '-').replace(' ', '-') !in credentials && !(variables && key.equals("value", true)) &&
            (key != "comment" || comments != CommentMode.Hidden) && !(arguments[key]?.sensitive() ?: sensitive(key))
    }
}

@Composable
internal fun ColumnScope.CategoryPicker(
    fields: List<String>,
    selected: String?,
    preset: String?,
    ordered: Boolean,
    named: (String) -> String,
    choose: (String?) -> Unit,
) {
    val palette = Theme.palette
    val search = remember { TextFieldState() }
    val query = search.text.toString().trim()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextField(search, Modifier.weight(1f).testTag("category-search"), placeholder = stringResource(Res.string.table_category_search))
        Button(stringResource(Res.string.table_category_off), { choose(null) }, Modifier.testTag("category-off"))
    }
    if (ordered) Text(stringResource(Res.string.table_category_order), style = Theme.type.small, color = palette.muted)
    val choices = fields.filter { query.isEmpty() || it.contains(query, true) || named(it).contains(query, true) }
    LazyColumn(Modifier.weight(1f, fill = false)) {
        items(choices, key = { it }) { field ->
            val title = named(field)
            Row(
                Modifier.fillMaxWidth().background(if (field == selected) palette.selection else palette.surface)
                    .clickable { choose(field) }.hand().testTag("category-$field").padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (field == selected) UnstyledIcon(Lucide.Check, null, tint = palette.accent)
                Text(title, Modifier.weight(1f), color = palette.text)
                if (field == preset) Text(stringResource(Res.string.table_category_default), style = Theme.type.small, color = palette.accent)
                else if (field != title) Text(field, style = Theme.type.mono, color = palette.muted)
            }
        }
    }
}
