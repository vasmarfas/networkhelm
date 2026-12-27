package com.vasmarfas.networkhelm.ui.fleet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.PlacementButton
import com.vasmarfas.networkhelm.Shell
import com.vasmarfas.networkhelm.app.DeviceKind
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.demo.demoHosts
import com.vasmarfas.networkhelm.ui.connect.kindLabel
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.main.Meter
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evaPanel
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import com.vasmarfas.networkhelm.ui.theme.on
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.compare_incomplete
import networkhelm.app.shared.generated.resources.fleet_access_paused
import networkhelm.app.shared.generated.resources.fleet_suspended
import networkhelm.app.shared.generated.resources.fleet_applied
import networkhelm.app.shared.generated.resources.fleet_book_failed
import networkhelm.app.shared.generated.resources.fleet_busy_profiles
import networkhelm.app.shared.generated.resources.fleet_changed
import networkhelm.app.shared.generated.resources.fleet_clear
import networkhelm.app.shared.generated.resources.fleet_close
import networkhelm.app.shared.generated.resources.fleet_copies
import networkhelm.app.shared.generated.resources.fleet_cpu
import networkhelm.app.shared.generated.resources.fleet_dashboard
import networkhelm.app.shared.generated.resources.fleet_denied
import networkhelm.app.shared.generated.resources.fleet_detail
import networkhelm.app.shared.generated.resources.fleet_devices
import networkhelm.app.shared.generated.resources.fleet_devices_empty
import networkhelm.app.shared.generated.resources.fleet_disk
import networkhelm.app.shared.generated.resources.fleet_empty
import networkhelm.app.shared.generated.resources.fleet_events
import networkhelm.app.shared.generated.resources.fleet_failed
import networkhelm.app.shared.generated.resources.fleet_health
import networkhelm.app.shared.generated.resources.fleet_hidden
import networkhelm.app.shared.generated.resources.fleet_high_cpu
import networkhelm.app.shared.generated.resources.fleet_high_disk
import networkhelm.app.shared.generated.resources.fleet_high_memory
import networkhelm.app.shared.generated.resources.fleet_history
import networkhelm.app.shared.generated.resources.fleet_last
import networkhelm.app.shared.generated.resources.fleet_layout_failed
import networkhelm.app.shared.generated.resources.fleet_manual
import networkhelm.app.shared.generated.resources.fleet_map
import networkhelm.app.shared.generated.resources.fleet_memory
import networkhelm.app.shared.generated.resources.fleet_missing
import networkhelm.app.shared.generated.resources.fleet_model
import networkhelm.app.shared.generated.resources.fleet_modules
import networkhelm.app.shared.generated.resources.fleet_monitor
import networkhelm.app.shared.generated.resources.fleet_ms
import networkhelm.app.shared.generated.resources.fleet_nothing
import networkhelm.app.shared.generated.resources.fleet_offline
import networkhelm.app.shared.generated.resources.fleet_opened
import networkhelm.app.shared.generated.resources.fleet_pause
import networkhelm.app.shared.generated.resources.fleet_pause_profiles
import networkhelm.app.shared.generated.resources.fleet_period
import networkhelm.app.shared.generated.resources.fleet_polling
import networkhelm.app.shared.generated.resources.fleet_progress
import networkhelm.app.shared.generated.resources.fleet_reading
import networkhelm.app.shared.generated.resources.fleet_ready
import networkhelm.app.shared.generated.resources.fleet_recovered
import networkhelm.app.shared.generated.resources.fleet_refresh
import networkhelm.app.shared.generated.resources.fleet_same
import networkhelm.app.shared.generated.resources.fleet_saved
import networkhelm.app.shared.generated.resources.fleet_sections
import networkhelm.app.shared.generated.resources.fleet_scope
import networkhelm.app.shared.generated.resources.fleet_scope_all
import networkhelm.app.shared.generated.resources.fleet_scope_none
import networkhelm.app.shared.generated.resources.fleet_search
import networkhelm.app.shared.generated.resources.fleet_search_hint
import networkhelm.app.shared.generated.resources.fleet_select
import networkhelm.app.shared.generated.resources.fleet_select_hint
import networkhelm.app.shared.generated.resources.fleet_selected
import networkhelm.app.shared.generated.resources.fleet_show
import networkhelm.app.shared.generated.resources.fleet_stop
import networkhelm.app.shared.generated.resources.fleet_stopped
import networkhelm.app.shared.generated.resources.fleet_stored
import networkhelm.app.shared.generated.resources.fleet_timeout
import networkhelm.app.shared.generated.resources.fleet_unsupported
import networkhelm.app.shared.generated.resources.fleet_unverified
import networkhelm.app.shared.generated.resources.fleet_update
import networkhelm.app.shared.generated.resources.fleet_uptime
import networkhelm.app.shared.generated.resources.fleet_visual
import networkhelm.app.shared.generated.resources.fleet_waiting
import networkhelm.app.shared.generated.resources.fleet_watch_rule
import networkhelm.app.shared.generated.resources.fleet_workspace
import org.jetbrains.compose.resources.stringResource

internal fun FleetPage.title() = when (this) {
    FleetPage.Dashboard -> Res.string.fleet_dashboard
    FleetPage.Devices -> Res.string.fleet_devices
    FleetPage.Saved -> Res.string.fleet_saved
    FleetPage.Map -> Res.string.fleet_map
    FleetPage.Events -> Res.string.fleet_events
    FleetPage.History -> Res.string.fleet_history
    FleetPage.Copies -> Res.string.fleet_copies
}

internal fun Result.label() = when (this) {
    Result.Waiting -> Res.string.fleet_waiting
    Result.Reading -> Res.string.fleet_reading
    Result.Ready -> Res.string.fleet_ready
    Result.Failed -> Res.string.fleet_failed
    Result.Disconnected -> Res.string.fleet_offline
    Result.Denied -> Res.string.fleet_denied
    Result.Manual -> Res.string.fleet_manual
    Result.Timeout -> Res.string.fleet_timeout
    Result.Missing -> Res.string.fleet_missing
    Result.Changed -> Res.string.fleet_changed
    Result.Stopped -> Res.string.fleet_stopped
    Result.Unsupported -> Res.string.fleet_unsupported
    Result.Incomplete -> Res.string.compare_incomplete
    Result.Saved -> Res.string.fleet_stored
    Result.Applied -> Res.string.fleet_applied
    Result.Unverified -> Res.string.fleet_unverified
    Result.Same -> Res.string.fleet_same
}

internal fun Alarm.label() = when (this) {
    Alarm.Offline -> Res.string.fleet_offline
    Alarm.Disk -> Res.string.fleet_high_disk
    Alarm.Access -> Res.string.fleet_access_paused
    Alarm.Cpu -> Res.string.fleet_high_cpu
    Alarm.Memory -> Res.string.fleet_high_memory
    Alarm.Recovered -> Res.string.fleet_recovered
}

internal fun timeOf(value: Instant) = value.toLocalDateTime(TimeZone.currentSystemDefault()).toString().substringBefore('.').replace('T', ' ')

internal fun Shell.showDevice(tab: RouterTab) {
    if (tab in apart) searchTarget = tab else selected = routers.indexOf(tab).takeIf { it >= 0 } ?: return
    fleetShown = false
}

@Composable
internal fun Status(result: Result?) {
    if (result == null) return
    val p = Theme.palette
    val tone = when (result) {
        Result.Waiting, Result.Reading -> p.accent
        Result.Ready, Result.Same, Result.Saved, Result.Applied -> p.success
        Result.Unsupported, Result.Stopped, Result.Manual -> p.muted
        else -> null
    }
    val color = tone ?: p.danger
    if (evangelionActive()) {
        val alert = tone == null
        val plate = if (alert) Modifier.background(color) else Modifier.border(1.dp, color)
        Text(stringResource(result.label()), plate.padding(horizontal = 6.dp, vertical = 2.dp),
            color = if (alert) p.on(color) else color, style = Theme.type.mono)
    } else Text(stringResource(result.label()), color = color, style = Theme.type.small)
}

@Composable
internal fun HintLine(text: String) {
    Text(text, color = Theme.palette.muted, style = Theme.type.small)
}

@Composable
internal fun Actions(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, alert: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val p = Theme.palette
    val shape = RoundedCornerShape(Theme.metrics.radius)
    val frame = if (evangelionActive()) Modifier.evaPanel(p, if (alert) p.danger else p.line, alert)
        else Modifier.background(p.surface, shape).border(1.dp, p.line, shape)
    Column(modifier.fillMaxWidth().then(frame).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
internal fun Option(text: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.clickable { change(!on) }.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, change)
        Text(text, style = Theme.type.small)
    }
}

@Composable
private fun Tile(label: String, value: Int, modifier: Modifier, color: Color, alert: Boolean = false) {
    val p = Theme.palette
    val eva = evangelionActive()
    val tile = if (eva) modifier.evaPanel(p, if (color == p.text) p.line else color, hazard = alert)
        else modifier.background(p.surface, RoundedCornerShape(Theme.metrics.radius))
    Column(tile.padding(8.dp)) {
        Text(value.toString(), color = color, style = if (eva) Theme.type.section else Theme.type.strong)
        Text(label, color = Theme.palette.muted, style = Theme.type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun FleetScreen(shell: Shell, floating: Boolean? = null) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Workspace(shell, LocalCompact.current || maxWidth < 680.dp, floating)
        if (shell.fleet.sectionsShown) FleetSections(shell.fleet)
    }
}

@Composable
private fun Workspace(shell: Shell, compact: Boolean, floating: Boolean?) {
    val f = shell.fleet
    val p = Theme.palette
    val tabs = f.active()
    val book by shell.saved.routers.collectAsState()
    val groups = remember(book) { book.groupBy { it.address }.mapValues { it.value.singleOrNull()?.group.orEmpty() } }
    val text = f.tabQuery.text.toString().trim()
    val shown = if (text.isEmpty()) tabs else tabs.filter { tab ->
        val device = tab.session.device
        listOf(tab.title, tab.address, device.identity, device.platform.name, device.board, device.version, groups[tab.address].orEmpty()).any { it.contains(text, true) }
    }
    val connected = f.selected.filter { it in shown }
    val alertCount = tabs.count { f.samples[it]?.alarms(f.limit)?.isNotEmpty() == true } + f.profiles.alerts
    val inventory = f.page == FleetPage.Dashboard || f.page == FleetPage.Saved
    var readFailed by remember { mutableStateOf(false) }
    LaunchedEffect(shell) {
        try {
            shell.saved.load()
            readFailed = shell.saved.failure != null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            readFailed = true
        }
        f.layouts.load()
        if (!f.opened && shell.saved.routers.value.isNotEmpty()) f.page = FleetPage.Dashboard
        f.opened = true
    }
    LaunchedEffect(book) { f.profiles.reconcile(book) }
    Column(
        Modifier.fillMaxSize().onPreviewKeyEvent {
            (it.type == KeyEventType.KeyDown && it.key == Key.Escape).also { close -> if (close) shell.fleetShown = false }
        }.background(p.workspace).testTag("fleet").padding(if (compact) 6.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!compact) Text(stringResource(Res.string.fleet_workspace), Modifier.weight(1f), style = Theme.type.strong, maxLines = 1)
            ToolbarButton(
                stringResource(if (compact) f.page.title() else Res.string.fleet_sections), Lucide.List,
                { f.sectionsShown = true }, (if (compact) Modifier.weight(1f) else Modifier).testTag("fleet-sections"),
            )
            if (f.running) Button(stringResource(Res.string.fleet_stop), f::stop, Modifier.testTag("fleet-stop"))
            Button(stringResource(if (f.detailed) Res.string.fleet_visual else Res.string.fleet_detail), { f.detailed = !f.detailed }, Modifier.testTag("fleet-mode"))
            if (floating != null) PlacementButton(shell, floating)
            if (floating != true) IconButton(Lucide.X, stringResource(Res.string.fleet_close), { shell.fleetShown = false }, Modifier.testTag("fleet-close"))
        }
        if (readFailed || f.layouts.failure) Text(stringResource(if (readFailed) Res.string.fleet_book_failed else Res.string.fleet_layout_failed), color = p.danger)
        if (f.profiles.suspended.isNotEmpty()) Actions {
            Text(stringResource(Res.string.fleet_suspended, f.profiles.suspended.size), style = Theme.type.small, color = p.warning)
            Button(stringResource(Res.string.fleet_events), { f.page = FleetPage.Events })
        }
        if (f.profiles.watching.isNotEmpty()) Actions {
            Button(stringResource(Res.string.fleet_pause_profiles, f.profiles.watching.size), f.profiles::pause, Modifier.testTag("fleet-background-stop"))
            HintLine(stringResource(Res.string.fleet_period, f.period))
            HintLine(stringResource(Res.string.fleet_watch_rule, "${f.limit}%"))
            if (f.profiles.polling.isNotEmpty()) HintLine(stringResource(Res.string.fleet_busy_profiles, f.profiles.polling.size))
        }
        if (!inventory && !compact && !f.detailed) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile(stringResource(Res.string.fleet_opened), tabs.size, Modifier.weight(1f), p.accent)
            Tile(stringResource(Res.string.fleet_polling), f.watching.size + f.profiles.watching.size, Modifier.weight(1f), p.text)
            Tile(stringResource(Res.string.fleet_health), alertCount, Modifier.weight(1f), if (alertCount > 0) p.danger else p.success, alert = alertCount > 0)
            Tile(stringResource(Res.string.fleet_saved), book.size, Modifier.weight(1f), p.text)
        }
        if (!compact) Actions {
            for (page in FleetPage.entries) {
                val count = if (page == FleetPage.Events && alertCount > 0) " ($alertCount)" else ""
                Button(stringResource(page.title()) + count, {
                    f.opened = true
                    f.page = page
                }, Modifier.testTag("fleet-" + page.name), primary = page == f.page)
            }
        }
        if (f.running) {
            val done = f.totalCount - f.pendingCount
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HintLine(stringResource(Res.string.fleet_progress, done, f.totalCount))
                Meter(done.toFloat() / f.totalCount, Modifier.weight(1f))
            }
        }
        key(f.page) {
            when (f.page) {
                FleetPage.Devices -> Devices(shell, shown, connected, book, groups)
                FleetPage.Dashboard, FleetPage.Saved -> ManagedDevices(shell, book, compact, readFailed)
                FleetPage.Map -> NetworkMap(shell, connected, compact)
                FleetPage.Events -> Events(f, connected)
                FleetPage.History -> History(shell, connected)
                FleetPage.Copies -> Copies(shell, connected)
            }
        }
    }
}

@Composable
internal fun Selected(tabs: List<RouterTab>) {
    if (tabs.isEmpty()) HintLine(stringResource(Res.string.fleet_select_hint)) else {
        Text(tabs.joinToString("  /  ") { it.title }, color = Theme.palette.muted, style = Theme.type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun <T> Selection(shown: List<T>, selected: MutableList<T>, defaultAll: Boolean = false) {
    val count = shown.count { it in selected }
    if (count == 0 && selected.isNotEmpty()) {
        Text(stringResource(Res.string.fleet_scope_none), Modifier.testTag("fleet-filtered"), style = Theme.type.small, color = Theme.palette.warning)
    }
    Actions {
        Button(stringResource(if (count == shown.size && count > 0) Res.string.fleet_clear else Res.string.fleet_select), {
            if (count == shown.size) selected.removeAll(shown.toSet()) else selected.addAll(shown.filterNot { it in selected })
        }, Modifier.testTag("fleet-select"), enabled = shown.isNotEmpty())
        if (defaultAll && selected.isEmpty()) HintLine(stringResource(Res.string.fleet_scope_all, shown.size))
        else HintLine(stringResource(Res.string.fleet_selected, count, shown.size))
        if (count > 0 && selected.size > count) {
            HintLine(stringResource(Res.string.fleet_hidden, selected.size - count))
            Button(stringResource(Res.string.fleet_scope), { selected.retainAll(shown.toSet()) })
        }
        if (count == 0 && selected.isNotEmpty()) Button(stringResource(Res.string.fleet_clear), { selected.clear() })
    }
}

@Composable
private fun Devices(shell: Shell, shown: List<RouterTab>, chosen: List<RouterTab>, book: List<SavedRouter>, groups: Map<String, String>) {
    val f = shell.fleet
    var configure by remember { mutableStateOf(false) }
    val enabled = chosen.isNotEmpty() && !f.running
    if (shell.routers.isEmpty() && shell.apart.isEmpty()) {
        Panel(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(Res.string.fleet_devices_empty), style = Theme.type.strong)
            if (book.isNotEmpty()) Button(stringResource(Res.string.fleet_saved), { f.page = FleetPage.Saved }, primary = true)
            HintLine(stringResource(Res.string.fleet_empty))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((platform, host) in demoHosts) {
                    Button(kindLabel(DeviceKind.of(platform)), {
                        shell.openDemo(host)
                    }, Modifier.testTag("fleet-demo-$host"), enabled = !f.running)
                }
            }
        }
        return
    }
    TextField(f.tabQuery, Modifier.fillMaxWidth().testTag("fleet-filter"), placeholder = stringResource(Res.string.fleet_search_hint))
    Actions {
        Button(stringResource(Res.string.fleet_refresh), { f.refresh(chosen) }, Modifier.testTag("fleet-read"), enabled = enabled, primary = true)
        Button(stringResource(if (f.monitoring) Res.string.fleet_pause else Res.string.fleet_monitor), {
            if (f.monitoring) f.pause() else f.monitor(chosen)
        }, Modifier.testTag("fleet-monitor"), enabled = f.monitoring || enabled)
        Button(stringResource(Res.string.fleet_search), {
            shell.searchScope = chosen
            shell.searchShown = true
        }, Modifier.testTag("fleet-search"), enabled = chosen.isNotEmpty())
        Button(stringResource(Res.string.fleet_modules), { configure = !configure }, primary = configure)
        Button(stringResource(Res.string.fleet_update), { shell.versionsShown = true }, enabled = book.any { it.protocol.kind == DeviceKind.RouterOs })
    }
    if (configure) Actions {
        Option(stringResource(Res.string.fleet_cpu), f.showCpu) { on -> f.configure { it.copy(fleetCpu = on) } }
        Option(stringResource(Res.string.fleet_memory), f.showMemory) { on -> f.configure { it.copy(fleetMemory = on) } }
        Option(stringResource(Res.string.fleet_model), f.showBoard) { on -> f.configure { it.copy(fleetBoard = on) } }
    }
    Selection(shown, f.selected)
    if (shown.isEmpty()) HintLine(stringResource(Res.string.fleet_nothing))
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(shown.size) { i ->
            val tab = shown[i]
            val sample = f.samples[tab]
            val hardware = tab.session.device
            val selected = tab in f.selected
            val group = groups[tab.address].orEmpty()
            val alarm = sample?.alarms(f.limit).orEmpty().firstOrNull()
            val reading = sample?.reading
            Panel(Modifier.testTag("fleet-device-$i"), alert = alarm != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(selected, { if (it) f.selected.add(tab) else f.selected.remove(tab) }, Modifier.testTag("fleet-pick-$i"))
                    Column(Modifier.weight(1f)) {
                        Text(hardware.identity.ifBlank { tab.address }, style = Theme.type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        HintLine(listOf(tab.address, kindLabel(DeviceKind.of(hardware.platform)), hardware.version, group, if (f.showBoard) hardware.board else "").filter { it.isNotBlank() }.joinToString("   "))
                    }
                    if (tab in f.watching) {
                        val indicator = if (evangelionActive()) Modifier.background(Theme.palette.accent)
                            else Modifier.background(Theme.palette.accent, CircleShape)
                        Box(Modifier.size(8.dp).then(indicator))
                    }
                    Button(stringResource(Res.string.fleet_show), { shell.showDevice(tab) })
                }
                if (alarm != null) Text(stringResource(alarm.label()), color = Theme.palette.danger, style = Theme.type.small)
                if (sample?.failed == true && reading != null) HintLine(stringResource(Res.string.fleet_last))
                if (reading != null) {
                    if (f.detailed) {
                        Text(reading.details(), style = Theme.type.mono)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (f.showCpu) LoadBar(stringResource(Res.string.fleet_cpu), reading.cpu, f.limit, Modifier.weight(1f))
                            if (f.showMemory) LoadBar(stringResource(Res.string.fleet_memory), reading.memory, f.limit, Modifier.weight(1f))
                            if (reading.disk != null) LoadBar(stringResource(Res.string.fleet_disk), reading.disk, f.limit, Modifier.weight(1f))
                        }
                    }
                    HintLine(listOfNotNull(timeOf(reading.at), stringResource(Res.string.fleet_ms, reading.elapsed), reading.values["uptime"]?.let { stringResource(Res.string.fleet_uptime) + " " + it }).joinToString("   "))
                }
                if (f.health[tab] != Result.Ready || reading == null) Status(f.health[tab])
            }
        }
    }
}

@Composable
internal fun LoadBar(title: String, value: Double?, limit: Int, modifier: Modifier) {
    val p = Theme.palette
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        HintLine(title + "  " + (value?.let { it.toInt().toString() + "%" } ?: "?"))
        if (value != null) Meter((value / 100).toFloat(), Modifier.fillMaxWidth(), if (value >= limit) p.danger else p.accent)
    }
}
