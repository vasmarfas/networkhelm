package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.sensitive
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.table_added
import networkhelm.app.shared.generated.resources.table_after
import networkhelm.app.shared.generated.resources.table_before
import networkhelm.app.shared.generated.resources.table_changed
import networkhelm.app.shared.generated.resources.table_compare
import networkhelm.app.shared.generated.resources.table_delta
import networkhelm.app.shared.generated.resources.table_pin
import networkhelm.app.shared.generated.resources.table_pin_count
import networkhelm.app.shared.generated.resources.table_pin_info
import networkhelm.app.shared.generated.resources.table_removed
import networkhelm.app.shared.generated.resources.table_unpin
import networkhelm.app.shared.generated.resources.table_unsupported
import networkhelm.app.shared.generated.resources.table_wait_live
import networkhelm.app.shared.generated.resources.window_loading

private val compared = setOf(
    "name", "type", "disabled", "dynamic", "active", "invalid", "running", "status", "interface", "actual-interface",
    "mac-address", "active-mac-address", "address", "active-address", "server", "active-server", "host-name",
    "on-interface", "bridge", "vid", "vlan-id", "list", "ssid", "vrf", "routing-table", "routing-mark",
    "dst-address", "src-address", "gateway", "immediate-gw", "distance", "scope", "target-scope", "pref-src",
    "network", "netmask", "action", "chain", "in-interface", "out-interface", "protocol", "src-port", "dst-port",
    "ip-address", "active-host-name",
    "src-address-list", "dst-address-list", "in-interface-list", "out-interface-list", "to-addresses", "to-ports",
    "reply-src-address", "reply-dst-address", "tcp-state", "connection-mark", "seen-reply", "assured", "fasttrack",
    "mtu", "actual-mtu", "l2mtu", "speed", "full-duplex", "arp", "pvid", "enabled", "forward-to", "cname",
)

private val connectionFields = compared + listOf(
    "reply-src-port", "reply-dst-port", "srcnat", "dstnat", "hw-offload", "confirmed", "dying", "expected",
    "labels", "zone", "orig-zone", "reply-zone", "connection-type", "uses-helper",
)

internal fun snapshotRows(rows: List<Item>, schema: MenuSchema): List<Item> {
    val fields = when (schema.path.toString()) {
        "firewall/connection", "ip/firewall/connection", "ipv6/firewall/connection" -> connectionFields
        else -> compared
    }
    val allowed = fields.filterTo(HashSet()) { schema.argument(it)?.sensitive() != true }
    return rows.map { row -> Item(row.id, row.values.filterKeys { it in allowed }) }
}

internal class Change(val before: Item?, val after: Item?)

internal fun changes(before: List<Item>, after: List<Item>): List<Change> {
    val counts = before.groupingBy { it }.eachCountTo(linkedMapOf())
    val added = ArrayList<Item>()
    for (row in after) {
        val count = counts[row] ?: 0
        if (count == 0) added += row else if (count == 1) counts.remove(row) else counts[row] = count - 1
    }
    val gone = linkedMapOf<String, ArrayDeque<Item>>()
    for ((row, count) in counts) {
        val group = gone.getOrPut(row.id) { ArrayDeque() }
        repeat(count) { group.addLast(row) }
    }
    return buildList {
        for (row in added) add(Change(gone[row.id]?.removeFirstOrNull(), row))
        for (group in gone.values) for (row in group) add(Change(row, null))
    }
}

@Composable
internal fun ColumnScope.TableChanges(
    rows: List<Item>,
    schema: MenuSchema,
    ready: Boolean,
    frozen: List<Item>?,
    freeze: (List<Item>?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember(ready, frozen) { mutableStateOf<List<Change>?>(null) }
    var unsupported by remember { mutableStateOf(false) }
    Text(stringResource(Res.string.table_pin_info), style = Theme.type.small, color = Theme.palette.muted)
    if (!ready) Text(stringResource(Res.string.table_wait_live), color = Theme.palette.warning)
    if (frozen != null) Text(stringResource(Res.string.table_pin_count, frozen.size))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(stringResource(if (frozen == null) Res.string.table_pin else Res.string.table_compare), {
            busy = true
            scope.launch {
                try {
                    val current = withContext(Dispatchers.Default) { snapshotRows(rows, schema) }
                    unsupported = current.any { it.values.isEmpty() }
                    result = null
                    if (!unsupported) {
                        if (frozen == null) freeze(current)
                        else result = withContext(Dispatchers.Default) { changes(frozen, current) }
                    }
                } finally {
                    busy = false
                }
            }
        }, Modifier.testTag("pin-compare"), enabled = ready && !busy, primary = true)
        if (frozen != null) Button(stringResource(Res.string.table_unpin), { freeze(null) }, enabled = !busy)
    }
    if (busy) Text(stringResource(Res.string.window_loading))
    if (unsupported) Text(stringResource(Res.string.table_unsupported), color = Theme.palette.warning)
    if (!ready) return
    val diff = result ?: return
    val added = diff.count { it.before == null }
    val removed = diff.count { it.after == null }
    Text(stringResource(Res.string.table_delta, added, removed, diff.size - added - removed))
    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(diff) { change ->
            val left = change.before
            val right = change.after
            val title = when {
                left == null -> Res.string.table_added
                right == null -> Res.string.table_removed
                else -> Res.string.table_changed
            }
            Text(stringResource(title) + "  " + (right?.id ?: left?.id.orEmpty()), style = Theme.type.strong)
            val keys = left?.values.orEmpty().keys + right?.values.orEmpty().keys
            for (key in keys) {
                val old = left?.get(key)
                val now = right?.get(key)
                if (old == now) continue
                Text(key, color = Theme.palette.muted)
                if (old != null) Text(stringResource(Res.string.table_before) + "  " + old)
                if (now != null) Text(stringResource(Res.string.table_after) + "  " + now)
            }
        }
    }
}
