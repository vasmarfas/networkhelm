package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CheckCheck
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp


import com.composables.icons.lucide.ClipboardCopy
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Columns3
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Funnel
import com.composables.icons.lucide.Group
import com.composables.icons.lucide.LayoutList
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareMore
import com.composables.icons.lucide.Monitor


import com.composables.icons.lucide.RefreshCw

import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap
import com.composeunstyled.Text
import com.composeunstyled.UnstyledDropdownMenu
import com.composeunstyled.UnstyledIcon
import com.vasmarfas.networkhelm.app.HiddenValue
import com.vasmarfas.networkhelm.app.LocalAppSettings
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.addCommands
import com.vasmarfas.networkhelm.journal.addScript
import com.vasmarfas.networkhelm.journal.command
import com.vasmarfas.networkhelm.model.ABOUT
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.closedBy
import com.vasmarfas.networkhelm.model.lacks
import com.vasmarfas.networkhelm.model.naturalOrder
import com.vasmarfas.networkhelm.model.sensitive
import com.vasmarfas.networkhelm.offline.addsOf
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.NATIVE_PATHS
import com.vasmarfas.networkhelm.packs.PackAction
import com.vasmarfas.networkhelm.packs.PackFieldsSession
import com.vasmarfas.networkhelm.packs.PackFill
import com.vasmarfas.networkhelm.packs.PackLink
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.packs.comboCounts
import com.vasmarfas.networkhelm.packs.hides
import com.vasmarfas.networkhelm.packs.packName
import com.vasmarfas.networkhelm.packs.withCombos
import com.vasmarfas.networkhelm.packs.withDefaults
import com.vasmarfas.networkhelm.packs.withRadios
import com.vasmarfas.networkhelm.routeros.schema.earlyTables
import com.vasmarfas.networkhelm.routeros.schema.label
import com.vasmarfas.networkhelm.session.ConnectionPage
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.atMostEvery
import com.vasmarfas.networkhelm.session.onTheSecond
import com.vasmarfas.networkhelm.session.rounds
import com.vasmarfas.networkhelm.session.rows
import com.vasmarfas.networkhelm.session.tableRows
import com.vasmarfas.networkhelm.ui.chart.ChartLines
import com.vasmarfas.networkhelm.ui.chart.bitRate
import com.vasmarfas.networkhelm.ui.chart.byteCount
import com.vasmarfas.networkhelm.ui.chart.display
import com.vasmarfas.networkhelm.ui.chart.grouped
import com.vasmarfas.networkhelm.ui.chart.halves
import com.vasmarfas.networkhelm.ui.chart.inMilliseconds
import com.vasmarfas.networkhelm.ui.chart.kibiCount
import com.vasmarfas.networkhelm.ui.chart.limit
import com.vasmarfas.networkhelm.ui.chart.tableProbes
import com.vasmarfas.networkhelm.ui.files.FilesView
import com.vasmarfas.networkhelm.ui.kit.AgainOnReturn
import com.vasmarfas.networkhelm.ui.kit.BlockWindowKeys
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.CountPill
import com.vasmarfas.networkhelm.ui.kit.DropdownItem
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LazySelect
import com.vasmarfas.networkhelm.ui.kit.LiveSwitch
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.MenuPanel
import com.vasmarfas.networkhelm.ui.kit.MenuSeparator
import com.vasmarfas.networkhelm.ui.kit.Select
import com.vasmarfas.networkhelm.ui.kit.Selectable
import com.vasmarfas.networkhelm.ui.kit.TabStrip
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.kit.copyClipboard
import com.vasmarfas.networkhelm.ui.kit.dialogPanel
import com.vasmarfas.networkhelm.ui.kit.fadedEdges
import com.vasmarfas.networkhelm.ui.kit.hand
import com.vasmarfas.networkhelm.ui.kit.isShiftInsert
import com.vasmarfas.networkhelm.ui.kit.readText
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.log.LogView
import com.vasmarfas.networkhelm.ui.log.isLog
import com.vasmarfas.networkhelm.ui.table.CommentMode
import com.vasmarfas.networkhelm.ui.table.DataTable
import com.vasmarfas.networkhelm.ui.table.FilterBar
import com.vasmarfas.networkhelm.ui.table.FilterField
import com.vasmarfas.networkhelm.ui.table.FilterLine
import com.vasmarfas.networkhelm.ui.table.RowTone
import com.vasmarfas.networkhelm.ui.table.SavedSort
import com.vasmarfas.networkhelm.ui.table.SavedView
import com.vasmarfas.networkhelm.ui.table.SortKey
import com.vasmarfas.networkhelm.ui.table.TableColumn
import com.vasmarfas.networkhelm.ui.table.TableLayout
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.table.TableState
import com.vasmarfas.networkhelm.ui.table.rowsAsCsv
import com.vasmarfas.networkhelm.ui.table.rowsAsJson
import com.vasmarfas.networkhelm.ui.table.rowsAsTabs
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.ThemeIcon
import com.vasmarfas.networkhelm.ui.theme.evaPanel
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import com.vasmarfas.networkhelm.ui.theme.tintOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.command_question
import networkhelm.app.shared.generated.resources.command_total
import networkhelm.app.shared.generated.resources.copy_cell
import networkhelm.app.shared.generated.resources.copy_command
import networkhelm.app.shared.generated.resources.copy_csv
import networkhelm.app.shared.generated.resources.copy_json
import networkhelm.app.shared.generated.resources.copy_script
import networkhelm.app.shared.generated.resources.copy_text
import networkhelm.app.shared.generated.resources.filter_all
import networkhelm.app.shared.generated.resources.filter_toggle
import networkhelm.app.shared.generated.resources.form_actions
import networkhelm.app.shared.generated.resources.form_configuration
import networkhelm.app.shared.generated.resources.form_ok
import networkhelm.app.shared.generated.resources.list_acting
import networkhelm.app.shared.generated.resources.list_cached
import networkhelm.app.shared.generated.resources.list_cancel
import networkhelm.app.shared.generated.resources.list_categories
import networkhelm.app.shared.generated.resources.list_column_left
import networkhelm.app.shared.generated.resources.list_column_right
import networkhelm.app.shared.generated.resources.list_columns
import networkhelm.app.shared.generated.resources.list_columns_default
import networkhelm.app.shared.generated.resources.list_comment
import networkhelm.app.shared.generated.resources.list_comments
import networkhelm.app.shared.generated.resources.list_comments_above
import networkhelm.app.shared.generated.resources.list_comments_column
import networkhelm.app.shared.generated.resources.list_comments_hidden
import networkhelm.app.shared.generated.resources.list_comments_own
import networkhelm.app.shared.generated.resources.list_comments_settings
import networkhelm.app.shared.generated.resources.list_copy
import networkhelm.app.shared.generated.resources.list_detail
import networkhelm.app.shared.generated.resources.list_disable
import networkhelm.app.shared.generated.resources.list_do_not_ask
import networkhelm.app.shared.generated.resources.list_empty
import networkhelm.app.shared.generated.resources.list_enable
import networkhelm.app.shared.generated.resources.list_find
import networkhelm.app.shared.generated.resources.connections_install
import networkhelm.app.shared.generated.resources.connections_find_page
import networkhelm.app.shared.generated.resources.list_find_next
import networkhelm.app.shared.generated.resources.list_find_previous
import networkhelm.app.shared.generated.resources.list_items
import networkhelm.app.shared.generated.resources.list_items_of
import networkhelm.app.shared.generated.resources.list_loading_all
import networkhelm.app.shared.generated.resources.list_loading_rows
import networkhelm.app.shared.generated.resources.list_move_down
import networkhelm.app.shared.generated.resources.list_move_up
import networkhelm.app.shared.generated.resources.list_new
import networkhelm.app.shared.generated.resources.list_not_loaded
import networkhelm.app.shared.generated.resources.list_open
import networkhelm.app.shared.generated.resources.list_paste
import networkhelm.app.shared.generated.resources.list_paste_failed
import networkhelm.app.shared.generated.resources.list_paste_none
import networkhelm.app.shared.generated.resources.list_paste_question
import networkhelm.app.shared.generated.resources.list_remove
import networkhelm.app.shared.generated.resources.list_remove_question
import networkhelm.app.shared.generated.resources.list_retry
import networkhelm.app.shared.generated.resources.list_read_failed
import networkhelm.app.shared.generated.resources.table_category_active
import networkhelm.app.shared.generated.resources.table_category_empty
import networkhelm.app.shared.generated.resources.table_client
import networkhelm.app.shared.generated.resources.table_tools
import networkhelm.app.shared.generated.resources.table_select_interface
import networkhelm.app.shared.generated.resources.table_usage
import networkhelm.app.shared.generated.resources.table_usage_hint
import networkhelm.app.shared.generated.resources.list_select
import networkhelm.app.shared.generated.resources.list_selected
import networkhelm.app.shared.generated.resources.window_device_mode
import networkhelm.app.shared.generated.resources.window_loading
import networkhelm.app.shared.generated.resources.window_missing
import networkhelm.app.shared.generated.resources.window_not_ready
import networkhelm.app.shared.generated.resources.window_policy
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun PathWindow(
    session: DeviceSession,
    spec: WindowSpec,
    tables: TableLayouts,
    onOpenItem: (String, MenuPath, String?, String?, Map<String, String>, List<String>, Map<String, String>) -> Unit,
    onOpenWindow: (MenuEntry) -> Unit,
    tabsInTitle: Boolean = false,
    describing: Boolean = false,
    onShown: () -> Unit = {},
    onFit: (Dp) -> Unit = {},
    onClose: () -> Unit,
) {
    var settings by remember(spec) { mutableStateOf(false) }
    // a tab the window has described already tells its kind, the others are outlined, which on most platforms reads as much as a description
    val kinds by produceState(emptyList<NodeKind?>(), session, spec, spec.tabs, settings) {
        if (settings) value = withContext(Dispatchers.Default) {
            spec.tabs.chunked(4).flatMap { batch ->
                batch.map { tab ->
                    async {
                        try {
                            tab.recall?.schemas?.get(tab.path)?.kind ?: session.outline(tab.path).kind
                        } catch (e: DeviceException) {
                            null
                        }
                    }
                }.awaitAll()
            }
        }
    }
    var filled by remember(spec) { mutableStateOf(false) }
    // a window of settings also waits for the kinds of its tabs, which fit it to its form
    val ready = filled && (!settings || kinds.isNotEmpty())
    LaunchedEffect(ready) { if (ready) onShown() }
    // settings that share the window with tables only make it taller: the tables keep the room
    val grow = remember(onFit) { { more: Dp -> if (more > 0.dp) onFit(more) } }
    val fit = when {
        kinds.isEmpty() || null in kinds -> NoFit
        kinds.all { it == NodeKind.Settings } -> onFit
        else -> grow
    }
    Column(Modifier.fillMaxSize().background(if (Theme.classic) Theme.palette.raised else Theme.palette.surface)) {
        if (spec.selector && !tabsInTitle) Row(Modifier.fillMaxWidth().background(Theme.palette.raised).padding(horizontal = 8.dp, vertical = 4.dp)) { ModeSelect(spec, session) }
        else if (spec.tabs.size > 1 && !tabsInTitle) {
            val scope = rememberCoroutineScope()
            TabStrip(spec.tabs.map { it.title }, spec.selected, { spec.select(it, session, scope) }, Modifier.fillMaxWidth().background(Theme.palette.raised))
        }
        val shown = spec.tabs[spec.selected]
        key(session, shown.path) { PathView(session, spec, shown, describing, tables, onOpenItem, onOpenWindow, onClose, { settings = true }, fit, onFilled = { filled = true }) }
    }
}

@Composable
internal fun ModeSelect(spec: WindowSpec, session: DeviceSession) {
    val scope = rememberCoroutineScope()
    Select(spec.selected, spec.tabs.indices.toList(), { spec.tabs[it].title }, { spec.select(it, session, scope) }, Modifier.width(150.dp).testTag("mode"))
}

private val NoFit: (Dp) -> Unit = {}

// the console and the object model join the lines of about with a comma alone, WinBox shows them as one line
private val JOINED_LINES = Regex(",(?=\\S)")

private class Described(val schema: MenuSchema?, val error: String?, val missing: Boolean = false, val loading: CompletableDeferred<Unit>? = null)

@Composable
private fun PathView(
    session: DeviceSession,
    window: WindowSpec,
    tab: WindowTab,
    describing: Boolean,
    tables: TableLayouts,
    onOpenItem: (String, MenuPath, String?, String?, Map<String, String>, List<String>, Map<String, String>) -> Unit,
    onOpenWindow: (MenuEntry) -> Unit,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    onFit: (Dp) -> Unit,
    onFilled: () -> Unit,
) {
    val path = tab.path
    session.device.closedBy(path)?.let { property ->
        Text(stringResource(Res.string.window_device_mode, property), Modifier.padding(12.dp), color = Theme.palette.warning)
        return
    }
    val recall = tab.recall
    val defaults = tab.shown?.defaults.orEmpty()
    val combos = tab.shown?.combos.orEmpty()
    val radios = tab.shown?.radios.orEmpty()
    val early = describing && tab.shown == null && path.segments.firstOrNull() == NATIVE_PATHS
    // the final menu replaces the preview tabs while the first page is already on screen
    val revision = recall?.revision
    val opening = remember(session, path, tab.shown?.where, revision) { window.takeRead(session, tab) }
    if (opening != null) DisposableEffect(opening) {
        onDispose { opening.cancel() }
    }
    val initial = remember(session, window, tab) {
        (recall?.schemas?.get(path) ?: opening?.schema?.takeIf { combos.isEmpty() })?.let {
            Described(it.withDefaults(defaults).withRadios(radios), null)
        }
    }
    // the descriptions of the router may bring an open window another pack, and the menu is described as the pack says
    val described by produceState<Described?>(initial, session, path, tab.shown?.native?.handler, defaults, combos, radios, early, revision) {
        value = try {
            // read the rows before asking the console for the syntax of every field
            if (value == null && session.device.platform == Platform.RouterOs &&
                (session.device.version.startsWith("6.") || session.capabilities.menuContents && !tab.shown?.columns.isNullOrEmpty()) &&
                path.toString() in earlyTables && !session.nativeStands(path) && !tab.shown.isLog && tab.shown?.files != true
            ) {
                val loaded = CompletableDeferred<Unit>()
                value = Described(MenuSchema(path, NodeKind.List, emptyList(), emptyList(), emptyList()), null, loading = loaded)
                loaded.await()
            }
            // a table of the WinBox port needs no dropdowns, which its form reads when it opens; a query keeps them, as the interfaces of Torch. The
            // description is parsed off the thread of the window
            val asked = opening?.outline?.await()?.getOrThrow() ?: withContext(Dispatchers.Default) {
                when {
                    path.segments.firstOrNull() == NATIVE_PATHS && tab.shown?.native?.let { it.query == null } == true -> session.outline(path)
                    session is PackFieldsSession && path.toString() in earlyTables -> session.tableSchema(path)
                    else -> session.describe(path)
                }
            }
            val schema = asked.withCombos(combos, session.comboCounts(combos))
            recall?.schemas?.set(path, schema)
            Described(schema.withDefaults(defaults).withRadios(radios), null)
        } catch (e: DeviceException) {
            // a window of the WinBox port that came back before the descriptions of the router waits for them, the session may have no window at its
            // path till then
            if (early && e.category == ErrorCategory.MissingItem) return@produceState
            Described(null, e.message, e.category == ErrorCategory.MissingItem && session.device.platform == Platform.RouterOs)
        }
    }
    val result = described
    val schema = result?.schema
    val lacking = session.device.lacks(path)
    val nativeTable = result == null && path.segments.firstOrNull() == NATIVE_PATHS &&
        tab.shown?.native?.let { !it.single && it.query == null && !it.log } == true && session.nativeStands(path)
    // a form tells the window when its values are in. A table stands once the menu is described and takes its rows open, as the tables of WinBox do
    val waits = schema?.kind == NodeKind.Settings
    LaunchedEffect(window, result != null && !waits) { if (result != null && !waits) onFilled() }
    when {
        (nativeTable || schema?.kind == NodeKind.List) && !tab.shown.isLog && tab.shown?.files != true ->
            ListView(session, opening, tab, schema, tables, window.filters.getOrPut(tab) { TableFilters(tab) }, onOpenItem, onOpenWindow, result?.loading)
        result == null -> Note(stringResource(Res.string.window_loading))
        lacking.isNotEmpty() && (result.missing || schema?.kind == NodeKind.Command) ->
            Text(stringResource(Res.string.window_policy, lacking.joinToString(", ")), Modifier.padding(12.dp), color = Theme.palette.warning)
        result.missing -> Note(stringResource(Res.string.window_missing, path.cli), error = true)
        result.error != null -> Note(result.error, error = true)
        schema?.kind == NodeKind.List && tab.shown.isLog -> LogView(session, tab, tables)
        schema?.kind == NodeKind.List && tab.shown?.files == true -> FilesView(session, tab, schema, tables, onOpenItem, onOpenWindow)
        schema?.kind == NodeKind.Settings -> {
            val spec = remember(tab) { ItemSpec(tab.title, path, null, tab.shown, tab.form, tab.labels) }
            LaunchedEffect(Unit) { onSettings() }
            // the description the window read is the form's, which a table of the WinBox port outlined without dropdowns asks again
            val described = schema.takeUnless { path.segments.firstOrNull() == NATIVE_PATHS && tab.shown?.native?.let { it.query == null } == true }
            ItemForm(session, spec, onTitle = {}, onClose = onClose, onCopy = {}, onOpenWindow = onOpenWindow, onShown = onFilled, onFit = onFit, described = described)
        }
        schema?.kind == NodeKind.Command -> CommandView(session, tab, schema, onClose)
        else -> Note(stringResource(Res.string.window_not_ready))
    }
}

internal fun formatted(pack: PackPath?, property: String, value: String): String {
    val pairs = pack?.pairs.orEmpty()
    val source = pairs.entries.firstOrNull { property in it.value }?.key ?: property
    return when (source) {
        in pack?.bits.orEmpty() -> halves(value) { it.toDoubleOrNull()?.let(::bitRate) }
        in pack?.limits.orEmpty() -> halves(value) { it.toLongOrNull()?.let(::limit) }
        in pack?.bytes.orEmpty() -> halves(value) { it.toDoubleOrNull()?.let(::byteCount) }
        in pack?.kibi.orEmpty() -> halves(value) { it.toDoubleOrNull()?.let(::kibiCount) }
        in pack?.groups.orEmpty() -> grouped(value)
        in pack?.millis.orEmpty() -> inMilliseconds(value)
        !in pairs -> display(source, value)
        else -> display(source, value).takeIf { it != value } ?: value.replace("/", " / ")
    }
}

internal fun cell(pack: PackPath?, property: String, value: String) = when (value) {
    "true" -> "yes"
    "false" -> "no"
    else -> formatted(pack, property, value).replace("\n", ", ")
}

internal fun halved(row: Item, pairs: Map<String, List<String>>): Item {
    val halves = pairs.flatMap { (pair, names) -> row[pair]?.split('/')?.takeIf { it.size == names.size }?.let(names::zip).orEmpty() }
    return if (halves.isEmpty()) row else row.copy(values = row.values + halves)
}

// a row named as a parent by another is left out: in HTB only the queues at the ends of the tree hold packets
internal fun total(rows: List<Item>, property: String): String? {
    val parents = rows.mapNotNullTo(HashSet()) { it["parent"] }
    var sums: LongArray? = null
    for (row in rows) {
        if (row["name"] in parents) continue
        val value = row[property] ?: return null
        val parts = value.split('/')
        val sum = sums ?: LongArray(parts.size).also { sums = it }
        if (parts.size != sum.size) return null
        for (i in parts.indices) sum[i] += parts[i].toLongOrNull() ?: return null
    }
    return sums?.joinToString("/")
}

// listen sends nothing when counters, rates, gauges or timers move, but it reports a changed state
private val moving = Regex(
    "(.*[.-])?(bytes?|packets?|errors?|drops?|dropped|bad|hits|count|total|sent|received|resends|retransmits|changes|messages|tests|" +
        "counter|sect|rates?|bits|second|average|current|load|signal|bw|used|available|free|queues|loss|rtt|jitter|avg|dev|download|upload)" +
        "([.-].*)?|(.+\\.)?(age|uptime|idle-time|last-seen|last-activity|last-handshake|timeout|ttl|time-remaining|session-time-left|" +
        "expires-in|(.+-)?expires-after|http-resp-time|tcp-connect-time)",
)

internal val flagLetters = listOf(
    "disabled" to 'X', "invalid" to 'I', "inactive" to 'I', "dynamic" to 'D', "active" to 'A', "connect" to 'C', "complete" to 'C',
    "static" to 's', "dhcp" to 'd', "published" to 'P', "running" to 'R', "slave" to 'S', "local" to 'L', "external" to 'E',
    "hw-offloaded" to 'H', "link-local" to 'L',
    "bgp" to 'b', "ospf" to 'o', "rip" to 'r', "ecmp" to '+',
    "private-key" to 'K', "crl" to 'L', "authority" to 'A', "issued" to 'I', "revoked" to 'R', "expired" to 'E',
    "paused" to 'P', "blocked" to 'B', "limited" to 'L',
)

internal fun PackPath?.letters(): List<Pair<String, Char>> = this?.flags?.takeIf { it.isNotEmpty() }?.map { it.property to it.letter.first() } ?: flagLetters

internal fun emptyColumns(arguments: List<Argument>): List<String> = arguments.filter { it.name != "comment" && it.name != "disabled" }
    .sortedBy { if (it.name == "name") 0 else if (it.optional) 2 else 1 }
    .map { it.name }
    .take(8)

// before the Container window had columns, some builds kept this exact selection from the first row
private val oldContainer = TableLayout(columns = listOf(
    "auto-restart-interval", "check-certificate", "cmd", "cpu-list", "cpu-usage",
    "default-healthcheck-cmd", "default-healthcheck-interval", "name",
))

private val String.isContainerList: Boolean
    get() = this == "container" || startsWith("$NATIVE_PATHS/") && endsWith("/container/container")

private val String.isNativeDnsStatic: Boolean
    get() = startsWith("$NATIVE_PATHS/") && endsWith("/dns/static")

internal fun TableLayouts.listLayout(name: String, path: MenuPath, pack: PackPath?, schema: MenuSchema): Pair<String, TableLayout?> {
    val key = if (name.isContainerList) "routeros:$name" else name
    val saved = this[key] ?: this[path.toString()]?.takeIf { old ->
        if (name.isContainerList) return@takeIf old != oldContainer
        val own = pack?.columns.orEmpty() + pack?.readonly.orEmpty() + schema.arguments.map { it.name }
        name != path.toString() && old.columns.all { it in own }
    }
    return key to saved
}

internal fun listColumns(name: String, pack: PackPath?, schema: MenuSchema, first: Set<String>): List<String> {
    val columns = pack?.columns.orEmpty()
    if (name.isNativeDnsStatic && "type" in columns) {
        val answers = listOf("address", "ipv6-address", "cname", "forward-to").filter { key ->
            key !in columns && (key in first || schema.argument(key) != null || pack?.native?.fields?.any { it.name == key } == true)
        }
        return columns.toMutableList().apply { addAll(indexOf("type") + 1, answers) }
    }
    if (!name.isContainerList) return columns
    val defaults = if (columns.isEmpty() || columns == oldContainer.columns) {
        bundledPacks().getValue("container.json").paths.getValue("container").columns
    } else columns
    fun known(key: String) = key in first || schema.argument(key) != null
    return defaults.map {
        when {
            it == "mounts" && !known(it) && known("mount") -> "mount"
            it == "mount" && !known(it) && known("mounts") -> "mounts"
            it == "envlists" && !known(it) && known("envlist") -> "envlist"
            else -> it
        }
    }.distinct()
}

internal fun switchOf(schema: MenuSchema): Argument? = schema.argument("disabled") ?: schema.argument("enabled")?.takeIf { it.type == ValueType.Flag }

private fun off(item: Item, switch: Argument?) = when (switch?.name) {
    "enabled" -> (item["enabled"] ?: switch.default ?: "1") !in ValueType.Flag.on
    else -> item["disabled"] in ValueType.Flag.on
}

private fun flags(item: Item, switch: Argument?, letters: List<Pair<String, Char>>) = buildString {
    for ((name, letter) in letters) {
        val raised = if (name == "disabled") off(item, switch) else item[name] in ValueType.Flag.on
        if (raised) append(letter)
    }
}

internal fun tone(item: Item, switch: Argument?) = if (off(item, switch)) RowTone.Faded else RowTone.Normal

@Composable
private fun <T> T.heldWhile(paused: Boolean): T {
    return if (paused) remember { this } else this
}

internal class TableFilters(tab: WindowTab) {
    val query = TextFieldState()
    private val quick = tab.shown?.quick
    val picked = mutableStateOf(quick?.let { tab.prefill[it] })
    val lines = mutableStateListOf<FilterLine>().apply {
        for ((column, value) in tab.prefill.filterKeys { it != quick }) add(FilterLine(column).also { it.value.setTextAndPlaceCursorAtEnd(value) })
    }
}

@Composable
private fun ListView(
    session: DeviceSession,
    opening: TableStart?,
    tab: WindowTab,
    schema: MenuSchema?,
    tables: TableLayouts,
    filters: TableFilters,
    onOpenItem: (String, MenuPath, String?, String?, Map<String, String>, List<String>, Map<String, String>) -> Unit,
    onOpenWindow: (MenuEntry) -> Unit,
    loading: CompletableDeferred<Unit>?,
) {
    val palette = Theme.palette
    val path = tab.path
    val pack = tab.shown
    // the paths of the platforms meet, as /container of RouterOS and container of a Linux host, so a layout is kept for its platform;
    // RouterOS keeps the bare path its layouts were saved under
    val platform = session.device.platform
    val name = if (platform == Platform.RouterOs) path.toString() else "${platform.packName}:$path"
    val revision = tab.recall?.revision
    var refresh by remember { mutableIntStateOf(0) }
    val connections = platform == Platform.Ssh && path == ConnectionPage.path
    var page by remember(session, path) { mutableStateOf(ConnectionPage()) }
    val filter = remember(connections, pack?.where, page) {
        if (connections && (page.index > 0 || page.search.isNotEmpty())) page.filter()
        else pack?.where?.takeIf { it.isNotEmpty() }?.map { (property, values) -> Filter.Or(values.map { Filter.Equals(property, it) }) }?.let(Filter::And)
    }
    val fixed = pack?.where.orEmpty().filterValues { it.size == 1 }.mapValues { it.value.single() }
    var paused by remember(path) { mutableStateOf(false) }
    val onScreen = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    var problem by remember(session, path, filter, revision) { mutableStateOf<String?>(null) }
    val up = remember(session) { session.link }.collectAsState(LinkState.Up).value == LinkState.Up
    LaunchedEffect(up) {
        if (up && problem == LINK_LOST) {
            problem = null
            refresh++
        }
    }
    val recall = tab.recall.takeUnless { connections }
    val recalled = remember(name, filter) { "$name|$filter" }
    val sourcePath = remember(name) { relatedPath(name) }
    val started = opening?.takeIf { refresh == 0 && filter == null }
    val timer = remember(session, recalled, refresh, revision) { started?.timer ?: TableTimer(recall?.age(recalled)) }
    var tool by remember(name) { mutableStateOf<TableTool?>(null) }
    var frozen by remember(name, filter) { mutableStateOf<List<Item>?>(null) }
    // a watch that broke off sends no more rows, whatever it had sent before
    var failed by remember(session, path, filter, refresh, revision) { mutableStateOf(false) }
    var lost by remember(session, path, filter, refresh, revision) { mutableStateOf(false) }
    val received = key(session, path, filter, refresh, revision, started) {
        val source = remember {
            val rows = started?.rows ?: session.watch(path, filter).onEach(timer::record).tableRows(150.milliseconds).flowOn(Dispatchers.Default)
            rows.catch {
                failed = true
                if (it !is Exception) throw it
                problem = (it as? DeviceException)?.message ?: getString(Res.string.list_read_failed)
                lost = it is DeviceException && it.category == ErrorCategory.ConnectionLost && it.message != LINK_LOST
            }
        }
        val visible = !LocalWebShown.current && (!connections || onScreen)
        val once = connections && paused
        produceState(started?.initial, source, visible, once) {
            if (!visible || once && value != null) return@produceState
            (if (once) source.take(1) else source).collect { value = it }
        }.value
    }
    val current = key(session, recalled, refresh, revision) { received.heldWhile(paused && received != null) }
    var matches by remember(session, path) { mutableIntStateOf(0) }
    if (connections) current?.total?.let { total -> SideEffect { matches = total } }
    val paging = connections && (matches > ConnectionPage.SIZE || page.index > 0 || page.search.isNotEmpty())
    val arrived = current?.items ?: recall?.previous(recalled)
    val reading = current?.progress?.takeUnless { failed }
    val partial = current?.progress != null
    val fresh = current != null && !partial && !failed
    AgainOnReturn(lost) {
        problem = null
        refresh++
    }
    if (received != null && received.progress == null || failed) SideEffect { loading?.complete(Unit) }
    val complete = received?.items
    if (complete != null && received.progress == null && !failed) {
        SideEffect(recall, recalled, received) { recall?.keep(recalled, complete) }
    }
    if (schema == null) {
        Note(stringResource(Res.string.window_loading))
        return
    }
    val older = remember(tab.form, schema) { tab.form?.renamed.orEmpty().filterValues { it in schema.lacks } }
    val lacking = if (pack?.join != null || pack?.monitor != null) emptySet() else schema.lacks
    val container = name.isContainerList
    fun named(property: String): String {
        if (container) when (property) {
            "mount", "mounts" -> return "Mounts"
            "envlist", "envlists" -> return "Envlists"
            "cpu-usage" -> return "CPU Usage (%)"
        }
        return older[property]?.let { named(it) } ?: tab.labels[property] ?: schema.argument(property)?.label
            ?: if (property == ".name" && schema.argument("name") != null) "Section" else label(property)
    }
    val scope = rememberCoroutineScope()
    val rows = arrived.orEmpty()
    // a layout of an older build under the bare path is this table's only where every column it chose is one of the table's
    val (layoutName, saved) = remember(name, tables.loaded) { tables.listLayout(name, path, pack, schema) }
    val state = remember(name, saved) {
        TableState<String>().apply {
            val initial = pack?.sort ?: if (container) "name" else null
            sort = saved?.sort?.map { SortKey(it.column, it.ascending) } ?: listOfNotNull(initial?.let { SortKey(it, true) })
            saved?.widths?.forEach { (column, width) -> widths[column] = width.dp }
        }
    }
    val first = remember(rows.firstOrNull()) { rows.firstOrNull()?.values?.keys.orEmpty() - ABOUT }
    var chosen by remember(name, saved) { mutableStateOf(saved?.columns?.takeIf { it.isNotEmpty() }) }
    val letters = remember(pack) { pack.letters() }
    val flagLegend = remember(letters, tab.labels, schema) {
        if (letters.any { it.first == "seen-reply" }) letters.map { (property, letter) -> letter to named(property) } else emptyList()
    }
    val defaults = remember(name, pack, schema, first) { listColumns(name, pack, schema, first) }
    val visible = chosen ?: remember(tab, schema, first, defaults) {
        defaults.map { column -> older.entries.firstOrNull { it.value == column }?.key ?: column }.filter { it !in lacking }.takeIf { it.isNotEmpty() }
            ?: first.filter { name -> name != "comment" && letters.none { it.first == name } }.take(8).ifEmpty { emptyColumns(schema.arguments) }
    }
    val pairs = pack?.pairs.orEmpty()
    val available = remember(visible, tab, schema, first) {
        (visible + defaults + pack?.readonly.orEmpty() + first + schema.arguments.map { it.name } + pairs.values.flatten())
            .distinct().filter { it !in lacking }
    }
    val compact = LocalCompact.current
    val classic = Theme.classic
    var detail by remember(name, saved) { mutableStateOf(saved?.detail ?: compact) }
    var categories by remember(name, saved) { mutableStateOf(saved?.categories == true) }
    var categoryField by remember(name, saved) { mutableStateOf(saved?.categoryField) }
    // a mode picked in the table holds there until "as in the settings" in its menu; a change in the settings takes the modes
    // of the tables away (TableLayouts.followComments), and an open table lets its own one go with its saved layout
    val everywhere = LocalSettings.current.comments
    var ownComments by remember(name, saved) { mutableStateOf(saved?.comments) }
    val comments = ownComments ?: everywhere
    LaunchedEffect(name, state) {
        snapshotFlow { (tables[layoutName] ?: tables[name])?.comments }.collect { if (it == null) ownComments = null }
    }
    LaunchedEffect(name, state) {
        snapshotFlow {
            TableLayout(chosen.orEmpty(), state.widths.mapValues { it.value.value }, state.sort.map { SavedSort(it.column, it.ascending) }, detail, categories, ownComments, categoryField = categoryField)
        }.drop(1).collect { tables[layoutName] = it }
    }
    val query = filters.query
    val find = remember { FocusRequester() }
    val table = remember { FocusRequester() }
    var removing by remember { mutableStateOf<Pair<List<String>, InterfaceRemoval?>?>(null) }
    var commenting by remember { mutableStateOf<TextFieldState?>(null) }
    var confirming by remember { mutableStateOf<Pair<PackAction, List<String>>?>(null) }
    // the title of the action that runs: a package manager takes minutes, and it must not be started again meanwhile
    var acting by remember(session, path) { mutableStateOf<String?>(null) }
    var output by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pasting by remember { mutableStateOf<List<Map<String, String>>?>(null) }
    val clipboard = copyClipboard()
    val copier = rememberCopier()
    var pointed by remember { mutableStateOf<Pair<String, String>?>(null) }
    val join = pack?.join
    val joined = remember(session, join, refresh, revision) {
        if (join == null) flowOf(emptyList()) else session.watch(MenuPath.parse(join)).rows().drop(1).atMostEvery(150.milliseconds).flowOn(Dispatchers.Default).catch {
            // the values of the join stand still once their watch has ended: one that lost its connection is asked again with the list
            if ((it as? DeviceException)?.category == ErrorCategory.ConnectionLost && it.message != LINK_LOST) lost = true
        }
    }.collectAsState(emptyList()).value.heldWhile(paused)
    val monitor = pack?.monitor
    val names = remember(rows, monitor, fresh) { if (monitor == null || !fresh) emptyList() else rows.mapNotNull { it["name"] } }
    val radio = if (platform == Platform.RouterOs && path == LTE) {
        lteRows(session, rows.filter { it["disabled"] != "true" }.mapNotNull { it["name"] }, fresh && up && !paused && onScreen, pack?.readonly.orEmpty())
    } else emptyMap()
    var traffic by remember(session, path, filter) { mutableStateOf<Map<String, Map<String, String>>>(emptyMap()) }
    LaunchedEffect(session, monitor, names, up, paused, onScreen) {
        val argument = monitor?.argument
        if (monitor == null || argument == null || names.isEmpty() || !up || paused || !onScreen) return@LaunchedEffect
        val command = MenuPath.parse(monitor.command)
        try {
            session.run(command.parent ?: MenuPath.Root, command.segments.last(), mapOf(argument to names.joinToString(",")))
                .rounds { it["name"] }.onTheSecond().collect { traffic = it }
        } catch (e: DeviceException) {
            problem = e.message
        }
    }
    val monitored = remember(traffic, radio) {
        if (radio.isEmpty()) traffic else traffic + radio.mapValues { (name, values) -> traffic[name].orEmpty() + values }
    }
    val halfOf = remember(pairs) { pairs.flatMap { (pair, halves) -> halves.map { it to pair } }.toMap() }
    val counters = remember(visible, halfOf, pack, monitored.values.firstOrNull()?.keys) {
        (visible.map { halfOf[it] ?: it } + pack?.totals.orEmpty()).distinct()
            .filter { it in pack?.readonly.orEmpty() && moving.matches(it) && (monitor == null || it !in monitored.values.firstOrNull().orEmpty()) }
    }
    var live by remember(session, path, filter) { mutableStateOf<Map<String, Map<String, String>>>(emptyMap()) }
    // the counters print every row each second: a big table gets its values with its next read
    val big = partial || arrived.orEmpty().size > RECALLED_ROWS
    LaunchedEffect(session, path, filter, counters, up, paused, big, onScreen, fresh) {
        if (big) live = emptyMap()
        if (!fresh || counters.isEmpty() || !up || paused || big || !onScreen) return@LaunchedEffect
        try {
            session.counters(path, counters, filter).onTheSecond().collect { live = it }
        } catch (e: DeviceException) {
            problem = e.message
        }
    }
    val quick = pack?.quick
    var picked by filters.picked
    val lines = filters.lines
    val conditions = lines.map { it.condition() }
    val text = query.text.toString().trim()
    val byName = remember(joined) { joined.associateBy { it["name"] } }
    val hide = LocalSettings.current.hidePasswords
    val filterFlags = remember(pack, name, platform) {
        buildSet<String> {
            if (platform == Platform.RouterOs || connections) pack?.flags?.mapTo(this) { it.property }
            if (name == "ip/dhcp-server/lease") add("dynamic")
        }
    }
    val filterable = remember(available, schema, hide, filterFlags) {
        val columns = (available + filterFlags).distinct()
        if (hide) columns.filterNot { schema.argument(it)?.sensitive() ?: sensitive(it) } else columns
    }
    val filterFields = remember(filterable, schema, platform, filterFlags, lines.isEmpty()) {
        if (lines.isEmpty()) return@remember emptyMap()
        val boolean = setOf("dynamic", "disabled", "invalid", "running", "inactive", "slave", "hw-offloaded")
        filterable.associateWith { column ->
            val flag = platform == Platform.RouterOs && column in boolean || column in filterFlags && column != "private-key"
            FilterField(schema.argument(column), flag, connection = connections)
        }
    }
    val searched = remember(visible, schema, filterable) {
        (visible.filter { it in filterable } + "comment").distinct().map { column -> column to schema.argument(column)?.labels }
    }
    val blocked = hide && conditions.any { it.value.isNotEmpty() && (schema.argument(it.column)?.sensitive() ?: sensitive(it.column)) }
    val choice = picked
    fun merged(): List<Item> {
        val all = if (pairs.isEmpty() && byName.isEmpty() && live.isEmpty() && monitored.isEmpty()) rows else rows.map { row ->
            val name = row["name"] ?: row[".name"]
            val extra = name?.let { byName[it]?.values }.orEmpty()
            val now = live[row.id].orEmpty() + name?.let { monitored[it] }.orEmpty()
            halved(if (extra.isEmpty() && now.isEmpty()) row else row.copy(values = extra + row.values + now), pairs)
        }
        if (choice == null && conditions.isEmpty() && text.isEmpty()) return all
        return all.filter { row ->
            (quick == null || choice == null || row[quick]?.let { if (',' in it) choice in it.splitToSequence(',') else it == choice } == true) &&
                conditions.all { it.matches(row[it.column], filterFields[it.column]) } &&
                (text.isEmpty() || searched.any { (column, labels) ->
                    row[column]?.let { value -> value.contains(text, ignoreCase = true) || labels?.get(value)?.contains(text, ignoreCase = true) == true } == true
                })
        }
    }
    val shown = when {
        blocked -> emptyList()
        pairs.isEmpty() && joined.isEmpty() && live.isEmpty() && monitored.isEmpty() && picked == null && conditions.isEmpty() && text.isEmpty() -> rows
        rows.size <= 1000 -> remember(rows, joined, live, monitored, choice, conditions, filterFields, text, searched, quick, pairs) { merged() }
        else -> key(choice, conditions, filterFields, text, searched, quick) {
            produceState(emptyList<Item>(), rows, joined, live, monitored, pairs) {
                value = withContext(Dispatchers.Default) { merged() }
            }.value
        }
    }

    fun findStep(direction: Int) {
        val order = state.displayed
        if (order.isEmpty()) return
        val at = order.indexOf(state.anchor)
        val id = order[if (at < 0) (if (direction > 0) 0 else order.lastIndex) else (at + direction).mod(order.size)]
        state.selected = setOf(id)
        state.anchor = id
    }

    fun act(block: suspend () -> Unit) {
        scope.launch {
            problem = try {
                block()
                // a change that got through takes the line with Retry away, so a read that broke off is asked again
                if (failed) refresh++
                null
            } catch (e: DeviceException) {
                e.message
            }
        }
    }

    // listen does not report all a command does to the table: after Flush Cache it sends the new entries and no removal of the flushed ones
    fun perform(action: PackAction, ids: List<String>) {
        if (acting != null) return
        acting = action.title
        val property = action.output
        act {
            try {
                if (property != null) output = action.title to session.output(path, action, ids, property)
                else {
                    for (arguments in action.runs(ids)) session.run(action.menu(path), action.command, arguments).collect()
                    refresh++
                }
            } finally {
                acting = null
            }
        }
    }
    val writable = loading == null && !partial && session.device.canWrite && session.device.lacks(tab.path).isEmpty()
    val canWrite = writable && (current != null || arrived == null && !failed)
    val switch = switchOf(schema)
    val canSwitch = canWrite && switch?.readOnly == false
    val interfaces = pack?.open?.takeIf { platform == Platform.RouterOs && name == "interface" }
    val canAdd = canWrite && "add" in schema.commands
    val menuCommands by produceState(emptyMap<String, List<String>>(), session, pack, canWrite, canAdd) {
        if (!canWrite || canAdd && interfaces == null) return@produceState
        val offered = pack?.open?.paths?.values.orEmpty().distinct()
        value = offered.map { target ->
            async {
                target to try {
                    session.outline(MenuPath.parse(target)).commands
                } catch (e: DeviceException) {
                    if (e.category == ErrorCategory.MissingItem) emptyList() else listOf("add")
                }
            }
        }.awaitAll().toMap()
    }
    val kinds = remember(menuCommands) { menuCommands.filterValues { "add" in it }.keys.toList() }
    val canRemove = canWrite && if (interfaces != null) menuCommands.values.any { "remove" in it } else "remove" in schema.commands && (!connections || fresh && up)
    val canComment = canWrite && schema.argument("comment")?.readOnly == false
    val icons = Theme.icons
    // a field the form hides for its row has no value in the table either, as forward-to of a static entry of type A
    val gates = remember(tab.form, schema) { tab.form?.gates { schema.argument(it) != null }.orEmpty() }
    val listed = if (detail && !compact) remember(available, letters) { available - "comment" - letters.map { it.first }.toSet() } else visible
    val hasComments = comments == CommentMode.InColumn && "comment" !in listed && remember(rows) { rows.any { !it["comment"].isNullOrEmpty() } }
    val fields = remember(available, defaults, schema, tab, first, comments) {
        val known = (defaults + pack?.readonly.orEmpty() + first + pairs.values.flatten() + schema.arguments.map { it.name }).toSet()
        categoryFields(available.filter { it in known }, schema, pack?.category, comments)
    }
    val categoryKey = (categoryField ?: pack?.category)?.takeIf { it in fields }
    val grouping = categoryKey?.takeIf { categories }
    val parents = if (interfaces != null && grouping == null && (state.sort.isEmpty() || state.sort.first().column == "name")) {
        interfaceParents(session, rows, interfaces, fresh && up && onScreen && !paused)
    } else emptyMap()
    val custom = grouping?.takeUnless { it == pack?.category }
    val (tableColumns, groupColumn) = remember(tab, schema, listed, comments, hasComments, hide, icons, custom) {
        val columns = when {
            comments != CommentMode.InColumn -> listed - "comment"
            hasComments -> listed + "comment"
            else -> listed
        }
        fun make(place: Int, column: String): TableColumn<Item> {
            val argument = schema.argument(column)
            val depends = if (name.isNativeDnsStatic) argument?.depends.orEmpty() else emptyList()
            val hidden = hide && (argument?.sensitive() ?: sensitive(column))
            val rate = column.endsWith("bits-per-second") || column in pack?.bits.orEmpty()
            // a row without the option has the default of its form: a rule of fw4 without enabled is enabled
            val flag = argument?.type == ValueType.Flag
            val bare = argument?.type == ValueType.Switch
            val each = argument?.labels.orEmpty().takeIf { (argument?.type as? ValueType.Enumeration)?.multiple == true }.orEmpty()
            return TableColumn<Item>(column, named(column), null, {
                when {
                    hidden && it.isNotEmpty() -> HiddenValue
                    flag && it.isNotEmpty() -> if (it == argument.choices.firstOrNull() || it in ValueType.Flag.on) "yes" else "no"
                    each.isNotEmpty() -> it.split(',').filter(String::isNotEmpty).joinToString(", ") { part -> each[part] ?: part }
                    else -> argument?.labels?.get(it) ?: cell(pack, column, it)
                }
            }, widest = when {
                rate -> "1999.9 Mbps"
                connections && column == "tcp-state" -> "established"
                path == LTE -> lteSamples[column]
                else -> null
            }, icon = { row, value ->
                icons["value/$column=$value"]?.takeIf { column != pack?.iconBy } ?: pack?.iconBy?.takeIf { place == 0 }?.let { property -> row[property]?.let { icons["value/$property=$it"] } }
            }) { row ->
                when {
                    gates.hides(column, row::get) -> ""
                    !depends.matchesRow(row.id) { row[it] ?: schema.argument(it)?.default } -> ""
                    bare -> if (ValueType.Switch.on(row[column])) "yes" else ""
                    else -> row[column] ?: argument?.default?.takeIf { flag || argument.type is ValueType.Enumeration }.orEmpty()
                }
            }
        }
        columns.mapIndexed(::make) to custom?.let { make(-1, it) }
    }

    fun comment() {
        commenting = TextFieldState(rows.firstOrNull { it.id in state.selected }?.get("comment").orEmpty())
    }
    // custom groups wait for the full list to avoid sorting each page
    val groupValue: ((Item) -> String)? = remember(grouping, groupColumn, partial) {
        when {
            grouping == null -> null
            groupColumn == null -> { row: Item -> row[grouping].orEmpty() }
            partial -> null
            else -> { row: Item -> groupColumn.shown(groupColumn.value(row)) }
        }
    }
    val ordered = pack?.ordered == true || "move" in schema.commands
    // a row dragged in a table sorted by a column goes before the row it is dropped on in the order of the router, which the table shows after the move
    val movable = canWrite && ordered && custom == null
    val places = if (ordered) remember(rows) { lazy { rows.indices.associateBy { rows[it].id } } } else null
    fun enable(on: Boolean) {
        val switch = switch ?: return
        val ids = state.selected
        act { for (id in ids) session.set(path, id, mapOf(switch.name to switch.word(if (switch.name == "disabled") !on else on))) }
    }
    val confirm = LocalSettings.current.confirmRemoval
    val selected = state.selected
    val interfaceTarget = remember(interfaces, menuCommands, shown, selected) {
        if (interfaces == null || selected.size != 1) null
        else shown.singleOrNull { it.id in selected }?.let { interfaceRemoval(it, interfaces, menuCommands) }
    }
    // a host that counts its rows gives the number of a removed one to the next, which the next press would remove
    fun drop(ids: List<String>, removal: InterfaceRemoval?) = act {
        var clear = platform == Platform.Pfsense
        try {
            if (interfaces == null) session.remove(path, ids) else {
                session.removeInterface(removal ?: return@act)
                refresh++
            }
            clear = true
        } finally {
            if (clear) state.selected -= ids.toSet()
        }
    }

    fun remove(ids: List<String>) {
        if (confirm) removing = ids to interfaceTarget else drop(ids, interfaceTarget)
    }
    val clientTitle = stringResource(Res.string.table_client)
    val clients = remember(shown, selected, sourcePath, clientTitle) {
        val id = selected.singleOrNull()
        val row = if (id == null) null else shown.firstOrNull { it.id == id }
        if (row == null) emptyList() else clientEntries(clientTitle, sourcePath, row.values)
    }
    val removable = if (interfaces != null) fresh && up && interfaceTarget != null else remember(shown, selected, if (connections) rows else null) {
        selected.isNotEmpty() && shown.count { it.id in selected && it["default"] != "true" } == selected.size &&
            (!connections || shown === rows || rows.count { it.id in selected } == selected.size)
    }

    val currentRows by rememberUpdatedState(shown)
    fun chosenRows() = currentRows.filter { it.id in state.selected }

    fun copyRows(format: (List<TableColumn<Item>>, List<Item>) -> String) = chosenRows().let { copier.copy(format(tableColumns, it), it.size) }

    // a table of the WinBox port has no menu of the console to write its rows for
    val console = path.segments.firstOrNull() != NATIVE_PATHS

    fun commandsOf(selection: List<Item>) = if (console) addCommands(session.device.platform, path, schema, selection, session::hostCommand) else ""

    fun copy() {
        val selection = chosenRows()
        val commands = commandsOf(selection)
        if (commands.isEmpty()) copyRows(::rowsAsTabs) else copier.copy(commands, selection.size)
    }

    fun copyScript() {
        val selection = chosenRows()
        val script = addScript(session.device.platform, path, schema, selection, session::hostCommand, session::hostApply)
        if (script.isNotEmpty()) copier.copy(script, selection.size)
    }

    fun paste() {
        scope.launch {
            val text = try {
                clipboard.readText().orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = getString(Res.string.list_paste_failed)
                return@launch
            }
            val adds = addsOf(text).filter { it.first == path }.map { it.second }
            if (adds.isEmpty()) problem = getString(Res.string.list_paste_none) else pasting = adds
        }
    }

    fun reload() {
        problem = null
        refresh++
    }

    fun onKey(event: KeyEvent): Boolean {
        // AltGr comes as Ctrl with Alt, and the letter it types is no shortcut
        val ctrl = event.isCtrlPressed && !event.isAltPressed || event.isMetaPressed
        when {
            ctrl && event.isShiftPressed && event.key == Key.C && state.selected.isNotEmpty() -> copyRows(::rowsAsTabs)
            ctrl && event.key == Key.C && state.selected.isNotEmpty() -> copy()
            (ctrl && event.key == Key.V || event.isShiftInsert) && canAdd && session.device.platform == Platform.RouterOs -> paste()
            event.key == Key.Delete && canRemove && removable -> remove(state.selected.toList())
            (event.key == Key.Insert && !event.isShiftPressed && !ctrl && !event.isAltPressed || ctrl && event.key == Key.N) && canAdd -> onOpenItem(tab.title, path, null, null, fixed, first.toList(), emptyMap())
            ctrl && event.key == Key.M && canComment && state.selected.isNotEmpty() -> comment()
            ctrl && event.key == Key.E && canSwitch -> enable(!event.isShiftPressed)
            ctrl && event.key == Key.F -> find.requestFocus()
            event.key == Key.F5 -> reload()
            else -> return false
        }
        return true
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            @Composable
            fun finder(field: Modifier) {
                val keys = Modifier.onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        event.key == Key.Enter || event.key == Key.NumPadEnter -> findStep(if (event.isShiftPressed) -1 else 1)
                        event.key == Key.Escape && text.isNotEmpty() -> {
                            query.clearText()
                            table.requestFocus()
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                TextField(query, field.focusRequester(find).then(keys).testTag("find"), placeholder = stringResource(if (paging) Res.string.connections_find_page else Res.string.list_find))
                if (text.isNotEmpty()) {
                    IconButton(Lucide.ChevronDown, stringResource(Res.string.list_find_next), { findStep(1) }, Modifier.testTag("find-next"), enabled = shown.isNotEmpty())
                    IconButton(Lucide.ChevronUp, stringResource(Res.string.list_find_previous), { findStep(-1) }, Modifier.testTag("find-previous"), enabled = shown.isNotEmpty())
                }
            }
            val search: @Composable (Modifier) -> Unit = { field ->
                if (classic) finder(field)
                if (quick != null) {
                    LazySelect(picked, {
                        remember(rows, quick) {
                            val values = buildSet<String> {
                                for (row in rows) {
                                    val raw = row[quick] ?: continue
                                    if (raw.isEmpty()) continue
                                    if (',' in raw) raw.splitToSequence(',').filterTo(this) { it.isNotEmpty() } else add(raw)
                                }
                            }
                            listOf(null) + values.sortedWith(naturalOrder)
                        }
                    }, { it ?: stringResource(Res.string.filter_all) }, { picked = it }, Modifier.padding(horizontal = 4.dp).width(130.dp).testTag("quick"))
                }
                if (!classic) finder(field)
            }
            // the words of the buttons give way to their icons while the window is narrower than the toolbar with them
            var room by remember { mutableIntStateOf(Int.MAX_VALUE) }
            val modernNative = LocalSettings.current.winBoxMode && path.segments.firstOrNull() == NATIVE_PATHS &&
                !compact && !classic && !Theme.material && !evangelionActive()
            val wide = modernNative && room >= with(LocalDensity.current) { 800.dp.roundToPx() }
            val actions = pack?.actions.orEmpty().filter { (wide || canWrite || it.unloaded && writable) && it.offered(schema.commands) }
            val side = wide && actions.isNotEmpty()
            var needed by remember(path, side) { mutableIntStateOf(0) }
            val short = !compact && needed > room
            @Composable
            fun removeButton() {
                if (canRemove) ToolbarButton(stringResource(Res.string.list_remove), icons["button/remove"]?.vector, { remove(state.selected.toList()) }, enabled = removable, iconOnly = classic || compact || short, tint = palette.tintOf(icons["button/remove"]))
            }
            @Composable
            fun filterButton() = IconButton(icons["button/filter"]?.vector ?: Lucide.Funnel, stringResource(Res.string.filter_toggle), {
                if (lines.isEmpty()) lines += FilterLine(visible.firstOrNull { it in filterable } ?: "comment") else lines.clear()
            }, Modifier.testTag("filter"), active = lines.isNotEmpty())
            fun run(action: PackAction) {
                val ids = state.selected.toList()
                if (action.confirm) confirming = action to ids else perform(action, ids)
            }
            fun available(action: PackAction): Boolean {
                if (!canWrite && !(action.unloaded && writable) || acting != null) return false
                if (!action.selection) return true
                if (state.selected.isEmpty()) return false
                if (action.depends.isEmpty() && !action.arrayIds) return true
                val selection = chosenRows()
                return selection.size == state.selected.size && selection.all { row -> action.depends.matchesRow(row.id, row::get) }
            }
            val linked = present(session, pack?.links.orEmpty()).filter { link ->
                if (!link.mergeRows && link.depends.isEmpty() && link.fill.none { it.from == ".id" }) return@filter true
                if (!fresh || state.selected.isEmpty() || !link.mergeRows && state.selected.size != 1 || link.mergeRows && !canWrite) return@filter false
                val selection = chosenRows()
                selection.size == state.selected.size && selection.all { row -> link.depends.matchesRow(row.id, row::get) }
            }
            val tools = present(session, pack?.menu.orEmpty()).filter { it.window == null || session.ssh != null }
            val labelled = remember(available, schema, tab.labels) { available.groupBy { named(it).lowercase() } }
            fun filled(link: PackLink) = link.fill.all { fill -> fill.from?.let { it == ".id" || labelled[it.lowercase()]?.size == 1 } != false }
            val rowTools = if (selected.size == 1) tools.filter { !it.global && filled(it) } else emptyList()
            fun valueOf(fill: PackFill, row: Item): String? {
                val value = when (val from = fill.from) {
                    null -> row["name"] ?: row.id
                    ".id" -> row.id
                    else -> labelled[from.lowercase()]?.singleOrNull()?.let { row[it] }
                }
                return value?.takeIf { it.isNotEmpty() }?.let { fill.format?.replace("{}", it) ?: it }
            }
            fun openLink(link: PackLink) {
                val selection = chosenRows()
                val row = selection.singleOrNull()
                val fill = if (link.mergeRows) {
                    if (!fresh || !canWrite || selection.isEmpty() || selection.size != state.selected.size || !selection.all { link.depends.matchesRow(it.id, it::get) }) return
                    mapOf("id" to selection.joinToString(",") { it.id })
                } else link.fill.mapNotNull { fill -> row?.let { valueOf(fill, it) }?.takeIf { it.isNotEmpty() }?.let { fill.to to it } }.toMap()
                if (link.fill.any { it.from == ".id" && it.to !in fill }) return
                // an item of this table that starts by itself adds the row at once, as WinBox does, where every field has its value and a column
                val columns = fill.mapNotNull { (label, value) -> labelled[label.lowercase()]?.singleOrNull()?.let { it to value } }
                if (row != null && link.item && link.autostart && canAdd && link.path == name && fill.size == link.fill.size && columns.size == fill.size) {
                    act { session.add(path, columns.toMap()) }
                    return
                }
                val names = if (link.mergeRows || row != null && fill["id"] == row.id) selection.mapNotNull { item ->
                    (item["identity"] ?: item["name"])?.takeIf { it.isNotBlank() }?.let { item.id to it }
                }.toMap() else emptyMap()
                onOpenWindow(link.entry(row?.let { it["name"] ?: it.id }, fill, names))
            }
            Row(
                Modifier.fillMaxWidth().background(palette.raised)
                    .then(
                        if (compact) {
                            val bar = rememberScrollState()
                            Modifier.fadedEdges(bar, palette.raised, palette.muted).horizontalScroll(bar)
                        } else {
                            Modifier.onSizeChanged { room = it.width }.layout { measurable, constraints ->
                                if (!short) needed = measurable.maxIntrinsicWidth(constraints.maxHeight)
                                val placeable = measurable.measure(constraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                        },
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canAdd) ToolbarButton(stringResource(Res.string.list_new), icons["button/new"]?.vector, { onOpenItem(tab.title, path, null, null, fixed, first.toList(), emptyMap()) }, iconOnly = classic || compact || short, tint = palette.tintOf(icons["button/new"]))
                if (canWrite && !canAdd && kinds.isNotEmpty()) {
                    ActionsMenu(stringResource(Res.string.list_new), icons["button/new"]?.vector, kinds, { true }, { label(it.substringAfterLast('/')) }, iconOnly = classic || compact || short, tint = palette.tintOf(icons["button/new"])) { kind ->
                        onOpenItem(label(kind.substringAfterLast('/')), MenuPath.parse(kind), null, null, emptyMap(), emptyList(), emptyMap())
                    }
                }
                if (classic) removeButton()
                if (canSwitch) {
                    ToolbarButton(stringResource(Res.string.list_enable), icons["button/enable"]?.vector, { enable(true) }, enabled = state.selected.isNotEmpty(), iconOnly = classic || compact || short, tint = palette.tintOf(icons["button/enable"]))
                    ToolbarButton(stringResource(Res.string.list_disable), icons["button/disable"]?.vector, { enable(false) }, enabled = state.selected.isNotEmpty(), iconOnly = classic || compact || short, tint = palette.tintOf(icons["button/disable"]))
                }
                if (!classic) removeButton()
                if (canComment) ToolbarButton(stringResource(Res.string.list_comment), icons["button/comment"]?.vector, ::comment, enabled = state.selected.isNotEmpty(), iconOnly = classic || compact || short, tint = palette.tintOf(icons["button/comment"]))
                if (classic) filterButton()
                if (compact && movable && state.sort.isEmpty()) {
                    val (moveUp, moveDown) = remember(rows, shown, grouping, selected) {
                        if (selected.isEmpty()) return@remember null to null
                        val displayed = if (grouping == null) shown else shown.sortedWith(compareBy(naturalOrder) { it[grouping].orEmpty() })
                        val at = displayed.indices.filter { displayed[it].id in selected }
                        val ids = at.map { displayed[it].id }
                        val previous = if (at.isNotEmpty() && at.first() > 0) resolveMove(rows, shown, ids, displayed[at.first() - 1].id, grouping) else null
                        val next = if (at.isNotEmpty() && at.last() < displayed.lastIndex) resolveMove(rows, shown, ids, displayed.getOrNull(at.last() + 2)?.id, grouping) else null
                        previous to next
                    }
                    ToolbarButton(stringResource(Res.string.list_move_up), Lucide.ArrowUp, {
                        moveUp?.let { (ids, before) -> act { session.move(path, ids, before) } }
                    }, enabled = moveUp != null, iconOnly = true)
                    ToolbarButton(stringResource(Res.string.list_move_down), Lucide.ArrowDown, {
                        moveDown?.let { (ids, before) -> act { session.move(path, ids, before) } }
                    }, enabled = moveDown != null, iconOnly = true)
                }
                if (compact) {
                    ToolbarButton(stringResource(Res.string.list_copy), Lucide.ClipboardCopy, { copy() }, enabled = state.selected.isNotEmpty(), iconOnly = true)
                    if (canAdd && session.device.platform == Platform.RouterOs) ToolbarButton(stringResource(Res.string.list_paste), Lucide.ClipboardPaste, { paste() }, iconOnly = true)
                }
                when {
                    compact && rowTools.isNotEmpty() -> RowActions(actions, rowTools, ::available, ::run, ::openLink, iconOnly = true)
                    actions.isEmpty() || side -> {}
                    classic && !compact && !short -> for (action in actions) {
                        val icon = icons["command/${action.command}"]
                        ToolbarButton(action.title, icon?.vector, { run(action) }, enabled = available(action), tint = palette.tintOf(icon))
                    }
                    actions.size == 1 -> ToolbarButton(actions[0].title, icons["command/${actions[0].command}"]?.vector ?: Lucide.Zap, { run(actions[0]) }, enabled = available(actions[0]), iconOnly = compact || short)
                    else -> ActionsMenu(stringResource(Res.string.form_actions), Lucide.Zap, actions, ::available, { it.title }, iconOnly = compact || short, iconOf = { icons["command/${it.command}"] }, onRun = ::run)
                }
                val open: (PackLink) -> Unit = ::openLink
                // what opens a window of its own that needs no row, as New Server or Prune, is a button of its own; the windows of settings
                // the pack links stay in Configuration
                for (link in tools.filter { it.global && filled(it) }) {
                    ToolbarButton(link.title, if (classic && !compact && !short) null else icons["link/${link.title}"]?.vector ?: Lucide.Settings, { open(link) }, iconOnly = compact || short)
                }
                when {
                    linked.isEmpty() -> {}
                    classic && !compact && !short -> for (link in linked) ToolbarButton(link.title, null, { open(link) })
                    linked.size == 1 -> ToolbarButton(linked[0].title, icons["link/${linked[0].title}"]?.vector ?: Lucide.Settings, { open(linked[0]) }, iconOnly = compact || short)
                    else -> ActionsMenu(stringResource(Res.string.form_configuration), Lucide.Settings, linked, { true }, { it.title }, iconOnly = compact || short, iconOf = { icons["link/${it.title}"] }, onRun = open)
                }
                if (!compact) Spacer(Modifier.weight(1f))
                if (!classic) filterButton()
                IconButton(Lucide.LayoutList, stringResource(Res.string.list_detail), { detail = !detail }, Modifier.testTag("detail"), active = detail)
                if (fields.isNotEmpty()) {
                    val title = if (grouping == null) stringResource(Res.string.list_categories) else stringResource(Res.string.table_category_active, named(grouping))
                    IconButton(Lucide.Group, title, {
                        if (categoryKey == null || categoryField != null) tool = TableTool.Categories else categories = !categories
                    }, Modifier.testTag("categories"), active = grouping != null)
                }
                if (schema.argument("comment") != null) {
                    val modes = mapOf(
                        CommentMode.Above to stringResource(Res.string.list_comments_above),
                        CommentMode.InColumn to stringResource(Res.string.list_comments_column),
                        CommentMode.Hidden to stringResource(Res.string.list_comments_hidden),
                    )
                    val followed = stringResource(Res.string.list_comments_settings, modes.getValue(everywhere))
                    val title = stringResource(if (ownComments == null) Res.string.list_comments else Res.string.list_comments_own)
                    ActionsMenu(title, Lucide.MessageSquareMore, listOf<CommentMode?>(null) + CommentMode.entries, { true }, { mode -> if (mode == null) followed else modes.getValue(mode) }, Modifier.testTag("comments"), active = ownComments != null, iconOnly = true, selected = { it == ownComments }) { mode -> ownComments = mode }
                }
                if (clients.size == 1) {
                    IconButton(Lucide.Monitor, clientTitle, { onOpenWindow(clients.single()) }, Modifier.testTag("open-client"))
                } else if (clients.isNotEmpty()) {
                    ActionsMenu(clientTitle, Lucide.Monitor, clients, { true }, { it.title }, Modifier.testTag("open-client"), iconOnly = true, onRun = onOpenWindow)
                }
                val options = mutableListOf<Pair<String, () -> Unit>>()
                for (entry in TableTool.entries) {
                    if (entry == TableTool.Categories && fields.isEmpty()) continue
                    if (entry == TableTool.Usage && sourcePath !in interfacePaths) continue
                    options.add(stringResource(entry.title) to { tool = entry })
                }
                for (client in clients) options.add(client.title to { onOpenWindow(client) })
                ActionsMenu(stringResource(Res.string.table_tools), Lucide.EllipsisVertical, options, { true },
                    { it.first }, Modifier.testTag("table-tools"), iconOnly = true) { it.second() }
                if (!compact) search(Modifier.width(200.dp))
            }
            if (compact) {
                Row(Modifier.fillMaxWidth().background(palette.raised).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { search(Modifier.weight(1f)) }
            }
            if (paging) ConnectionPages(page, matches, compact) {
                state.clearSelection()
                frozen = null
                problem = null
                page = it
            }
            if (lines.isNotEmpty()) FilterBar(lines, filterable, filterFields, ::named) { column -> rows.firstNotNullOfOrNull { it[column]?.takeIf(String::isNotEmpty) } }
            // a lambda, not a local function, which Compose would keep with the rows of the composition it was made in
            val openRow: (Item) -> Unit = { row ->
                val owner = pack?.owner
                val target = pack?.open?.let { open -> row[open.by]?.let(open.paths::get) }
                when {
                    owner != null -> row[owner.by]?.let { onOpenItem(owner.title, MenuPath.parse(owner.path), it, null, emptyMap(), emptyList(), emptyMap()) }
                    target != null && !row["name"].isNullOrBlank() -> onOpenItem(tab.title, MenuPath.parse(target), null, row["name"], emptyMap(), emptyList(), emptyMap())
                    else -> onOpenItem(tab.title, path, row.id, null, emptyMap(), emptyList(), rows.firstOrNull { it.id == row.id }?.values.orEmpty())
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                DataTable(
                    rows = shown,
                    parents = parents,
                    uniqueOrder = current?.ids?.takeIf { shown === current.items },
                    separators = LocalSettings.current.columnLines,
                    numbers = if (places != null) { row -> places.value[row.id]?.toString().orEmpty() } else null,
                    numberByIndex = shown === rows,
                    sortRevision = schema,
                    columns = tableColumns,
                    key = { it.id },
                    state = state,
                    onOpen = openRow,
                    flags = { flags(it, switch, letters) },
                    flagLegend = flagLegend,
                    tone = { tone(it, switch) },
                    caption = { row -> row["comment"]?.takeIf { it.isNotEmpty() && comments == CommentMode.Above }?.let { if (classic) ";;; $it" else it } },
                    notice = { row -> row[ABOUT]?.takeIf { it.isNotEmpty() }?.replace(JOINED_LINES, ", ") },
                    highlight = text,
                    follow = pack?.follow == true,
                    detail = detail,
                    category = groupValue,
                    uncategorized = stringResource(Res.string.table_category_empty),
                    onMove = if (movable) {
                        { ids, before ->
                            val resolved = resolveMove(rows, shown, ids, before, grouping)
                            // a row the router already holds there moves nowhere, and a sorted table shows the order of the router all the same
                            if (resolved == null) state.sort = emptyList()
                            resolved?.let { (moved, target) ->
                                act {
                                    session.move(path, moved, target)
                                    state.sort = emptyList()
                                }
                            }
                        }
                    } else {
                        null
                    },
                    // the comment column of the in-a-column mode is drawn but not in visible, so a drop onto it points one past the end
                    onMoveColumn = { column, at -> chosen = (visible - column).toMutableList().apply { add(at.coerceAtMost(size), column) } },
                    onKey = ::onKey,
                    onCell = { id, column -> pointed = column?.let { id to it } },
                    focus = table,
                    picker = { ColumnPicker(available, visible, ::named, onReset = if (chosen == null) null else ({ chosen = null })) { chosen = it } },
                    empty = stringResource(Res.string.list_empty).takeIf { arrived != null && reading == null && rows.isEmpty() },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    menu = { close ->
                        fun pick(action: () -> Unit) {
                            close()
                            action()
                        }
                        shown.singleOrNull { it.id in state.selected }?.let { row -> MenuLine(stringResource(Res.string.list_open), "Enter") { pick { openRow(row) } } }
                        for (client in clients) MenuLine(client.title, "") { pick { onOpenWindow(client) } }
                        val offered = if (state.selected.size == 1) (rowTools + linked.filter { it.argument != null || it.fill.any { fill -> fill.from == ".id" } }).distinctBy { it.title to it.path } else linked.filter { it.mergeRows }
                        for (link in offered) MenuLine(link.title, "") { pick { openLink(link) } }
                        if (offered.isNotEmpty()) MenuSeparator()
                        if (commandsOf(chosenRows()).isNotEmpty()) {
                            MenuLine(stringResource(Res.string.copy_command), "Ctrl+C") { pick(::copy) }
                            MenuLine(stringResource(Res.string.copy_script), "") { pick(::copyScript) }
                            MenuLine(stringResource(Res.string.copy_text), "Ctrl+Shift+C") { pick { copyRows(::rowsAsTabs) } }
                        } else {
                            MenuLine(stringResource(Res.string.list_copy), "Ctrl+C") { pick(::copy) }
                        }
                        pointed?.let { (id, column) ->
                            val content = tableColumns.firstOrNull { it.key == column }?.let { target -> shown.firstOrNull { it.id == id }?.let { target.shown(target.value(it)) } }
                            if (!content.isNullOrEmpty()) MenuLine(stringResource(Res.string.copy_cell), "") { pick { copier.copy(content) } }
                        }
                        MenuLine(stringResource(Res.string.copy_csv), "") { pick { copyRows(::rowsAsCsv) } }
                        MenuLine(stringResource(Res.string.copy_json), "") { pick { copyRows(::rowsAsJson) } }
                        pointed?.let { (_, column) -> ChartLines(tableProbes(path, pack, shown.filter { it.id in state.selected }, column, named(column), rows, live, monitored), close, separated = true) }
                        val pastes = canAdd && session.device.platform == Platform.RouterOs
                        if (pastes || canSwitch || canComment || canRemove && removable || actions.any(::available)) MenuSeparator()
                        if (pastes) MenuLine(stringResource(Res.string.list_paste), "Ctrl+V / Shift+Ins") { pick(::paste) }
                        if (canSwitch) {
                            val off = shown.filter { it.id in state.selected }.map { off(it, switch) }.toSet()
                            if (true in off) MenuLine(stringResource(Res.string.list_enable), "Ctrl+E") { pick { enable(true) } }
                            if (false in off) MenuLine(stringResource(Res.string.list_disable), "Ctrl+Shift+E") { pick { enable(false) } }
                        }
                        if (canComment) MenuLine(stringResource(Res.string.list_comment), "Ctrl+M") { pick(::comment) }
                        if (canRemove && removable) MenuLine(stringResource(Res.string.list_remove), "Del") { pick { remove(state.selected.toList()) } }
                        for (action in actions.filter(::available)) MenuLine(action.title, "") { pick { run(action) } }
                    },
                )
                if (side) {
                    Column(
                        Modifier.width(176.dp).fillMaxHeight().background(palette.raised)
                            .verticalScroll(rememberScrollState()).padding(6.dp).testTag("table-actions"),
                    ) {
                        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            UnstyledIcon(Lucide.Zap, null, Modifier.size(Theme.metrics.icon), tint = palette.muted)
                            Text(stringResource(Res.string.form_actions), style = Theme.type.strong)
                        }
                        for (action in actions) {
                            val icon = icons["command/${action.command}"]
                            ToolbarButton(action.title, icon?.vector, { run(action) }, enabled = available(action), tint = palette.tintOf(icon))
                        }
                    }
                }
            }
            val eva = evangelionActive()
            problem?.let {
                val alert = if (eva) Modifier.evaPanel(palette, palette.danger, hazard = true).padding(top = 7.dp, bottom = 3.dp)
                    else Modifier.background(palette.raised)
                Row(Modifier.fillMaxWidth().then(alert).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(deviceMessage(it), Modifier.weight(1f).testTag("problem"), style = Theme.type.small, color = palette.danger)
                    if (arrived == null || failed || it == LINK_LOST) ToolbarButton(stringResource(Res.string.list_retry), Lucide.RefreshCw, ::reload, Modifier.testTag("retry"))
                }
            }
            if (eva && reading != null && reading.total > 0) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(palette.badge)) {
                    Box(Modifier.fillMaxWidth((reading.read.toFloat() / reading.total).coerceIn(0f, 1f)).height(3.dp).background(palette.success))
                }
            }
            DisableSelection {
                Row(
                    Modifier.fillMaxWidth().background(if (eva) palette.workspace else palette.raised).padding(horizontal = 8.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val count = when {
                        reading?.total == 0 -> stringResource(Res.string.window_loading) + " " + rows.size
                        reading?.read == 0 -> pluralStringResource(Res.plurals.list_loading_all, reading.total, reading.total)
                        reading != null -> stringResource(Res.string.list_loading_rows, reading.read, reading.total)
                        !fresh && arrived != null && !partial -> stringResource(Res.string.list_cached, rows.size)
                        !fresh -> stringResource(if (problem == null) Res.string.window_loading else Res.string.list_not_loaded)
                        shown.size == rows.size -> pluralStringResource(Res.plurals.list_items, shown.size, shown.size)
                        else -> pluralStringResource(Res.plurals.list_items_of, rows.size, shown.size, rows.size)
                    }
                    if (modernNative && fresh && shown.size == rows.size) {
                        Text(rows.size.toString(), Modifier.background(palette.badge).padding(horizontal = 6.dp), style = Theme.type.small)
                    } else CountPill(count)
                    if (!session.capabilities.offline && modernNative) LiveSwitch(!paused) { paused = !it }
                    if (compact) {
                        val picking = state.selecting || state.selected.isNotEmpty()
                        val label = when {
                            state.selected.isNotEmpty() -> stringResource(Res.string.list_selected, state.selected.size)
                            picking -> stringResource(Res.string.list_cancel)
                            else -> stringResource(Res.string.list_select)
                        }
                        ToolbarButton(label, if (picking) Lucide.X else Lucide.CheckCheck, {
                            state.selecting = !picking
                            state.selected = emptySet()
                            state.anchor = null
                        }, Modifier.testTag("select-rows"), enabled = picking || shown.isNotEmpty(), active = picking)
                    } else if (state.selected.isNotEmpty()) {
                        Text(stringResource(Res.string.list_selected, state.selected.size), style = Theme.type.small, color = palette.muted)
                    }
                    if (!compact) {
                        for (property in pack?.totals.orEmpty()) {
                            val sum = remember(shown, property) { total(shown, property) } ?: continue
                            Text(stringResource(Res.string.command_total, named(property), formatted(pack, property, sum)), Modifier.testTag("total-$property"), style = Theme.type.small, color = palette.muted)
                        }
                    }
                    Text(
                        acting?.let { stringResource(Res.string.list_acting, it) }.orEmpty(), Modifier.weight(1f).testTag("list-acting"),
                        style = Theme.type.small, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (!session.capabilities.offline && !modernNative) LiveSwitch(!paused) { paused = !it }
                }
            }
        }
        tool?.let { active ->
            ToolPanel(active, { tool = null }) {
                when (active) {
                    TableTool.Timing -> TimingReport(timer, recall, rows.size, refresh, fresh)
                    TableTool.Categories -> CategoryPicker(fields, grouping, pack?.category, ordered, ::named) { field ->
                        categoryField = field?.takeUnless { it == pack?.category }
                        categories = field != null
                        tool = null
                    }
                    TableTool.Changes -> TableChanges(rows, schema, up && fresh && !paused, frozen) { frozen = it }
                    TableTool.Usage -> {
                        val row = remember(active) {
                            val id = selected.singleOrNull()
                            shown.singleOrNull { it.id == id }
                        }
                        val target = row?.get("name")?.takeIf { it.isNotBlank() }
                        if (target == null) {
                            Text(stringResource(Res.string.table_select_interface))
                            return@ToolPanel
                        }
                        Text(stringResource(Res.string.table_usage_hint, target), style = Theme.type.small)
                        val lookups = remember(target) { interfaceLookups(target) }
                        RelatedRows(session, recall, lookups) {
                            tool = null
                            onOpenWindow(it)
                        }
                    }
                    TableTool.Views -> {
                        fun secret(column: String) = schema.argument(column)?.sensitive() ?: sensitive(column)
                        val safe = conditions.none { secret(it.column) } && (choice == null || quick == null || !secret(quick)) &&
                            (text.isEmpty() || searched.none { secret(it.first) })
                        val view = if (safe) SavedView(
                            visible, state.widths.mapValues { it.value.value }, state.sort.map { SavedSort(it.column, it.ascending) },
                            detail, categories, ownComments, text, conditions.filter { it.value.isNotEmpty() }, quick, choice, categoryField,
                        ) else null
                        TableViews(tables, name, view, available.filterNot(::secret), quick) { savedView ->
                            chosen = savedView.columns.filter { it in available }.takeIf { it.isNotEmpty() }
                            state.sort = savedView.sort.filter { it.column in available }.map { SortKey(it.column, it.ascending) }
                            state.widths.clear()
                            for ((column, width) in savedView.widths) if (column in available) state.widths[column] = width.dp
                            detail = savedView.detail
                            categoryField = savedView.categoryField
                            categories = savedView.categories && (categoryField ?: pack?.category) in fields
                            ownComments = savedView.comments
                            query.setTextAndPlaceCursorAtEnd(savedView.query)
                            picked = savedView.choice
                            lines.clear()
                            for (condition in savedView.conditions) lines += FilterLine(condition.column).also {
                                it.operator = condition.operator
                                it.value.setTextAndPlaceCursorAtEnd(condition.value)
                            }
                            state.selected = emptySet()
                            state.anchor = null
                            tool = null
                        }
                    }
                }
            }
        }
        removing?.let { (ids, removal) ->
            var quiet by remember(ids) { mutableStateOf(false) }
            val store = LocalAppSettings.current
            Confirm(pluralStringResource(Res.plurals.list_remove_question, ids.size, ids.size), stringResource(Res.string.list_remove), onCancel = {
                removing = null
                table.requestFocus()
            }, content = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (sourcePath in interfacePaths && ids.size == 1) {
                        Button(stringResource(Res.string.table_usage), {
                            removing = null
                            state.selected = ids.toSet()
                            tool = TableTool.Usage
                        }, Modifier.testTag("usage-before-remove"))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(quiet, { quiet = it }, Modifier.testTag("ask-again"))
                        Text(stringResource(Res.string.list_do_not_ask), Modifier.padding(start = 6.dp).clickable { quiet = !quiet }.hand())
                    }
                }
            }) {
                removing = null
                table.requestFocus()
                if ((connections || removal != null) && (!canRemove || !removable || state.selected != ids.toSet() || removal != interfaceTarget)) return@Confirm
                if (quiet) scope.launch { store?.arrange { it.copy(confirmRemoval = false) } }
                drop(ids, removal)
            }
        }
        confirming?.let { (action, ids) ->
            // the rows the action goes to, with the packages an overview puts in
            val named = rows.filter { it.id in ids }.map { row -> listOfNotNull(visible.firstOrNull()?.let(row::get), row["packages"]).filter { it.isNotEmpty() }.joinToString(": ") }.filter { it.isNotEmpty() }
            val listed: (@Composable () -> Unit)? = when {
                connections && action.command in listOf("install", "install-tools") -> ({
                    val target = if (action.command == "install") "conntrack" else "conntrack-tools"
                    Text(stringResource(Res.string.connections_install, session.device.identity, target), Modifier.widthIn(max = 420.dp), style = Theme.type.body)
                })
                named.isEmpty() -> null
                else -> ({ Text(named.joinToString("\n"), Modifier.verticalScroll(rememberScrollState()), style = Theme.type.mono) })
            }
            Confirm(stringResource(Res.string.command_question, action.title), action.title, onCancel = {
                confirming = null
                table.requestFocus()
            }, content = listed) {
                confirming = null
                table.requestFocus()
                if (action.arrayIds) {
                    val selection = chosenRows()
                    if (!fresh || !canWrite || selection.size != ids.size || state.selected != ids.toSet() ||
                        !selection.all { row -> action.depends.matchesRow(row.id, row::get) }
                    ) return@Confirm
                }
                perform(action, ids)
            }
        }
        output?.let { (heading, reply) -> Output(heading, reply) { output = null } }
        pasting?.let { adds ->
            Confirm(pluralStringResource(Res.plurals.list_paste_question, adds.size, adds.size), stringResource(Res.string.list_paste), onCancel = {
                pasting = null
                table.requestFocus()
            }, content = {
                Box(Modifier.heightIn(max = 320.dp).widthIn(max = 640.dp).verticalScroll(rememberScrollState())) {
                    Selectable {
                        Text(adds.joinToString("\n") { command(session.device.platform, path, EditKind.Add, emptyList(), it) }, style = Theme.type.mono)
                    }
                }
            }) {
                pasting = null
                table.requestFocus()
                act { for (values in adds) session.add(path, values) }
            }
        }
        commenting?.let { comment ->
            Confirm(stringResource(Res.string.list_comment), stringResource(Res.string.form_ok), onCancel = {
                commenting = null
                table.requestFocus()
            }, typing = true, content = {
                TextField(comment, Modifier.width(320.dp).testTag("comment"))
            }) {
                val ids = state.selected.toList()
                val text = comment.text.toString()
                commenting = null
                table.requestFocus()
                act { for (id in ids) session.set(path, id, mapOf("comment" to text)) }
            }
        }
    }
}

// Servers of the NTP client and Adlist of DNS are not on RouterOS 6
@Composable
internal fun present(session: DeviceSession, links: List<PackLink>): List<PackLink> {
    if (links.isEmpty()) return links
    val missing by produceState(emptySet<String>(), session, links) {
        value = withContext(Dispatchers.Default) {
            links.filter { it.window == null }.map { it.path }.distinct().map { path ->
                async {
                    try {
                        path.takeUnless { session.has(MenuPath.parse(it)) }
                    } catch (e: DeviceException) {
                        null
                    }
                }
            }.awaitAll().filterNotNull().toSet()
        }
    }
    return if (missing.isEmpty()) links else links.filter { it.path !in missing }
}

private class RowCommand(val title: String, val icon: ThemeIcon?, val enabled: Boolean, val run: () -> Unit)

@Composable
internal fun RowActions(
    actions: List<PackAction>,
    links: List<PackLink>,
    available: (PackAction) -> Boolean,
    run: (PackAction) -> Unit,
    open: (PackLink) -> Unit,
    iconOnly: Boolean = false,
) {
    val icons = Theme.icons
    val entries = actions.map { RowCommand(it.title, icons["command/${it.command}"], available(it)) { run(it) } } +
        links.map { RowCommand(it.title, icons["link/${it.title}"], true) { open(it) } }
    ActionsMenu(stringResource(Res.string.form_actions), Lucide.Zap, entries, { it.enabled }, { it.title },
        Modifier.testTag("row-actions"), iconOnly = iconOnly, iconOf = { it.icon }) { it.run() }
}

@Composable
internal fun <T> ActionsMenu(
    title: String,
    icon: ImageVector?,
    items: List<T>,
    available: (T) -> Boolean,
    named: (T) -> String = { it.toString() },
    modifier: Modifier = Modifier,
    active: Boolean = false,
    iconOnly: Boolean = false,
    tint: Color? = null,
    lit: Color? = null,
    iconOf: (T) -> ThemeIcon? = { null },
    selected: (T) -> Boolean = { false },
    indentOf: (T) -> Int = { 0 },
    onRun: (T) -> Unit,
) {
    val palette = Theme.palette
    var open by remember { mutableStateOf(false) }
    UnstyledDropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        panel = {
            MenuPanel {
                for (item in items) {
                    val enabled = available(item)
                    DropdownItem(onClick = {
                        open = false
                        if (enabled) onRun(item)
                    }, selected = selected(item)) {
                        Row(Modifier.padding(start = 16.dp * indentOf(item)), verticalAlignment = Alignment.CenterVertically) {
                            val shown = iconOf(item)
                            val colour = if (enabled) palette.text else palette.faint
                            if (shown != null) UnstyledIcon(shown.vector, null, Modifier.padding(end = 8.dp).size(Theme.metrics.icon), tint = palette.tintOf(shown).takeIf { enabled } ?: colour)
                            Text(named(item), color = colour)
                        }
                    }
                }
            }
        },
        anchor = { ToolbarButton(title, icon, { open = true }, modifier, active = active, iconOnly = iconOnly, tint = tint, lit = lit) },
    )
}

@Composable
internal fun MenuLine(title: String, keys: String, onClick: () -> Unit) {
    val compact = LocalCompact.current
    DropdownItem(onClick) {
        Row(Modifier.widthIn(min = 220.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f))
            if (!compact && keys.isNotEmpty()) Text(keys, Modifier.padding(start = 16.dp), color = Theme.palette.muted, style = Theme.type.small)
        }
    }
}

@Composable
private fun ColumnPicker(available: List<String>, visible: List<String>, named: (String) -> String, onReset: (() -> Unit)?, onChange: (List<String>) -> Unit) {
    val palette = Theme.palette
    var open by remember { mutableStateOf(false) }
    UnstyledDropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        panel = {
            MenuPanel {
                // the shown columns come first, in the order of the table, and move with the arrows as their headers do when dragged
                for (column in visible + available.filter { it !in visible }) {
                    val at = visible.indexOf(column)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DropdownItem(onClick = { onChange(if (at >= 0) visible - column else visible + column) }, Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(14.dp)) { if (at >= 0) UnstyledIcon(Lucide.Check, null, Modifier.size(14.dp), tint = palette.accent) }
                                Text(named(column))
                            }
                        }
                        if (at >= 0) {
                            Shift(Lucide.ChevronUp, stringResource(Res.string.list_column_left), at > 0, "left-$column") { onChange(visible.moved(at, at - 1)) }
                            Shift(Lucide.ChevronDown, stringResource(Res.string.list_column_right), at < visible.lastIndex, "right-$column") { onChange(visible.moved(at, at + 1)) }
                            Spacer(Modifier.width(6.dp))
                        }
                    }
                }
                // a column moved once keeps the whole chosen set for good, so the order of the window comes back only from here
                if (onReset != null) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(1.dp).background(palette.line))
                    DropdownItem(onClick = {
                        onReset()
                        open = false
                    }, Modifier.testTag("columns-default")) {
                        Text(stringResource(Res.string.list_columns_default))
                    }
                }
            }
        },
        anchor = {
            IconButton(Lucide.Columns3, stringResource(Res.string.list_columns), { open = true }, Modifier.testTag("columns"))
        },
    )
}

@Composable
private fun Shift(icon: ImageVector, description: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val palette = Theme.palette
    UnstyledIcon(
        icon,
        description,
        Modifier.size(18.dp).clickable(enabled = enabled, onClick = onClick).then(if (enabled) Modifier.hand() else Modifier).testTag(tag),
        tint = if (enabled) palette.muted else palette.faint,
    )
}

private fun List<String>.moved(from: Int, to: Int): List<String> = toMutableList().apply { add(to, removeAt(from)) }

@Composable
internal fun Confirm(
    question: String,
    action: String,
    onCancel: () -> Unit,
    content: (@Composable () -> Unit)? = null,
    alternative: Pair<String, () -> Unit>? = null,
    typing: Boolean = false,
    information: Boolean = false,
    onConfirm: () -> Unit,
) {
    BlockWindowKeys()
    val palette = Theme.palette
    val focus = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    // a dialog that asks for a text gives the keyboard to its field, and Enter and Escape come up from the field to the panel
    LaunchedEffect(Unit) { (if (typing) field else focus).requestFocus() }
    val keys = Modifier.onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (event.key) {
            Key.Escape -> onCancel()
            Key.Enter, Key.NumPadEnter -> onConfirm()
            else -> return@onKeyEvent false
        }
        true
    }
    Box(Modifier.fillMaxSize().scrim(palette.workspace.copy(alpha = 0.5f)).then(keys).focusRequester(focus).focusable().testTag("confirm"), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = if (alternative == null) 360.dp else 520.dp).dialogPanel(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(question)
            if (content != null) Box(Modifier.weight(1f, fill = false).focusRequester(field)) { content() }
            FlowRow(
                Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (!information) Button(stringResource(Res.string.list_cancel), onCancel)
                alternative?.let { (text, onClick) -> Button(text, onClick) }
                Button(action, onConfirm, primary = true)
            }
        }
    }
}

@Composable
internal fun Note(text: String, error: Boolean = false) {
    Text(deviceMessage(text), Modifier.padding(12.dp).heightIn(min = Theme.metrics.row).testTag(if (error) "problem" else "note"), color = if (error) Theme.palette.danger else Theme.palette.muted)
}

private fun Item.isDynamic() = this["dynamic"] in ValueType.Flag.on

internal fun resolveMove(
    rows: List<Item>,
    shown: List<Item>,
    ids: List<String>,
    before: String?,
    grouping: String? = null,
): Pair<List<String>, String?>? {
    val byId = rows.associateBy { it.id }
    val moving = ids.filter { id -> byId[id]?.isDynamic() == false }
    if (moving.isEmpty()) return null
    val movingSet = moving.toSet()
    val rest = rows.filterNot { it.id in movingSet }
    fun after(item: Item): String? {
        val index = rest.indexOfFirst { it.id == item.id }
        return if (index < 0) null else rest.getOrNull(index + 1)?.id
    }
    val anchor = when {
        grouping != null -> {
            val groups = moving.map { byId.getValue(it)[grouping].orEmpty() }.distinct()
            if (groups.size != 1) return null
            val own = groups.single()
            val members = shown.filter { it[grouping].orEmpty() == own && it.id !in movingSet }
            val targetGroup = before?.let { byId[it]?.get(grouping).orEmpty() }
            when {
                targetGroup == own -> before
                targetGroup != null && naturalOrder.compare(targetGroup, own) < 0 -> members.firstOrNull()?.id ?: return null
                else -> after(members.lastOrNull() ?: return null)
            }
        }
        before != null -> before
        shown.size == rows.size -> null
        else -> after(shown.lastOrNull { it.id !in movingSet } ?: return null)
    }
    val destination = if (anchor == null) {
        null
    } else {
        val start = rest.indexOfFirst { it.id == anchor }
        if (start < 0) null else rest.drop(start).firstOrNull { !it.isDynamic() }?.id
    }
    val staticIds = rows.filter { !it.isDynamic() }.map { it.id }
    val staticRest = staticIds.filterNot { it in movingSet }
    val at = destination?.let(staticRest::indexOf)?.takeIf { it >= 0 } ?: staticRest.size
    if (staticRest.take(at) + moving + staticRest.drop(at) == staticIds) return null
    return moving to destination
}
