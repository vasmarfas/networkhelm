package com.vasmarfas.networkhelm.pfsense

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.journal.apiAddress
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.Capabilities
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.model.SafeModeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.matches
import com.vasmarfas.networkhelm.model.syslogLine
import com.vasmarfas.networkhelm.openwrt.quote
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.SafeMode
import com.vasmarfas.networkhelm.session.Stage
import com.vasmarfas.networkhelm.session.polled
import com.vasmarfas.networkhelm.session.present
import com.vasmarfas.networkhelm.session.retryHttpReads
import com.vasmarfas.networkhelm.session.stage
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.TrustPolicy
import com.vasmarfas.networkhelm.transport.openTlsTrusted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class Endpoint(path: String, val many: String, val one: String? = null, val apply: String? = null) {
    val path = MenuPath.parse(path)
    val writable: Boolean get() = one != null
}

internal val endpoints = listOf(
    Endpoint("interfaces/overview", "status/interfaces"),
    Endpoint("interfaces/assigned", "interfaces", "interface", "interface/apply"),
    Endpoint("interfaces/vlan", "interface/vlans", "interface/vlan", "interface/apply"),
    Endpoint("firewall/rule", "firewall/rules", "firewall/rule", "firewall/apply"),
    Endpoint("firewall/port-forward", "firewall/nat/port_forwards", "firewall/nat/port_forward", "firewall/apply"),
    Endpoint("firewall/outbound-nat", "firewall/nat/outbound/mappings", "firewall/nat/outbound/mapping", "firewall/apply"),
    Endpoint("firewall/alias", "firewall/aliases", "firewall/alias", "firewall/apply"),
    Endpoint("routing/route", "routing/static_routes", "routing/static_route", "routing/apply"),
    Endpoint("routing/gateway", "routing/gateways", "routing/gateway", "routing/apply"),
    Endpoint("routing/gateway-status", "status/gateways"),
    Endpoint("services/dhcp-lease", "status/dhcp_server/leases"),
    Endpoint("services/dns-override", "services/dns_resolver/host_overrides", "services/dns_resolver/host_override", "services/dns_resolver/apply"),
    Endpoint("services/status", "status/services"),
    Endpoint("diagnostics/arp", "diagnostics/arp_table"),
    Endpoint("log/system", "status/logs/system"),
    Endpoint("log/firewall", "status/logs/firewall"),
)

private val RESOURCE = MenuPath.parse("system/resource")
private val SYSTEM_LOG = MenuPath.parse("log/system")
private val FIREWALL_LOG = MenuPath.parse("log/firewall")

class PfsenseSession(
    private val api: PfsenseCall,
    override val device: DeviceInfo,
    private val pollInterval: Duration = 3.seconds,
    private val configInterval: Duration = 10.seconds,
    // where curl reaches the API, for the commands a window copies
    private val address: String = "",
) : DeviceSession {
    override val capabilities = Capabilities(
        subscriptions = false,
        streamingCommands = false,
        cancel = false,
        safeMode = SafeModeKind.ApplyRollback,
        terminal = false,
        files = false,
        export = false,
        menuContents = false,
    )
    override val ssh: SshSession? = null

    private val unapplied = MutableStateFlow(emptyMap<String, Int>())
    private val writing = Mutex()
    private val shown = mutableMapOf<Endpoint, MutableMap<String, Item>>()
    private val used = mutableSetOf<Pair<Endpoint, String>>()
    private var revision = 0L
    private val edits = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val safeMode: SafeMode = Apply()

    private var models: Map<String, JsonObject>? = null
    private val modelling = Mutex()

    private var interfaceNames = emptyMap<String, String>()
    private var ruleNames = emptyMap<String, String>()
    private var named: TimeMark? = null

    override suspend fun describe(path: MenuPath): MenuSchema = calls {
        val depth = path.segments.size
        val children = (endpoints.map { it.path } + RESOURCE).filter { it.segments.size > depth && it.segments.take(depth) == path.segments }.map { it.segments[depth] }.distinct()
        val endpoint = endpoints.firstOrNull { it.path == path }
        when {
            path == RESOURCE -> MenuSchema(path, NodeKind.Settings, emptyList(), listOf("print"), resource().keys.map { Argument(it, ValueType.Text(), readOnly = true) })
            endpoint == null && children.isEmpty() -> throw DeviceException(ErrorCategory.MissingItem, "the app knows no list of pfSense at $path")
            endpoint == null -> MenuSchema(path, NodeKind.Directory, children, emptyList(), emptyList())
            endpoint.writable -> {
                val properties = model(endpoint)
                val arguments = properties?.map { (name, property) -> argument(name, property) } ?: rows(endpoint).flatMap { it.values.keys }.distinct().map { Argument(it, ValueType.Text()) }
                MenuSchema(path, NodeKind.List, emptyList(), listOf("print", "add", "set", "remove", "move"), arguments)
            }
            else -> MenuSchema(path, NodeKind.List, emptyList(), listOf("print"), rows(endpoint).flatMap { it.values.keys }.distinct().map { Argument(it, ValueType.Text(), readOnly = true) })
        }
    }

    // the menu asks only whether a table is there, which one row tells: describe reads a table whole, and a log names its interfaces and rules too
    override suspend fun has(path: MenuPath): Boolean {
        if (path == RESOURCE) return true
        val endpoint = endpoints.firstOrNull { it.path == path }
        if (endpoint == null || endpoint.writable) return super.has(path)
        return present { calls { api.call("GET", endpoint.many, mapOf("limit" to "1"), null) } }
    }

    override fun watch(path: MenuPath, filter: Filter?, properties: List<String>?): Flow<ListEvent> = flow {
        if (path == RESOURCE) {
            emitAll(polled(pollInterval) { listOf(Item("", calls { resource() })) })
        } else {
            val endpoint = endpoint(path)
            emitAll(polled(if (endpoint.writable) configInterval else pollInterval, edits) { calls { table(endpoint) }.filter { filter?.matches(it) != false } })
        }
    }.retryHttpReads()

    override suspend fun get(path: MenuPath, id: String?, properties: List<String>?): Item? = calls {
        if (path == RESOURCE) Item("", resource()) else table(endpoint(path)).firstOrNull { id == null || it.id == id }
    }

    override suspend fun count(path: MenuPath, filter: Filter?): Int = calls { rows(endpoint(path)).count { filter?.matches(it) != false } }

    override suspend fun add(path: MenuPath, values: Map<String, String>): String = changing {
        val endpoint = model(path)
        val made = api.call("POST", endpoint.one.orEmpty(), emptyMap(), JsonObject(body(endpoint, values - "id"))) as? JsonObject
        edited(endpoint)
        val number = made?.get("id")?.let(::flat) ?: throw DeviceException(ErrorCategory.Api, "${endpoint.one} named no new element")
        if (number.toIntOrNull() == null) return@changing number
        val added = Item(reserve(endpoint, number), (made - "id").mapValues { flat(it.value) }.ifEmpty { values - "id" })
        shown.getOrPut(endpoint) { mutableMapOf() }[number] = added
        added.id
    }

    override suspend fun set(path: MenuPath, id: String?, changes: Map<String, String?>) {
        changing {
            val endpoint = model(path)
            val element = id ?: throw DeviceException(ErrorCategory.MissingItem, "$path holds elements, not settings")
            if (changes.keys == setOf("id")) throw DeviceException(ErrorCategory.ArgumentValue, "The id of a pfSense entry is read only")
            val fields = body(endpoint, changes - "id")
            checkRows(endpoint, listOf(element))
            val number = position(element)
            val saved = api.call("PATCH", endpoint.one.orEmpty(), emptyMap(), JsonObject(mapOf("id" to id(number)) + fields)) as? JsonObject
            shown[endpoint]?.let { table ->
                val old = table[number] ?: return@let
                val values = (fields + (saved.orEmpty() - "id")).mapValues { flat(it.value) }
                table[number] = old.copy(values = old.values + values)
            }
            edited(endpoint)
        }
    }

    // the last first, as an id is the place of its element and those after it move up when it goes
    override suspend fun remove(path: MenuPath, ids: List<String>) {
        changing {
            val endpoint = model(path)
            checkRows(endpoint, ids)
            var removed = false
            try {
                for (id in deleteOrder(ids)) {
                    api.call("DELETE", endpoint.one.orEmpty(), mapOf("id" to id), null)
                    shown[endpoint]?.remove(id)
                    removed = true
                }
            } finally {
                if (removed) edited(endpoint)
            }
        }
    }

    override suspend fun move(path: MenuPath, ids: List<String>, before: String?) {
        changing {
            val endpoint = model(path)
            val element = ids.singleOrNull() ?: throw DeviceException(ErrorCategory.Unsupported, "pfSense moves one element at a time")
            val list = numbered(endpoint)
            fun index(key: String) = position(key).toIntOrNull()?.takeIf { it in list.indices && list.any { row -> row.id == key } }
                ?: throw DeviceException(ErrorCategory.MissingItem, "$key is no place in $path")
            val from = index(element)
            val target = before?.let { index(it) }?.let { if (it > from) it - 1 else it } ?: list.lastIndex
            api.call("PATCH", endpoint.one.orEmpty(), emptyMap(), JsonObject(mapOf("id" to JsonPrimitive(from), "placement" to JsonPrimitive(target))))
            edited(endpoint)
        }
    }

    override fun run(path: MenuPath, command: String, arguments: Map<String, String>): Flow<Item> = emptyFlow()

    override fun hostCommand(path: MenuPath, kind: EditKind, ids: List<String>, values: Map<String, String?>): String? = pfsenseCurl(address, path, kind, ids, values, models)

    override fun hostApply(path: MenuPath): String? = endpoints.firstOrNull { it.path == path }?.apply?.let { curl(address, "POST", it, JsonObject(emptyMap())) }

    override suspend fun export(path: MenuPath): String = throw DeviceException(ErrorCategory.Unsupported, "the configuration of pfSense is not exported through the app yet")

    override fun close() {}

    private fun endpoint(path: MenuPath) = endpoints.firstOrNull { it.path == path } ?: throw DeviceException(ErrorCategory.MissingItem, "the app knows no list of pfSense at $path")

    private fun model(path: MenuPath) = endpoint(path).takeIf { it.writable } ?: throw DeviceException(ErrorCategory.Unsupported, "$path of pfSense is read only")

    private suspend fun table(endpoint: Endpoint) =
        if (endpoint.writable) writing.withLock { numbered(endpoint) } else rows(endpoint)

    // a number belongs to the row the window saw, even when another rule takes its place
    private fun reserve(endpoint: Endpoint, number: String) = if (used.add(endpoint to number)) number else "$number@nh${++revision}"

    private suspend fun numbered(endpoint: Endpoint): List<Item> {
        val previous = shown[endpoint]
        val current = mutableMapOf<String, Item>()
        val list = rows(endpoint).map { row ->
            if (row.id in current || numberedId.matches(row.id)) throw DeviceException(ErrorCategory.Api, "Ambiguous id in ${endpoint.path}: ${row.id}")
            if (row.id.toIntOrNull() == null) return@map row
            val prior = previous?.get(row.id)
            val tracker = row["tracker"]?.takeUnless { it.isBlank() || it == "0" }
            val same = prior != null && (prior.values == row.values || tracker != null && tracker == prior["tracker"])
            val key = prior?.id?.takeIf { same } ?: reserve(endpoint, row.id)
            (if (key == row.id) row else row.copy(id = key)).also { current[row.id] = it }
        }
        shown[endpoint] = current
        return list
    }

    private suspend fun checkRows(endpoint: Endpoint, ids: List<String>) {
        if (ids.isEmpty() || endpoint !in shown && ids.none { position(it) != it }) return
        val current = numbered(endpoint).mapTo(mutableSetOf()) { it.id }
        if (!current.containsAll(ids)) {
            edits.tryEmit(Unit)
            throw DeviceException(ErrorCategory.MissingItem, "The pfSense list ${endpoint.path} changed. Select the rows again.")
        }
    }

    private suspend fun rows(endpoint: Endpoint): List<Item> {
        val data = api.call("GET", endpoint.many, emptyMap(), null) as? JsonArray ?: return emptyList()
        val items = data.mapIndexedNotNull { index, row ->
            (row as? JsonObject)?.let { fields -> Item(fields["id"]?.let(::flat) ?: "$index", fields.filterKeys { it != "id" }.mapValues { flat(it.value) }) }
        }
        return when (endpoint.path) {
            SYSTEM_LOG -> items.map { item -> item.values["text"]?.let(::syslogLine)?.let { item.copy(values = item.values + it) } ?: item }
            FIREWALL_LOG -> packets(items)
            else -> items
        }
    }

    private suspend fun packets(lines: List<Item>): List<Item> {
        val parsed = lines.map { item -> item to item.values["text"]?.let(::syslogLine)?.let { line -> filterLog(line.getValue("message"))?.let { line + it } } }
        val packets = parsed.mapNotNull { it.second }
        if (packets.any { it["interface"] !in interfaceNames || it["tracker"] !in ruleNames } && named?.let { it.elapsedNow() < configInterval } != true) {
            named = TimeSource.Monotonic.markNow()
            interfaceNames = names(endpoint(MenuPath.parse("interfaces/assigned")), "if")
            ruleNames = names(endpoint(MenuPath.parse("firewall/rule")), "tracker")
        }
        return parsed.map { (item, fields) ->
            if (fields == null) return@map item
            val device = fields.getValue("interface")
            val tracker = fields.getValue("tracker")
            item.copy(values = item.values + fields + mapOf("interface" to (interfaceNames[device] ?: device), "rule" to (ruleNames[tracker] ?: tracker)))
        }
    }

    private suspend fun names(endpoint: Endpoint, by: String) =
        rows(endpoint).mapNotNull { row -> row.values[by]?.let { key -> key to (row.values["descr"]?.takeIf { it.isNotEmpty() } ?: key) } }.toMap()

    private suspend fun resource(): Map<String, String> {
        val status = api.call("GET", "status/system", emptyMap(), null) as? JsonObject ?: return emptyMap()
        val values = status.mapValues { flat(it.value) }
        // the shares go under the names the status bar reads, so the window does not show them twice
        return values - "cpu_usage" - "mem_usage" + listOfNotNull(
            values["cpu_usage"]?.let { "cpu-load" to (it.toDoubleOrNull()?.toLong()?.toString() ?: it) },
            values["mem_usage"]?.let { "memory-usage" to (it.toDoubleOrNull()?.toLong()?.toString() ?: it) },
            values["uptime"]?.let { "uptime" to uptime(it) },
        )
    }

    private suspend fun model(endpoint: Endpoint): Map<String, JsonObject>? {
        val one = endpoint.one ?: return null
        // the tables of the menu ask for the document at once at the login, and it is read once
        val known = models ?: modelling.withLock {
            models ?: try {
                schemas(api.call("GET", "schema/openapi", emptyMap(), null) as? JsonObject)
            } catch (e: DeviceException) {
                emptyMap()
            }.also { models = it }
        }
        return known[one]?.entries?.mapNotNull { (name, property) -> (property as? JsonObject)?.let { name to it } }?.toMap()
    }

    private suspend fun body(endpoint: Endpoint, values: Map<String, String?>): Map<String, JsonElement> {
        val properties = model(endpoint).orEmpty()
        return values.mapValues { (name, value) -> typed(properties[name], value) }
    }

    private fun edited(endpoint: Endpoint) {
        endpoint.apply?.let { apply -> unapplied.update { it + (apply to (it[apply] ?: 0) + 1) } }
        edits.tryEmit(Unit)
    }

    private suspend fun <T> changing(block: suspend () -> T) = writing.withLock { calls(block) }

    private suspend fun <T> calls(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: DeviceException) {
        throw e
    } catch (e: Exception) {
        throw DeviceException(ErrorCategory.ConnectionLost, e.message ?: e::class.simpleName.orEmpty(), e)
    }

    private inner class Apply : SafeMode {
        override val active: Flow<Boolean> = flowOf(false)

        override val actions: Flow<Int> = unapplied.map { it.values.sum() }

        override suspend fun enter(): Boolean = changing {
            try {
                for (apply in unapplied.value.keys) {
                    val result = api.call("POST", apply, emptyMap(), JsonObject(emptyMap()))
                    if (((result as? JsonObject)?.get("applied") as? JsonPrimitive)?.booleanOrNull == false) {
                        throw DeviceException(ErrorCategory.Api, "pfSense did not apply $apply")
                    }
                    unapplied.update { it - apply }
                }
            } finally {
                edits.tryEmit(Unit)
            }
            true
        }

        override suspend fun commit() {}

        override suspend fun rollback() {}
    }
}

internal fun schemas(openapi: JsonObject?): Map<String, JsonObject> {
    val paths = openapi?.get("paths") as? JsonObject ?: return emptyMap()
    val components = (openapi["components"] as? JsonObject)?.get("schemas") as? JsonObject
    return endpoints.mapNotNull { it.one }.mapNotNull { one ->
        val body = (((paths["/api/v2/$one"] as? JsonObject)?.get("post") as? JsonObject)?.get("requestBody") as? JsonObject)
        val schema = ((body?.get("content") as? JsonObject)?.get("application/json") as? JsonObject)?.get("schema") as? JsonObject ?: return@mapNotNull null
        val ref = schema["\$ref"] ?: (schema["allOf"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.get("\$ref") }
        val model = (ref as? JsonPrimitive)?.contentOrNull?.substringAfterLast('/')?.let { components?.get(it) as? JsonObject } ?: schema
        (model["properties"] as? JsonObject)?.let { one to it }
    }.toMap()
}

internal fun argument(name: String, property: JsonObject): Argument {
    val type = (property["type"] as? JsonPrimitive)?.contentOrNull
    val items = property["items"] as? JsonObject
    val choices = ((property["enum"] ?: items?.get("enum")) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    val readOnly = name == "id" || (property["readOnly"] as? JsonPrimitive)?.booleanOrNull == true
    val valueType = when {
        type == "boolean" -> ValueType.YesNo
        type == "integer" -> ValueType.Integer((property["minimum"] as? JsonPrimitive)?.longOrNull, (property["maximum"] as? JsonPrimitive)?.longOrNull)
        choices.isNotEmpty() -> ValueType.Enumeration(multiple = type == "array")
        type == "array" -> ValueType.Many(ValueType.Text())
        else -> ValueType.Text()
    }
    val description = (property["description"] as? JsonPrimitive)?.contentOrNull?.replace("<br>", "\n")?.replace(Regex("<[^>]+>"), "")?.trim()
    return Argument(name, valueType, choices, description?.ifEmpty { null }, readOnly, optional = (property["nullable"] as? JsonPrimitive)?.booleanOrNull == true)
}

private fun typed(property: JsonObject?, value: String?): JsonElement = when {
    value == null -> JsonNull
    (property?.get("type") as? JsonPrimitive)?.contentOrNull == "boolean" -> JsonPrimitive(value in ValueType.Flag.on)
    (property?.get("type") as? JsonPrimitive)?.contentOrNull == "integer" -> value.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(value)
    (property?.get("type") as? JsonPrimitive)?.contentOrNull == "array" -> JsonArray(value.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map(::JsonPrimitive))
    else -> JsonPrimitive(value)
}

private fun id(text: String): JsonElement = text.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(text)

private val numberedId = Regex("""(\d+)@nh\d+""")
private fun position(id: String) = numberedId.matchEntire(id)?.groupValues?.get(1) ?: id
private fun deleteOrder(ids: List<String>) = ids.map(::position).distinct().sortedByDescending { it.toIntOrNull() ?: 0 }

private fun flat(value: JsonElement): String = when (value) {
    is JsonPrimitive -> value.contentOrNull.orEmpty()
    is JsonArray -> value.joinToString(",") { flat(it) }
    is JsonObject -> value.toString()
}

private fun uptime(text: String): String = Regex("""(\d+) (Day|Hour|Minute|Second)""").findAll(text)
    .filter { it.groupValues[1].toInt() > 0 }
    .joinToString("") { "${it.groupValues[1].toInt()}${it.groupValues[2].first().lowercaseChar()}" }
    .ifEmpty { text }

class PfsenseLogin(val host: String, val user: String, val secret: String, val port: Int = 443)

suspend fun connectPfsense(login: PfsenseLogin, trust: TrustPolicy): PfsenseSession {
    stage(Stage.LoggingIn)
    val api = HttpsPfsense(login.host, login.user, login.secret) { openTlsTrusted(login.host, login.port, trust) }
    val (hostname, version, status) = coroutineScope {
        listOf("system/hostname", "system/version", "status/system").map { path -> async { api.call("GET", path, emptyMap(), null) as? JsonObject } }.awaitAll()
    }
    fun text(json: JsonObject?, key: String) = json?.get(key)?.let(::flat).orEmpty()
    val device = DeviceInfo(
        Platform.Pfsense,
        text(hostname, "hostname").ifEmpty { login.host },
        text(version, "base").ifEmpty { text(version, "version") },
        "",
        text(status, "platform"),
        emptySet(),
        setOf("read", "write"),
    )
    return PfsenseSession(api, device, address = apiAddress(true, login.host, login.port))
}

// an edit as curl sends it to the API, typed by the models of the API where they are read, with the key from the environment
fun pfsenseCurl(address: String, path: MenuPath, kind: EditKind, ids: List<String>, values: Map<String, String?>, models: Map<String, JsonObject>? = null): String? {
    val endpoint = endpoints.firstOrNull { it.path == path && it.writable } ?: return null
    val one = endpoint.one.orEmpty()
    val body = JsonObject((values - "id").mapValues { (name, value) -> typed(models?.get(one)?.get(name) as? JsonObject, value) })
    return when (kind) {
        EditKind.Add -> curl(address, "POST", one, body)
        EditKind.Set -> ids.joinToString("\n") { curl(address, "PATCH", one, JsonObject(mapOf("id" to id(position(it))) + body)) }
        EditKind.Remove -> deleteOrder(ids).joinToString("\n") { curl(address, "DELETE", "$one?id=$it", null) }
        EditKind.Move -> null
    }
}

private fun curl(address: String, method: String, endpoint: String, body: JsonObject?) =
    "curl -sS -X $method -H \"X-API-Key: \$PFSENSE_API_KEY\"" +
        (body?.let { " -H 'Content-Type: application/json' -d ${quote(it.toString())}" } ?: "") + " " + quote("$address/api/v2/$endpoint")

fun pfsenseCall(path: MenuPath, kind: EditKind, ids: List<String>, values: Map<String, String?>): String {
    val endpoint = endpoints.firstOrNull { it.path == path && it.writable } ?: return "# $path ${kind.name.lowercase()} " + ids.joinToString(",")
    val body = JsonObject((values - "id").mapValues { (_, value) -> value?.let(::JsonPrimitive) ?: JsonNull })
    return when (kind) {
        EditKind.Add -> "POST /api/v2/${endpoint.one} $body"
        EditKind.Set -> ids.joinToString("\n") { "PATCH /api/v2/${endpoint.one} ${JsonObject(mapOf("id" to id(position(it))) + body)}" }
        EditKind.Remove -> deleteOrder(ids).joinToString("\n") { "DELETE /api/v2/${endpoint.one}?id=$it" }
        EditKind.Move -> "# ${endpoint.path}: moved by placement"
    }
}
