package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.session.ConnectionPage
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.theme.Theme
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.connections_clear
import networkhelm.app.shared.generated.resources.connections_next
import networkhelm.app.shared.generated.resources.connections_previous
import networkhelm.app.shared.generated.resources.connections_search
import networkhelm.app.shared.generated.resources.list_find
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ConnectionPages(page: ConnectionPage, total: Int, compact: Boolean, change: (ConnectionPage) -> Unit) {
    val pages = (total - 1).coerceAtLeast(0) / ConnectionPage.SIZE + 1
    if (page.index >= pages) {
        LaunchedEffect(page, pages) { change(page.copy(index = pages - 1)) }
        return
    }
    val text = remember(page.search) { TextFieldState(page.search) }
    val query = text.text.toString().trim()
    val valid = query.length <= ConnectionPage.SEARCH_LENGTH && query.none { it.isISOControl() }
    val search: @Composable RowScope.() -> Unit = {
        TextField(
            text,
            Modifier.weight(1f).testTag("connections-search").onPreviewKeyEvent {
                if (it.key != Key.Enter || it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (valid) change(ConnectionPage(search = query))
                true
            },
            placeholder = stringResource(Res.string.connections_search),
            error = !valid,
        )
        IconButton(Lucide.Search, stringResource(Res.string.list_find), { change(ConnectionPage(search = query)) }, Modifier.testTag("connections-submit"), enabled = valid)
        if (text.text.isNotEmpty() || page.search.isNotEmpty()) {
            IconButton(Lucide.X, stringResource(Res.string.connections_clear), {
                text.clearText()
                change(ConnectionPage())
            }, Modifier.testTag("connections-clear"))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(4.dp)) {
        val stacked = compact || maxWidth < 570.dp
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                IconButton(Lucide.ChevronLeft, stringResource(Res.string.connections_previous), { change(page.copy(index = page.index - 1)) }, enabled = page.index > 0)
                Select(page.index, remember(pages) { (0 until pages).toList() }, { "${it + 1} / $pages" }, { change(page.copy(index = it)) }, Modifier.width(102.dp).testTag("connections-page"))
                IconButton(Lucide.ChevronRight, stringResource(Res.string.connections_next), { change(page.copy(index = page.index + 1)) }, Modifier.testTag("connections-next"), enabled = page.index + 1 < pages)
                val start = page.index * ConnectionPage.SIZE
                val end = start + minOf(ConnectionPage.SIZE, total - start)
                Text(if (total == 0) "0" else "${start + 1}-$end / $total", style = Theme.type.small, maxLines = 1)
                if (!stacked) search()
            }
            if (stacked) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically, search)
        }
    }
}
