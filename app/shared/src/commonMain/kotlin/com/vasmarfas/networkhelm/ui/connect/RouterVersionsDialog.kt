package com.vasmarfas.networkhelm.ui.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowBigUp
import com.composables.icons.lucide.Ban
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleDot
import com.composables.icons.lucide.CircleStop
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.HardDriveDownload
import com.composables.icons.lucide.Hourglass
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.Unplug
import com.composables.icons.lucide.Waypoints
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.app.DeviceKind
import com.vasmarfas.networkhelm.app.SavedRouter
import com.vasmarfas.networkhelm.app.SavedRouters
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.Toggle
import com.vasmarfas.networkhelm.ui.kit.dialogPanel
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.main.Confirm
import com.vasmarfas.networkhelm.ui.table.DataTable
import com.vasmarfas.networkhelm.ui.table.TableColumn
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import com.vasmarfas.networkhelm.ui.table.rememberKeptTable
import com.vasmarfas.networkhelm.ui.theme.IconTint
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.ThemeIcon
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.connect_address
import networkhelm.app.shared.generated.resources.connect_comment
import networkhelm.app.shared.generated.resources.connect_group
import networkhelm.app.shared.generated.resources.connect_tree_filter
import networkhelm.app.shared.generated.resources.settings_close
import networkhelm.app.shared.generated.resources.tools_stop
import networkhelm.app.shared.generated.resources.update_router_update
import networkhelm.app.shared.generated.resources.versions_available
import networkhelm.app.shared.generated.resources.versions_check
import networkhelm.app.shared.generated.resources.versions_checking
import networkhelm.app.shared.generated.resources.versions_confirm
import networkhelm.app.shared.generated.resources.versions_count
import networkhelm.app.shared.generated.resources.versions_current
import networkhelm.app.shared.generated.resources.versions_denied
import networkhelm.app.shared.generated.resources.versions_empty
import networkhelm.app.shared.generated.resources.versions_failed
import networkhelm.app.shared.generated.resources.versions_firmware
import networkhelm.app.shared.generated.resources.versions_hint
import networkhelm.app.shared.generated.resources.versions_no_site
import networkhelm.app.shared.generated.resources.versions_not_updated
import networkhelm.app.shared.generated.resources.versions_rebooting
import networkhelm.app.shared.generated.resources.versions_state
import networkhelm.app.shared.generated.resources.versions_stopped
import networkhelm.app.shared.generated.resources.versions_through
import networkhelm.app.shared.generated.resources.versions_title
import networkhelm.app.shared.generated.resources.versions_unknown
import networkhelm.app.shared.generated.resources.versions_unreachable
import networkhelm.app.shared.generated.resources.versions_unsupported
import networkhelm.app.shared.generated.resources.versions_untrusted
import networkhelm.app.shared.generated.resources.versions_update
import networkhelm.app.shared.generated.resources.versions_updating
import org.jetbrains.compose.resources.stringResource

private const val VERSIONS_TABLE = "connect/versions"

@Composable
fun RouterVersionsDialog(versions: RouterVersions, saved: SavedRouters, tables: TableLayouts, onClose: () -> Unit) {
    val palette = Theme.palette
    val routers by saved.routers.collectAsState()
    val listed = routers.filter { it.protocol.kind == DeviceKind.RouterOs }
    val filter = remember { TextFieldState() }
    val table = rememberKeptTable<Pair<String, String>>(tables, VERSIONS_TABLE)
    var asking by remember { mutableStateOf<List<SavedRouter>?>(null) }
    var firmware by remember { mutableStateOf(false) }
    val labels = VersionState.entries.associateWith { stateLabel(it) }
    // the labels of RouterOS stay in English, as in its own windows
    val columns = listOf(
        TableColumn<SavedRouter>("address", stringResource(Res.string.connect_address), 170.dp) { it.address },
        TableColumn("comment", stringResource(Res.string.connect_comment), 160.dp) { it.comment },
        TableColumn("group", stringResource(Res.string.connect_group), 120.dp) { it.group },
        TableColumn("installed", "Installed Version", 120.dp) { versions.of(it)?.installed.orEmpty() },
        TableColumn("channel", "Channel", 90.dp) { versions.of(it)?.channel.orEmpty() },
        TableColumn("architecture", "Architecture Name", 120.dp) { versions.of(it)?.architecture.orEmpty() },
        TableColumn("latest", "Latest Version", 110.dp) { versions.of(it)?.latest.orEmpty() },
        TableColumn("state", stringResource(Res.string.versions_state), 260.dp, icon = { router, _ -> versions.of(router)?.let { stateIcon(it.state) } }) { router ->
            versions.of(router)?.let { row -> listOfNotNull(labels.getValue(row.state), row.message).joinToString(": ") }.orEmpty()
        },
    )
    val text = filter.text.toString().trim()
    val shown = if (text.isEmpty()) listed else listed.filter { router -> columns.any { it.value(router).contains(text, ignoreCase = true) } }
    val chosen = shown.filter { (it.address to it.user) in table.selected }
    val updatable = chosen.filter { versions.of(it)?.state == VersionState.Available }
    Box(Modifier.fillMaxSize().scrim(palette.workspace.copy(alpha = 0.6f), onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 1200.dp).fillMaxHeight(0.9f).padding(16.dp).dialogPanel(16.dp).testTag("versions"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.versions_title), Modifier.weight(1f), style = Theme.type.strong)
                IconButton(Lucide.X, stringResource(Res.string.settings_close), onClose, Modifier.testTag("versions-close"))
            }
            Text(stringResource(Res.string.versions_hint), color = palette.muted, style = Theme.type.small)
            if (versions.newest == null) Text(stringResource(Res.string.versions_no_site), color = palette.warning, style = Theme.type.small)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                TextField(filter, Modifier.widthIn(min = 200.dp, max = 320.dp).testTag("versions-filter"), placeholder = stringResource(Res.string.connect_tree_filter))
                if (versions.running) {
                    Button(stringResource(Res.string.tools_stop), versions::stop, Modifier.testTag("versions-stop"))
                } else {
                    // with no row selected the check takes every row the filter shows
                    Button(stringResource(Res.string.versions_check), { versions.check(chosen.ifEmpty { shown }) }, Modifier.testTag("versions-check"), enabled = shown.isNotEmpty())
                    Button(stringResource(Res.string.versions_update), { asking = updatable }, Modifier.testTag("versions-update"), enabled = updatable.isNotEmpty(), primary = true)
                }
            }
            DataTable(
                rows = shown,
                columns = columns,
                key = { it.address to it.user },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = table,
                highlight = text,
                detail = LocalCompact.current,
                empty = if (listed.isEmpty()) stringResource(Res.string.versions_empty) else null,
            )
            Text(
                stringResource(Res.string.versions_count, shown.size, chosen.size, shown.count { versions.of(it)?.state == VersionState.Available }),
                Modifier.testTag("versions-count"),
                color = palette.muted,
                style = Theme.type.small,
            )
        }
        asking?.let { routers ->
            Confirm(
                stringResource(Res.string.versions_confirm, routers.size),
                stringResource(Res.string.update_router_update),
                onCancel = { asking = null },
                content = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()).testTag("versions-targets")) {
                            for (router in routers) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(router.address, Modifier.weight(1f), style = Theme.type.small)
                                    Text(versions.of(router)?.latest.orEmpty(), style = Theme.type.small)
                                }
                            }
                        }
                        Toggle(firmware, stringResource(Res.string.versions_firmware), null, "versions-firmware") { firmware = it }
                    }
                },
            ) {
                asking = null
                versions.update(routers, firmware)
            }
        }
    }
}

@Composable
private fun stateLabel(state: VersionState) = stringResource(
    when (state) {
        VersionState.Checking -> Res.string.versions_checking
        VersionState.Current -> Res.string.versions_current
        VersionState.Available -> Res.string.versions_available
        VersionState.Unknown -> Res.string.versions_unknown
        VersionState.Updating -> Res.string.versions_updating
        VersionState.Rebooting -> Res.string.versions_rebooting
        VersionState.NotUpdated -> Res.string.versions_not_updated
        VersionState.Unreachable -> Res.string.versions_unreachable
        VersionState.Denied -> Res.string.versions_denied
        VersionState.Untrusted -> Res.string.versions_untrusted
        VersionState.Unsupported -> Res.string.versions_unsupported
        VersionState.Through -> Res.string.versions_through
        VersionState.Failed -> Res.string.versions_failed
        VersionState.Stopped -> Res.string.versions_stopped
    },
)

private fun stateIcon(state: VersionState) = when (state) {
    VersionState.Checking -> ThemeIcon(Lucide.Hourglass, IconTint.Muted)
    VersionState.Current -> ThemeIcon(Lucide.CircleCheck, IconTint.Success)
    VersionState.Available -> ThemeIcon(Lucide.ArrowBigUp, IconTint.Accent)
    VersionState.Unknown -> ThemeIcon(Lucide.CircleDot, IconTint.Muted)
    VersionState.Updating -> ThemeIcon(Lucide.HardDriveDownload, IconTint.Accent)
    VersionState.Rebooting -> ThemeIcon(Lucide.RotateCw, IconTint.Accent)
    VersionState.NotUpdated -> ThemeIcon(Lucide.TriangleAlert, IconTint.Warning)
    VersionState.Unreachable -> ThemeIcon(Lucide.Unplug, IconTint.Danger)
    VersionState.Denied -> ThemeIcon(Lucide.Lock, IconTint.Danger)
    VersionState.Untrusted -> ThemeIcon(Lucide.ShieldAlert, IconTint.Warning)
    VersionState.Unsupported -> ThemeIcon(Lucide.Ban, IconTint.Muted)
    VersionState.Through -> ThemeIcon(Lucide.Waypoints, IconTint.Muted)
    VersionState.Failed -> ThemeIcon(Lucide.CircleX, IconTint.Danger)
    VersionState.Stopped -> ThemeIcon(Lucide.CircleStop, IconTint.Muted)
}
