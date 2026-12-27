package com.vasmarfas.networkhelm.routeros.schema

import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.MenuSchema
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.naturalOrder
import com.vasmarfas.networkhelm.routeros.api.RouterOsLink
import com.vasmarfas.networkhelm.routeros.api.call
import com.vasmarfas.networkhelm.uidefs.UiMembers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

interface SchemaCache {
    suspend fun load(build: String): Map<String, List<Map<String, String>>>

    suspend fun store(build: String, answers: Map<String, List<Map<String, String>>>)

    suspend fun forget(build: String)
}

class MemorySchemaCache : SchemaCache {
    private val builds = HashMap<String, Map<String, List<Map<String, String>>>>()

    override suspend fun load(build: String) = builds[build].orEmpty()

    override suspend fun store(build: String, answers: Map<String, List<Map<String, String>>>) {
        builds[build] = answers
    }

    override suspend fun forget(build: String) {
        builds.remove(build)
    }
}

private val leading = listOf("name", "enabled", "interface")

private val commandOnly = setOf("numbers", "copy-from", "place-before")

private val ticked = setOf(
    "ad-structures", "authentication-types", "ciphers", "days", "dhcp-options", "header-stack", "interworking.authentication-types", "ipv6-next-header",
    "policy", "secondary-paths", "security.eap-methods", "slaves", "supported-bands", "supported-hw-caps", "trap-generators",
)
// besides the names WinBox shows as lists over its port and the console as one value, where the name means the same in every menu (audit of 30.11.2026)
private val lined = setOf(
    "address-lists", "arp-ip-targets", "communities", "default-route-tables", "discovery-interfaces", "dns-servers", "eap-methods", "export-route-targets",
    "export.route-targets", "import-route-targets", "import.route-targets", "downstream-interfaces", "interfaces", "mdns-repeat-ifaces",
    "mvrp-forbidden", "networks", "pppoe-over-vlan-range", "ranges", "servers", "tagged", "topics", "trap-interfaces", "untagged", "vlan-ids", "vlan-mapping",
    "address-ranges", "allowed-address", "allowed-number", "alternative-subnets", "areas", "broadcast-addresses", "caps-man-addresses",
    "caps-man-certificate-common-names", "caps-man-names", "caps-manager", "client-address", "client-allowed-address", "client-dns", "denied-oids",
    "dhcp-option", "doh-servers", "exclude-groups", "ip-addresses", "prefix-address-lists", "slave-configurations", "split-dns", "split-include",
    "static-dns", "transport-addresses", "trap-target", "wins-server",
    "allowed-function-codes", "container-command-lines", "down-flood-thresholds", "extra-mounts", "firewall-redirects", "http-codes",
    "interworking.3gpp-info", "interworking.connection-capabilities", "interworking.domain-names", "interworking.operational-classes",
    "interworking.operator-names", "interworking.realms", "interworking.realms-raw", "interworking.roaming-ois", "interworking.venue-names",
    "required-hw-devices", "required-mounts", "source-addresses", "steering.neighbor-group", "up-flood-thresholds",
)

// lists under names that mean one value in other menus, by the menu
private val linedIn = mapOf(
    "app" to setOf("environment"),
    "interface/bridge/mdb" to setOf("interface"),
    "interface/list" to setOf("include", "exclude"),
    "interface/wifi" to setOf("channel.secondary-frequency"),
    "interface/wifi/channel" to setOf("secondary-frequency"),
    "interface/wifi/configuration" to setOf("channel.secondary-frequency"),
    "interface/wifi/interworking" to setOf(
        "3gpp-info", "connection-capabilities", "domain-names", "operational-classes", "operator-names", "realms", "realms-raw", "roaming-ois", "venue-names",
    ),
    "interface/wifi/steering" to setOf("neighbor-group"),
    "ip/dhcp-relay" to setOf("dhcp-server"),
    "ip/dhcp-server/alert" to setOf("valid-server"),
    "ip/dhcp-server/lease" to setOf("routes"),
    "ip/dhcp-server/network" to setOf("gateway"),
    "ip/ipsec/policy" to setOf("peer"),
    "ip/proxy" to setOf("port", "src-address"),
    "ipv6/dhcp-relay" to setOf("dhcp-server"),
    "ipv6/nd" to setOf("dns", "pref64"),
    "ppp/profile" to setOf("address-list", "dns-server"),
    "routing/bfd/configuration" to setOf("addresses"),
    "routing/gmp" to setOf("groups", "sources"),
    "routing/settings" to setOf("policy-rules"),
    "snmp/community" to setOf("addresses"),
    "system/leds" to setOf("interface", "leds"),
    "tool/romon" to setOf("secrets"),
    "tool/romon/port" to setOf("secrets"),
    "tool/traffic-generator/packet-template" to setOf(
        "ip-frag-off", "ip-id", "ipv6-flow-label", "ipv6-hop-limit", "ipv6-traffic-class", "tcp-ack", "tcp-data-offset", "tcp-syn", "tcp-urgent-pointer",
        "tcp-window-size", "vlan-id",
    ),
    "tool/traffic-generator/raw-packet-template" to setOf("ip-header-offset", "ipv6-header-offset", "random-ranges", "udp-header-offset"),
)

// the frequencies wifi picks its channel from, each a number or a range as 5180-5240:20
private val rangedIn = mapOf(
    "interface/wifi" to "channel.frequency",
    "interface/wifi/channel" to "frequency",
    "interface/wifi/configuration" to "channel.frequency",
)

// lists whose every value takes a ! of its own
private val negatedIn = listOf("filter", "mangle", "nat", "raw").associate { "ip/firewall/$it" to setOf("hotspot") } + mapOf(
    "tool/sniffer" to setOf(
        "filter-ip-address", "filter-dst-ip-address", "filter-src-ip-address", "filter-ipv6-address", "filter-dst-ipv6-address", "filter-src-ipv6-address",
        "filter-mac-address", "filter-dst-mac-address", "filter-src-mac-address", "filter-dst-port", "filter-src-port", "filter-ip-protocol", "filter-mac-protocol",
    ),
)

private val ported = setOf("ports", "to-ports")

private val prefixed = setOf(listOf("ip", "address"), listOf("ip", "dhcp-server", "network"))

private val offsets = setOf("time-zone", "dst-delta")

private val flows = listOf("dst-address", "dst-address-and-port", "src-address", "src-and-dst-addresses", "addresses-and-dst-port")

private val adjusted = setOf("new-ttl", "new-hop-limit")
private val adjustment = ValueType.Adjustment(listOf("set", "increment", "decrement"), ValueType.Integer(0, 255))

// the fields argument() shapes by their name, as lists, spans and rates, which the plainer kind of the descriptions of the window would lose
private fun shaped(menu: List<String>, name: String): Boolean {
    val joined = menu.joinToString("/")
    return name in ticked || name in lined || name in ported || name in offsets || name in adjusted ||
        name == "subject-alt-name" || name == "dst-limit" || name == "connection-bytes" || name == "signal-range" ||
        name == "address" && menu in prefixed || name == "target" && menu.firstOrNull() == "queue" || menu.take(2) == listOf("ip", "kid-control") ||
        rangedIn[joined] == name || name in linedIn[joined].orEmpty() || name in negatedIn[joined].orEmpty()
}

class InspectSchema(
    private val link: RouterOsLink,
    private val cache: SchemaCache,
    private val build: String,
    private val scope: CoroutineScope? = null,
) {
    private val lock = Mutex()
    private val writing = Mutex()
    private var answers: MutableMap<String, List<Map<String, String>>>? = null
    private var unsaved = false
    private var saving: Job? = null
    private val asking = HashMap<String, Mutex>()
    private val live = HashMap<String, Pair<TimeMark, List<Map<String, String>>>>()

    suspend fun has(path: MenuPath): Boolean {
        val parent = path.parent ?: return true
        val name = path.segments.last()
        val shape = shape(parent)
        return name in shape.submenus || name in shape.commands
    }

    suspend fun outline(path: MenuPath): MenuSchema {
        val shape = shape(path)
        return when {
            shape.command -> MenuSchema(path, NodeKind.Command, emptyList(), emptyList(), emptyList())
            "print" !in shape.commands -> MenuSchema(path, NodeKind.Directory, shape.submenus, shape.commands, emptyList())
            else -> {
                val print = arguments(path.segments + "print").also { link.printTakes(path, it) }
                MenuSchema(path, if ("count-only" in print) NodeKind.List else NodeKind.Settings, shape.submenus, shape.commands, emptyList(), "follow-only" in print)
            }
        }
    }

    internal suspend fun members(path: MenuPath): UiMembers {
        val shape = shape(path)
        return if (shape.command) UiMembers(emptyList(), emptyList()) else UiMembers(shape.submenus, shape.commands)
    }

    // known: arguments the descriptions of the window already typed, which go without a question to the console
    suspend fun describe(path: MenuPath, known: Map<String, Argument> = emptyMap()): MenuSchema = coroutineScope {
        val shape = shape(path)
        val commands = shape.commands
        when {
            shape.command -> MenuSchema(path, NodeKind.Command, emptyList(), emptyList(), shape.arguments.map { async { argument(path.segments, it) } }.awaitAll())
            "print" !in commands -> MenuSchema(path, NodeKind.Directory, shape.submenus, commands, emptyList())
            else -> {
                val (print, add, set) = listOf("print", "add", "set")
                    .map { command -> async { if (command in commands) arguments(path.segments + command) else emptyList() } }
                    .awaitAll()
                link.printTakes(path, print)
                val optional = if ("unset" in commands) {
                    cached("completion", path.segments + "unset" + "value-name").filter { it["show"] == "true" }.mapNotNull { it["completion"] }.toSet()
                } else {
                    emptySet()
                }
                val kind = if ("count-only" in print) NodeKind.List else NodeKind.Settings
                val fields = (add.map { "add" to it } + set.map { "set" to it }).distinctBy { it.second }.filter { it.second !in commandOnly }
                // a flag the console can take away may be one written without a value, as blackhole of a route, which only the console tells
                val arguments = fields.map { (command, name) ->
                    async {
                        val field = known[name]
                        val unset = name in optional
                        when {
                            field == null || unset && field.type == ValueType.YesNo || shaped(path.segments, name) ->
                                argument(path.segments + command, name, unset)
                            unset -> field.copy(optional = true)
                            // a reference cleared with none instead of unset, as the option set of a DHCP lease
                            field.optional -> {
                                val none = "none" !in field.choices && completion(path.segments + command + name).any {
                                    it["show"] == "true" && it["style"] != "syntax-meta" && it["completion"]?.removeSurrounding("\"") == "none"
                                }
                                field.copy(optional = false, choices = if (none) field.choices + "none" else field.choices)
                            }
                            else -> field
                        }
                    }
                }.awaitAll()
                    .sortedBy { leading.indexOf(it.name).takeIf { at -> at >= 0 } ?: if (it.optional) leading.size + 1 else leading.size }
                MenuSchema(path, kind, shape.submenus, commands, arguments, "follow-only" in print)
            }
        }
    }

    private class Shape(val command: Boolean, val commands: List<String>, val submenus: List<String>, val arguments: List<String>)

    private suspend fun shape(path: MenuPath): Shape = shapeOrNull(path)
        ?: throw DeviceException(ErrorCategory.MissingItem, "no menu or command at /$path")

    private suspend fun shapeOrNull(path: MenuPath): Shape? {
        val nodes = cached("child", path.segments)
        val self = nodes.firstOrNull { it["type"] == "self" }?.get("node-type") ?: return null
        val named = nodes.filter { it["type"] == "child" }
        fun names(vararg types: String) = named.filter { it["node-type"] in types }.mapNotNull { it["name"] }
        return Shape(self == "cmd", names("cmd"), names("dir", "path"), names("arg"))
    }

    suspend fun forgetNames() {
        lock.withLock { live.clear() }
    }

    // what was learned about a menu of this build besides its schema, under a key of its own
    suspend fun recalled(key: String): List<Map<String, String>>? = lock.withLock { answers()[key] }

    suspend fun remember(key: String, rows: List<Map<String, String>>) {
        lock.withLock { answers()[key] = rows }
        changed()
    }

    suspend fun properties(path: MenuPath): List<String> {
        // a sibling listed by the parent can be absent when matching the fields of a window
        if ("get" !in shapeOrNull(path)?.commands.orEmpty()) return emptyList()
        return cached("completion", path.segments + "get" + "value-name")
            .filter { it["show"] == "true" && it["style"] != "syntax-meta" }
            .mapNotNull { it["completion"] }
            .filter { name -> name.isNotEmpty() && name.all { it.isLetterOrDigit() || it == '-' || it == '.' || it == '_' } }
    }

    suspend fun forget() {
        writing.withLock {
            lock.withLock {
                saving?.cancel()
                saving = null
                answers = null
                unsaved = false
                live.clear()
            }
            cache.forget(build)
        }
    }

    suspend fun flush() {
        lock.withLock {
            saving?.cancel()
            saving = null
        }
        save()
    }

    private suspend fun arguments(command: List<String>) =
        cached("child", command).filter { it["type"] == "child" && it["node-type"] == "arg" }.mapNotNull { it["name"] }

    private suspend fun argument(command: List<String>, name: String, optional: Boolean = false): Argument {
        val rows = cached("syntax", command + name)
            .map { SyntaxRow(it["nested"]?.toIntOrNull() ?: 0, it["symbol-type"] != "explanation", it["symbol"].orEmpty(), it["text"].orEmpty()) }
        val syntax = parseSyntax(rows)
        val offered = if (syntax.choices) completion(command + name) else emptyList()
        val single = (syntax.type as? ValueType.Enumeration)?.multiple == false
        if (single && syntax.choices && offered.isEmpty()) return Argument(name, ValueType.Switch, optional = optional)
        val shown = offered.filter { it["show"] == "true" && it["style"] != "syntax-meta" }
        // names of objects, which a field takes besides any other value, come from the console with vlan100 before vlan5 and stand as WinBox shows them
        val named = offered.any { it["completion"] == "<value>" }
        val choices = shown.mapNotNull { it["completion"]?.removeSurrounding("\"") }.let { if (named) it.sortedWith(naturalOrder) else it }
        val notes = shown.mapNotNull { row -> row["text"]?.takeIf { it.isNotEmpty() }?.let { text -> row["completion"]?.removeSurrounding("\"")?.let { it to text } } }.toMap()
        if (name == "subject-alt-name") return Argument(name, ValueType.Many(ValueType.Text()), choices.map { "$it:" }, optional = optional)
        if (name == "dst-limit") return Argument(name, ValueType.Rate(flows, perFlow = true), optional = optional)
        if (name in adjusted) return Argument(name, adjustment, optional = optional)
        if (name == "connection-bytes" && syntax.type is ValueType.Integer) return Argument(name, ValueType.Span(syntax.type, listOf("from", "to"), open = true), optional = optional)
        if (name == "signal-range" && syntax.type is ValueType.Integer) return Argument(name, ValueType.Span(syntax.type, listOf("min", "max"), open = true, separator = ".."), optional = optional)
        if (command.take(2) == listOf("ip", "kid-control") && syntax.type == ValueType.Time) return Argument(name, ValueType.TimeWindow(emptyList()), optional = optional)
        if (single && name in ticked) return Argument(name, ValueType.Enumeration(multiple = true), choices, optional = optional, notes = notes)
        val lone = choices.size == 1 && offered.none { it["completion"] == "<value>" }
        if (syntax.type == ValueType.Enumeration(closed = true) && lone) return Argument(name, ValueType.Text(), choices, negatable = syntax.negatable, optional = optional, notes = notes)
        val yesNo = single && choices.toSet() == setOf("yes", "no")
        val ipv6 = syntax.type == ValueType.Unparsed(UNDOCUMENTED) && (command.firstOrNull() == "ipv6" || command.getOrNull(1)?.endsWith("6") == true)
        val type = when {
            yesNo -> ValueType.YesNo
            ipv6 -> ValueType.Ip6Prefix
            syntax.type == ValueType.Ip4 && name == "address" && command.dropLast(1) in prefixed -> ValueType.Ip4Prefix
            syntax.type == ValueType.Unparsed(UNDOCUMENTED) && name in offsets -> ValueType.Offset
            syntax.type == ValueType.Unparsed(UNDOCUMENTED) -> ValueType.Unparsed("")
            syntax.type is ValueType.Icmp && command.firstOrNull() == "ipv6" -> ValueType.Icmp(six = true)
            name in ported && syntax.type is ValueType.Integer -> ValueType.PortList
            else -> syntax.type
        }
        // lists the syntax of the console shows as one value, as the lists a list of interfaces takes in and leaves out
        val menu = command.dropLast(1).joinToString("/")
        if (rangedIn[menu] == name) return Argument(name, ValueType.Many(ValueType.Text()), choices, optional = optional, notes = notes)
        val negated = name in negatedIn[menu].orEmpty()
        val several = name in lined || name in linedIn[menu].orEmpty() || negated || name == "target" && command.firstOrNull() == "queue"
        if (several && type !is ValueType.Many) return Argument(name, ValueType.Many(type, negatable = negated), choices, optional = optional, notes = notes)
        return Argument(name, type, choices, negatable = syntax.negatable, optional = optional, notes = notes)
    }

    private suspend fun completion(path: List<String>): List<Map<String, String>> {
        val key = "completion:" + path.joinToString(",")
        lock.withLock { answers()[key] }?.let { return it }
        val gate = lock.withLock { asking.getOrPut(key) { Mutex() } }
        return gate.withLock {
            lock.withLock { answers()[key] ?: live[key]?.takeIf { it.first.elapsedNow() < NAMES_FOR }?.second }?.let { return@withLock it }
            val rows = link.call("/console/inspect", "=request=completion", "=path=" + path.joinToString(",")).rows
            if (rows.none { it["completion"] == "<value>" }) {
                lock.withLock { answers()[key] = rows }
                changed()
            } else {
                lock.withLock { live[key] = TimeSource.Monotonic.markNow() to rows }
            }
            rows
        }
    }

    private suspend fun cached(request: String, path: List<String>): List<Map<String, String>> {
        val key = request + ":" + path.joinToString(",")
        lock.withLock { answers()[key] }?.takeIf { whole(request, it) }?.let { return it }
        val gate = lock.withLock { asking.getOrPut(key) { Mutex() } }
        return gate.withLock {
            lock.withLock { answers()[key] }?.takeIf { whole(request, it) }?.let { return@withLock it }
            val rows = link.call("/console/inspect", "=request=$request", "=path=" + path.joinToString(",")).rows
            if (whole(request, rows)) {
                lock.withLock { answers()[key] = rows }
                changed()
            }
            rows
        }
    }

    // an answer about the children of a menu without the menu itself was cut short, by a console that lost the line in the middle:
    // kept, it would leave the menu missing on this build for good, so it is asked again the next time
    private fun whole(request: String, rows: List<Map<String, String>>) = request != "child" || rows.any { it["type"] == "self" }

    private suspend fun answers() = answers ?: cache.load(build).toMutableMap().also { answers = it }

    private suspend fun changed() {
        val waiting = scope
        lock.withLock {
            unsaved = true
            if (waiting != null && saving?.isActive != true) {
                saving = waiting.launch {
                    delay(SAVE_AFTER)
                    save()
                }
            }
        }
        if (waiting == null) save()
    }

    private suspend fun save() = writing.withLock {
        val fresh = lock.withLock {
            saving = null
            if (!unsaved) return@withLock null
            unsaved = false
            answers().toMap()
        }
        if (fresh != null) cache.store(build, fresh)
    }

    private companion object {
        val NAMES_FOR = 5.seconds
        val SAVE_AFTER = 2.seconds
    }
}
