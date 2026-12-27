package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.journal.EditRecord
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.sensitive
import com.vasmarfas.networkhelm.offline.IncompleteExportException
import com.vasmarfas.networkhelm.offline.MenuDifference
import com.vasmarfas.networkhelm.offline.OfflineSession
import com.vasmarfas.networkhelm.offline.compare
import com.vasmarfas.networkhelm.offline.configOf
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.theme.Theme
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.compare_incomplete
import networkhelm.app.shared.generated.resources.compare_same
import networkhelm.app.shared.generated.resources.fleet_backup
import networkhelm.app.shared.generated.resources.fleet_included
import networkhelm.app.shared.generated.resources.fleet_cancel
import networkhelm.app.shared.generated.resources.fleet_clear
import networkhelm.app.shared.generated.resources.fleet_close
import networkhelm.app.shared.generated.resources.fleet_compare
import networkhelm.app.shared.generated.resources.fleet_confirm
import networkhelm.app.shared.generated.resources.fleet_copy_error
import networkhelm.app.shared.generated.resources.fleet_copy_note
import networkhelm.app.shared.generated.resources.fleet_delete
import networkhelm.app.shared.generated.resources.fleet_delete_ask
import networkhelm.app.shared.generated.resources.fleet_history_empty
import networkhelm.app.shared.generated.resources.fleet_history_info
import networkhelm.app.shared.generated.resources.fleet_newer
import networkhelm.app.shared.generated.resources.fleet_no_copies
import networkhelm.app.shared.generated.resources.fleet_offline_open
import networkhelm.app.shared.generated.resources.fleet_older
import networkhelm.app.shared.generated.resources.fleet_plan
import networkhelm.app.shared.generated.resources.fleet_plan_note
import networkhelm.app.shared.generated.resources.fleet_reading
import networkhelm.app.shared.generated.resources.fleet_refresh
import networkhelm.app.shared.generated.resources.fleet_repeat
import networkhelm.app.shared.generated.resources.fleet_save
import networkhelm.app.shared.generated.resources.fleet_save_note
import networkhelm.app.shared.generated.resources.fleet_show
import networkhelm.app.shared.generated.resources.fleet_undo
import org.jetbrains.compose.resources.stringResource

private fun EditRecord.title() = listOf(path.cli, kind.name, ids.joinToString()).filter { it.isNotBlank() }.joinToString("   ")

@Composable
internal fun History(shell: Shell, tabs: List<RouterTab>) {
    val f = shell.fleet
    val p = Theme.palette
    val devices = f.active()
    val records = devices.flatMap { tab ->
        tab.journal.records.collectAsState().value.map { tab to it }
    }.sortedByDescending { it.second.time }
    val pending = f.edits.toList()
    HintLine(stringResource(Res.string.fleet_history_info))
    if (pending.isNotEmpty()) {
        Text(stringResource(Res.string.fleet_plan), style = Theme.type.strong)
        HintLine(stringResource(Res.string.fleet_plan_note))
        Actions {
            Button(stringResource(Res.string.fleet_confirm, pending.size), {
                val byTab = pending.associateBy { it.tab }
                f.edits.clear()
                f.run(byTab.keys.toList()) { tab ->
                    f.applyChecked(byTab.getValue(tab))
                }
            }, Modifier.testTag("fleet-apply"), enabled = !f.running, primary = true)
            Button(stringResource(Res.string.fleet_cancel), { f.edits.clear() }, enabled = !f.running)
        }
    } else if (records.isEmpty()) HintLine(stringResource(Res.string.fleet_history_empty))
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (tab in devices) {
            val edit = f.unverified[tab]
            if (edit != null) item {
                Panel {
                    Text(tab.title, style = Theme.type.strong)
                    Text(listOfNotNull(edit.path.cli, edit.id).joinToString("  "), style = Theme.type.mono)
                    Status(Result.Unverified)
                    Button(stringResource(Res.string.fleet_refresh), {
                        f.run(listOf(tab)) { f.recheck(edit) }
                    }, Modifier.testTag("fleet-recheck"), enabled = !f.running)
                }
            }
            val result = f.results[tab] ?: continue
            if (result == Result.Unverified && edit != null) continue
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tab.title, Modifier.weight(1f), style = Theme.type.small)
                    Box(Modifier.weight(1f)) { Status(result) }
                }
            }
        }
        items(pending.size) { i ->
            val edit = pending[i]
            Panel {
                Text(edit.tab.title, style = Theme.type.strong)
                Text(listOfNotNull(edit.path.cli, edit.id).joinToString("  "), style = Theme.type.mono)
                for ((name, value) in edit.changes) {
                    Text(name, color = p.accent)
                    Text(stringResource(Res.string.fleet_older) + "   " + edit.expected.getValue(name), color = p.muted)
                    Text(stringResource(Res.string.fleet_newer) + "   " + value, color = p.text)
                }
            }
        }
        if (pending.isEmpty()) items(records.size) { index ->
            val (source, record) = records[index]
            val others = tabs.filter { it !== source && it.session.device.platform == source.session.device.platform }
            Panel {
                Text(source.title, style = Theme.type.strong)
                HintLine(timeOf(record.time))
                Text(record.title(), style = Theme.type.mono)
                if (f.detailed) {
                    val fields = record.after.keys.filterNot { it in record.secret || sensitive(it) }
                    for (field in fields) Text(field + "   " + record.after[field].orEmpty(), style = Theme.type.mono)
                }
                Actions {
                    Button(stringResource(Res.string.fleet_show), {
                        shell.showDevice(source)
                        source.openJournal(source.title)
                    })
                    if (record.reversible()) {
                        Button(stringResource(Res.string.fleet_undo), {
                            f.run(listOf(source)) { tab -> f.prepare(tab, record, undo = true) }
                        }, Modifier.testTag("fleet-undo-$index"), enabled = !f.running)
                        if (record.ids.isEmpty()) Button(stringResource(Res.string.fleet_repeat), {
                            f.run(others) { tab -> f.prepare(tab, record, undo = false) }
                        }, Modifier.testTag("fleet-repeat-$index"), enabled = !f.running && others.isNotEmpty())
                    }
                }
            }
        }
    }
}

@Composable
internal fun Copies(shell: Shell, tabs: List<RouterTab>) {
    val f = shell.fleet
    val lib = f.copies
    val scope = rememberCoroutineScope()
    val picked = remember { mutableStateListOf<CopyInfo>() }
    var failure by remember { mutableStateOf<Exception?>(null) }
    var busy by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<CopyInfo?>(null) }
    var saving by remember { mutableStateOf<List<RouterTab>?>(null) }
    val ready = !busy && !f.running
    val compatible = tabs.filter { it.session.capabilities.export && !it.session.capabilities.offline }
    fun task(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        failure = null
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(lib) { task { lib.load() } }
    val single = picked.singleOrNull()
    val target = when (picked.size) {
        0 -> tabs.takeIf { it.size == 2 }?.last()
        1 -> tabs.singleOrNull()
        else -> null
    }
    val first = picked.firstOrNull()?.platform ?: tabs.firstOrNull()?.session?.device?.platform
    val last = picked.getOrNull(1)?.platform ?: target?.session?.device?.platform
    val canCompare = first != null && first == last && (picked.size == 2 || tabs.size + picked.size == 2) &&
        (picked.size == 2 || tabs.all { it.session.capabilities.export }) && first in setOf(Platform.RouterOs, Platform.OpenWrt, Platform.Keenetic, Platform.Vyos)
    var compared by remember { mutableStateOf<List<MenuDifference>?>(null) }
    val comparison = compared
    if (comparison != null) {
        Button(stringResource(Res.string.fleet_close), { compared = null })
        if (comparison.isEmpty()) HintLine(stringResource(Res.string.compare_same))
        LazyColumn(Modifier.fillMaxSize().testTag("fleet-differences"), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (diff in comparison) {
                item {
                    Panel {
                        Text(diff.path.cli, style = Theme.type.strong)
                        Text("+${diff.added.size}   -${diff.removed.size}   ~${diff.changed.size}", style = Theme.type.mono)
                    }
                }
                if (f.detailed) items(diff.changed) { (before, after) ->
                    val fields = (before.values.keys + after.values.keys).filter { !sensitive(it) && before[it] != after[it] }
                    Text(listOf(after.id, fields.joinToString()).joinToString("  "), style = Theme.type.small)
                }
            }
        }
        return
    }
    Selected(tabs)
    Actions {
        Button(stringResource(Res.string.fleet_backup), { saving = compatible }, Modifier.testTag("fleet-copy"), enabled = ready && compatible.isNotEmpty() && saving == null, primary = true)
        Button(stringResource(Res.string.fleet_compare), {
            val chosen = picked.toList()
            val platform = first ?: return@Button
            task {
                val left = chosen.getOrNull(0)?.let { requireNotNull(lib.read(it)) } ?: tabs.first().session.export()
                val right = chosen.getOrNull(1)?.let { requireNotNull(lib.read(it)) } ?: tabs.last().session.export()
                compared = withContext(Dispatchers.Default) {
                    val old = configOf(platform, left)
                    val recent = configOf(platform, right)
                    compare(old, recent)
                }
            }
        }, Modifier.testTag("fleet-compare"), enabled = ready && canCompare)
        if (single != null) {
            Button(stringResource(Res.string.fleet_offline_open), {
                task {
                    val body = requireNotNull(lib.read(single))
                    val config = withContext(Dispatchers.Default) { configOf(single.platform, body) }
                    if (!config.comparable) throw IncompleteExportException()
                    val device = DeviceInfo(single.platform, single.identity, single.version, "", "", emptySet(), emptySet())
                    shell.add(OfflineSession(config, device, body), timeOf(Instant.fromEpochMilliseconds(single.instant)))
                    shell.fleetShown = false
                }
            }, enabled = ready)
            Button(stringResource(Res.string.fleet_delete), { removing = single }, enabled = ready, danger = true)
        }
        if (tabs.isNotEmpty()) Button(stringResource(Res.string.fleet_clear), { f.selected.clear() }, enabled = ready)
    }
    if (failure != null) {
        val message = if (failure is IncompleteExportException) Res.string.compare_incomplete else Res.string.fleet_copy_error
        Text(stringResource(message), color = Theme.palette.danger)
    }
    if (busy) HintLine(stringResource(Res.string.fleet_reading))
    val queue = saving
    val remove = removing
    if (queue != null) {
        Panel {
            Text(stringResource(Res.string.fleet_included, queue.size), style = Theme.type.strong)
            Selected(queue)
            HintLine(stringResource(Res.string.fleet_save_note))
            Actions {
                Button(stringResource(Res.string.fleet_save), {
                    saving = null
                    f.run(queue, f.copyResults) { tab -> lib.save(tab) }
                }, Modifier.testTag("fleet-save"), enabled = ready, primary = true)
                Button(stringResource(Res.string.fleet_cancel), { saving = null })
            }
        }
    } else if (remove != null) {
        Panel {
            Text(remove.identity + "   " + timeOf(Instant.fromEpochMilliseconds(remove.instant)))
            Text(stringResource(Res.string.fleet_delete_ask))
            Actions {
                Button(stringResource(Res.string.fleet_delete), {
                    task {
                        lib.remove(remove)
                        picked.remove(remove)
                        removing = null
                    }
                }, danger = true, enabled = ready)
                Button(stringResource(Res.string.fleet_cancel), { removing = null })
            }
        }
    } else HintLine(stringResource(Res.string.fleet_copy_note))
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (tab in tabs) {
            val result = f.copyResults[tab] ?: continue
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tab.title, style = Theme.type.small)
                    Status(result)
                }
            }
        }
        if (lib.entries.isEmpty() && !busy) item { HintLine(stringResource(Res.string.fleet_no_copies)) }
        items(lib.entries, key = { it.key }) { entry ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(entry in picked, { if (it) picked.add(entry) else picked.remove(entry) }, enabled = ready && (entry in picked || picked.size < 2))
                    Column(Modifier.weight(1f)) {
                        Text(entry.identity + "   " + entry.address, style = Theme.type.strong)
                        HintLine(timeOf(Instant.fromEpochMilliseconds(entry.instant)) + "   " + entry.platform.name + " " + entry.version)
                        if (f.detailed) Text(entry.bytes.toString() + " B", style = Theme.type.mono)
                    }
                }
            }
        }
    }
}
