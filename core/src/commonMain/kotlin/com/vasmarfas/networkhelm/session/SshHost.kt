package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.model.LinkState
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.SafeModeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.matches
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.KeptSsh
import com.vasmarfas.networkhelm.ssh.SshAuth
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.ssh.connectSshTrusted
import com.vasmarfas.networkhelm.transport.ByteStream
import com.vasmarfas.networkhelm.transport.RequestOutcomeUnknownException
import com.vasmarfas.networkhelm.transport.TrustPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlin.io.encoding.Base64
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class SshHostSession(
    override val ssh: SshSession,
    override val device: DeviceInfo,
    private val linux: Boolean = false,
    private val pollInterval: Duration = 3.seconds,
    private val time: TimeSource = TimeSource.Monotonic,
    val password: String? = null,
    // a new login with the address and the credentials of the session, closed at once
    login: (suspend () -> Unit)? = null,
) : DeviceSession {
    override val capabilities = Capabilities(
        subscriptions = false,
        streamingCommands = linux,
        cancel = false,
        safeMode = SafeModeKind.None,
        terminal = true,
        files = true,
        export = false,
        menuContents = false,
    )
    override val safeMode: SafeMode? = null
    override val link: Flow<LinkState> get() = ssh.status ?: super.link

    private val host = LinuxHost(ssh, password, login, time)
    private val files = HostFiles(ssh)
    private val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    // the rows a table that shows its commands gave last, for the command of an edit of one of them
    private val seen = MutableStateFlow<Map<String, List<Item>>>(emptyMap())

    private suspend fun table(path: MenuPath): HostTable? = if (linux) host.tables[path.toString()]?.takeIf { it.present() } else null

    override val structure: Flow<Unit> get() = if (linux) host.toolsChanged else emptyFlow()

    override fun hostCommand(path: MenuPath, kind: EditKind, ids: List<String>, values: Map<String, String?>): String? {
        val shown = (if (linux) host.tables[path.toString()]?.shown else null) ?: return null
        // a value the host would refuse, as a form half filled in has, makes no command yet
        return try {
            shown(kind, ids, emptied(values), seen.value[path.toString()].orEmpty().filter { it.id in ids })
        } catch (e: DeviceException) {
            null
        }
    }

    override suspend fun describe(path: MenuPath): MenuSchema = schema(path, full = true)

    // the menu and the kinds of the tabs need no types of the fields, which a table reads from the host
    override suspend fun outline(path: MenuPath): MenuSchema = schema(path, full = false)

    private suspend fun schema(path: MenuPath, full: Boolean): MenuSchema = calls {
        val prefix = if (path == MenuPath.Root) "" else "$path/"
        val children = buildSet {
            if (path == MenuPath.Root) add(FILES.toString())
            if (linux) for ((key, source) in host.tables) {
                if (!key.startsWith(prefix)) continue
                val child = key.substring(prefix.length).substringBefore('/')
                if (child !in this && source.present()) add(child)
            }
        }.sorted()
        val table = if (path == FILES) null else table(path)
        when {
            path == FILES -> MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "remove"), FILE_FIELDS.map { Argument(it, ValueType.Text(), readOnly = true) })
            table != null -> {
                val readOnly = path == ConnectionPage.path && "conntrack" !in host.tools()
                val typed = if (full && !readOnly) table.arguments() else emptyList()
                MenuSchema(
                    path, if (table.settings) NodeKind.Settings else NodeKind.List, children,
                    listOf("print") + listOfNotNull("add".takeIf { table.add != null }, "set".takeIf { table.set != null && !readOnly }, "remove".takeIf { table.remove != null && !readOnly }, "move".takeIf { table.move != null }) + table.commands.filter { !full || table.offers(it) } + table.streams.keys,
                    table.fields.map { field -> typed.firstOrNull { it.name == field } ?: Argument(field, ValueType.Text(), readOnly = true) } + typed.filter { it.name !in table.fields },
                )
            }
            children.isNotEmpty() || path == MenuPath.Root -> MenuSchema(path, NodeKind.Directory, children, emptyList(), emptyList())
            else -> throw DeviceException(ErrorCategory.MissingItem, "$path is not on this host")
        }
    }

    // what needs root is read seldom, so sudo does not fill the log of the host, and again at once after a change made here
    override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
        val table = if (path == FILES) null else calls { table(path) } ?: throw DeviceException(ErrorCategory.MissingItem, "$path is not on this host")
        // the form of one element of a table that reads an element by itself polls that element alone
        val one = (filter as? Filter.Equals)?.takeIf { it.property == ".id" }?.value
        val item = table?.item
        val page = if (linux && path == ConnectionPage.path) ConnectionPage.from(filter) else null
        val rows = if (page != null) polledSnapshots(pollInterval, changed) {
            calls { host.connections.page(page) }
        } else polled(if (table?.slow == true) SLOW else pollInterval, changed) {
            if (item != null && one != null) calls { listOfNotNull(item(one)) } else calls { read(path) }.filter { filter?.matches(it) != false }
        }
        emitAll(if (linux && path == ConnectionPage.path) host.connections.followed(page, rows) else rows)
    }.outliving(ssh.status)

    override suspend fun get(path: MenuPath, id: String?, properties: List<String>?): Item? = if (linux || path == FILES) calls {
        val item = if (path == FILES) null else table(path)?.item
        if (item != null && id != null) item(id) else read(path).firstOrNull { id == null || it.id == id }
    } else null

    override suspend fun count(path: MenuPath, filter: Filter?): Int {
        if (linux && path == ConnectionPage.path) {
            ConnectionPage.from(filter)?.let { page -> return calls { host.connections.count(page) } }
        }
        return if (linux || path == FILES) calls { read(path).count { filter?.matches(it) != false } } else 0
    }

    private suspend fun read(path: MenuPath): List<Item> {
        if (path == FILES) return files.read()
        val table = table(path) ?: throw DeviceException(ErrorCategory.MissingItem, "$path is not on this host")
        return table.read().also { rows -> if (table.shown != null) seen.update { it + (path.toString() to rows) } }
    }

    override suspend fun add(path: MenuPath, values: Map<String, String>): String = changing { (writable(path).add ?: throw readOnly(path))(values) }

    override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) {
        changing { (writable(path).set ?: throw readOnly(path))(id, emptied(changes)) }
    }

    override suspend fun remove(path: MenuPath, ids: List<String>) {
        if (path == FILES) calls { files.remove(ids) } else changing { (writable(path).remove ?: throw readOnly(path))(ids) }
    }

    override suspend fun move(path: MenuPath, ids: List<String>, before: String?) {
        changing { (writable(path).move ?: throw readOnly(path))(ids, before) }
    }

    override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> = flow {
        if (linux && path.toString() == "interface" && command == "monitor-traffic") {
            emitAll(traffic(arguments))
            return@flow
        }
        val table = calls { table(path) }
        table?.streams?.get(command)?.let { stream ->
            emitAll(stream(arguments).onCompletion { changed.tryEmit(Unit) })
            return@flow
        }
        val action = table?.takeIf { command in it.commands }?.run ?: throw DeviceException(ErrorCategory.MissingItem, "$path/$command is not on this host")
        changing { action(command, arguments) }.forEach { emit(it) }
    }

    private fun traffic(arguments: Map<String, String>): Flow<Item> = flow {
        val wanted = arguments["interface"].orEmpty().split(',').filter { it.isNotEmpty() }
        var before: Pair<Map<String, List<Long>>, TimeMark>? = null
        var round = 0
        while (true) {
            val now = calls { host.traffic() }
            before?.let { (then, at) ->
                val seconds = at.elapsedNow().inWholeMilliseconds / 1000.0
                for (name in wanted) {
                    val counters = now[name] ?: continue
                    val previous = then[name] ?: continue
                    fun rate(i: Int, scale: Int) = if (seconds > 0) "${((counters[i] - previous[i]).coerceAtLeast(0) * scale / seconds).toLong()}" else "0"
                    emit(Item("", mapOf(
                        "name" to name, "rx-bits-per-second" to rate(0, 8), "tx-bits-per-second" to rate(1, 8), "rx-packets-per-second" to rate(2, 1),
                        "tx-packets-per-second" to rate(3, 1), ".section" to "$round",
                    )))
                }
                round++
            }
            before = now to time.markNow()
            delay(1.seconds)
        }
    }

    override suspend fun export(path: MenuPath): String = throw readOnly(path)

    override fun close() = ssh.close()

    private suspend fun writable(path: MenuPath) = calls { table(path) } ?: throw readOnly(path)

    // an edit that lost the connection may have been done, and a repeat could do it twice
    private suspend fun <T> changing(block: suspend () -> T): T = try {
        calls { block() }
    } catch (e: DeviceException) {
        throw if (e.message == LINK_LOST) RequestOutcomeUnknownException(e) else e
    } finally {
        changed.tryEmit(Unit)
    }

    private fun readOnly(path: MenuPath) = DeviceException(
        ErrorCategory.Unsupported,
        if (linux) "$path of this host cannot be changed here" else "only the files of a host reached over SSH alone can be changed here",
    )

    private suspend fun <T> calls(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: DeviceException) {
        throw e
    } catch (e: Exception) {
        throw DeviceException(ErrorCategory.ConnectionLost, e.message ?: e::class.simpleName.orEmpty(), e)
    }

    private companion object {
        val FILES = MenuPath.parse("file")
        val FILE_FIELDS = listOf("name", "type", "size", "last-modified")
        val SLOW = 30.seconds
    }
}

// the password of the login, given with a key as well, is what sudo asks for
suspend fun connectSshHost(host: String, port: Int, user: String, auth: SshAuth, trust: TrustPolicy, password: String? = (auth as? SshAuth.Password)?.password): SshHostSession {
    val ssh = KeptSsh.open { connectSshTrusted(host, port, user, auth, trust) }
    stage(Stage.Device)
    val uname = try {
        ssh.exec("uname -snrm").takeIf { it.exitStatus == 0 }?.output?.trim()?.split(' ').orEmpty()
    } catch (e: Exception) {
        ssh.close()
        throw e
    }
    val named = uname.size >= 4
    val linux = named && uname[0] == "Linux"
    val session = if (linux) {
        try {
            posixSsh(ssh)
        } catch (e: Exception) {
            ssh.close()
            throw e
        }
    } else {
        ssh
    }
    val device = DeviceInfo(
        Platform.Ssh,
        if (named) uname[1] else host,
        if (named) uname[0] + " " + uname[2] else "",
        if (named) uname.last() else "",
        "",
        emptySet(),
        setOf("read", "write"),
    )
    return SshHostSession(session, device, linux = linux, password = password) { connectSshTrusted(host, port, user, auth, trust).close() }
}

// non-POSIX login shells (fish, zsh, tcsh, nushell) differ in syntax, word splitting or single-quote escaping, so exec and process go
// through /bin/sh with the command carried in base64 while shell(), sftp() and forward() stay on the login itself
internal class PosixSsh(private val ssh: SshSession) : SshSession by ssh {
    override suspend fun exec(command: String): ExecResult = ssh.exec(wrapPosix(command))

    override suspend fun exec(command: String, input: String): ExecResult = ssh.exec(wrapPosix(command), input)

    override suspend fun process(command: String): ByteStream = ssh.process(wrapPosix(command))
}

internal fun wrapPosix(command: String): String =
    "/bin/sh -c '_nh=\$(printf %s \"\$1\" | base64 -d) || exit 1; shift; eval \" \$_nh\"' _ '${Base64.encode(command.encodeToByteArray())}'"

internal suspend fun posixSsh(ssh: SshSession): SshSession {
    val probe = ssh.exec(POSIX_PROBE)
    if (probe.exitStatus == 0 && probe.output.trim() == POSIX_MARK) return ssh
    val check = ssh.exec(wrapPosix("echo $POSIX_MARK"))
    return if (check.exitStatus == 0 && check.output.lines().any { it.trim() == POSIX_MARK }) PosixSsh(ssh) else ssh
}

private const val POSIX_MARK = "nh_posix"
private const val POSIX_PROBE = $$"""_nh='a b'; set -- $_nh; [ $# = 2 ] && [ -z "${ZSH_VERSION:-}" ] && echo """ + POSIX_MARK
