package com.vasmarfas.networkhelm.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.app.AppUpdates
import com.vasmarfas.networkhelm.app.InstallResult
import com.vasmarfas.networkhelm.app.PlayStatus
import com.vasmarfas.networkhelm.appVersion
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.kit.ScrollArea
import com.vasmarfas.networkhelm.ui.kit.Selectable
import com.vasmarfas.networkhelm.ui.kit.TabStrip
import com.vasmarfas.networkhelm.ui.kit.dialogPanel
import com.vasmarfas.networkhelm.ui.kit.scrim
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.update.notes
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.about_close
import networkhelm.app.shared.generated.resources.update_app_cancel
import networkhelm.app.shared.generated.resources.update_app_check
import networkhelm.app.shared.generated.resources.update_app_checking
import networkhelm.app.shared.generated.resources.update_app_current
import networkhelm.app.shared.generated.resources.update_app_download
import networkhelm.app.shared.generated.resources.update_app_download_file
import networkhelm.app.shared.generated.resources.update_app_empty
import networkhelm.app.shared.generated.resources.update_app_failed
import networkhelm.app.shared.generated.resources.update_app_github
import networkhelm.app.shared.generated.resources.update_app_installed
import networkhelm.app.shared.generated.resources.update_app_installing
import networkhelm.app.shared.generated.resources.update_app_latest
import networkhelm.app.shared.generated.resources.update_app_missing
import networkhelm.app.shared.generated.resources.update_app_notes
import networkhelm.app.shared.generated.resources.update_app_opened
import networkhelm.app.shared.generated.resources.update_app_permission
import networkhelm.app.shared.generated.resources.update_app_play
import networkhelm.app.shared.generated.resources.update_app_play_build
import networkhelm.app.shared.generated.resources.update_app_play_failed
import networkhelm.app.shared.generated.resources.update_app_play_install
import networkhelm.app.shared.generated.resources.update_app_play_none
import networkhelm.app.shared.generated.resources.update_app_play_pending
import networkhelm.app.shared.generated.resources.update_app_play_ready
import networkhelm.app.shared.generated.resources.update_app_progress
import networkhelm.app.shared.generated.resources.update_app_saved
import networkhelm.app.shared.generated.resources.update_app_stable
import networkhelm.app.shared.generated.resources.update_app_store
import networkhelm.app.shared.generated.resources.update_app_store_failed
import networkhelm.app.shared.generated.resources.update_app_store_hint
import networkhelm.app.shared.generated.resources.update_app_testing
import networkhelm.app.shared.generated.resources.update_app_title
import networkhelm.app.shared.generated.resources.update_app_unavailable
import networkhelm.app.shared.generated.resources.update_app_unsafe
import networkhelm.app.shared.generated.resources.update_app_warning

@Composable
internal fun AppUpdateDialog(updates: AppUpdates, onClose: () -> Unit) {
    val palette = Theme.palette
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val language = LocalLocale.current.language
    val latest = updates.latest
    val store = updates.store
    val play = updates.play
    val progress = updates.progress
    var download by remember { mutableStateOf<Job?>(null) }
    var linkFailed by remember { mutableStateOf(false) }
    fun open(url: String) {
        linkFailed = try {
            links.openUri(url)
            false
        } catch (e: Exception) {
            true
        }
    }
    LaunchedEffect(updates) {
        if (updates.canCheck && latest == null) updates.check(manual = true)
    }
    Box(Modifier.fillMaxSize().scrim(palette.workspace.copy(alpha = 0.6f), onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 720.dp).heightIn(max = 660.dp).padding(12.dp).dialogPanel(14.dp).testTag("app-updates"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.update_app_title), Modifier.weight(1f), style = Theme.type.strong)
                IconButton(Lucide.X, stringResource(Res.string.about_close), onClose, Modifier.testTag("updates-close"))
            }
            if (store == null) {
                TabStrip(listOf("Stable", "Testing"), if (updates.testing) 1 else 0, { index ->
                    if (progress == null) scope.launch { updates.select(index == 1) }
                })
            }
            key(latest, updates.testing) {
                ScrollArea(Modifier.weight(1f, fill = store == null).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (store == null) Text(stringResource(if (updates.testing) Res.string.update_app_testing else Res.string.update_app_stable), color = palette.muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(stringResource(Res.string.update_app_installed, appVersion))
                        if (latest != null) {
                            Text(stringResource(Res.string.update_app_latest, latest.version), color = palette.accent, style = Theme.type.strong)
                        }
                        if (updates.playAvailable) play?.versionCode?.let {
                            Text(stringResource(Res.string.update_app_play_build, it.toString()), color = palette.accent)
                        }
                    }
                    when {
                        store != null -> {
                            if (play == null) Text(stringResource(Res.string.update_app_store_hint, store.label))
                            else if (play.status == PlayStatus.Idle) Text(stringResource(Res.string.update_app_play_none))
                        }
                        updates.checking -> Text(stringResource(Res.string.update_app_checking))
                        updates.failed -> Text(stringResource(Res.string.update_app_unavailable), color = palette.danger)
                        latest == null -> Text(stringResource(Res.string.update_app_empty))
                        else -> {
                            if (updates.newer == null) Text(stringResource(Res.string.update_app_current))
                            if (updates.asset != null) Text(stringResource(Res.string.update_app_warning), color = palette.muted, style = Theme.type.small)
                            val missing = stringResource(Res.string.update_app_missing)
                            val text = remember(latest, language, missing) { latest.notes(language).ifBlank { missing } }
                            if (!text.startsWith('#')) Text(stringResource(Res.string.update_app_notes), style = Theme.type.strong)
                            val notes = remember(text) {
                                buildAnnotatedString {
                                    text.lineSequence().forEachIndexed { index, line ->
                                        if (index > 0) append('\n')
                                        if (line.startsWith('#') && line.dropWhile { it == '#' }.startsWith(' ')) {
                                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                                                append(line.trimStart('#', ' '))
                                            }
                                        } else append(line)
                                    }
                                }
                            }
                            Selectable(Modifier.fillMaxWidth()) {
                                Text(notes, Modifier.testTag("update-notes"))
                            }
                        }
                    }
                }
            }
            val result = if (linkFailed) InstallResult.Failed else updates.result
            when (play?.status) {
                PlayStatus.Checking -> Text(stringResource(Res.string.update_app_checking), color = palette.muted)
                PlayStatus.Starting, PlayStatus.Installing -> Text(stringResource(Res.string.update_app_installing))
                PlayStatus.Downloading -> {
                    val percent = play.percent
                    Text(if (percent == null) stringResource(Res.string.update_app_play_pending)
                        else stringResource(Res.string.update_app_progress, "$percent%"))
                }
                PlayStatus.Ready -> Text(stringResource(Res.string.update_app_play_ready), color = palette.accent)
                PlayStatus.Failed -> Text(stringResource(Res.string.update_app_play_failed), color = palette.danger)
                else -> Unit
            }
            if (linkFailed && store != null) {
                Text(stringResource(Res.string.update_app_store_failed, store.label), color = palette.danger)
            } else if (result != null) {
                val message = when (result) {
                    InstallResult.Opened -> Res.string.update_app_opened
                    InstallResult.Saved -> Res.string.update_app_saved
                    InstallResult.Permission -> Res.string.update_app_permission
                    InstallResult.Unverified -> Res.string.update_app_unsafe
                    InstallResult.Failed -> Res.string.update_app_failed
                }
                Text(stringResource(message), color = if (result == InstallResult.Failed || result == InstallResult.Unverified) palette.danger else palette.muted)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (progress == 100) {
                    Text(stringResource(Res.string.update_app_installing))
                } else if (progress != null) {
                    Text(stringResource(Res.string.update_app_progress, "$progress%"))
                    Button(stringResource(Res.string.update_app_cancel), { download?.cancel() })
                } else {
                    if (play?.status == PlayStatus.Available) {
                        Button(stringResource(Res.string.update_app_play), play::start, Modifier.testTag("play-update"), primary = true)
                    } else if (play?.status == PlayStatus.Ready) {
                        Button(stringResource(Res.string.update_app_play_install), play::complete, Modifier.testTag("play-install"), primary = true)
                    } else if (store != null && (play == null || play.status == PlayStatus.Idle || play.status == PlayStatus.Failed)) {
                        Button(stringResource(Res.string.update_app_store, store.label), { open(store.url) }, Modifier.testTag("update-store"), primary = true)
                    } else if (updates.asset != null) {
                        Button(stringResource(if (updates.manual) Res.string.update_app_download_file else Res.string.update_app_download), {
                            linkFailed = false
                            download = scope.launch { updates.install() }
                        }, Modifier.testTag("update-install"), enabled = !updates.checking, primary = true)
                    }
                    if (store == null) {
                        Button(stringResource(Res.string.update_app_github), {
                            open(latest?.url ?: "https://github.com/vasmarfas/networkhelm/releases")
                        }, Modifier.testTag("update-github"))
                    }
                    if (updates.canCheck && !updates.playAvailable) {
                        Button(stringResource(Res.string.update_app_check), {
                            linkFailed = false
                            scope.launch { updates.check(manual = true) }
                        }, Modifier.testTag("update-refresh"), enabled = !updates.checking && play?.status != PlayStatus.Checking)
                    }
                }
            }
        }
    }
}
