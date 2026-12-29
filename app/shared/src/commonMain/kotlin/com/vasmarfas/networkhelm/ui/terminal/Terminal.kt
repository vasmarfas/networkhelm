package com.vasmarfas.networkhelm.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Code
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.PanelLeft
import com.composables.icons.lucide.PanelRight
import com.composables.icons.lucide.RotateCw
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.app.LocalAppSettings
import com.vasmarfas.networkhelm.app.LocalSettings
import com.vasmarfas.networkhelm.app.LocalSnippets
import com.vasmarfas.networkhelm.app.Snippet
import com.vasmarfas.networkhelm.app.Snippets
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.ssh.TerminalSession
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.LocalCompact
import com.vasmarfas.networkhelm.ui.kit.LocalCopyNotice
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.ToolbarButton
import com.vasmarfas.networkhelm.ui.kit.copyClipboard
import com.vasmarfas.networkhelm.ui.kit.readText
import com.vasmarfas.networkhelm.ui.main.ActionsMenu
import com.vasmarfas.networkhelm.ui.main.deviceMessage
import com.vasmarfas.networkhelm.ui.theme.Palette
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.ThemeIcon
import com.vasmarfas.networkhelm.ui.theme.evaPanel
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import networkhelm.app.shared.generated.resources.snippets_panel_left
import networkhelm.app.shared.generated.resources.snippets_panel_right
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.link_closed
import networkhelm.app.shared.generated.resources.link_lost
import networkhelm.app.shared.generated.resources.list_paste_failed
import networkhelm.app.shared.generated.resources.snippets_edit
import networkhelm.app.shared.generated.resources.snippets_panel
import networkhelm.app.shared.generated.resources.snippets_title
import networkhelm.app.shared.generated.resources.ssh_denied
import networkhelm.app.shared.generated.resources.ssh_refused
import networkhelm.app.shared.generated.resources.ssh_timeout
import networkhelm.app.shared.generated.resources.telnet_address
import networkhelm.app.shared.generated.resources.telnet_connect
import networkhelm.app.shared.generated.resources.terminal_failed
import networkhelm.app.shared.generated.resources.terminal_key_ctrl_c
import networkhelm.app.shared.generated.resources.terminal_key_down
import networkhelm.app.shared.generated.resources.terminal_key_esc
import networkhelm.app.shared.generated.resources.terminal_key_left
import networkhelm.app.shared.generated.resources.terminal_key_right
import networkhelm.app.shared.generated.resources.terminal_key_tab
import networkhelm.app.shared.generated.resources.terminal_key_up
import networkhelm.app.shared.generated.resources.terminal_opening
import networkhelm.app.shared.generated.resources.terminal_reopen
import networkhelm.app.shared.generated.resources.terminal_root

val LocalTerminal = staticCompositionLocalOf<(@Composable (ShellChannel, Modifier) -> Unit)?> { null }

internal expect val terminalScrollback: Boolean
internal expect val supportsCopyOnSelect: Boolean

@Composable
internal fun terminalPaste(send: (String) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val clipboard = copyClipboard()
    val notice = LocalCopyNotice.current
    return {
        scope.launch {
            val text = try {
                clipboard.readText()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice?.show(getString(Res.string.list_paste_failed))
                return@launch
            }
            if (!text.isNullOrEmpty()) send(text)
        }
    }
}

@Composable
internal fun terminalPalette(): Palette {
    val palette = Theme.palette
    if (!evangelionActive()) return palette
    return remember(palette) { palette.copy(text = palette.accent, surface = palette.workspace) }
}

// the consoles of the terminal windows of a router, by window: a console stays open while the tab of another router is shown
// and goes with its window, with Reopen and with the session
class Consoles {
    private val kept = HashMap<Long, KeptShell>()

    internal fun of(id: Long, ssh: TerminalSession): KeptShell? = kept[id]?.takeIf { it.ssh === ssh && !it.cut }

    // the console of RouterOS keeps a line typed before its prompt and drops the Enter, so there the line waits for the prompt
    internal suspend fun open(id: Long, ssh: TerminalSession, startup: String?, atPrompt: Boolean = false): KeptShell {
        of(id, ssh)?.let { return it }
        close(id)
        val opened = KeptShell(ssh.shell("xterm-256color", 120, 40), ssh, startup.takeIf { atPrompt }, waits = atPrompt)
        kept[id] = opened
        if (!atPrompt) startup?.let { opened.write("$it\r".encodeToByteArray()) }
        return opened
    }

    // the consoles still open, for a snippet typed into every one of them
    internal val open: List<KeptShell> get() = kept.values.filter { !it.cut }

    fun close(id: Long) {
        kept.remove(id)?.close()
    }

    fun closeAll() {
        kept.keys.toList().forEach(::close)
    }
}

// sudo: the password of the login for the button that makes the console root, empty when the host did not get one; null, no button
@Composable
// snippet: typed once the console shows its prompt, for a terminal opened from the panel of connections
fun TerminalView(
    ssh: TerminalSession,
    consoles: Consoles,
    id: Long,
    startup: String? = null,
    sudo: String? = null,
    atPrompt: Boolean = false,
    snippet: Snippet? = null,
    onSnippet: () -> Unit = {},
    terminal: @Composable (ShellChannel, Modifier) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val shell by produceState(consoles.of(id, ssh)?.let { Result.success(it) }, ssh, attempt) {
        value = try {
            Result.success(consoles.open(id, ssh, startup, atPrompt))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    val result = shell
    val snippets = LocalSnippets.current
    val opened = result?.getOrNull()
    val typed by rememberUpdatedState(onSnippet)
    LaunchedEffect(opened, snippet) {
        if (opened == null || snippet == null) return@LaunchedEffect
        opened.prompt.await()
        typeSnippet(opened, snippet.text, snippet.keys)
        typed()
    }
    val reopen: () -> Unit = {
        consoles.close(id)
        attempt++
    }
    when {
        result == null -> Note(stringResource(Res.string.terminal_opening))
        result.isFailure -> {
            val e = result.exceptionOrNull()
            Failure(stringResource(Res.string.terminal_failed, e?.let { sshFailure(it, (ssh as? SshSession)?.canForward == true) }?.let { stringResource(it) } ?: deviceMessage(e?.message.orEmpty())), reopen)
        }
        result.getOrThrow().cut -> Failure(stringResource(Res.string.link_closed), reopen)
        snippets == null -> Console(result.getOrThrow(), terminal)
        else -> SnippetTerminal(snippets, result.getOrThrow(), sudo, reopen, terminal)
    }
}

@Composable
private fun Console(channel: KeptShell, terminal: @Composable (ShellChannel, Modifier) -> Unit) {
    val palette = Theme.palette
    val frame = if (!evangelionActive()) Modifier else {
        Modifier.background(palette.workspace).border(1.dp, palette.line).drawBehind {
            val line = Size(minOf(36.dp.toPx(), size.width / 4), 2.dp.toPx())
            drawRect(palette.accent, size = line)
            drawRect(palette.accent, Offset(size.width - line.width, size.height - line.height), line)
        }.padding(4.dp)
    }
    key(channel) { terminal(channel, Modifier.fillMaxSize().then(frame)) }
}

// the panel of snippets stands beside the console on the side and at the width the settings of the device keep
@Composable
private fun SnippetTerminal(snippets: Snippets, channel: KeptShell, sudo: String?, onReopen: () -> Unit, terminal: @Composable (ShellChannel, Modifier) -> Unit) {
    val settings = LocalSettings.current
    val store = LocalAppSettings.current
    val scope = rememberCoroutineScope()
    // a snippet with pauses is typed to its end before the next one starts
    val typing = remember { Mutex() }
    var editing by remember { mutableStateOf(false) }
    var width by remember(settings.snippetPanelWidth) { mutableStateOf(settings.snippetPanelWidth?.dp ?: PANEL_WIDTH) }
    val shown = settings.snippetPanel
    val left = settings.snippetPanelLeft
    // the console takes the keys again after a snippet, so the next Enter answers it and does not type the snippet once more
    val console = remember { FocusRequester() }
    val side = stringResource(if (left) Res.string.snippets_panel_right else Res.string.snippets_panel_left)
    val edit = stringResource(Res.string.snippets_edit)
    val send: (Snippet) -> Unit = { snippet ->
        scope.launch { typing.withLock { typeSnippet(channel, snippet.text, snippet.keys) } }
        console.requestFocus()
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SnippetBar(snippets, channel, onReopen, sudo, shown, left, send, { scope.launch { store?.arrange { it.copy(snippetPanel = !it.snippetPanel) } } }) { editing = true }
            if (LocalCompact.current) KeysBar(channel)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val most = maxOf(PANEL_LEAST, maxWidth / 2)
                val bound by rememberUpdatedState(most)
                val panel = @Composable {
                    SnippetPanel(
                        snippets,
                        send,
                        listOf(
                            side to { scope.launch { store?.arrange { it.copy(snippetPanelLeft = !it.snippetPanelLeft) } } },
                            edit to { editing = true },
                        ),
                        Modifier.width(width.coerceIn(PANEL_LEAST, most)).fillMaxHeight(),
                    )
                }
                val edge = @Composable {
                    PanelEdge({ moved -> width = (width.coerceIn(PANEL_LEAST, bound) + if (left) moved else -moved).coerceIn(PANEL_LEAST, bound) }) {
                        scope.launch { store?.arrange { it.copy(snippetPanelWidth = width.value) } }
                    }
                }
                Row(Modifier.fillMaxSize()) {
                    if (shown && left) {
                        panel()
                        edge()
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().focusRequester(console).focusGroup()) {
                        Console(channel, terminal)
                    }
                    if (shown && !left) {
                        edge()
                        panel()
                    }
                }
            }
        }
        if (editing) SnippetLibrary(snippets) { editing = false }
    }
}

private val telnetAddress = Regex("[A-Za-z0-9.:_%\\[\\]-]+")

class TelnetCall(val address: String, val mac: Boolean)

// the router connects: the address goes to its own telnet client, as the Telnet window of WinBox does; a call connects at once
@Composable
fun TelnetView(ssh: SshSession, consoles: Consoles, id: Long, terminal: @Composable (ShellChannel, Modifier) -> Unit, call: TelnetCall? = null) {
    val address = remember { TextFieldState(call?.address.orEmpty()) }
    var target by remember { mutableStateOf(call?.address?.takeIf { telnetAddress.matches(it) }) }
    val started = target
    // a console the window kept is already connected
    if (started != null || consoles.of(id, ssh) != null) {
        TerminalView(ssh, consoles, id, "${if (call?.mac == true) "/tool mac-telnet" else "/system telnet"} ${started.orEmpty()}", atPrompt = true, terminal = terminal)
        return
    }
    val typed = address.text.toString().trim()
    val valid = telnetAddress.matches(typed)
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.telnet_address), style = Theme.type.strong)
            TextField(
                address,
                Modifier.weight(1f).testTag("telnet-address").onPreviewKeyEvent { event ->
                    val enter = event.type == KeyEventType.KeyDown && (event.key == Key.Enter || event.key == Key.NumPadEnter)
                    if (enter && valid) target = typed
                    enter
                },
                mono = true,
            )
        }
        Button(stringResource(Res.string.telnet_connect), { target = typed }, Modifier.testTag("telnet-connect"), enabled = valid, primary = true)
    }
}

// only SSH opens a connection of its own, and only it forwards ports: the console of the WinBox port and of MAC-Telnet goes over the connection of the session and fails with it
internal fun sshFailure(e: Throwable, own: Boolean = true): StringResource? {
    val causes = generateSequence(e) { it.cause }.mapNotNull { it::class.simpleName }.toList()
    val unreached = "ConnectException" in causes || "SocketTimeoutException" in causes
    return when {
        !own -> Res.string.link_lost.takeIf { unreached || e is DeviceException && e.category == ErrorCategory.ConnectionLost }
        e is DeviceException && e.category == ErrorCategory.PermissionDenied -> Res.string.ssh_denied
        "ConnectException" in causes -> Res.string.ssh_refused
        "SocketTimeoutException" in causes -> Res.string.ssh_timeout
        else -> null
    }
}

// the menu lists the snippets under the paths of their folders, those outside folders first
@Composable
private fun SnippetBar(
    snippets: Snippets,
    channel: KeptShell,
    onReopen: () -> Unit,
    sudo: String?,
    panel: Boolean,
    left: Boolean,
    onSend: (Snippet) -> Unit,
    onPanel: () -> Unit,
    onEdit: () -> Unit,
) {
    val all by snippets.all.collectAsState()
    val scope = rememberCoroutineScope()
    val edit = stringResource(Res.string.snippets_edit)
    // the folders open, the snippets under them indented, as in the panel
    val items = snippetRows(all, folderPaths(all.map { it.folder }), "")
    Row(
        Modifier.fillMaxWidth().background(Theme.palette.raised).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        ActionsMenu(
            stringResource(Res.string.snippets_title),
            Lucide.Code,
            items + null,
            { it == null || it.snippet != null },
            { it?.snippet?.title ?: it?.folder?.substringAfterLast('/') ?: edit },
            Modifier.testTag("snippets"),
            iconOf = { row -> row?.let { ThemeIcon(if (it.snippet == null) Lucide.Folder else Lucide.Code, null) } },
            indentOf = { it?.depth ?: 0 },
        ) { row ->
            if (row == null) onEdit() else row.snippet?.let(onSend)
        }
        if (evangelionActive() && !LocalCompact.current) {
            Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                val grid = channel.grid
                Text(
                    "xterm-256color  ${grid.width}x${grid.height}",
                    style = Theme.type.mono,
                    color = Theme.palette.accent,
                    singleLine = true,
                )
            }
        }
        Row {
            ToolbarButton(stringResource(Res.string.snippets_panel), if (left) Lucide.PanelLeft else Lucide.PanelRight, onPanel, Modifier.testTag("snippets-panel"), active = panel, iconOnly = true)
            if (sudo != null) {
                ToolbarButton(stringResource(Res.string.terminal_root), Lucide.KeyRound, { scope.launch { channel.elevate(sudo) } }, Modifier.testTag("terminal-root"), iconOnly = true)
            }
            ToolbarButton(stringResource(Res.string.terminal_reopen), Lucide.RotateCw, onReopen, Modifier.testTag("terminal-reopen"), iconOnly = true)
        }
    }
}

@Composable
private fun KeysBar(channel: KeptShell) {
    val scope = rememberCoroutineScope()
    fun send(text: String) {
        scope.launch { channel.write(text.encodeToByteArray()) }
    }
    Row(
        Modifier.fillMaxWidth().background(Theme.palette.raised).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        KeyButton("key-tab", Res.string.terminal_key_tab, label = "Tab") { send("\t") }
        KeyButton("key-esc", Res.string.terminal_key_esc, label = "Esc") { send("\u001b") }
        KeyButton("key-up", Res.string.terminal_key_up, icon = Lucide.ArrowUp) { send(channel.modes.cursorKey('A')) }
        KeyButton("key-down", Res.string.terminal_key_down, icon = Lucide.ArrowDown) { send(channel.modes.cursorKey('B')) }
        KeyButton("key-left", Res.string.terminal_key_left, icon = Lucide.ArrowLeft) { send(channel.modes.cursorKey('D')) }
        KeyButton("key-right", Res.string.terminal_key_right, icon = Lucide.ArrowRight) { send(channel.modes.cursorKey('C')) }
        KeyButton("key-ctrl-c", Res.string.terminal_key_ctrl_c, label = "Ctrl+C") { send("\u0003") }
    }
}

@Composable
private fun KeyButton(tag: String, description: StringResource, label: String? = null, icon: ImageVector? = null, onClick: () -> Unit) {
    val text = stringResource(description)
    val described = if (label != null) Modifier.semantics { contentDescription = text } else Modifier
    ToolbarButton(label ?: text, icon, onClick, Modifier.testTag(tag).then(described), iconOnly = icon != null)
}

@Composable
private fun Note(text: String) {
    val palette = Theme.palette
    Box(Modifier.fillMaxSize().padding(12.dp)) {
        if (evangelionActive()) Text(text, Modifier.evaPanel(palette).padding(10.dp), style = Theme.type.mono, color = palette.accent)
        else Text(text, color = palette.muted)
    }
}

@Composable
private fun Failure(text: String, onRetry: () -> Unit) {
    val palette = Theme.palette
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (evangelionActive()) Text(text, Modifier.evaPanel(palette, palette.danger, hazard = true).padding(12.dp), style = Theme.type.mono, color = palette.danger)
        else Text(text, color = palette.muted)
        Button(stringResource(Res.string.terminal_reopen), onRetry, Modifier.testTag("terminal-reopen"))
    }
}

// the terminals read and type in effects that catch nothing, so a console cut off under them would end the app; the window says so instead
// waits: the console of RouterOS, which takes what is typed before its first prompt only in part
internal class KeptShell(private val shell: ShellChannel, val ssh: TerminalSession, @Volatile private var typed: String? = null, waits: Boolean = false) : ShellChannel by shell {
    val prompt = CompletableDeferred<Unit>().apply { if (!waits) complete(Unit) }

    var cut by mutableStateOf(false)
        private set
    var grid by mutableStateOf(IntSize(120, 40))
        private set

    override fun resize(columns: Int, rows: Int) {
        shell.resize(columns, rows)
        grid = IntSize(columns, rows)
    }

    // what the platform keeps to draw the console again when its window comes back, and how it lets it go
    var screen: Any? = null
    var release: () -> Unit = {}

    // the modes the program on the screen set, for the arrows of the keys bar
    val modes = TerminalMouse()

    // whether the console held the keyboard, for its screen in the other layout
    var keyboard = false

    private var closed = false

    // sudo asks with a prompt of its own: the typed line shows it with %u, the question itself with the name of the user
    @Volatile
    private var asking: Pair<String, TimeMark>? = null
    private val heard = StringBuilder()

    suspend fun elevate(password: String) {
        if (password.isNotEmpty()) asking = password to TimeSource.Monotonic.markNow()
        write("sudo -p '$SUDO_PROMPT' -s\r".encodeToByteArray())
    }

    private suspend fun answer(text: String) {
        val (password, since) = asking ?: return
        heard.append(text)
        if (heard.length > 1024) heard.deleteRange(0, heard.length - 256)
        when {
            since.elapsedNow() > 30.seconds -> asking = null
            SUDO_ASKS.containsMatchIn(heard) -> {
                asking = null
                heard.clear()
                write("$password\r".encodeToByteArray())
            }
        }
    }

    private val shown = StringBuilder()

    private suspend fun prompted(text: String) {
        if (prompt.isCompleted) return
        shown.append(text)
        if (shown.length > 1024) shown.deleteRange(0, shown.length - 256)
        if (!ROUTEROS_PROMPT.containsMatchIn(shown.replace(ESCAPES, ""))) return
        shown.clear()
        prompt.complete(Unit)
        typed?.let { line ->
            typed = null
            write("$line\r".encodeToByteArray())
        }
    }

    override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int = try {
        shell.read(buffer, offset, length).also {
            if (it > 0) {
                val text = buffer.decodeToString(offset, offset + it)
                modes.read(text)
                answer(text)
                prompted(text)
            }
            // the screen of a console that has ended is empty
            if (it < 0) cut = true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        cut = true
        -1
    }

    override suspend fun write(bytes: ByteArray) {
        try {
            shell.write(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cut = true
        }
    }

    // the screen closes its process, which comes back here
    override fun close() {
        if (closed) return
        closed = true
        release()
        release = {}
        screen = null
        shell.close()
    }
}

private const val SUDO_PROMPT = "NetworkHelm sudo for %u: "
private val SUDO_ASKS = Regex("NetworkHelm sudo for [^%\\s]+: ")
private val ROUTEROS_PROMPT = Regex("\\][^\\n]*> $")
private val ESCAPES = Regex("\u001b\\[[0-9;?]*[A-Za-z]")
