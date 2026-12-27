package com.vasmarfas.networkhelm.routeros

import com.vasmarfas.networkhelm.model.ABOUT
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
import com.vasmarfas.networkhelm.packs.Pack
import com.vasmarfas.networkhelm.packs.PackNative
import com.vasmarfas.networkhelm.packs.bundledMenu
import com.vasmarfas.networkhelm.packs.bundledPacks
import com.vasmarfas.networkhelm.packs.packName
import com.vasmarfas.networkhelm.routeros.api.ApiClient
import com.vasmarfas.networkhelm.routeros.api.ApiConnectionClosedException
import com.vasmarfas.networkhelm.routeros.api.ApiLink
import com.vasmarfas.networkhelm.routeros.api.ApiTrapException
import com.vasmarfas.networkhelm.routeros.api.RouterOsClient
import com.vasmarfas.networkhelm.routeros.api.RouterOsLink
import com.vasmarfas.networkhelm.routeros.api.TableProgress
import com.vasmarfas.networkhelm.routeros.api.apiQuery
import com.vasmarfas.networkhelm.routeros.api.call
import com.vasmarfas.networkhelm.routeros.api.gone
import com.vasmarfas.networkhelm.routeros.console.ConsoleClient
import com.vasmarfas.networkhelm.routeros.console.Dialect
import com.vasmarfas.networkhelm.routeros.console.LINE_LIMIT
import com.vasmarfas.networkhelm.routeros.console.STATES
import com.vasmarfas.networkhelm.routeros.console.STATING
import com.vasmarfas.networkhelm.routeros.rest.RestClient
import com.vasmarfas.networkhelm.routeros.rest.RestLink
import com.vasmarfas.networkhelm.routeros.schema.InspectSchema
import com.vasmarfas.networkhelm.routeros.schema.MemorySchemaCache
import com.vasmarfas.networkhelm.routeros.schema.PrintSchema
import com.vasmarfas.networkhelm.routeros.schema.SchemaCache
import com.vasmarfas.networkhelm.routeros.schema.decimalScale
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.NativeSide
import com.vasmarfas.networkhelm.session.SafeMode
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.session.keep
import com.vasmarfas.networkhelm.session.peek
import com.vasmarfas.networkhelm.session.rounds
import com.vasmarfas.networkhelm.ssh.SshLink
import com.vasmarfas.networkhelm.ssh.SshService
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.sync.recordId
import com.vasmarfas.networkhelm.transport.RequestOutcomeUnknownException
import com.vasmarfas.networkhelm.uidefs.UiMembers
import com.vasmarfas.networkhelm.uidefs.UiSchema
import com.vasmarfas.networkhelm.uidefs.WebAccess
import com.vasmarfas.networkhelm.uidefs.decodeUiMirrors
import com.vasmarfas.networkhelm.uidefs.decodeUiPacks
import com.vasmarfas.networkhelm.uidefs.encodeUiMirrors
import com.vasmarfas.networkhelm.uidefs.encodeUiPacks
import com.vasmarfas.networkhelm.uidefs.files
import com.vasmarfas.networkhelm.uidefs.loadUiDescriptions
import com.vasmarfas.networkhelm.uidefs.loadUiList
import com.vasmarfas.networkhelm.uidefs.nativeUiFiles
import com.vasmarfas.networkhelm.uidefs.routerFirst
import com.vasmarfas.networkhelm.uidefs.uiInheritedMirrors
import com.vasmarfas.networkhelm.uidefs.uiKnownPaths
import com.vasmarfas.networkhelm.uidefs.uiPacks
import com.vasmarfas.networkhelm.uidefs.uiQueries
import com.vasmarfas.networkhelm.uidefs.uiState
import com.vasmarfas.networkhelm.uidefs.uiWindowPacks
import com.vasmarfas.networkhelm.uidefs.withQueries
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class ReadyWindows(val show: suspend (List<Pack>) -> Unit) : AbstractCoroutineContextElement(ReadyWindows) {
    companion object Key : CoroutineContext.Key<ReadyWindows>
}

class RouterOsSession(
    private val client: RouterOsClient,
    override val device: DeviceInfo,
    override val capabilities: Capabilities,
    override val ssh: SshSession? = null,
    schemaCache: SchemaCache = MemorySchemaCache(),
    private val pollInterval: Duration = 1.seconds,
    private val scope: CoroutineScope? = null,
    private val web: WebAccess? = null,
    native: NativeSide? = null,
) : DeviceSession {

    internal val dialect get() = (client as? ConsoleClient)?.dialect
    private val nativeWindows = NativeWindows(native, ::nativePort, pollInterval)
    private val sharedNative = native?.sessionPort != null && client is ConsoleClient

    // the menus whose window of the WinBox port the console disagreed with, the fields each one was checked on,
    // and those whose hidden rows the console was seen to hide
    private val mirrorsRefused = MutableStateFlow(emptySet<String>())
    private val mirrorsChecked = MutableStateFlow(emptyMap<String, Set<String>>())
    private val mirrorsHiding = MutableStateFlow(emptySet<String>())
    // the rows each menu had at its last whole read, so a small table is not counted by the console before each read
    private val sizes = MutableStateFlow(emptyMap<String, Int>())

    private val build = run {
        val mode = device.deviceMode.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
        "${device.version} ${device.architecture} ${device.packages.sorted().joinToString(",")} ${device.policies.sorted().joinToString(",")} $mode"
    }
    private val inspect = if (capabilities.menuContents) InspectSchema(client, schemaCache, "${device.id.orEmpty()} $build", scope) else null

    // the routers of one build share what their consoles were seen to print, so a menu checked on one is read from its window on the others
    @Volatile
    private var release: TextStore? = null
    @Volatile
    private var released = emptyMap<String, List<Map<String, String>>>()
    private val releaseName = "mirrors-${build.hashCode().toUInt().toString(16)}.json"
    private val releasing = Mutex()

    private val ratesRead = Mutex()
    @Volatile
    private var ratesKept: Pair<TimeMark, Map<String?, Item>>? = null

    private val mirrors = (client as? ConsoleClient)?.let { console ->
        MenuMirrors(nativeWindows, console.dialect == Dialect.Classic, { key -> inspect?.recalled(key) ?: released[key] }) { key, rows ->
            inspect?.remember(key, rows)
            release?.let { store -> releasing.withLock { store.keep(releaseName, encodeAgreements(decodeAgreements(store.read(releaseName)) + (key to rows))) } }
        }
    }

    private val unstated = (client as? ConsoleClient)?.takeIf { it.dialect == Dialect.Serialize && RouterOsVersion.parse(device.version)?.let { version -> version < STATING } == true }

    // how many times each menu was changed, so that its list is read again at once, also after a change that fell into a read of it
    private val touched = MutableStateFlow(emptyMap<String, Int>())

    private val printing = PrintSchema(client)

    @Volatile
    private var winBox = false

    @Volatile
    private var ownWindows = false

    internal var forgetLogin: (suspend () -> Unit)? = null
    private var recheck: Job? = null
    @Volatile
    private var rebuild = false

    // a menu described tells the console which of its numbers :serialize gives under a scale and which of its arguments are switches
    private val schema: suspend (MenuPath) -> MenuSchema = inspect?.let { inspect ->
        { path ->
            inspect.describe(path, nativeWindows.typed(path)).also { described ->
                (client as? ConsoleClient)?.let { console ->
                    console.scale(path, described.arguments.mapNotNull { argument -> decimalScale(argument.type)?.let { argument.name to it } }.toMap())
                    console.switches(path, described.arguments.filter { it.type == ValueType.Switch }.mapTo(HashSet()) { it.name })
                }
            }
        }
    } ?: printing::describe
    private val outlined: suspend (MenuPath) -> MenuSchema = inspect?.let { it::outline } ?: printing::outline

    override val safeMode: SafeMode? = client.safeMode?.let(::SafeModeErrors) ?: when {
        capabilities.safeMode == SafeModeKind.ApiSession -> ApiSafeMode(scope)
        capabilities.safeMode == SafeModeKind.SshConsole && ssh != null && scope != null ->
            ConsoleSafeMode(ssh, scope, { count(MenuPath.parse("system/history"), Filter.Equals("floating-undo", "true")) }, pollInterval)
        else -> null
    }

    override suspend fun describe(path: MenuPath): MenuSchema = deviceErrors { nativeSchema(path, lists = true) ?: listedBy(nativeWindows.mirror(path), schema(path)) }

    override suspend fun outline(path: MenuPath): MenuSchema = deviceErrors { nativeSchema(path, lists = false) ?: outlined(path) }

    override suspend fun has(path: MenuPath): Boolean {
        if (nativeWindows.stands(path)) return nativeWindows.spec(path) != null
        if (inspect == null) return super.has(path)
        return try {
            deviceErrors { inspect.has(path) }
        } catch (e: DeviceException) {
            if (e.category != ErrorCategory.MissingItem) throw e
            false
        }
    }

    override fun nativeStands(path: MenuPath) = nativeWindows.stands(path)

    // with the forms from the descriptions a window asks the console little, at its first opening, as WinBox does, and nothing is warmed
    override val warmable: Boolean get() = inspect != null && !(nativeWindows.mirroring || ownWindows)

    override fun winBoxMode(on: Boolean) {
        winBox = on
    }

    override suspend fun ownWindows() = winBox && inspect != null && nativeWindows.usable()

    override suspend fun initialInterfaces(): List<Item> {
        if (!winBox || !ownWindows || client !is ConsoleClient) return emptyList()
        return listedRates(emptyList()).orEmpty().values.filter { !it["name"].isNullOrBlank() }
    }

    override var passwordExpired = client.passwordExpired
        private set

    override suspend fun changePassword(old: String, new: String) {
        deviceErrors { client.call("/password", "=old-password=$old", "=new-password=$new", "=confirm-new-password=$new") }
        passwordExpired = false
    }

    private suspend fun nativeSchema(path: MenuPath, lists: Boolean): MenuSchema? =
        nativeWindows.takeIf { it.stands(path) }?.let { it.schema(path, it.spec(path) ?: throw DeviceException(ErrorCategory.MissingItem, "no window of the native channel at $path"), lists) }

    override suspend fun forgetStructure() {
        rebuild = true
        recheck?.cancelAndJoin()
        nativeWindows.forgetSilent()
        forgetLogin?.invoke()
        inspect?.forget()
        printing.forget()
        mirrors?.forget()
        released = emptyMap()
        mirrorsRefused.value = emptySet()
        mirrorsChecked.value = emptyMap()
        mirrorsHiding.value = emptySet()
        sizes.value = emptyMap()
    }

    override suspend fun packs(store: TextStore?): List<Pack> = deviceErrors {
        release = store?.takeIf { mirrors != null }
        val forced = rebuild
        released = if (forced) emptyMap() else decodeAgreements(release?.peek(releaseName))
        val schema = inspect ?: return@deviceErrors emptyList()
        val natively = nativeWindows.usable()
        // the descriptions come over the WinBox port as WinBox takes them, and from the web server where that port cannot give them
        val native = nativeUiFiles(nativeWindows::resource).takeIf { natively }
        val (listed, detected) = coroutineScope {
            val facts = if (natively) async { nativeWindows.facts() } else null
            val list = native?.let { from -> loadUiList(from)?.let { from to it } }
            list to facts?.await()
        }
        val (described, files) = listed
            ?: web?.let { access -> webPort()?.let { port -> access.files(port) } }?.let { from -> loadUiList(from)?.let { from to it } }
            ?: return@deviceErrors emptyList()
        val running = RouterOsVersion.parse(device.version)
        val windowsOnly = winBox && natively
        val bundled = if (windowsOnly) emptyList() else bundledPacks().values.filter { it.platform == Platform.RouterOs.packName && running?.within(it.since, it.until) != false }
        // ipv6 is part of the main package from RouterOS 7; the other names the descriptions ask for have no known source and stay out
        val facts = detected?.copy(addons = if ((running?.major ?: 0) >= 7) listOf("ipv6") else emptyList())
        // with the forms from the descriptions every window is the router's own, read and written over the WinBox port as WinBox does, and the console is asked nothing
        ownWindows = windowsOnly
        val state = "${device.id.orEmpty()} $build ${uiState(files)} ${encodeUiPacks(bundled).hashCode()} $UI_PACKS $natively $facts $windowsOnly"
        val key = recordId(state)
        val name = "ui-packs-$key.json"
        val mirrorsName = "ui-mirrors-$key.json"
        val verdictsName = "ui-verdicts-$UI_VERDICTS-$key.json"
        suspend fun standing(all: List<Pack>, inherited: Map<String, PackNative>): List<Pack> {
            val known = if (forced) null else store?.peek(verdictsName)?.let(::decodeVerdicts)
            var checked = false
            val preview = currentCoroutineContext()[ReadyWindows]?.takeIf { windowsOnly }
            val early: (suspend (List<Pack>) -> Unit)? = if (preview == null) null else { ready ->
                val shown = withQueries(ready, bundled)
                nativeWindows.keep(shown)
                preview.show(shown)
            }
            val alive = nativeWindows.alive(all, known, early) { fresh ->
                checked = true
                store?.keep(verdictsName, encodeVerdicts(fresh))
            }
            // the windows stand as a check made before found them, and are checked again beside the reads for the next connect
            if (store != null && known != null && !checked) {
                recheck = scope?.launch {
                    // restored windows get the channel before the background checks
                    delay(1.seconds)
                    try {
                        nativeWindows.recheck(all, known)?.let { store.keep(verdictsName, encodeVerdicts(it)) }
                    } catch (e: DeviceException) {
                        // a channel that cannot be asked now leaves the check made before to the next connect
                    }
                }
            }
            // the windows of WinBox keep their queries at their own paths, which the buttons of the windows open, Torch of an interface
            return withQueries(alive, bundled).also {
                nativeWindows.keep(it)
                nativeWindows.inherit(inherited, bundled)
                rebuild = false
            }
        }
        if (forced) {
            store?.keep(name, "")
            store?.keep(verdictsName, "")
        } else store?.peek(name)?.let(::decodeUiPacks)?.let { saved ->
            val mirrors = if (windowsOnly) emptyMap() else store.peek(mirrorsName)?.let(::decodeUiMirrors).orEmpty()
            return@deviceErrors standing(saved, mirrors)
        }
        val descriptions = loadUiDescriptions(described, files, store, device.id)
        val entries = descriptions.entries
        val cache = store?.takeIf { descriptions.complete }
        if (windowsOnly) {
            val packs = uiWindowPacks(entries, facts)
            return@deviceErrors coroutineScope {
                if (cache != null) launch { cache.keep(name, encodeUiPacks(packs)) }
                standing(packs, emptyMap())
            }
        }
        // the walk runs behind the menu, so it gives the console of the router rests as the warming of the windows does: 86 % of a MIPS router for
        // a minute at full speed
        val breather = Breather(WALK_REST)
        val source = object : UiSchema {
            override suspend fun members(path: MenuPath): UiMembers? = breather.taken {
                try {
                    schema.members(path)
                } catch (e: DeviceException) {
                    if (e.category == ErrorCategory.MissingItem) null else throw e
                }
            }

            override suspend fun properties(path: MenuPath): List<String> = breather.taken { schema.properties(path) }
        }
        val known = uiKnownPaths(bundledMenu().items, bundled)
        val queries = if (natively) uiQueries(entries, facts) else emptyList()
        val ready = currentCoroutineContext()[ReadyWindows]
        if (ready != null && queries.isNotEmpty()) {
            val tools = queries.filter { it.hidden && it.menu.firstOrNull() == "Container" }
            if (tools.isNotEmpty()) {
                val containers = entries.filter { it.name == "Container" }
                val first = uiPacks(containers, source, known, natively, facts, bundled, tools = tools)
                if (first.isNotEmpty()) {
                    val alive = nativeWindows.alive(routerFirst(bundled, first) + tools)
                    val shown = withQueries(alive, bundled)
                    nativeWindows.keep(shown)
                    ready.show(shown)
                }
            }
        }
        val packs = routerFirst(bundled, uiPacks(entries, source, known, natively, facts, bundled, tools = queries)) + queries
        val inherited = if (natively) uiInheritedMirrors(entries, source, known, bundled) else emptyMap()
        cache?.keep(mirrorsName, encodeUiMirrors(inherited))
        cache?.keep(name, encodeUiPacks(packs))
        standing(packs, inherited)
    }

    private suspend fun servicePort(name: String, usual: Int): Int? = try {
        client.call("/ip/service/print", "?name=$name", "=.proplist=port,disabled").rows.firstOrNull()?.let { if (it["disabled"] == "true") null else it["port"]?.toIntOrNull() ?: usual } ?: usual
    } catch (e: ApiTrapException) {
        usual
    }

    private suspend fun webPort() = servicePort("www", 80)

    private suspend fun nativePort() = servicePort("winbox", 8291)

    override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> {
        val spec = nativeWindows.spec(path)
        return when {
            nativeWindows.stands(path) -> spec?.let { nativeWindows.list(it, filter, nativeWindows.refresh(path) ?: pollInterval, touched, path.toString()) } ?: flow { throw DeviceException(ErrorCategory.MissingItem, "no window of the native channel at $path") }
            path == RESOURCE && client is ConsoleClient && filter == null && properties != null && resourceNames.containsAll(properties) ->
                resources(client.dialect == Dialect.Classic, client.each { api -> follow(api, path, null, properties) })
            spec?.log == true && filter == null && properties == null -> nativeWindows.lines(spec, client.each { api -> follow(api, path, null, null) }) { count(path, null) }
            spec == null -> client.each { api -> follow(api, path, filter, properties) }
            else -> nativeWindows.joined(client.each { api -> follow(api, path, filter, properties) }, spec)
        }.asDeviceErrors()
    }

    override suspend fun get(path: MenuPath, id: String?, properties: List<String>?): Item? = deviceErrors {
        val spec = nativeWindows.spec(path)
        if (nativeWindows.stands(path)) return@deviceErrors spec?.let { nativeWindows.item(it, id) }
        val mirrored = mirrors?.rows(path, id?.let { Filter.Equals(".id", it) }, properties, null) { ids -> printed(client, path, ids) }
        val item = (mirrored ?: client.call(print(path, properties) + listOfNotNull(id?.let { "?.id=$it" })).rows).firstOrNull()?.let { item(path, it) }
        if (item == null || spec == null) item else nativeWindows.joined(item, spec)
    }

    override suspend fun count(path: MenuPath, filter: Filter?): Int = deviceErrors {
        nativeWindows.takeIf { it.stands(path) }?.let { windows -> return@deviceErrors windows.spec(path)?.let { windows.count(it, filter) } ?: 0 }
        mirrors?.rows(path, filter, emptyList(), null) { ids -> printed(client, path, ids) }?.let { return@deviceErrors it.size }
        val count = client.call(listOf(path.apiCommand("print"), "=count-only=") + filter?.apiQuery().orEmpty()).done["ret"]
        count?.toIntOrNull() ?: throw DeviceException(ErrorCategory.Api, "count-only answered ${count ?: "without a number"}")
    }

    // the rows of a mirrored menu the console prints to check them, the one record of settings whole, or null where it cannot print them now
    private suspend fun printed(api: RouterOsLink, path: MenuPath, ids: List<String>): List<Map<String, String>>? = try {
        api.call(print(path, null) + if (ids.all { it.isEmpty() }) emptyList() else listOf("=from=" + ids.joinToString(","))).rows
    } catch (e: ApiTrapException) {
        null
    }

    // a window of the channel is written through the channel, the other windows through the API
    private fun nativeSpec(path: MenuPath): PackNative? =
        nativeWindows.takeIf { it.stands(path) }?.let { it.spec(path) ?: throw DeviceException(ErrorCategory.MissingItem, "no window of the native channel at $path") }

    override suspend fun add(path: MenuPath, values: Map<String, String>): String = changing {
        nativeSpec(path)?.let { return@changing nativeWindows.create(it, values) }
        inspect?.forgetNames()
        client.call(listOf(path.apiCommand("add")) + values.words()).done["ret"]
            ?: throw DeviceException(ErrorCategory.Api, "${path.apiCommand("add")} answered without an id")
    }.also { touch(path) }

    override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) = changing {
        val context = currentCoroutineContext()
        nativeSpec(path)?.let {
            if (context[ApiLink.Up] != null || context[RestLink] != null || context[SshLink] != null && !sharedNative) {
                throw DeviceException(ErrorCategory.Unsupported, "the window uses a separate connection")
            }
            return@changing nativeWindows.change(it, id, changes)
        }
        if (client is RestClient && context[RestLink] != null) client.verifyDevice(device.id)
        inspect?.forgetNames()
        val target = listOfNotNull(id?.let { "=.id=$it" })
        val (written, cleared) = path.setFields(changes)
        if (written.isNotEmpty()) {
            val words = written.map { (name, value) -> if (value == null) "=!$name=" else "=$name=$value" }
            client.call(listOf(path.apiCommand("set")) + target + words)
        }
        cleared.forEach { client.call(listOf(path.apiCommand("unset")) + target + "=value-name=$it") }
    }.also { touch(path) }

    override suspend fun remove(path: MenuPath, ids: List<String>) {
        changing {
            nativeSpec(path)?.let { return@changing nativeWindows.delete(it, ids) }
            inspect?.forgetNames()
            for (part in removals(ids)) client.call(path.apiCommand("remove"), "=.id=" + part.joinToString(","))
        }
        touch(path)
    }

    private fun removals(ids: List<String>): List<List<String>> = buildList {
        var part = ArrayList<String>()
        var length = 0
        for (id in ids) {
            val cost = id.encodeToByteArray().size * 3 + 1
            if (part.size == REMOVED_AT_ONCE || part.isNotEmpty() && length + cost > REMOVED_LENGTH) {
                add(part)
                part = ArrayList()
                length = 0
            }
            part += id
            length += cost
        }
        if (part.isNotEmpty()) add(part)
    }

    override suspend fun move(path: MenuPath, ids: List<String>, before: String?) {
        changing {
            nativeSpec(path)?.let { return@changing nativeWindows.move(it, ids, before) }
            client.call(listOfNotNull(path.apiCommand("move"), "=numbers=" + ids.joinToString(","), before?.let { "=destination=$it" }))
        }
        touch(path)
    }

    private fun touch(path: MenuPath) = touched.update { it + (path.toString() to (it[path.toString()] ?: 0) + 1) }

    override val routerComments: RouterComments? = if (client is ApiClient || client is ConsoleClient) RawComments(client, device.canWrite, ::touch) else null

    override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> {
        val requested = path.apiCommand(command)
        // RouterOS 7.12 lists /tool/ping but answers /ping over API and REST
        val endpoint = if (requested == "/tool/ping" && client !is ConsoleClient) "/ping" else requested
        val console = client.command(listOf(endpoint) + arguments.words()).map { item(path, it.attributes) }.asDeviceErrors()
        return when {
            nativeWindows.stands(path) -> flow<Item> {
                val spec = nativeSpec(path)
                if (spec?.query != null) emitAll(nativeWindows.query(spec, arguments))
                else if (spec != null) changing { nativeWindows.act(spec, command, arguments["id"]) }
            }.asDeviceErrors()
            // a round of monitor-traffic is a line of the console, which costs a slow router far more than a read of the list of WinBox
            command == "monitor-traffic" && path == INTERFACES && client is ConsoleClient -> rates(arguments["interface"].orEmpty().split(',').filter { it.isNotEmpty() }, console)
            else -> console
        }
    }

    // the values of system/resource the Resources window of WinBox holds come from that window, and from the console once it fails
    private fun resources(classic: Boolean, console: Flow<ListEvent>): Flow<ListEvent> = flow {
        var shown: Item? = null
        if (nativeWindows.usable()) while (true) {
            val asked = TimeSource.Monotonic.markNow()
            val read = try {
                nativeWindows.item(RESOURCES, "#0")
            } catch (e: DeviceException) {
                null
            }
            val row = read?.takeIf { it.values.keys.containsAll(resourceNames) }?.let { Item("", resourcesRow(it, classic)) } ?: break
            if (row != shown) emit(ListEvent.Snapshot(listOf(row)))
            shown = row
            delay(maxOf(pollInterval, asked.elapsedNow() * 9))
        }
        emitAll(console)
    }

    // the rounds come from the list of interfaces as long as it gives the rates of all the names, and from the console after that
    private fun rates(names: List<String>, console: Flow<Item>): Flow<Item> = flow {
        var round = 0
        if (nativeWindows.usable()) while (true) {
            val asked = TimeSource.Monotonic.markNow()
            val rows = try {
                listedRates(names)
            } catch (e: DeviceException) {
                null
            }
            if (rows == null || names.any { rows[it]?.get("tx-bits-per-second") == null }) break
            for (name in names) emit(Item("", rows.getValue(name).values + (".section" to round.toString())))
            round++
            delay(maxOf(pollInterval, asked.elapsedNow() * 9))
        }
        emitAll(console)
    }

    // the rounds of several windows asked within a round of each other share one read of the list
    private suspend fun listedRates(names: List<String>): Map<String?, Item>? = ratesRead.withLock {
        ratesKept?.takeIf { (at, rows) -> at.elapsedNow() < pollInterval * 9 / 10 && names.all { it in rows } }?.second
            ?: nativeWindows.whole(RATES)?.associateBy { it["name"] }?.also { ratesKept = TimeSource.Monotonic.markNow() to it }
    }

    override fun counters(path: MenuPath, properties: List<String>, filter: Filter?): Flow<Map<String, Map<String, String>>> = flow {
        if (!capabilities.streamingCommands || !outline(path).listens) return@flow
        val print = listOf(path.apiCommand("print"), "=interval=1", "=.proplist=" + (ids(path) + properties).joinToString(","))
        emitAll(client.command(print + filter?.apiQuery().orEmpty()).map { item(path, it.attributes) }.asDeviceErrors().rounds { it.id })
    }

    override val link: Flow<LinkState> get() = client.status

    override fun supportsWritePlan(path: MenuPath): Boolean {
        if (nativeWindows.stands(path) && !sharedNative) return false
        return when (client) {
            is ApiClient -> true
            is ConsoleClient -> ssh?.supportsWritePlan == true
            is RestClient -> !device.id.isNullOrBlank()
            else -> false
        }
    }

    override val writeContext: CoroutineContext?
        get() = when (client) {
            is ApiClient -> client.state.value as? ApiLink.Up
            is ConsoleClient -> ssh?.writeContext
            is RestClient -> client.writeContext?.takeUnless { device.id.isNullOrBlank() }
            else -> null
        }

    override suspend fun export(path: MenuPath): String = deviceErrors {
        val script = "/" + (path.segments + "export").joinToString(" ")
        client.call("/execute", "=script=$script", "=as-string=").done["ret"]
            ?: throw DeviceException(ErrorCategory.Api, "$script returned no text")
    }

    // a router that cannot be asked right now says nothing of its ssh service, and the port is tried as the login names it
    suspend fun sshService(): SshService? = try {
        client.call("/ip/service/print", "?name=ssh", "=.proplist=port,disabled").rows.firstOrNull()?.let {
            SshService(it["port"]?.toIntOrNull(), it["disabled"] == "true")
        }
    } catch (e: ApiTrapException) {
        null
    } catch (e: ApiConnectionClosedException) {
        null
    }

    suspend fun sshPort(): Int? = sshService()?.port

    override fun close() {
        inspect?.let { schema -> scope?.launch { schema.flush() } }
        nativeWindows.close()
        client.close()
        ssh?.close()
    }

    // listen goes before print, so no change falls between them; events during print apply after the snapshot
    private suspend fun FlowCollector<ListEvent>.follow(api: RouterOsLink, path: MenuPath, filter: Filter?, properties: List<String>?) =
        coroutineScope {
            val query = filter?.apiQuery().orEmpty()
            val menu = path.toString()
            var seen = touched.value[menu]
            val updates = Channel<Map<String, String>>(Channel.BUFFERED)
            if (api is ConsoleClient) {
                updates.close()
            } else {
                val sent = CompletableDeferred<Unit>()
                launch {
                    try {
                        val listen = listOf(path.apiCommand("listen")) + proplist(path, properties?.let { listOf(".dead", ".nextid") + it })
                        api.command(listen, sent).collect { updates.send(it.attributes) }
                    } catch (e: ApiTrapException) {
                        updates.close(e)
                    } finally {
                        sent.complete(Unit)
                        updates.close()
                    }
                }
                sent.await()
            }
            val items = LinkedHashMap<String, Item>()
            rows(api, path, properties, query, filter) { read, total, added ->
                emit(ListEvent.Progress(read, total, added.map { item(path, it) }))
            }.forEach { attributes ->
                val row = item(path, attributes)
                items[row.id] = row
            }
            emit(ListEvent.Snapshot(items.values.toList()))
            // an exact id filter needs no lookup for changes to other rows
            val only = (filter as? Filter.Equals)?.takeIf { it.property == ".id" }?.value
            while (true) {
                val next = updates.receiveCatching()
                if (next.isClosed) break
                val event = next.getOrThrow()
                val id = event[".id"] ?: continue
                when {
                    only != null && id != only -> continue
                    event[".dead"] == "true" -> if (items.remove(id) != null) emit(ListEvent.Removed(id))
                    filter == null -> emit(upsert(items, item(path, event), event))
                    else -> {
                        // an event does not tell whether the element still matches, and listen with a query hides removals
                        val row = api.call(print(path, properties) + query + "?.id=$id").rows.firstOrNull()
                        if (row != null) emit(upsert(items, item(path, row), event)) else if (items.remove(id) != null) emit(ListEvent.Removed(id))
                    }
                }
            }

            var rows = items.values.toList()
            // poll the log less often because every read returns the whole log
            val least = if (path == LOG) pollInterval * 5 else nativeWindows.refresh(path) ?: pollInterval
            var wait = least
            while (true) {
                withTimeoutOrNull(wait) { touched.first { it[menu] != seen } }
                seen = touched.value[menu]
                val asked = TimeSource.Monotonic.markNow()
                // keep the last snapshot if a row disappears during print
                val fresh = try {
                    rows(api, path, properties, query, filter).map { item(path, it) }
                } catch (e: ApiTrapException) {
                    if (!e.gone()) throw e
                    rows
                }
                wait = maxOf(least, asked.elapsedNow() * 9)
                if (fresh != rows) emit(ListEvent.Snapshot(fresh))
                rows = fresh
            }
        }

    // a menu of the console is read as WinBox reads it, from its window of the WinBox port, once the console agrees with what the window gives
    private suspend fun rows(
        api: RouterOsLink,
        path: MenuPath,
        properties: List<String>?,
        query: List<String>,
        filter: Filter?,
        progress: TableProgress? = null,
    ): List<Map<String, String>> {
        val words = print(path, properties) + query
        val menu = path.toString()
        // the classic console prints the whole table whatever rows it is asked for, so checking a window against it costs more than the read
        val mirror = nativeMirrors[menu]?.takeIf {
            client is ConsoleClient && client.dialect == Dialect.Serialize && properties == null && query.isEmpty() && menu !in mirrorsRefused.value && (sizes.value[menu] ?: MIRRORED_LEAST) > MIRRORED_LEAST / 2
        }
        val console: suspend () -> List<Map<String, String>> = {
            if (progress == null) api.call(words).rows else api.table(words, progress)
        }
        // a table that had more rows than its window shows is left to the console until it has fewer
        val shown = mirrors?.takeIf { sizes.value[menu]?.let { rows -> nativeWindows.mirror(path)?.most?.let { rows > it } } != true }
        val found = mirror?.let { mirrored(api, menu, it, words, progress) } ?: shown?.rows(path, filter, properties, console) { ids -> printed(api, path, ids) } ?: console()
        if (properties == null && filter == null) {
            sizes.update { it + (menu to found.size) }
            if (inspect == null && progress != null) printing.observe(path, found)
        }
        return found
    }

    // the rows go on as they come once the first ones agree with the console; the whole table is checked again for the fields they lacked
    private suspend fun mirrored(
        api: RouterOsLink,
        menu: String,
        mirror: NativeMirror,
        words: List<String>,
        progress: TableProgress?,
    ): List<Map<String, String>>? {
        if (!nativeWindows.usable()) return null
        val total = try {
            api.call(listOf(words.first(), "=count-only=")).done["ret"]?.toIntOrNull()
        } catch (e: ApiTrapException) {
            null
        }
        if (total == null || total <= MIRRORED_LEAST) return null
        progress?.invoke(0, total, emptyList())
        val uptime = if (mirror.ages.isEmpty()) null else {
            try {
                nativeWindows.item(UPTIME, "#0")?.get("uptime")?.toLongOrNull()
            } catch (e: DeviceException) {
                null
            } ?: return null
        }
        val read = ArrayList<Map<String, String>>()
        val hidden = ArrayList<Map<String, String>>()
        var passed = 0
        var trusted = false
        var told = TimeSource.Monotonic.markNow()
        val items = nativeWindows.mirrored(mirror.spec, total) page@{ page ->
            if (progress == null) return@page
            page.map { mirror.row(it, uptime) }.partition(mirror.shown).let { (rows, unseen) ->
                read += rows
                hidden += unseen
            }
            if (!trusted) {
                if (read.isEmpty()) return@page
                checked(api, menu, mirror, words, read, hidden) ?: throw DeviceException(ErrorCategory.Unsupported, "the window of $menu does not agree with the console")
                trusted = true
            } else if (told.elapsedNow() < PARTIAL_EVERY) return@page
            progress(read.size, total, read.subList(passed, read.size).toList())
            passed = read.size
            told = TimeSource.Monotonic.markNow()
        } ?: return null
        val (rows, unseen) = items.map { mirror.row(it, uptime) }.partition(mirror.shown)
        val known = checked(api, menu, mirror, words, rows, unseen) ?: return null
        // a field only rows gone before the console printed them had is checked with the next read, and until then the rows go without it
        return rows.map { row -> if (known.containsAll(row.keys)) row else row.filterKeys { it in known } }
    }

    // the console prints a sample of the rows the same, and none of a few of those the menu hides; the fields checked so far,
    // or null where the console printed nothing or disagreed, and then the menu is left to the console for the session
    private suspend fun checked(
        api: RouterOsLink,
        menu: String,
        mirror: NativeMirror,
        words: List<String>,
        rows: List<Map<String, String>>,
        hidden: List<Map<String, String>>,
    ): Set<String>? {
        suspend fun printed(ids: List<String>) = try {
            api.call(words + "=from=${ids.joinToString(",")}").rows
        } catch (e: ApiTrapException) {
            null
        }
        // a row that went between the two reads fails the print, which is asked again in parts and then row by row
        suspend fun sampled(ids: List<String>): List<Map<String, String>> =
            if (ids.isEmpty()) emptyList() else printed(ids) ?: ids.chunked(SAMPLE_PART).flatMap { part -> printed(part) ?: part.flatMap { printed(listOf(it)).orEmpty() } }
        val before = mirrorsChecked.value[menu]
        val known = if (before != null && rows.all { before.containsAll(it.keys) }) before else {
            val console = sampled(mirror.sample(rows))
            if (console.isEmpty()) return null
            if (!mirror.agrees(rows.associateBy { it.getValue(".id") }, console)) {
                mirrorsRefused.update { it + menu }
                return null
            }
            (before.orEmpty() + console.flatMapTo(HashSet()) { it.keys }).also { all -> mirrorsChecked.update { it + (menu to all) } }
        }
        if (hidden.isNotEmpty() && menu !in mirrorsHiding.value) {
            if (sampled(mirror.unseen(hidden)).isNotEmpty()) {
                mirrorsRefused.update { it + menu }
                return null
            }
            mirrorsHiding.update { it + menu }
        }
        return known
    }

    private inner class ApiSafeMode(private val scope: CoroutineScope?) : SafeMode {
        private val held = MutableStateFlow(false)
        private val lost = MutableStateFlow(false)
        private val left = MutableStateFlow(false)
        private val history = MenuPath.parse("system/history")
        private val entering = Mutex()
        private var beat: Job? = null

        init {
            scope?.launch {
                client.status.transformWhile { emit(it); it != LinkState.Closed }.collect { link ->
                    if (link != LinkState.Up) {
                        drop()
                    } else if (lost.compareAndSet(true, false)) {
                        left.value = heldElsewhere()
                    }
                }
            }
        }

        override val active: Flow<Boolean> = combine(held, client.status) { on, link ->
            if (link != LinkState.Up) drop()
            on && link == LinkState.Up
        }

        override val stranded: Flow<Boolean> = left

        private fun drop() {
            if (held.compareAndSet(true, false)) lost.value = true
            beat?.cancel()
        }

        private suspend fun heldElsewhere(): Boolean = try {
            deviceErrors { client.call("/safe-mode/print").rows.firstOrNull() }?.let { it["enabled"] == "true" && it["current"] != "true" } == true
        } catch (e: DeviceException) {
            // a router that does not answer about the mode now leaves nothing to settle
            false
        }

        override suspend fun settle(keep: Boolean) {
            deviceErrors { client.call(if (keep) "/safe-mode/release" else "/safe-mode/unroll") }
            left.value = false
        }

        override val actions: Flow<Int> = flow {
            while (true) {
                emit(if (held.value) count(history, Filter.Equals("floating-undo", "true")) else 0)
                delay(pollInterval)
            }
        }

        override suspend fun enter(): Boolean = entering.withLock {
            if (held.value) return@withLock true
            deviceErrors {
                (client.call("/safe-mode/take").done["ret"] == "true").also { taken ->
                    held.value = taken
                    if (taken) beat = scope?.launch { client.command(BEAT).catch { }.collect { } }
                }
            }
        }

        override suspend fun commit() = leave("/safe-mode/release")

        override suspend fun rollback() = leave("/safe-mode/unroll")

        private suspend fun leave(command: String) {
            deviceErrors { client.call(command) }
            held.value = false
            beat?.cancel()
        }
    }

    private fun upsert(items: MutableMap<String, Item>, item: Item, event: Map<String, String>): ListEvent.Upsert {
        items[item.id] = item
        return ListEvent.Upsert(item, event[".nextid"]?.let { if (it == END) "" else it })
    }

    private suspend fun print(path: MenuPath, properties: List<String>?): List<String> {
        if (properties == null) unstated?.states(path, states(path))
        return listOf(path.apiCommand("print")) + proplist(path, properties)
    }

    private suspend fun states(path: MenuPath): Set<String> = try {
        inspect?.properties(path).orEmpty().intersect(STATES)
    } catch (e: DeviceException) {
        // print tells of a missing menu itself
        if (e.category != ErrorCategory.MissingItem) throw e
        emptySet()
    }

    private suspend fun proplist(path: MenuPath, properties: List<String>?): List<String> {
        properties ?: return emptyList()
        return listOf("=.proplist=" + (ids(path) + properties).joinToString(","))
    }

    // RouterOS 6: asked for .id, system/resource and system/license drop the connection, system/clock answers empty
    private suspend fun ids(path: MenuPath) = if (capabilities.menuContents || !settings(path)) listOf(".id") else emptyList()

    private suspend fun settings(path: MenuPath) = try {
        outline(path).kind == NodeKind.Settings
    } catch (e: DeviceException) {
        false
    }

    private fun Map<String, String>.words() = map { (name, value) -> "=$name=$value" }

    private fun item(path: MenuPath, attributes: Map<String, String>): Item {
        val values = attributes.toMutableMap()
        val id = values.remove(".id").orEmpty()
        values.remove(".dead")
        values.remove(".nextid")
        values.remove(".$ABOUT")?.let { values[ABOUT] = it }
        if (client is ApiClient) {
            if (path == BGP_SESSION && values["ebgp"] == "") values["ebgp"] = "true"
            if (path == ROUTING_TABLE && values["fib"] == "") values["fib"] = "true"
        }
        return Item(id, values)
    }

    private companion object {
        val BGP_SESSION = MenuPath.parse("routing/bgp/session")
        val ROUTING_TABLE = MenuPath.parse("routing/table")
        const val UI_PACKS = 50
        const val WALK_REST = 4
        // the way the windows are checked: the verdicts kept before it changed are made again
        const val UI_VERDICTS = 2

        // a smaller table the console reads at once in less time than the check of the mirror takes
        const val MIRRORED_LEAST = 2_000
        const val SAMPLE_PART = 10
        // the rows read so far go on to the window at most this often, so a table of 50 000 rows is not rebuilt for each page
        val PARTIAL_EVERY = 200.milliseconds

        // the line of the console of RouterOS 6 ends at 2 500 characters
        const val REMOVED_AT_ONCE = 200
        // an id of a file printed by its folder is as long as its path, and a byte of it in quotes takes up to three characters of the line
        const val REMOVED_LENGTH = LINE_LIMIT - 1_000

        const val END = "*FFFFFFFF"
        val LOG = MenuPath.parse("log")
        val INTERFACES = MenuPath.parse("interface")
        val RESOURCE = MenuPath.parse("system/resource")
        val resourceNames = RESOURCES.fields.map { it.name }.toSet()
        // the router learns of a session lost without FIN or RST by sending into it, and rolls back ~16 minutes later
        val BEAT = listOf("/system/resource/print", "=interval=5", "=.proplist=uptime")
    }
}

private inline fun <T> deviceErrors(block: () -> T): T = try {
    block()
} catch (e: Exception) {
    throw e.toDeviceException()
}

// an edit that lost the link may have been done, and a repeat could do it twice
private inline fun <T> changing(block: () -> T): T = try {
    block()
} catch (e: Exception) {
    val failure = e.toDeviceException()
    throw if (failure is DeviceException && failure.category == ErrorCategory.ConnectionLost) RequestOutcomeUnknownException(e) else failure
}

private class SafeModeErrors(private val inner: SafeMode) : SafeMode by inner {
    override suspend fun enter() = deviceErrors { inner.enter() }

    override suspend fun commit() = deviceErrors { inner.commit() }

    override suspend fun rollback() = deviceErrors { inner.rollback() }
}

private fun <T> Flow<T>.asDeviceErrors(): Flow<T> = catch { throw it.toDeviceException() }

private fun Throwable.toDeviceException(): Throwable = when (this) {
    is ApiTrapException -> DeviceException(ErrorCategory.ofTrap(category), message.orEmpty(), this)
    is ApiConnectionClosedException -> DeviceException(ErrorCategory.ConnectionLost, LINK_LOST, this)
    is DeviceException -> if (category == ErrorCategory.ConnectionLost && this !is RequestOutcomeUnknownException) DeviceException(ErrorCategory.ConnectionLost, LINK_LOST, this) else this
    else -> this
}
