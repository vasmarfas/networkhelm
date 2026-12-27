package com.vasmarfas.networkhelm.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.ClipboardCopy
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Files
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.addCommands
import com.vasmarfas.networkhelm.journal.applyCommand
import com.vasmarfas.networkhelm.model.ABOUT
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.app.HiddenValue
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.lacks
import com.vasmarfas.networkhelm.model.sensitive
import com.vasmarfas.networkhelm.packs.CHANGELOG_FIELD
import com.vasmarfas.networkhelm.packs.GROUP_LINE
import com.vasmarfas.networkhelm.packs.MenuEntry
import com.vasmarfas.networkhelm.packs.NATIVE_PATHS
import com.vasmarfas.networkhelm.packs.PackAction
import com.vasmarfas.networkhelm.packs.PackCondition
import com.vasmarfas.networkhelm.packs.PackForm
import com.vasmarfas.networkhelm.packs.PackFormTab
import com.vasmarfas.networkhelm.packs.PackFill
import com.vasmarfas.networkhelm.packs.PackLink
import com.vasmarfas.networkhelm.packs.PackMonitor
import com.vasmarfas.networkhelm.packs.PackPath
import com.vasmarfas.networkhelm.packs.conditionHolds
import com.vasmarfas.networkhelm.packs.hides
import com.vasmarfas.networkhelm.packs.withDefaults
import com.vasmarfas.networkhelm.packs.withRadios
import com.vasmarfas.networkhelm.qr.QrCode
import com.vasmarfas.networkhelm.routeros.RouterOsVersion
import com.vasmarfas.networkhelm.routeros.highlight
import com.vasmarfas.networkhelm.routeros.schema.label
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.onTheSecond
import com.vasmarfas.networkhelm.session.rows
import com.vasmarfas.networkhelm.session.watchSettings
import com.vasmarfas.networkhelm.ui.chart.Chart
import com.vasmarfas.networkhelm.ui.chart.ChartButton
import com.vasmarfas.networkhelm.ui.chart.Legend
import com.vasmarfas.networkhelm.ui.chart.Probe
import com.vasmarfas.networkhelm.ui.chart.Ring
import com.vasmarfas.networkhelm.ui.chart.Series
import com.vasmarfas.networkhelm.ui.chart.bitRate
import com.vasmarfas.networkhelm.ui.chart.bits
import com.vasmarfas.networkhelm.ui.chart.display
import com.vasmarfas.networkhelm.ui.chart.formProbe
import com.vasmarfas.networkhelm.ui.chart.halves
import com.vasmarfas.networkhelm.ui.chart.limit
import com.vasmarfas.networkhelm.ui.form.FieldEditor
import com.vasmarfas.networkhelm.ui.form.FormState
import com.vasmarfas.networkhelm.ui.form.LocalScripts
import com.vasmarfas.networkhelm.ui.form.NegationToggle
import com.vasmarfas.networkhelm.ui.form.ScriptSupport
import com.vasmarfas.networkhelm.ui.form.formTitle
import com.vasmarfas.networkhelm.ui.form.hint
import com.vasmarfas.networkhelm.ui.form.misfits
import com.vasmarfas.networkhelm.ui.form.numericUnit
import com.vasmarfas.networkhelm.ui.form.withoutUnit
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.CompactWidth
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.LocalSubmit
import com.vasmarfas.networkhelm.ui.kit.LocalTouchScreen
import com.vasmarfas.networkhelm.ui.kit.QrImage
import com.vasmarfas.networkhelm.ui.kit.Selectable
import com.vasmarfas.networkhelm.ui.kit.SizedBox
import com.vasmarfas.networkhelm.ui.kit.TabStrip
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.kit.dense
import com.vasmarfas.networkhelm.ui.kit.fadedEdges
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.kit.sunken
import com.vasmarfas.networkhelm.ui.theme.Palette
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import com.vasmarfas.networkhelm.ui.theme.on
import com.vasmarfas.networkhelm.ui.theme.tintOf
import com.vasmarfas.networkhelm.ui.workspace.HorizontalScrollbar
import com.vasmarfas.networkhelm.ui.workspace.VerticalScrollbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToLong
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.withContext
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.command_question
import networkhelm.app.shared.generated.resources.copy_item_command
import networkhelm.app.shared.generated.resources.copy_list
import networkhelm.app.shared.generated.resources.copy_value
import networkhelm.app.shared.generated.resources.error_native_gone
import networkhelm.app.shared.generated.resources.form_actions
import networkhelm.app.shared.generated.resources.form_apply
import networkhelm.app.shared.generated.resources.fleet_plan
import networkhelm.app.shared.generated.resources.fleet_older
import networkhelm.app.shared.generated.resources.fleet_newer
import networkhelm.app.shared.generated.resources.form_close
import networkhelm.app.shared.generated.resources.form_command
import networkhelm.app.shared.generated.resources.form_command_question
import networkhelm.app.shared.generated.resources.form_configuration
import networkhelm.app.shared.generated.resources.form_confirm
import networkhelm.app.shared.generated.resources.form_copy
import networkhelm.app.shared.generated.resources.form_expected
import networkhelm.app.shared.generated.resources.form_invalid
import networkhelm.app.shared.generated.resources.form_mismatch
import networkhelm.app.shared.generated.resources.form_new
import networkhelm.app.shared.generated.resources.form_new_described
import networkhelm.app.shared.generated.resources.form_ok
import networkhelm.app.shared.generated.resources.form_on_router
import networkhelm.app.shared.generated.resources.form_only_with
import networkhelm.app.shared.generated.resources.form_reset
import networkhelm.app.shared.generated.resources.form_reset_question
import networkhelm.app.shared.generated.resources.form_set
import networkhelm.app.shared.generated.resources.form_unset
import networkhelm.app.shared.generated.resources.list_cancel
import networkhelm.app.shared.generated.resources.list_remove
import networkhelm.app.shared.generated.resources.list_remove_question
import networkhelm.app.shared.generated.resources.output_copy
import networkhelm.app.shared.generated.resources.table_client
import networkhelm.app.shared.generated.resources.window_loading

@Composable
fun ItemForm(
    session: DeviceSession,
    spec: ItemSpec,
    onTitle: (String) -> Unit,
    onClose: () -> Unit,
    onCopy: (Map<String, String>) -> Unit,
    onOpenWindow: (MenuEntry) -> Unit,
    onShown: () -> Unit = {},
    // the description the window around the form has read already, with its defaults
    described: MenuSchema? = null,
    onFit: (Dp) -> Unit = {},
) {
    val palette = Theme.palette
    val scope = rememberCoroutineScope()
    // a row opened from a list shows what the list read until the router answers the window; a window that comes back into sight goes on with its edits
    val form = remember(spec) {
        spec.edits ?: FormState(if (spec.listed.isEmpty()) emptyMap() else derived(spec.shown, spec.listed)).apply { spec.prefill.forEach { (name, value) -> edit(name, value) } }.also { spec.edits = it }
    }
    var schema by remember { mutableStateOf<MenuSchema?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val confirming = remember(spec) { mutableStateMapOf<String, String>() }
    var removing by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<PackAction?>(null) }
    var output by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showing by remember { mutableStateOf(false) }
    var review by remember(spec) { mutableStateOf(false) }
    val copier = rememberCopier()
    var have by remember { mutableIntStateOf(0) }
    var need by remember { mutableIntStateOf(0) }
    // the list of changes of the update window takes the height the window has beyond its fields
    var stretch by remember { mutableIntStateOf(0) }
    var stretches by remember { mutableStateOf(false) }
    var buttons by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    LaunchedEffect(have, need, buttons, onFit, stretches) {
        if (have == 0) return@LaunchedEffect
        // need was measured with the stretch the list has now. The window follows the fields alone and the list fills what is left:
        // each following the other made a window restored at login jump between two heights every frame
        val fields = if (stretches) need - stretch else need
        if (stretches) stretch = maxOf(0, have - fields)
        val more = maxOf(fields, buttons) - have
        if (!stretches || more > 0) onFit(with(density) { more.toDp() })
    }
    // what the dialog asks of the router stops with the link and starts again when the link is back
    val onScreen = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    val linked = remember(session) { session.link }.collectAsState(LinkState.Up).value == LinkState.Up && !LocalWebShown.current && onScreen
    LaunchedEffect(linked) { if (linked && problem == LINK_LOST) problem = null }
    LaunchedEffect(session, spec.path, linked) {
        if (!linked) return@LaunchedEffect
        try {
            val asked = described ?: withContext(Dispatchers.Default) { session.describe(spec.path) }.withDefaults(spec.shown?.defaults.orEmpty()).withRadios(spec.shown?.radios.orEmpty())
            if (spec.id == null && spec.name == null && spec.prefill.isEmpty()) asked.prefill.forEach { (field, value) -> if (!form.touched(field)) form.edit(field, value) }
            schema = asked
        } catch (e: DeviceException) {
            problem = e.message
        }
    }
    val kind = schema?.kind
    val id = spec.id
    val lookup = spec.name
    val resolving = lookup != null && id == null
    var missing by remember(spec, id, linked) { mutableStateOf(false) }
    val confirm = LocalSettings.current.confirmRemoval
    val canWrite = session.device.canWrite && session.device.lacks(spec.path).isEmpty()
    fun remove() {
        if (!canWrite) return
        val element = id ?: return
        scope.launch {
            try {
                session.remove(spec.path, listOf(element))
                onClose()
            } catch (e: DeviceException) {
                problem = e.message
            }
        }
    }
    fun reset() {
        if (!canWrite) return
        scope.launch {
            problem = try {
                session.run(spec.path, "reset", listOfNotNull(id?.takeIf { it.isNotEmpty() }?.let { "numbers" to it }).toMap()).collect()
                null
            } catch (e: DeviceException) {
                e.message
            }
        }
    }
    // RouterOS describes the fields of a menu in alphabetical order and prints them in its own
    val ordered = spec.form == null && session.device.platform == Platform.RouterOs
    val fresh = remember(spec) { spec.id == null && spec.name == null }
    var printed by remember(spec) { mutableStateOf(spec.listed.keys.toList().takeIf { it.isNotEmpty() }) }
    // kept over a watch that starts again: a row that went while the link was down closes the dialog as well
    var seen by remember(spec) { mutableStateOf(spec.listed.isNotEmpty()) }
    // the fields with their values and the size fitted to them come in one frame
    val ready = schema != null && (seen || fresh && kind != NodeKind.Settings) && have > 0 || problem != null || missing
    LaunchedEffect(ready) { if (ready) onShown() }
    LaunchedEffect(session, spec.path, id, kind == NodeKind.Settings, linked) {
        val updates = when {
            !linked -> return@LaunchedEffect
            kind == NodeKind.Settings -> session.watchSettings(spec.path).map { listOf(it) }
            id != null -> session.watch(spec.path, Filter.Equals(".id", id)).rows().drop(1)
            lookup != null -> session.watch(spec.path, Filter.Equals("name", lookup)).rows().drop(1)
            else -> return@LaunchedEffect
        }
        try {
            updates.onTheSecond().collect { rows ->
                val item = if (resolving) rows.firstOrNull { it["name"] == lookup && it.id.isNotBlank() } else rows.firstOrNull()
                if (printed == null) printed = item?.values?.keys?.toList().orEmpty()
                if (item != null) {
                    seen = true
                    if (spec.id == null) spec.id = item.id
                    form.update(derived(spec.shown, item.values))
                } else if (resolving) {
                    missing = true
                } else if (seen) {
                    onClose()
                }
            }
        } catch (e: DeviceException) {
            printed = printed ?: emptyList()
            problem = e.message
        }
    }

    // a field of this kind goes to the router when it changes, and stays as typed until the router says the same
    val autoset = spec.shown?.autoset.orEmpty()
    val editWhen = spec.form?.editWhen.orEmpty()
    fun mayEdit(field: String) = editWhen[field]?.hold(form, schema, spec.id) != false
    fun conditions(owner: FormState, fields: MenuSchema?) = spec.form?.gates { fields?.argument(it) != null || owner.value(it) != null }.orEmpty()
    fun itemChanges(source: Related? = null): Map<String, String?> {
        val owner = source?.form ?: form
        val changes = owner.changes()
        if (changes.isEmpty()) return changes
        val fields = if (source == null) schema else source.schema
        val gates = conditions(owner, fields)
        return changes.filterKeys { field ->
            (source != null || mayEdit(field)) && fields?.argument(field)?.applies(owner, fields) != false && !gates.hides(field, owner::value)
        }
    }
    LaunchedEffect(form, autoset, resolving, canWrite) {
        if (!canWrite || autoset.isEmpty() || resolving) return@LaunchedEffect
        snapshotFlow { itemChanges().filterKeys { it in autoset } }.filter { it.isNotEmpty() }.collect { changes ->
            problem = try {
                session.set(spec.path, if (schema?.kind == NodeKind.Settings) null else spec.id, changes)
                null
            } catch (e: DeviceException) {
                val now = form.changes()
                form.discard(changes.filter { (name, sent) -> now[name] == sent }.keys)
                e.message
            }
        }
    }
    LaunchedEffect(form.router) { form.settle(autoset) }

    val related = remember(spec) { spec.form?.tabs.orEmpty().mapNotNull { it.path }.distinct().associateWith { Related(MenuPath.parse(it)) } }
    val name = form.value("name")
    for (source in related.values) {
        LaunchedEffect(source, name, linked) {
            if (name == null || !linked) return@LaunchedEffect
            try {
                source.schema = session.describe(source.path)
                session.watch(source.path, Filter.Equals("name", name)).rows().collect { rows ->
                    rows.firstOrNull()?.let {
                        source.id = it.id
                        source.form.update(it.values)
                    }
                }
            } catch (e: DeviceException) {
                problem = e.message
            }
        }
    }
    // listen says nothing when counters move, so the read-only fields are printed again every second
    val formTabs = spec.form?.tabs.orEmpty()
    // the status of an element stands at the bottom of its window, as in WinBox, and not again among its fields
    // a described window takes the line of its status bar, link ok of an interface
    val statusField = if (spec.described && STATUS_BAR in spec.shown?.readonly.orEmpty()) STATUS_BAR else "status"
    val bottom = statusField in spec.shown?.readonly.orEmpty() && formTabs.none { statusField in it.fields }
    val counted = formTabs.filter { it.path == null && it.monitor == null }.flatMap { it.fields }.filter { it in spec.shown?.readonly.orEmpty() }
    LaunchedEffect(session, spec.path, id, counted, linked) {
        val element = id ?: return@LaunchedEffect
        if (counted.isEmpty() || !linked) return@LaunchedEffect
        try {
            session.counters(spec.path, counted, element.takeIf { it.isNotEmpty() }?.let { Filter.Equals(".id", it) }).onTheSecond()
                .collect { round -> round[element]?.let { form.update(form.router + it) } }
        } catch (e: DeviceException) {
            problem = e.message
        }
    }
    // the rates a described window works out of its counters: the change of each a second between two reads, as Rate of a rule
    val rated = spec.shown?.rates.orEmpty()
    val rates = remember(spec.path) { mutableStateMapOf<String, Double>() }
    val readAt = remember(spec.path) { HashMap<String, Pair<Double, TimeMark>>() }
    LaunchedEffect(rated, form.router) {
        for ((name, rate) in rated) {
            val now = form.router[rate.of]?.toDoubleOrNull() ?: continue
            val before = readAt.put(name, now to TimeSource.Monotonic.markNow()) ?: continue
            val seconds = before.second.elapsedNow().inWholeMilliseconds / 1000.0
            if (seconds > 0) rates[name] = maxOf(0.0, now - before.first) / seconds * if (rate.bits) 8 else 1
        }
    }
    val watched = formTabs.firstOrNull { it.monitor != null && "status" in it.fields }
    val monitored = watched?.monitor?.takeIf { id != null || it.argument == null }?.let { monitor ->
        reported(session, monitor, form.router["name"] ?: name ?: id, linked) { problem = it }
    }.orEmpty()
    for ((path, source) in related) {
        val fields = formTabs.filter { it.path == path }.flatMap { it.properties }.filter { source.schema?.argument(it)?.readOnly != false }
        LaunchedEffect(source, source.id, fields, linked) {
            val element = source.id ?: return@LaunchedEffect
            if (fields.isEmpty() || !linked) return@LaunchedEffect
            try {
                session.counters(source.path, fields, Filter.Equals(".id", element)).onTheSecond()
                    .collect { round -> round[element]?.let { source.form.update(source.form.router + it) } }
            } catch (e: DeviceException) {
                problem = e.message
            }
        }
    }

    val template = spec.form?.title?.let { title -> spec.shown?.element?.let { title.replaceBefore(" <", it, it) } ?: title }
    val title = when {
        kind == NodeKind.Settings -> spec.title
        id == null && lookup == null && spec.described && template != null -> stringResource(Res.string.form_new_described, template.substringBefore(" > "))
        id == null && lookup == null -> stringResource(Res.string.form_new, template?.substringBefore(" <") ?: singular(spec.title))
        template != null -> formTitle(template, form::value)
        else -> "${singular(spec.title)} <${TitleKeys.firstNotNullOfOrNull { key -> form.value(key)?.ifEmpty { null } } ?: id ?: lookup}>"
    }
    LaunchedEffect(title) { onTitle(title) }

    val order = if (fresh && kind != NodeKind.Settings) (spec.prefill.keys + spec.order).toList() else printed
    val limits = rememberWifiLimits(session, spec.path, form.router["name"], form.router["master-interface"])
    val current = schema?.let { described -> remember(described, limits) { described.sealed(limits) } }
    if (current == null || ordered && order == null || resolving) {
        val error = problem?.let { deviceMessage(it) } ?: if (missing) stringResource(Res.string.error_native_gone) else null
        Text(error ?: stringResource(Res.string.window_loading), Modifier.padding(12.dp).testTag(if (error != null) "problem" else "note"), color = if (error != null) palette.danger else palette.muted)
        return
    }

    fun changed() = itemChanges().isNotEmpty() || related.values.any { it.id != null && itemChanges(it).isNotEmpty() }

    val creating = id == null && lookup == null && kind != NodeKind.Settings
    val pairNames = spec.shown?.pairs.orEmpty().keys
    val mainGates = conditions(form, current)
    fun active(argument: Argument) = argument.applies(form, current) && !mainGates.hides(argument.name, form::value)

    // only what the user typed stops the dialog: a value the router sent stays as it is
    fun misfit() = current.arguments.any { argument ->
        argument.name !in pairNames && form.touched(argument.name) && mayEdit(argument.name) && active(argument) && form.value(argument.name)?.let(argument::misfits) == true
    }

    val mismatch = stringResource(Res.string.form_mismatch)
    fun unconfirmed() = spec.form?.confirm.orEmpty().any { name -> name in itemChanges() && confirming[name].orEmpty() != form.value(name).orEmpty() }

    fun defaults() = current.arguments.filter { argument ->
        !argument.default.isNullOrEmpty() && argument.type != ValueType.Flag && argument.name !in spec.shown?.defaults.orEmpty() &&
            form.value(argument.name) == null && mayEdit(argument.name) && active(argument)
    }.associate { it.name to it.default.orEmpty() }

    val platform = session.device.platform
    // the form shows a new row as Enabled, while RouterOS makes a PPPoE client, a DHCP relay and others switched off unless it is told
    fun added(changes: Map<String, String?>): Map<String, String> {
        val off = current.argument("disabled")?.takeIf { platform == Platform.RouterOs && !it.readOnly && form.value(it.name) == null }
        return defaults() + changes.mapNotNull { (name, value) -> value?.let { name to it } } + listOfNotNull(off?.let { it.name to it.word(false) })
    }
    fun line(path: MenuPath, kind: EditKind, ids: List<String>, values: Map<String, String?>) =
        applyCommand(platform, path, kind, ids, values, hostCommand = session::hostCommand)
    fun commands(): String = buildList {
        val changes = itemChanges()
        val target = spec.id
        when {
            changes.isEmpty() -> Unit
            current.kind == NodeKind.Settings -> line(spec.path, EditKind.Set, emptyList(), changes)?.let(::add)
            target != null -> line(spec.path, EditKind.Set, listOf(target), changes)?.let(::add)
            creating -> line(spec.path, EditKind.Add, emptyList(), added(changes))?.let(::add)
        }
        for (source in related.values) {
            val other = itemChanges(source)
            val id = source.id ?: continue
            if (other.isNotEmpty()) line(source.path, EditKind.Set, listOf(id), other)?.let(::add)
        }
    }.joinToString("\n")

    fun copyValues() = current.arguments.filter { !it.readOnly && active(it) }.printedFirst(order.orEmpty()) { it.name }
        .mapNotNull { argument -> form.value(argument.name)?.let { argument.name to it } }.toMap()

    fun itemCommand() = addCommands(platform, spec.path, current, listOf(Item(spec.id.orEmpty(), copyValues())), session::hostCommand)

    suspend fun apply(): Boolean {
        // a second press that came before the first one took the buttons away
        if (!canWrite || busy) return false
        if (!changed() && !(creating && spec.id == null)) return true
        if (unconfirmed()) {
            problem = mismatch
            return false
        }
        busy = true
        return try {
            val changes = itemChanges()
            val target = spec.id
            val pending = related.values.mapNotNull { source ->
                val key = source.id ?: return@mapNotNull null
                val fields = itemChanges(source)
                if (fields.isEmpty()) null else Triple(source, key, fields)
            }
            when {
                changes.isEmpty() && !(creating && target == null) -> Unit
                current.kind == NodeKind.Settings -> session.set(spec.path, null, changes)
                target != null -> session.set(spec.path, target, changes)
                creating -> {
                    val made = session.add(spec.path, added(changes))
                    spec.id = made
                    spec.shown?.actions?.firstOrNull { it.added }?.let { action -> action.output?.let { output = action.title to session.output(spec.path, action, listOf(made), it) } }
                }
                else -> return false
            }
            form.applied(changes)
            for ((source, key, other) in pending) {
                if (source.id != key) return false
                session.set(source.path, key, other)
                source.form.applied(other)
            }
            problem = null
            !changed()
        } catch (e: DeviceException) {
            problem = e.message
            false
        } finally {
            busy = false
        }
    }

    fun permitted(action: PackAction) = canWrite && session.device.lacks(action.menu(spec.path).child(action.command)).isEmpty()
    fun enabled(action: PackAction) = !busy && (!action.selection || id != null) && permitted(action)

    fun run(action: PackAction) {
        if (!enabled(action) || !action.depends.hold(form, current, id)) return
        busy = true
        scope.launch {
            problem = try {
                val property = action.output
                if (property != null) output = action.title to session.output(spec.path, action, listOfNotNull(id), property)
                else for (arguments in action.runs(listOfNotNull(id))) session.run(action.menu(spec.path), action.command, arguments).collect()
                null
            } catch (e: DeviceException) {
                e.message
            } finally {
                busy = false
            }
        }
    }

    fun act(action: PackAction) {
        if (action.confirm) asking = action else run(action)
    }

    val possible = tabsOf(spec, current, form, order.takeIf { ordered }.orEmpty(), session.device.version).filter { !it.readonly || current.kind == NodeKind.Settings || id != null || lookup != null }
    val visible = possible.indices.filter { index ->
        val tab = possible[index]
        tab.monitor != null || tab.path != null || tab.chart || tab.graph != null || tab.graphs.isNotEmpty() || tab.notes.isNotEmpty() ||
            tab.fields.any { current.argument(it)?.applies(form, current) ?: (it in form.router) }
    }.ifEmpty { possible.indices.toList() }
    val tabs = visible.map(possible::get)
    val active = visible.indexOf(spec.selectedTab).coerceAtLeast(0)
    val pinned = visible.indices.filterTo(mutableSetOf()) { visible[it] in spec.pinnedTabs }
    val stacked = tabs.isNotEmpty() && tabs.all { it.inline }
    val shown = tabs.indices.filter { stacked || it == active || it in pinned }
    val inList = current.kind == NodeKind.List && id != null
    val writes = if (current.kind == NodeKind.Settings || id != null || lookup != null) "set" else "add"
    val locked = form.router["dynamic"] == "true" || !canWrite || writes !in current.commands
    // a window of the object model has no console command to show
    val native = spec.shown?.native != null
    // a window whose editable fields all go to the router at once has nothing left for OK, Apply and Cancel
    val saves = !locked && (autoset.isEmpty() || tabs.any { tab -> tab.fields.any { name -> name !in autoset && current.argument(name)?.readOnly == false } })

    val scripts = remember(session) {
        ScriptSupport(if (session.device.platform == Platform.RouterOs && session.capabilities.menuContents) { text -> highlight(session, text) } else null)
    }
    val labelColumn = remember(spec) { LabelColumn() }
    val accept by rememberUpdatedState<() -> Unit> { if (!busy && !misfit()) scope.launch { if (apply() && output == null) onClose() } }
    val submit = remember(spec) { { accept() } }
    val firstFocus = remember(spec) { FirstFocus() }
    CompositionLocalProvider(LocalScripts provides scripts, LocalLabelColumn provides labelColumn, LocalSubmit provides submit) {
        FormBox {
            Column(Modifier.fillMaxSize().background(if (Theme.classic) palette.raised else palette.surface)) {
                if (tabs.size > 1 && !stacked) {
                    TabStrip(
                        tabs.map { it.title }, active, {
                            spec.selectedTab = visible[it]
                            spec.pinnedTabs = emptySet()
                        },
                        Modifier.fillMaxWidth().background(palette.raised), pinned, onAdd = {
                            val index = visible[it]
                            val kept = spec.pinnedTabs
                            spec.pinnedTabs = if (index in kept) kept - index else kept + index
                        }, under = palette.surface,
                    )
                }
                val compact = LocalCompact.current
                val classic = Theme.classic && !compact
                val split: @Composable (Modifier, @Composable (Modifier) -> Unit) -> Unit = { modifier, content ->
                    if (compact) {
                        Column(modifier) { content(Modifier.weight(1f)) }
                    } else {
                        Row(modifier) { content(Modifier.weight(1f).fillMaxHeight()) }
                    }
                }
                split(Modifier.weight(1f).fillMaxWidth()) { fields ->
                    // WinBox keeps the actions of a described window in its panel whatever the tab, Torch and Blink of an interface beside its General tab too
                    val actions = spec.shown?.actions.orEmpty().filter {
                        (spec.described || permitted(it)) && it.offered(current.commands) && (!it.selection || id != null || spec.described) &&
                            it.depends.hold(form, current, id) && (spec.described || it.tabs.isEmpty() || shown.any { index -> tabs[index].title in it.tabs })
                    }
                    val links = present(session, spec.shown?.links.orEmpty()).filter { link ->
                        (id != null || link.fill.none { it.from == ".id" }) && (!link.mergeRows || canWrite && id != null) && link.depends.hold(form, current, id)
                    }
                    val container = spec.path.toString() == "container"
                    fun open(link: PackLink) {
                        val element = form.value("name") ?: id
                        // a field the link fills takes the value of the field of this row its description names by title, and the row itself where the title
                        // is that of its window, as the interface Torch starts on
                        fun valueOf(fill: PackFill): String? = when {
                            fill.from == null -> element
                            fill.from == ".id" -> id
                            container && fill.from == "Name" -> form.router["name"]
                            else -> spec.labels.entries.singleOrNull { it.value.equals(fill.from, ignoreCase = true) }?.key?.let(form::value)
                                ?: element.takeIf { fill.from.equals(spec.form?.title?.substringBefore(" > "), ignoreCase = true) }
                        }?.takeIf { it.isNotEmpty() }?.let { fill.format?.replace("{}", it) ?: it }
                        val fill = link.fill.mapNotNull { fill -> valueOf(fill)?.let { fill.to to it } }.toMap()
                        val name = form.router["identity"] ?: form.router["name"]
                        val names = if (id != null && (link.mergeRows || fill["id"] == id) && !name.isNullOrBlank()) mapOf(id to name) else emptyMap()
                        onOpenWindow(link.entry(element, fill, names))
                    }
                    fun besideOf(field: String, editable: Boolean = true): (@Composable () -> Unit)? {
                        val own = actions.filter { it.beside == field }
                        val opens = links.filter { it.beside == field }
                        val listed = (current.argument(field)?.type as? ValueType.Many)?.separator
                        val channels = channelPicker(session, spec.path, field, current.arguments.mapTo(HashSet()) { it.name }, form, form.router["name"] ?: id, listed).takeIf { editable && !locked }
                        if (own.isEmpty() && opens.isEmpty()) return channels
                        return {
                            channels?.invoke()
                            PlacedButtons(own, opens, ::enabled, ::act, ::open)
                        }
                    }
                    @Composable
                    fun below(field: String) {
                        val own = actions.filter { it.below == field }
                        val opens = links.filter { it.below == field }
                        val rows = (own.map { it.row } + opens.map { it.row }).distinct().sorted()
                        rows.forEachIndexed { at, row ->
                            if (at > 0 && row - rows[at - 1] > 1) ButtonsLine()
                            PlacedButtons(own.filter { it.row == row }, opens.filter { it.row == row }, ::enabled, ::act, ::open, Modifier.padding(start = fieldStart(), end = 12.dp))
                        }
                    }
                    // the scroll hands its own height down as the least, and the fields would never seem to want less
                    val scrolled = rememberScrollState()
                    Box(fields.onSizeChanged { have = it.height }) {
                        Column(Modifier.fillMaxWidth().verticalScroll(scrolled).wrapContentHeight(Alignment.Top).onSizeChanged { need = it.height }.padding(vertical = if (dense) 4.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(if (dense) 2.dp else 4.dp)) {
                            var above = false
                            var line = false
                            var paired = false
                            if (0 in shown) {
                                current.argument("disabled")?.let { disabled ->
                                    val enabled = form.value("disabled") !in ValueType.Flag.on
                                    val toggle = { on: Boolean -> form.edit("disabled", disabled.word(!on)) }
                                    val editable = !locked && !disabled.readOnly
                                    if (classic) {
                                        FieldLine("", form.touched("disabled"), false) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Checkbox(enabled, toggle, enabled = editable)
                                                Text("Enabled", Modifier.padding(start = 6.dp).clickable(enabled = editable) { toggle(!enabled) }, style = Theme.type.body)
                                            }
                                        }
                                    } else {
                                        FieldLine("Enabled", form.touched("disabled"), false) { Checkbox(enabled, toggle, enabled = editable) }
                                    }
                                }
                                current.argument("comment")?.let { if (locked || it.readOnly) ReadOnlyRow(it.name, spec.labels, form.value(it.name)) else FieldRow(it, spec.labels, form) }
                                above = current.argument("disabled") != null || current.argument("comment") != null
                                line = above
                            }
                            for (index in shown) {
                                val tab = tabs[index]
                                if (stacked) {
                                    SectionHeading(tab.title)
                                    above = false
                                    line = false
                                } else if (shown.size > 1) {
                                    Text(tab.title, Modifier.padding(start = 12.dp, top = 6.dp), style = Theme.type.strong, color = palette.muted)
                                    above = false
                                }
                                val source = tab.path?.let(related::get)
                                val owner = source?.form ?: form
                                val reported = if (tab.monitor === watched?.monitor) monitored else tab.monitor?.let { monitor -> reported(session, monitor, name ?: id, linked) { problem = it } }.orEmpty()
                                if (tab.chart) Rates(listOf(reported["tx-bits-per-second"], reported["rx-bits-per-second"]), listOf("Tx", "Rx"))
                                tab.graph?.let { graph ->
                                    val halves = spec.shown?.pairs?.get(graph).orEmpty().map { spec.labels[it] ?: label(it) }
                                    Rates(owner.value(graph)?.split('/').orEmpty(), halves)
                                }
                                val prefix = tab.title.lowercase() + "."
                                // an old name of a field reads as the new one: address of an IP service before 7.24 is Available From
                                val renamed = spec.form?.renamed.orEmpty().mapValues { (_, new) -> spec.labels[new] ?: label(new) }
                                val described = if (source != null) source.schema else current
                                // the id of a section of UCI would read Name beside the name option, as in the table
                                val section = (".name" to "Section").takeIf { described?.argument("name") != null }
                                val labels = tab.fields.filter { it.startsWith(prefix) }.associateWith { label(it.removePrefix(prefix)) } + renamed + listOfNotNull(section) + spec.labels
                                // a rate of bits the WinBox port gives keeps its unit, 0 bps of FP Tx Rate as Tx Rate
                                fun live(field: String) = (reported[field] ?: owner.value(field))?.let { value ->
                                    if (field in spec.shown?.bits.orEmpty()) halves(value) { it.toDoubleOrNull()?.let(::bitRate) } else display(field, value)
                                }
                                fun probe(field: String, value: String?, title: String = labels[field] ?: label(field), half: Int? = null, bits: Boolean = false) =
                                    listOfNotNull(formProbe(tab.path ?: spec.path.toString(), field, title, value, if (source == null) id else source.id, name, spec.shown, tab.monitor, half, bits))
                                val gates = if (source == null) mainGates else conditions(owner, described)
                                // a described window shows a pair of rates or counters in one line, Tx/Rx Rate of an interface, as WinBox does
                                val lines = when {
                                    tab.monitor != null -> txRx(tab.fields)
                                    spec.described && tab.notes.isEmpty() -> txRx(tab.fields) { described?.argument(it)?.readOnly != false }
                                    else -> tab.fields.map { it to null }
                                }
                                for ((field, rx) in lines) {
                                    if (field == GROUP_LINE) {
                                        line = true
                                        continue
                                    }
                                    for (note in tab.notes[field].orEmpty()) {
                                        if (above && line) GroupLine()
                                        above = true
                                        line = false
                                        Text(note, Modifier.padding(horizontal = 12.dp, vertical = 2.dp).testTag("item-note"), style = Theme.type.small, color = palette.muted)
                                    }
                                    if (field == statusField && bottom && source == null) continue
                                    if (tab.monitor?.command == LTE_MONITOR && field != "status" && reported[field].isNullOrEmpty() && owner.value(field).isNullOrEmpty()) continue
                                    if (field == CHANGELOG_FIELD && source == null) {
                                        if (above && line) GroupLine()
                                        above = true
                                        line = false
                                        SideEffect { stretches = true }
                                        ChangelogBox(owner.value(field), owner.value("latest-version"), fetchable = !native, extra = with(density) { stretch.toDp() })
                                        continue
                                    }
                                    rated[field]?.let { rate ->
                                        if (above && line) GroupLine()
                                        above = true
                                        line = false
                                        ReadOnlyRow(field, labels, rates[field]?.let { if (rate.bits) bits(it) else stepRate(it, rate.postfix) }, chart = probe(rate.of, owner.value(rate.of), labels[field] ?: label(field), bits = rate.bits))
                                        continue
                                    }
                                    val argument = described?.argument(field)
                                    if (argument?.applies(owner, described) == false) continue
                                    if (gates.hides(field, owner::value)) continue
                                    val limit = spec.shown?.gauges?.get(field)
                                    val editable = argument != null && !argument.readOnly && !(argument.fixed && id != null) && !tab.readonly && !locked && (source != null || mayEdit(field))
                                    if (limit == null && rx == null && tab.monitor == null && !editable && owner.value(field) == null) continue
                                    if (above && line) GroupLine()
                                    above = true
                                    line = false
                                    val halves = spec.shown?.pairs?.get(field)?.takeIf { pair ->
                                        limit == null && rx == null && tab.monitor == null && (editable || owner.value(field)?.split('/')?.size == pair.size)
                                    }
                                    if (halves != null && !paired) PairHeader(halves, labels)
                                    paired = halves != null
                                    when {
                                        limit != null -> GaugeRow(field, labels, owner.value(field), owner.value(limit), (current.argument(limit)?.type as? ValueType.Integer)?.unit)
                                        rx != null -> {
                                            val tx = labels[field] ?: label(field)
                                            val values = listOf(live(field), live(rx))
                                            val both = probe(field, reported[field] ?: owner.value(field)) + probe(rx, reported[rx] ?: owner.value(rx))
                                            ReadOnlyRow(field, labels, values.takeIf { it.any { value -> value != null } }?.joinToString(" / ") { it.orEmpty() }, title = tx.replaceFirst(Regex("\\bTx\\b"), "Tx/Rx"), chart = both)
                                        }
                                        tab.monitor != null -> ReadOnlyRow(field, labels, live(field), chart = probe(field, reported[field]))
                                        editable -> {
                                            val limit = field in spec.shown?.limits.orEmpty()
                                            val waits = waitsFor(gates, field, owner::value, labels)
                                            val open = fresh && field in spec.shown?.columns.orEmpty() && !spec.described
                                            val fold = spec.shown?.native?.fields?.any { it.name == field && it.kind == "group" } == true
                                            if (halves != null) PairRow(argument, halves, labels, owner, limit) else FieldRow(argument, labels, owner, limit, waits, open, firstFocus.takeIf { !compact && source == null && !locked }, besideOf(field), fold)
                                            if (source == null && field in spec.form?.confirm.orEmpty() && field in form.changes()) {
                                                val typed = confirming[field]
                                                ConfirmRow(argument, labels[field] ?: argument.label ?: label(field), typed.orEmpty(), typed != null && typed != form.value(field).orEmpty(), mismatch) {
                                                    confirming[field] = it
                                                }
                                            }
                                        }
                                        owner.value(field) != null -> if (halves != null) {
                                            val values = owner.value(field).orEmpty().split('/')
                                            ReadOnlyPairRow(field, halves, labels, halves.mapIndexed { index, half -> formatted(spec.shown, half, values[index]) }) { index ->
                                                probe(field, owner.value(field), labels[halves[index]] ?: label(halves[index]), index)
                                            }
                                        } else {
                                            ReadOnlyRow(field, labels, owner.value(field)?.let { formatted(spec.shown, field, it) }, argument?.type, extra = besideOf(field, editable = false), chart = probe(field, owner.value(field)))
                                        }
                                    }
                                    below(field)
                                }
                                for (note in tab.notes[""].orEmpty()) {
                                    Text(note, Modifier.padding(horizontal = 12.dp, vertical = 2.dp).testTag("item-note"), style = Theme.type.small, color = palette.muted)
                                }
                                for (graph in tab.graphs) {
                                    val names = graph.curves.map { labels[it] ?: spec.labels[it] ?: label(it) }
                                    Rates(graph.curves.map { curve -> rates[curve]?.toString() ?: owner.value(curve) }, names, graph.title, if (graph.bits) ::bits else { value -> stepRate(value, null) })
                                }
                            }
                        }
                        VerticalScrollbar(scrolled, Modifier.align(Alignment.CenterEnd))
                    }
                    val panelActions = actions.filter { it.beside == null && it.below == null }
                    val menu = if (id == null) emptyList() else present(session, spec.shown?.menu.orEmpty()).filter { link ->
                        !link.global && (link.window == null || container && session.ssh != null) &&
                            (container || spec.described || link.fill.any { it.from == ".id" })
                    }
                    val rowMenu = compact && menu.isNotEmpty()
                    val panelLinks = (links.filter { it.beside == null && it.below == null } + menu).distinctBy { it.title }
                    // WinBox offers Copy on a new row of a described window too, a second new row with the values typed so far
                    val copyable = (inList || spec.described && current.kind == NodeKind.List) && "add" in current.commands
                    val canCopy = canWrite && copyable
                    val copyCommand = if (copyable && !native) itemCommand() else ""
                    val canRemove = !locked && inList && "remove" in current.commands && form.value("default") != "true"
                    val canReset = !locked && autoset.isEmpty() && "reset" in current.commands && (current.kind == NodeKind.Settings || id != null && form.value("default") == "true")
                    val clientTitle = stringResource(Res.string.table_client)
                    val clients = remember(spec, id, form.router, clientTitle) {
                        if (id == null) emptyList() else clientEntries(clientTitle, relatedPath(spec.path.toString()), spec.listed + form.router)
                    }
                    val typing = compact && WindowInsets.ime.getBottom(LocalDensity.current) > 0
                    if (!typing && (clients.isNotEmpty() || canCopy || copyCommand.isNotEmpty() || canRemove || canReset || panelActions.isNotEmpty() || panelLinks.isNotEmpty() || classic)) Buttons(compact, { buttons = it }) {
                        val wide = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                        val plain = classic && !compact
                        @Composable
                        fun command(title: String, icon: ImageVector?, tint: Color? = null, tag: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
                            val marked = tag?.let { Modifier.testTag(it) } ?: Modifier
                            if (plain) Button(title, onClick, wide.then(marked), enabled = enabled) else ToolbarButton(title, icon, onClick, marked, enabled = enabled, tint = tint)
                        }
                        if (classic) {
                            if (saves) Button(stringResource(Res.string.form_ok), { scope.launch { if (apply() && output == null) onClose() } }, wide, enabled = !busy && !unconfirmed() && !misfit(), primary = true)
                            Button(stringResource(if (saves) Res.string.list_cancel else Res.string.form_close), onClose, wide)
                            if (saves) {
                                if (changed()) Button(stringResource(Res.string.fleet_plan), { review = true }, wide.testTag("form-review"), enabled = !busy)
                                Button(stringResource(Res.string.form_apply), { scope.launch { apply() } }, wide, enabled = !busy && (changed() || creating) && !unconfirmed() && !misfit())
                                if (!native && platform != Platform.Snmp && platform != Platform.SwOs && platform != Platform.Upnp) Button(stringResource(Res.string.form_command), { showing = true }, wide, enabled = !busy && commands().isNotEmpty())
                            }
                        }
                        if (rowMenu) RowActions(panelActions, panelLinks, ::enabled, ::act, ::open)
                        for (client in clients) {
                            command(client.title, Lucide.Monitor, tag = "open-client") { onOpenWindow(client) }
                        }
                        if (canCopy) {
                            command(stringResource(Res.string.form_copy), Lucide.Copy) {
                                onCopy(copyValues())
                            }
                        }
                        if (copyCommand.isNotEmpty()) command(stringResource(Res.string.copy_item_command), Lucide.ClipboardCopy) { copier.copy(copyCommand) }
                        if (canRemove) {
                            command(stringResource(Res.string.list_remove), Lucide.X) { if (confirm) removing = true else remove() }
                        }
                        if (canReset) command(stringResource(Res.string.form_reset), Lucide.RotateCcw) { resetting = true }
                        // WinBox lists the actions and the windows of a described window as words in the order of its description, Torch, Reset Traffic
                        // Counters, Cable Test, Blink of an interface, and those of a row stay grey on a new one
                        if (!rowMenu && spec.described && (panelActions.isNotEmpty() || panelLinks.isNotEmpty())) {
                            if (!compact && !plain) Text(stringResource(Res.string.form_actions), Modifier.padding(top = 10.dp, bottom = 2.dp), style = Theme.type.strong)
                            for (entry in (panelActions.map { it.at to it } + panelLinks.map { it.at to it }).sortedBy { it.first }.map { it.second }) when (entry) {
                                is PackAction -> command(entry.title, null, tag = "action-${entry.command}", enabled = enabled(entry)) { act(entry) }
                                is PackLink -> command(entry.title, null, tag = "link-${entry.title}") { open(entry) }
                            }
                        } else if (!rowMenu && panelActions.isNotEmpty()) {
                            if (!compact && !plain) {
                                Row(Modifier.padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(Res.string.form_actions), style = Theme.type.strong)
                                }
                            }
                            for (action in panelActions) {
                                val icon = Theme.icons["command/${action.command}"]
                                command(action.title, icon?.vector ?: Lucide.Zap, tint = palette.tintOf(icon), tag = "action-${action.command}", enabled = enabled(action)) { act(action) }
                            }
                        }
                        if (!rowMenu && !spec.described && panelLinks.isNotEmpty()) {
                            if (!compact && !plain) Text(stringResource(Res.string.form_configuration), Modifier.padding(top = 10.dp, bottom = 2.dp), style = Theme.type.strong)
                            for (link in panelLinks) command(link.title, Theme.icons["link/${link.title}"]?.vector ?: Lucide.Settings, tag = "link-${link.title}") { open(link) }
                        }
                    }
                }
                @Composable
                fun dialogButtons(each: Modifier) {
                    val command = stringResource(Res.string.form_command)
                    if (saves && changed()) ToolbarButton(stringResource(Res.string.fleet_plan), Lucide.Eye, { review = true }, Modifier.testTag("form-review"), enabled = !busy, iconOnly = true)
                    if (saves && !native && platform != Platform.Snmp && platform != Platform.SwOs && platform != Platform.Upnp) {
                        val ready = !busy && commands().isNotEmpty()
                        if (compact) ToolbarButton(command, Lucide.SquareTerminal, { showing = true }, enabled = ready, iconOnly = true)
                        else Button(command, { showing = true }, enabled = ready)
                    }
                    Button(stringResource(if (saves) Res.string.list_cancel else Res.string.form_close), onClose, each)
                    if (saves) {
                        Button(stringResource(Res.string.form_apply), { scope.launch { apply() } }, each, enabled = !busy && (changed() || creating) && !unconfirmed() && !misfit())
                        Button(stringResource(Res.string.form_ok), { scope.launch { if (apply() && output == null) onClose() } }, each, enabled = !busy && !unconfirmed() && !misfit(), primary = true)
                    }
                }
                val connectionFlags = spec.shown?.flags?.any { it.property == "seen-reply" } == true
                val flagged = spec.shown.letters().mapNotNull { (name, _) ->
                    if (form.router[name] !in ValueType.Flag.on) null
                    else if (connectionFlags) spec.labels[name] ?: label(name)
                    else name
                }
                val status = (form.value(statusField)?.takeIf { bottom } ?: monitored["status"])
                    ?.let { if (spec.described) it else "${spec.labels["status"] ?: label("status")}: $it" }
                val standing = form.router[".inactive"]?.let { if (it == "true") "INACTIVE" else "ACTIVE" }
                if (classic) {
                    StateCells(flagged, current.argument("disabled") != null, problem, status, standing)
                } else Column(Modifier.fillMaxWidth().background(palette.raised).padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    problem?.let { Text(deviceMessage(it), Modifier.fillMaxWidth().testTag("problem"), color = palette.danger, style = Theme.type.small, maxLines = 3) }
                    // the status line of a described window stands above its buttons, as link ok of an interface in WinBox
                    if (spec.described) status?.let { Text(it, Modifier.fillMaxWidth().testTag("status"), style = Theme.type.small, color = palette.muted, textAlign = TextAlign.Center, maxLines = 1) }
                    if (!compact || flagged.isNotEmpty() || status != null || standing != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            standing?.let { state ->
                                val up = state == "ACTIVE"
                                Text(state, Modifier.background(if (up) palette.success else palette.badge, RoundedCornerShape(3.dp)).padding(horizontal = 6.dp).testTag("standing"), style = Theme.type.small, color = if (up) palette.on(palette.success) else palette.muted)
                            }
                            // WinBox lights the flags of a described window green, RUNNING and SLAVE of a port of a bridge
                            if (flagged.isNotEmpty()) FlowRow(
                                if (connectionFlags) Modifier.weight(1f) else Modifier,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                for (property in flagged) {
                                    Text(
                                        property.uppercase(),
                                        Modifier.background(if (spec.described) palette.success else palette.badge, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp),
                                        style = Theme.type.small,
                                        color = if (spec.described) palette.on(palette.success) else palette.muted,
                                    )
                                }
                            }
                            status?.takeIf { !spec.described }?.let { Text(it, Modifier.testTag("status"), style = Theme.type.small, color = palette.muted, maxLines = 1) }
                            if (!connectionFlags || flagged.isEmpty()) Box(Modifier.weight(1f))
                            if (!compact) dialogButtons(Modifier)
                        }
                    }
                    if (compact) {
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) { dialogButtons(Modifier) }
                    }
                }
            }
            if (review) {
                val old = stringResource(Res.string.fleet_older)
                val next = stringResource(Res.string.fleet_newer)
                val summary = buildString {
                    fun section(path: MenuPath, fields: MenuSchema?, owner: FormState, values: Map<String, String?>) {
                        if (values.isEmpty()) return
                        appendLine(path.cli)
                        for ((name, value) in values) {
                            val field = fields?.argument(name)
                            val hide = field?.sensitive() != false || sensitive(name) || name in spec.form?.confirm.orEmpty()
                            fun show(text: String?) = if (hide) HiddenValue else text.orEmpty()
                            appendLine(field?.label ?: name)
                            if (name in owner.router) appendLine("  $old   " + show(owner.router[name]))
                            appendLine("  $next   " + show(value))
                        }
                    }
                    val changes = itemChanges()
                    section(spec.path, current, form, if (creating) added(changes) else changes)
                    for (source in related.values) {
                        if (source.id != null) section(source.path, source.schema, source.form, itemChanges(source))
                    }
                }
                Confirm(stringResource(Res.string.fleet_plan), stringResource(Res.string.form_close), onCancel = { review = false }, information = true, content = {
                    Selectable { Text(summary, Modifier.verticalScroll(rememberScrollState()), style = Theme.type.mono) }
                }) { review = false }
            }
            if (showing) {
                Confirm(stringResource(Res.string.form_command_question), stringResource(Res.string.form_apply), onCancel = { showing = false }, content = {
                    Selectable { Text(commands(), style = Theme.type.mono) }
                }, alternative = stringResource(Res.string.output_copy) to { copier.copy(commands()) }) {
                    showing = false
                    scope.launch { apply() }
                }
            }
            if (removing && id != null) {
                Confirm(pluralStringResource(Res.plurals.list_remove_question, 1, 1), stringResource(Res.string.list_remove), onCancel = { removing = false }) {
                    removing = false
                    remove()
                }
            }
            if (resetting) {
                Confirm(stringResource(Res.string.form_reset_question, title), stringResource(Res.string.form_reset), onCancel = { resetting = false }) {
                    resetting = false
                    reset()
                }
            }
            asking?.let { action ->
                Confirm(stringResource(Res.string.command_question, action.title), action.title, onCancel = { asking = null }) {
                    asking = null
                    run(action)
                }
            }
            output?.let { (heading, reply) -> Output(heading, reply) { output = null } }
        }
    }
}

private fun tabsOf(spec: ItemSpec, schema: MenuSchema, form: FormState, order: List<String>, version: String): List<PackFormTab> {
    val skip = setOf("disabled", "comment")
    spec.form?.let { layout ->
        val running = RouterOsVersion.parse(version)
        val older = layout.renamed.entries.filter { (_, new) -> schema.argument(new) == null }.associate { (old, new) -> new to old }
        val tabs = layout.tabs.filter { running?.within(it.since, it.until) != false }
            .map { PackFormTab(it.title, it.fields.map { field -> older[field] ?: field } - skip, it.readonly, path = it.path, monitor = it.monitor, chart = it.chart, graph = it.graph, inline = it.inline, graphs = it.graphs, notes = it.notes) }
        // the flags of a row stand under the form, as RUNNING and SLAVE of an interface, and the lines about it above the row: no fields of the form
        val placed = layout.tabs.filter { it.path == null }.flatMap { it.fields }.toSet() + layout.renamed.keys + spec.shown?.flags.orEmpty().map { it.property } + "dynamic" + ABOUT
        // a window as the router describes it shows the fields its tabs hold, as WinBox does
        if (spec.described) return tabs
        val others = schema.arguments.map { it.name }.filter { it !in placed && it !in skip && !it.startsWith(".") } + unlisted(spec.shown, layout, schema, form.router.keys)
        return tabs + listOfNotNull(others.takeIf { it.isNotEmpty() }?.let { PackFormTab("Other", it, inline = tabs.isNotEmpty() && tabs.all { tab -> tab.inline }) })
    }
    val fields = (schema.arguments.map { it.name } - skip).printedFirst(order) { it }
    val status = form.router.keys.filter { it !in fields && it !in skip && !it.startsWith(".") && spec.shown.letters().none { (flag, _) -> flag == it } }
    val state = status.takeIf { it.isNotEmpty() }?.let { PackFormTab("Status", it, readonly = true) }
    if (fields.isEmpty() && state != null) return listOf(state)
    val tabs = schema.arguments.mapNotNull { it.tab }.distinct()
    if (tabs.isEmpty()) return listOfNotNull(PackFormTab("General", fields), state)
    val placed = fields.groupBy { schema.argument(it)?.tab ?: tabs.first() }
    return tabs.mapNotNull { tab -> placed[tab]?.let { PackFormTab(tab, it) } } + listOfNotNull(state)
}

private val flagged = setOf("comment", "disabled", "default")

// a window the router describes for its own port, where WinBox opens an unset field with its plus button
private val ItemSpec.described get() = path.segments.firstOrNull() == NATIVE_PATHS

// the field the line of the status bar of a described window reads under, as UiForm names it
private const val STATUS_BAR = "status-bar"

// a property a newer release or a package brought, which print shows and inspect does not list
internal fun unlisted(shown: PackPath?, layout: PackForm, schema: MenuSchema, printed: Collection<String>): List<String> {
    val known = layout.tabs.flatMap { it.fields }.toSet() + layout.renamed.keys + layout.renamed.values + schema.arguments.map { it.name } +
        shown?.columns.orEmpty() + shown?.readonly.orEmpty() + shown?.pairs.orEmpty().flatMap { (pair, halves) -> listOf(pair) + halves } +
        shown?.gauges.orEmpty().flatMap { (field, limit) -> listOf(field, limit) }
    return printed.filter { it !in known && !it.startsWith(".") && it !in flagged && shown.letters().none { (flag, _) -> flag == it } }
}

private fun derived(shown: PackPath?, values: Map<String, String>): Map<String, String> {
    if (shown == null) return values
    val empty = shown.blank.filter { it !in values }.associateWith { "" }
    return values + empty + shown.derived.mapNotNull { (name, rule) ->
        val text = values[rule.of]?.lowercase() ?: return@mapNotNull null
        rule.values.entries.firstOrNull { (_, words) -> words.any { it in text } }?.let { name to it.key }
    }
}

private fun Argument.applies(form: FormState, schema: MenuSchema?) = depends.hold(form, schema)

private fun List<Map<String, String>>.hold(form: FormState, schema: MenuSchema?, id: String? = null) =
    matchesRow(id) { form.value(it) ?: schema?.argument(it)?.default }

internal inline fun List<Map<String, String>>.matchesRow(id: String?, value: (String) -> String?): Boolean =
    isEmpty() || any { rule ->
        rule.all { (name, wanted) ->
            val field = when {
                name != ".id" || id == null -> value(name)
                id.startsWith('*') -> id.substring(1).toLongOrNull(16)?.toString() ?: id
                else -> id
            }
            conditionHolds(wanted, field.orEmpty())
        }
    }

private fun <T> List<T>.printedFirst(order: List<String>, name: (T) -> String) = sortedBy { order.indexOf(name(it)).takeIf { at -> at >= 0 } ?: order.size }

@Stable
private class Related(val path: MenuPath) {
    val form = FormState()
    var schema by mutableStateOf<MenuSchema?>(null)
    var id by mutableStateOf<String?>(null)
}

// after the first row a monitor sends only what changed, so the rows are laid over each other
@Composable
private fun reported(session: DeviceSession, monitor: PackMonitor, name: String?, linked: Boolean, onError: (String?) -> Unit): Map<String, String> {
    if (monitor.command == LTE_MONITOR && name != null) {
        return lteRows(session, listOf(name), linked)[name].orEmpty()
    }
    val values by produceState(emptyMap<String, String>(), session, monitor, name, linked) {
        val argument = monitor.argument
        if (!linked || argument != null && name == null) return@produceState
        val command = MenuPath.parse(monitor.command)
        val arguments = if (argument == null || name == null) emptyMap() else mapOf(argument to name)
        try {
            session.run(command.parent ?: MenuPath.Root, command.segments.last(), arguments).onTheSecond().collect { value = value + (it.values - ".section") }
        } catch (e: DeviceException) {
            onError(e.message)
        }
    }
    return values
}

@Composable
private fun Rates(values: List<String?>, names: List<String>, title: String? = null, format: (Double) -> String = ::bits) {
    val series = remember(names) { names.zip(listOf(Palette::accent, Palette::success)) { name, color -> Series(name, color, Ring(90)) } }
    LaunchedEffect(values) {
        // a value of the router may carry its unit after a space, 6 p/s
        for ((value, line) in values.zip(series)) value?.trim()?.substringBefore(' ')?.toDoubleOrNull()?.let(line.ring::add)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (title != null) Text(title, style = Theme.type.strong)
        Chart(series, Modifier.fillMaxWidth().height(120.dp), format = format)
        Legend(series, format)
    }
}

// a rate of a counter in its own steps, packets a second, with the unit the description gives it
private fun stepRate(value: Double, postfix: String?): String {
    val whole = if (value >= 10 || value == 0.0) value.roundToLong().toString() else ((value * 10).roundToLong() / 10.0).toString()
    return if (postfix.isNullOrEmpty()) whole else "$whole $postfix"
}

@Composable
private fun Buttons(compact: Boolean, onHeight: (Int) -> Unit, content: @Composable () -> Unit) {
    val palette = Theme.palette
    if (compact) {
        // one line that scrolls aside: wrapped, the actions of a wireless interface left its fields a third of a phone
        val scroll = rememberScrollState()
        Row(Modifier.fillMaxWidth().background(palette.raised).fadedEdges(scroll, palette.raised, palette.muted).horizontalScroll(scroll).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            content()
        }
    } else {
        Box(Modifier.width(200.dp).fillMaxHeight().background(palette.raised)) {
            Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { onHeight(it.height) }.padding(6.dp)) { content() }
        }
    }
}

internal class FirstFocus {
    private var taken = false

    fun claim(): Boolean {
        val free = !taken
        taken = true
        return free
    }
}

@Stable
internal class LabelColumn {
    var width by mutableStateOf(110.dp)
        private set

    fun offer(wanted: Dp) {
        val bounded = wanted.coerceIn(110.dp, 300.dp)
        if (bounded > width) width = bounded
    }
}

internal val LocalLabelColumn = compositionLocalOf<LabelColumn?> { null }

// a finger needs wide fields: on a touch screen a form narrower than a phone puts its labels above them, as on a phone
@Composable
private fun FormBox(content: @Composable BoxScope.() -> Unit) {
    SizedBox(Modifier.fillMaxSize()) { size ->
        CompositionLocalProvider(LocalCompact provides (LocalCompact.current || LocalTouchScreen.current && size.width < CompactWidth)) {
            Box(Modifier.fillMaxSize(), content = content)
        }
    }
}

@Composable
private fun ConfirmRow(argument: Argument, title: String, value: String, wrong: Boolean, mismatch: String, onChange: (String) -> Unit) {
    FieldLine(stringResource(Res.string.form_confirm, title), true, false) {
        Column {
            FieldEditor(argument, value, onChange, Modifier.fillMaxWidth().testTag("confirm-${argument.name}"))
            if (wrong) Text(mismatch, Modifier.padding(top = 2.dp), style = Theme.type.small, color = Theme.palette.warning)
        }
    }
}

@Composable
private fun StateCells(flagged: List<String>, switchable: Boolean, problem: String?, status: String?, standing: String? = null) {
    val palette = Theme.palette
    val first = when {
        "dynamic" in flagged -> "dynamic"
        "disabled" in flagged -> "disabled"
        switchable -> "enabled"
        else -> null
    }
    val states = listOfNotNull(first) + flagged.filter { it != "dynamic" && it != "disabled" }.map { if (it == "connect") "connected" else it } + listOfNotNull(standing)
    if (states.isEmpty() && problem == null && status == null) return
    Column(Modifier.fillMaxWidth().background(palette.raised).padding(2.dp)) {
        problem?.let { Text(deviceMessage(it), Modifier.padding(4.dp).testTag("problem"), color = palette.danger, style = Theme.type.small, maxLines = 2) }
        Row(Modifier.fillMaxWidth().height(18.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (state in states + List((2 - states.size).coerceAtLeast(0)) { "" } + listOfNotNull(status)) {
                Text(state, Modifier.weight(1f).fillMaxHeight().sunken(palette).padding(horizontal = 4.dp, vertical = 1.dp), style = Theme.type.small, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun GroupLine() {
    val start = if (Theme.classic && !LocalCompact.current) 8.dp else fieldStart()
    Box(Modifier.fillMaxWidth().padding(start = start, end = 12.dp, top = 4.dp, bottom = 4.dp).height(1.dp).background(Theme.palette.line).testTag("group-line"))
}

@Composable
private fun ButtonsLine() {
    Box(Modifier.fillMaxWidth().padding(start = fieldStart(), end = 12.dp, top = 4.dp, bottom = 4.dp).height(1.dp).background(Theme.palette.line).testTag("buttons-line"))
}

// where the editors of a form begin
@Composable
private fun fieldStart() = if (LocalCompact.current) 12.dp else 8.dp + (LocalLabelColumn.current?.width ?: 170.dp)

@Composable
private fun SectionHeading(title: String) {
    val palette = Theme.palette
    val eva = evangelionActive()
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line).testTag("section-line"))
        if (eva) {
            Text(title, Modifier.fillMaxWidth().background(palette.raised).padding(horizontal = 8.dp, vertical = 5.dp).testTag("section"),
                style = Theme.type.section, color = palette.accent)
        } else {
            Text(title, Modifier.padding(top = 6.dp, bottom = 2.dp).testTag("section"), color = palette.muted)
        }
    }
}

@Composable
private fun PlacedButtons(actions: List<PackAction>, links: List<PackLink>, enabled: (PackAction) -> Boolean, onAction: (PackAction) -> Unit, onLink: (PackLink) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (action in actions) Button(action.title, { onAction(action) }, Modifier.testTag("action-${action.command}"), enabled = enabled(action))
        for (link in links) Button(link.title, { onLink(link) }, Modifier.testTag("link-${link.title}"))
    }
}

@Composable
private fun FieldLine(title: String, touched: Boolean, changed: Boolean, faded: Boolean = false, wrong: Boolean = false, focused: Boolean = false, content: @Composable () -> Unit) {
    val palette = Theme.palette
    val color = when {
        wrong -> palette.danger
        changed -> palette.warning
        touched || focused -> palette.accent
        faded -> palette.faint
        else -> palette.text
    }
    if (LocalCompact.current) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            DisableSelection { Text(title, style = Theme.type.strong, color = color, maxLines = 1) }
            content()
        }
        return
    }
    val classic = Theme.classic
    val text = if (classic && title.isNotEmpty()) "$title:" else title
    val style = if (classic) Theme.type.body else Theme.type.strong
    val column = LocalLabelColumn.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val wanted = remember(text, style, density) { with(density) { measurer.measure(text, style).size.width.toDp() } + 11.dp }
    SideEffect { column?.offer(wanted) }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp), verticalAlignment = Alignment.Top) {
        DisableSelection {
            Text(
                text,
                // the label stands at the height of the text in the field next to it
                Modifier.width(column?.width ?: 170.dp).padding(top = if (classic) 2.dp else (Theme.metrics.control - 16.dp) / 2, end = 10.dp),
                textAlign = TextAlign.End,
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // a checkbox is lower than a field, and stands in the middle of the height of one, as its label does
        Box(Modifier.weight(1f).heightIn(min = Theme.metrics.control), contentAlignment = Alignment.CenterStart) { content() }
    }
}

@Composable
internal fun FieldRow(
    argument: Argument,
    labels: Map<String, String>,
    form: FormState,
    limit: Boolean = false,
    waits: String? = null,
    open: Boolean = false,
    firstFocus: FirstFocus? = null,
    extra: (@Composable () -> Unit)? = null,
    // a group of the router's descriptions, as Connection Limit of a rule, opens and closes as a whole with its fields under it, as in WinBox
    fold: Boolean = false,
) {
    val name = argument.name
    val value = form.value(name)
    val changed = form.changedOnRouter(name)
    // what the router holds it takes, whatever its syntax told: auto of a frequency on a RouterOS that names it in no rule
    val wrong = value != null && value != form.router[name] && argument.misfits(value)
    val hidden = LocalSettings.current.hidePasswords && argument.sensitive()
    val switch = argument.type == ValueType.Switch
    val title = labels[name] ?: argument.label ?: label(name)
    val beside = title.takeIf { Theme.classic && !LocalCompact.current && argument.type in switches && !(value == null && argument.optional && !switch) && waits == null }
    val placed = extra
    var inside by remember { mutableStateOf(false) }
    FieldLine(if (beside != null) "" else title, form.touched(name), changed, faded = waits != null && value == null, wrong = wrong, focused = inside) {
        Column(Modifier.onFocusChanged { inside = it.hasFocus }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    fold && value == null -> IconButton(Lucide.ChevronDown, waits ?: stringResource(Res.string.form_set), { form.edit(name, "true") }, Modifier.testTag("set-$name"), enabled = waits == null)
                    fold -> IconButton(Lucide.ChevronUp, stringResource(Res.string.form_unset), { form.edit(name, null) }, Modifier.testTag("unset-$name"))
                    value == null && (waits != null || argument.optional && !switch && (!open || argument.type in switches)) ->
                        IconButton(Lucide.Plus, waits ?: stringResource(Res.string.form_set), { form.edit(name, "") }, Modifier.testTag("set-$name"), enabled = waits == null)
                    else -> {
                        val negated = argument.negatable && value.orEmpty().startsWith("!")
                        val text = if (argument.negatable) value.orEmpty().removePrefix("!") else value.orEmpty()
                        if (argument.negatable) NegationToggle(negated) { form.edit(name, (if (it) "!" else "") + text) }
                        val shown = when {
                            switch -> if (ValueType.Switch.on(value)) "yes" else ""
                            limit && !form.touched(name) -> typed(text)
                            else -> text
                        }
                        val focus = remember { FocusRequester() }
                        if (firstFocus != null && !argument.radio) LaunchedEffect(Unit) { if (firstFocus.claim()) focus.requestFocus() }
                        FieldEditor(argument, shown, {
                            val entered = if (switch) it.ifEmpty { null } else (if (negated) "!" else "") + it
                            val original = form.router[name]
                            form.edit(name, if (entered == original?.withoutUnit(argument.type.numericUnit)) original else entered)
                        }, Modifier.weight(1f).testTag("field-$name").focusRequester(focus), beside)
                        if (argument.optional && value != null && !switch) {
                            IconButton(Lucide.Minus, stringResource(Res.string.form_unset), { form.edit(name, null) }, Modifier.testTag("unset-$name"))
                        }
                    }
                }
                if (placed != null) placed()
            }
            if (wrong) {
                Text(
                    hint(argument.type)?.let { stringResource(Res.string.form_expected, it) } ?: stringResource(Res.string.form_invalid),
                    Modifier.padding(top = 2.dp).testTag("mismatch-$name"),
                    style = Theme.type.small,
                    color = Theme.palette.danger,
                )
            }
            if (changed) {
                Text(
                    stringResource(Res.string.form_on_router, form.router[name]?.let { if (hidden) HiddenValue else it } ?: "—"),
                    Modifier.padding(top = 2.dp),
                    style = Theme.type.small,
                    color = Theme.palette.warning,
                )
            }
            if (waits != null && value != null) Text(waits, Modifier.padding(top = 2.dp), style = Theme.type.small, color = Theme.palette.warning)
        }
    }
}

private val switches = setOf(ValueType.YesNo, ValueType.Flag, ValueType.Switch)

// what names an element without a title of its pack: VyOS keeps the name in .name, an element of OPNsense has a UUID for its id,
// and a comment says more than the number RouterOS gives a row
private val TitleKeys = listOf("name", ".name", "address", "description", "descr", "hostname", "comment")

private fun typed(value: String) = value.toLongOrNull()?.let(::limit) ?: value

private val protocolNumber = Regex("""0x[0-9A-Fa-f]+|\d+""")

@Composable
internal fun waitsFor(only: List<PackCondition>, field: String, value: (String) -> String?, labels: Map<String, String>): String? {
    val (property, values) = only.filter { field in it.fields }.flatMap { it.where.entries }
        .firstOrNull { (property, values) -> !PackCondition.matches(values, value(property).orEmpty()) } ?: return null
    val named = values.filterNot { protocolNumber.matches(it) || it.isEmpty() || it == "*" }.map {
        when (it) {
            "true" -> "yes"
            "false" -> "no"
            else -> it
        }
    }
    return stringResource(Res.string.form_only_with, labels[property] ?: label(property), named.distinct().joinToString(", "))
}

internal fun singular(title: String): String {
    val word = title.substringAfterLast(' ')
    val one = when {
        word.uppercase() == word -> word
        word.endsWith("kies") -> word.dropLast(1)
        word.endsWith("ies") -> word.dropLast(3) + "y"
        listOf("iases", "sses", "shes", "ches", "xes").any(word::endsWith) -> word.dropLast(2)
        listOf("ss", "us", "is").any(word::endsWith) -> word
        word.endsWith("s") -> word.dropLast(1)
        else -> word
    }
    return title.dropLast(word.length) + one
}

@Composable
private fun PairRow(argument: Argument, halves: List<String>, labels: Map<String, String>, form: FormState, limit: Boolean) {
    val name = argument.name
    val values = form.value(name).orEmpty().split('/').map { if (limit && !form.touched(name)) typed(it) else it }
    FieldLine(labels[name] ?: argument.label ?: label(name), form.touched(name), form.changedOnRouter(name)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((index, half) in halves.withIndex()) {
                FieldEditor(argument, values.getOrElse(index) { "" }, { text ->
                    val both = halves.indices.map { if (it == index) text else values.getOrElse(it) { "" } }
                    form.edit(name, both.dropLastWhile { it.isEmpty() }.joinToString("/"))
                }, Modifier.weight(1f).testTag("field-$half"))
            }
        }
    }
}

@Composable
private fun PairHeader(halves: List<String>, labels: Map<String, String>) {
    val words = halves.map { (labels[it] ?: label(it)).split(' ') }
    val shared = words.first().toSet() intersect words.last().toSet()
    FieldLine("", false, false) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (half in words) Text((half - shared).joinToString(" "), Modifier.weight(1f), style = Theme.type.small, color = Theme.palette.muted)
        }
    }
}

@Composable
private fun GaugeRow(name: String, labels: Map<String, String>, value: String?, limit: String?, unit: String?) {
    val palette = Theme.palette
    val plain = value?.withoutUnit(unit)
    val share = plain?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { used ->
        limit?.withoutUnit(unit)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }?.let { (used / it).coerceIn(0.0, 1.0).toFloat() }
    }
    FieldLine(labels[name] ?: label(name), false, false) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ValueBox(plain?.let { listOfNotNull(it, unit).joinToString(" ") }, Modifier.fillMaxWidth())
            if (share != null && evangelionActive()) {
                Meter(share, Modifier.fillMaxWidth().testTag("gauge-$name"))
            } else if (share != null) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(palette.badge).testTag("gauge-$name")) {
                    Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(palette.accent))
                }
            }
        }
    }
}

private fun txRx(fields: List<String>, pairable: (String) -> Boolean = { true }): List<Pair<String, String?>> = buildList {
    var at = 0
    while (at < fields.size) {
        val field = fields[at]
        val rx = fields.getOrNull(at + 1)?.takeIf { "tx-" in field && it == field.replaceFirst("tx-", "rx-") && pairable(field) && pairable(it) }
        add(field to rx)
        at += if (rx == null) 1 else 2
    }
}

@Composable
internal fun ReadOnlyRow(name: String, labels: Map<String, String>, value: String?, type: ValueType? = null, title: String = labels[name] ?: label(name), extra: (@Composable () -> Unit)? = null, chart: List<Probe> = emptyList()) {
    val shown = if (!value.isNullOrEmpty() && LocalSettings.current.hidePasswords && sensitive(name, type)) HiddenValue else value
    val charted = if (shown == value) chart else emptyList()
    val flag = shown == "true" || shown == "false"
    val beside = flag && Theme.classic && !LocalCompact.current
    FieldLine(if (beside) "" else title, false, false) {
        if (flag) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(shown == "true", {}, enabled = false)
                if (beside) Text(title, Modifier.padding(start = 6.dp), style = Theme.type.body)
            }
            return@FieldLine
        }
        val qr = remember(shown) { shown?.let(QrCode::parse) }
        if (qr != null) {
            QrImage(qr, Modifier.size(220.dp).border(1.dp, Theme.palette.line, RoundedCornerShape(Theme.metrics.radius)).testTag("qr-$name"))
            return@FieldLine
        }
        if (shown.orEmpty().contains('\n')) {
            val palette = Theme.palette
            val text = shown.orEmpty().trimEnd()
            val scroll = rememberScrollState()
            val overflows = scroll.maxValue in 1 until Int.MAX_VALUE
            val over = remember { MutableInteractionSource() }
            val hovered by over.collectIsHoveredAsState()
            val copier = rememberCopier()
            Box(Modifier.fillMaxWidth().background(palette.raised, RoundedCornerShape(Theme.metrics.radius)).hoverable(over)) {
                Selectable {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(scroll)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .padding(bottom = if (overflows) 10.dp else 0.dp)
                            .testTag("multiline-$name"),
                    ) {
                        Text(text, style = Theme.type.mono)
                    }
                }
                if (hovered && text.isNotEmpty()) {
                    IconButton(Lucide.Copy, stringResource(Res.string.copy_value), { copier.copy(text) }, Modifier.align(Alignment.TopEnd).padding(2.dp))
                }
                if (overflows) HorizontalScrollbar(scroll, Modifier.align(Alignment.BottomCenter).padding(horizontal = 4.dp, vertical = 2.dp))
            }
        } else {
            val elements = shown?.let { elementsOf(name, it, type) }
            val placed = extra
            when {
                elements != null -> ValueList(elements.map { it to readable(it, labels) })
                placed != null -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ValueBox(shown, Modifier.weight(1f), chart = charted)
                    placed()
                }
                else -> ValueBox(shown, Modifier.fillMaxWidth(), chart = charted)
            }
        }
    }
}

internal fun elementsOf(name: String, value: String, type: ValueType?): List<String>? {
    val elements = when {
        type is ValueType.Many -> value.split(type.separator)
        type is ValueType.Enumeration && type.multiple -> value.split(',')
        type == null && name != "comment" -> value.split(',')
        else -> return null
    }
    return elements.takeIf { it.size > 1 && it.none { element -> element.isEmpty() || type == null && element.any(Char::isWhitespace) } }
}

private val MEDIA = Regex("[0-9.]+[kKMGT]?-base[A-Za-z0-9]+(-[A-Za-z0-9]+)*")

internal fun readable(element: String, labels: Map<String, String>) = labels[element] ?: if (MEDIA.matches(element)) element.replace('-', ' ') else element

@Composable
private fun ValueList(elements: List<Pair<String, String>>) {
    val over = remember { MutableInteractionSource() }
    val hovered by over.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth().hoverable(over), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        elements.forEachIndexed { index, (element, shown) ->
            ValueBox(shown, Modifier.fillMaxWidth(), copied = element, list = if (index == 0 && hovered) elements.joinToString(",") { it.first } else null)
        }
    }
}

@Composable
private fun ReadOnlyPairRow(name: String, halves: List<String>, labels: Map<String, String>, values: List<String>, chart: (Int) -> List<Probe>) {
    FieldLine(labels[name] ?: label(name), false, false) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((index, half) in halves.withIndex()) ValueBox(values[index], Modifier.weight(1f), tag = "value-$half", chart = chart(index))
        }
    }
}

@Composable
private fun ValueBox(shown: String?, modifier: Modifier, tag: String? = null, copied: String? = shown, list: String? = null, chart: List<Probe> = emptyList()) {
    val state = remember(shown) { TextFieldState(shown.orEmpty()) }
    val over = remember { MutableInteractionSource() }
    val hovered by over.collectIsHoveredAsState()
    val copier = rememberCopier()
    Box(modifier.hoverable(over)) {
        // a long value goes on over lines, as the end of a read-only line could be seen by no one on a phone
        TextField(state, Modifier.fillMaxWidth().then(if (tag != null) Modifier.testTag(tag) else Modifier), readOnly = true, wrap = true)
        Row(Modifier.align(Alignment.CenterEnd).padding(end = 2.dp)) {
            if (list != null) IconButton(Lucide.Files, stringResource(Res.string.copy_list), { copier.copy(list) })
            if (hovered && !copied.isNullOrEmpty()) IconButton(Lucide.Copy, stringResource(Res.string.copy_value), { copier.copy(copied) })
            if (chart.isNotEmpty()) ChartButton(chart, hovered || LocalTouchScreen.current)
        }
    }
}
