package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.discovery.formatIpv6
import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.duration
import com.vasmarfas.networkhelm.nettools.Ipv4
import com.vasmarfas.networkhelm.nettools.Ipv6Address
import com.vasmarfas.networkhelm.openwrt.present
import com.vasmarfas.networkhelm.openwrt.quote
import com.vasmarfas.networkhelm.ssh.SshSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlin.time.Instant
import kotlin.time.TimeSource

// a table of a Linux host: what it shows, what it reads with, and what changes it; slow ones are read seldom and again after a change
internal class HostTable(
    val fields: List<String>,
    val read: suspend () -> List<Item>,
    val settings: Boolean = false,
    val slow: Boolean = false,
    val arguments: suspend () -> List<Argument> = { emptyList() },
    val add: (suspend (Map<String, String>) -> String)? = null,
    val set: (suspend (String?, Map<String, String?>) -> Unit)? = null,
    val remove: (suspend (List<String>) -> Unit)? = null,
    val move: (suspend (List<String>, String?) -> Unit)? = null,
    val commands: List<String> = emptyList(),
    val run: (suspend (String, Map<String, String>) -> List<Item>)? = null,
    // commands whose answer goes on until the caller stops reading it: a followed log, the load of a container
    val streams: Map<String, (Map<String, String>) -> Flow<Item>> = emptyMap(),
    // one element read by itself, with what the list leaves out: every setting of a container for its form
    val item: (suspend (String) -> Item?)? = null,
    val present: suspend () -> Boolean = { true },
    // the command the host runs for an edit, for the form to show before it is applied, with the rows of the ids as the table gave them last
    val shown: ((EditKind, List<String>, Map<String, String?>, List<Item>) -> String?)? = null,
    // whether a command has anything to do on the host now: a tool that is there is not installed again
    val offers: suspend (String) -> Boolean = { true },
)

internal class LinuxHost(private val ssh: SshSession, password: String? = null, login: (suspend () -> Unit)? = null, time: TimeSource = TimeSource.Monotonic) {
    private var cpu: List<Long>? = null
    private var cpuLoad: String? = null
    private val sampling = Mutex()
    private var found: Set<String>? = null
    private val finding = Mutex()

    // packages put in or taken out change the tools, and with them the windows of the menu
    val toolsChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val root = Root(ssh, password)
    private val guard = LinuxGuard(ssh, root, login)
    private val firewall = LinuxFirewall(ssh, root, ::tools, guard)
    private val packages = LinuxPackages(ssh, root, ::tools) {
        found = null
        toolsChanged.tryEmit(Unit)
    }
    val connections = LinuxConnections(ssh, root, ::tools, packages, time)
    private val storage = LinuxStorage(ssh, root, ::tools)
    private val config = LinuxNetworkConfig(ssh, root, ::tools)
    private val logs = LinuxLogs(ssh, root, ::tools)
    private val vpn = LinuxVpn(ssh, root, ::tools, guard, packages)
    private val proxy = LinuxProxy(ssh, root, ::tools, packages, guard)
    private val docker = LinuxDocker(ssh, root, ::tools, guard, packages)
    private val proxmox = LinuxProxmox(root, ::tools)

    val tables: Map<String, HostTable> = mapOf(
        "interface" to HostTable(
            INTERFACE, ::interfaces, arguments = { INTERFACE_ARGUMENTS + PERSIST }, set = ::setInterface, commands = listOf("monitor-traffic"),
            shown = { kind, _, changes, rows -> rows.singleOrNull()?.get("name")?.takeIf { kind == EditKind.Set }?.let { interfaceSteps(it, changes).joinToString(" && ") } },
        ),
        "interface/virtual" to HostTable(
            VIRTUAL, ::virtuals, arguments = { named(VIRTUAL_ARGUMENTS + PERSIST) }, add = ::addVirtual, remove = ::removeVirtuals,
            shown = { kind, _, values, _ -> values.present().takeIf { kind == EditKind.Add }?.let { virtualCommand(it, it["type"]?.takeIf { type -> type in TUNNEL_KINDS }?.let { type -> linkTunnel(type, it) }) } },
        ),
        "ip/address" to HostTable(
            listOf("address", "network", "interface", "scope", "dynamic"), { addresses(v6 = false) }, arguments = { named(ADDRESS_ARGUMENTS + PERSIST) },
            add = { addAddress(it, v6 = false) }, set = { id, changes -> setAddress(id, changes, v6 = false) }, remove = ::removeAddresses,
            shown = { kind, _, values, rows -> addressShown(kind, values, rows, v6 = false) },
        ),
        "ipv6/address" to HostTable(
            listOf("address", "interface", "scope", "dynamic"), { addresses(v6 = true) }, arguments = { named(ADDRESS_ARGUMENTS + PERSIST, v6 = true) },
            add = { addAddress(it, v6 = true) }, set = { id, changes -> setAddress(id, changes, v6 = true) }, remove = ::removeAddresses,
            shown = { kind, _, values, rows -> addressShown(kind, values, rows, v6 = true) },
        ),
        "ip/route" to HostTable(
            ROUTE, { routes(v6 = false) }, arguments = { named(ROUTE_ARGUMENTS + PERSIST) },
            add = { addRoute(it, v6 = false) }, set = { id, changes -> setRoute(id, changes, v6 = false) }, remove = { removeRoutes(it, v6 = false) },
            shown = { kind, _, values, rows -> routeShown(kind, values, rows, v6 = false) },
        ),
        "ipv6/route" to HostTable(
            ROUTE, { routes(v6 = true) }, arguments = { named(ROUTE_ARGUMENTS + PERSIST, v6 = true) },
            add = { addRoute(it, v6 = true) }, set = { id, changes -> setRoute(id, changes, v6 = true) }, remove = { removeRoutes(it, v6 = true) },
            shown = { kind, _, values, rows -> routeShown(kind, values, rows, v6 = true) },
        ),
        "ip/arp" to HostTable(
            NEIGHBOUR, { neighbours(v6 = false) }, arguments = { named(NEIGHBOUR_ARGUMENTS) },
            add = { addNeighbour(it, v6 = false) }, set = { id, changes -> setNeighbour(id, changes, v6 = false) }, remove = { removeNeighbours(it, v6 = false) },
            shown = { kind, _, values, rows -> neighbourShown(kind, values, rows, v6 = false) },
        ),
        "ipv6/neighbor" to HostTable(
            NEIGHBOUR + "router", { neighbours(v6 = true) }, arguments = { named(NEIGHBOUR_ARGUMENTS, v6 = true) },
            add = { addNeighbour(it, v6 = true) }, set = { id, changes -> setNeighbour(id, changes, v6 = true) }, remove = { removeNeighbours(it, v6 = true) },
            shown = { kind, _, values, rows -> neighbourShown(kind, values, rows, v6 = true) },
        ),
        "ip/socket" to HostTable(SOCKET, ::sockets, present = { "ss" in tools() }),
        "ip/socket/listen" to HostTable(LISTEN, ::listening, present = { "ss" in tools() }),
        "system/resource" to HostTable(
            listOf("uptime", "load", "cpu-load", "cpu-count", "total-memory", "free-memory", "total-swap", "free-swap", "version", "architecture-name", "board-name"),
            { listOf(Item("", resource(sections(*RESOURCE_COMMANDS)))) }, settings = true,
        ),
        "status" to HostTable(STATUS, { listOf(Item("", status())) }, settings = true),
        "system/clock" to HostTable(listOf("date", "time", "gmt-offset"), { listOf(Item("", clock())) }, settings = true),
        "system/process" to HostTable(listOf("pid", "user", "cpu", "memory", "vsz", "stat", "command"), ::processes, commands = SIGNALS.keys.toList(), run = ::signal),
        "system/service" to HostTable(
            // a masked unit is crossed out in the list; in its form the box Enabled would read as started at boot
            listOf("name", "enabled", "load", "status", "running", "description"), ::services,
            commands = listOf("start", "stop", "restart", "reload", "enable", "disable"), run = ::service, present = { "systemctl" in tools() || "rc-service" in tools() },
        ),
    ) + firewall.tables + connections.tables + packages.tables + storage.tables + logs.tables + vpn.tables + proxy.tables + docker.tables + proxmox.tables

    // the tools of the host by name, wherever they lie: over SSH Debian and openSUSE leave /usr/sbin out of PATH, and
    // command -v of busybox answers for the first name only. The menu asks for them from every table at the login, so they are looked for once
    suspend fun tools(): Set<String> = found ?: finding.withLock { found ?: ssh.exec(TOOLS).output.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet().also { found = it } }

    suspend fun traffic(): Map<String, List<Long>> = output("cat /proc/net/dev").lines().drop(2).mapNotNull { line ->
        val name = line.substringBefore(':', "").trim().ifEmpty { return@mapNotNull null }
        val fields = line.substringAfter(':').trim().split(blanks).mapNotNull(String::toLongOrNull)
        if (fields.size < 10) null else name to listOf(fields[0], fields[8], fields[1], fields[9])
    }.toMap()

    private suspend fun output(command: String): String {
        val result = ssh.exec(command)
        if (result.exitStatus != 0 && result.output.isBlank()) throw DeviceException(ErrorCategory.Api, "$command: ${result.error.trim().ifEmpty { "exit ${result.exitStatus}" }}")
        return result.output
    }

    private suspend fun json(command: String): JsonArray = try {
        Json.parseToJsonElement(output(command).ifBlank { "[]" }).jsonArray
    } catch (e: SerializationException) {
        throw DeviceException(ErrorCategory.Api, "$command gave no JSON", e)
    } catch (e: IllegalArgumentException) {
        throw DeviceException(ErrorCategory.Api, "$command gave no list", e)
    }

    private var iproute: Boolean? = null

    private suspend fun iproute(): Boolean = iproute ?: ssh.exec("ip -j link show lo").output.trimStart().startsWith("[").also { iproute = it }

    private suspend fun interfaces(): List<Item> = if (iproute()) json("ip -j -d -s link show").mapNotNull { it as? JsonObject }.map { link ->
        val flags = link.strings("flags")
        val kind = (link["linkinfo"] as? JsonObject)?.text("info_kind")?.takeIf { it.isNotBlank() }
        val stats = link["stats64"] as? JsonObject
        fun counter(direction: String, name: String) = ((stats?.get(direction) as? JsonObject)?.get(name) as? JsonPrimitive)?.longOrNull?.toString().orEmpty()
        val linkType = link.text("link_type")
        link(
            link.text("ifindex"), link.text("ifname"), types[kind] ?: kind ?: types[linkType] ?: linkType, link.text("mtu"),
            link.text("address").takeIf { linkType == "ether" }.orEmpty(), "LOWER_UP" in flags || link.text("operstate") == "UP", "UP" !in flags,
            link.text("ifalias"), link.text("master"), link.text("link"),
            listOf("rx" to "bytes", "tx" to "bytes", "rx" to "packets", "tx" to "packets", "rx" to "dropped", "tx" to "dropped", "rx" to "errors", "tx" to "errors").map { (d, n) -> counter(d, n) },
        )
    } else {
        output(SYSFS).lines().map { it.split('|') }.filter { it.size >= 18 }.map { field ->
            val type = field[16].ifEmpty { arphrd[field[2]] ?: field[2] }
            val up = (field[3].removePrefix("0x").toIntOrNull(16) ?: 0) and 1 == 1
            link(field[1], field[0], types[type] ?: type, field[4], field[6].takeIf { field[2] == "1" }.orEmpty(), field[5] == "up" || field[5] == "unknown" && up, !up, field[17], field[15], "", field.subList(7, 15))
        }
    }

    // the interface of a form is chosen from those of the host
    private suspend fun named(arguments: List<Argument>, v6: Boolean = false): List<Argument> {
        val names = interfaces().mapNotNull { it["name"] }
        return arguments.map {
            when {
                it.name == "interface" || it.name == "parent" -> it.copy(type = ValueType.Enumeration(), choices = names)
                v6 && it.type == ValueType.Ip4Prefix -> it.copy(type = ValueType.Ip6Prefix, description = "2001:db8::5/64")
                v6 && it.type == ValueType.Ip4 -> it.copy(type = ValueType.Ip6)
                v6 && it.name == "dst-address" -> it.copy(description = "2001:db8::/64 or default")
                else -> it
            }
        }
    }

    private fun link(index: String, name: String, type: String, mtu: String, mac: String, running: Boolean, disabled: Boolean, alias: String, master: String, parent: String, counters: List<String>) =
        Item(index, buildMap {
            put("name", name)
            put("type", type)
            put("mtu", mtu)
            put("mac-address", mac.uppercase())
            put("running", "$running")
            put("disabled", "$disabled")
            put("comment", alias)
            if (master.isNotEmpty()) put("master", master)
            if (parent.isNotEmpty()) put("parent", parent)
            listOf("rx-byte", "tx-byte", "rx-packet", "tx-packet", "rx-drop", "tx-drop", "rx-error", "tx-error").zip(counters).forEach { (key, value) -> put(key, value) }
        })

    // what is changed with ip is the state of the running system: a reboot brings back what the network configuration says
    private suspend fun setInterface(id: String?, changes: Map<String, String?>) {
        val name = interfaces().firstOrNull { it.id == id }?.get("name") ?: throw DeviceException(ErrorCategory.MissingItem, "the host has no interface $id")
        val steps = interfaceSteps(name, changes)
        if (changes["disabled"] in ValueType.Flag.on && name == sessionInterface()) throw DeviceException(ErrorCategory.ArgumentValue, "this session goes over $name, and it would end with it")
        if (steps.isNotEmpty()) root.output(steps.joinToString(" && "))
        if (changes["persist"] in ValueType.Flag.on) {
            changes["mtu"]?.ifEmpty { null }?.toIntOrNull()?.let { config.setMtu(name, it) }
            changes["disabled"]?.let { config.setEnabled(name, it !in ValueType.Flag.on) }
        }
    }

    private fun interfaceSteps(name: String, changes: Map<String, String?>): List<String> {
        val device = quote(name)
        return buildList {
            changes["mtu"]?.ifEmpty { null }?.let { mtu ->
                val value = mtu.toIntOrNull()?.takeIf { it in 68..65535 } ?: throw DeviceException(ErrorCategory.ArgumentValue, "mtu: $mtu is not a number from 68 to 65535")
                add("ip link set dev $device mtu $value")
            }
            changes["comment"]?.let { add("ip link set dev $device alias ${quote(it)}") }
            changes["disabled"]?.let { off -> add("ip link set dev $device ${if (off in ValueType.Flag.on) "down" else "up"}") }
        }
    }

    // VLANs, bridges, dummies and tunnels of the kernel: made with ip, and written to the network configuration where asked
    private suspend fun virtuals(): List<Item> {
        val data = if (iproute()) {
            json("ip -j -d link show").mapNotNull { it as? JsonObject }.associate { it.text("ifname") to ((it["linkinfo"] as? JsonObject)?.get("info_data") as? JsonObject) }
        } else {
            emptyMap()
        }
        return interfaces().filter { it["type"] in VIRTUAL_KINDS && !kernelFallback(it) }.map { Item(it.id, it.values + virtualData(it["type"].orEmpty(), data[it["name"]])) }
    }

    private suspend fun addVirtual(values: Map<String, String>): String {
        val kind = values["type"].orEmpty()
        val name = values["name"].orEmpty()
        val tunnel = if (kind in TUNNEL_KINDS) linkTunnel(kind, values) { output("ip -o route get ${quote(it)}").substringAfter(" src ", "").substringBefore(' ') } else null
        root.output(virtualCommand(values, tunnel))
        if (values["persist"] in ValueType.Flag.on) config.addLink(kind, name, values["parent"].orEmpty(), values["vlan-id"]?.toIntOrNull(), tunnel)
        return interfaces().firstOrNull { it["name"] == name }?.id.orEmpty()
    }

    private fun virtualCommand(values: Map<String, String>, tunnel: LinkTunnel?): String {
        val kind = values["type"].orEmpty()
        val name = values["name"].orEmpty().also { if (!DEVICE.matches(it)) throw DeviceException(ErrorCategory.ArgumentValue, "name: $it is no name of an interface") }
        val parent = values["parent"].orEmpty()
        val id = values["vlan-id"]?.toIntOrNull()
        val command = tunnel?.command(name, parent) ?: when (kind) {
            "vlan" -> {
                if (!DEVICE.matches(parent)) throw DeviceException(ErrorCategory.ArgumentValue, "parent: a VLAN goes on an interface")
                if (id == null || id !in 1..4094) throw DeviceException(ErrorCategory.ArgumentValue, "vlan-id: a VLAN has a number from 1 to 4094")
                "ip link add link ${quote(parent)} name ${quote(name)} type vlan id $id"
            }
            "bridge", "dummy" -> "ip link add name ${quote(name)} type $kind"
            else -> throw DeviceException(ErrorCategory.ArgumentValue, "type: $kind is none of ${VIRTUAL_KINDS.joinToString()}")
        }
        return "$command && ip link set dev ${quote(name)} up"
    }

    private suspend fun removeVirtuals(ids: List<String>) {
        val rows = virtuals().associateBy { it.id }
        val names = ids.map { id -> rows[id]?.get("name") ?: throw DeviceException(ErrorCategory.MissingItem, "the host has no virtual interface $id") }
        sessionInterface()?.takeIf { it in names }?.let { throw DeviceException(ErrorCategory.ArgumentValue, "this session goes over $it, and it would end with it") }
        root.output(names.joinToString(" && ") { "ip link del dev ${quote(it)}" })
        for (name in names) alsoKept { config.removeLink(name) }
    }

    // what goes from the running system goes from the network configuration too, where it is there
    private suspend fun alsoKept(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: DeviceException) {
            if (e.category != ErrorCategory.MissingItem && e.category != ErrorCategory.Unsupported) throw e
        }
    }

    // the interface with the address this session came to
    private suspend fun sessionInterface(): String? {
        val local = sessionAddress() ?: return null
        return addressRows(v6 = ':' in local).firstOrNull { it["local"] == local }?.get("ifname")
    }

    private suspend fun addressRows(v6: Boolean): List<Map<String, String>> = if (iproute()) {
        json(if (v6) "ip -j -6 addr show" else "ip -j -4 addr show").mapNotNull { it as? JsonObject }.flatMap { link ->
            link["addr_info"]?.jsonArray.orEmpty().mapNotNull { it as? JsonObject }.map { address -> address.mapValues { plain(it.value) } + ("ifname" to link.text("ifname")) }
        }
    } else {
        output(if (v6) "ip -o -6 addr show" else "ip -o -4 addr show").lines().map { it.substringBefore('\\').trim().split(blanks) }.filter { it.size >= 4 }.map { words ->
            val (local, prefix) = words[3].split('/').let { it[0] to it.getOrElse(1) { "" } }
            val scope = words.indexOf("scope").takeIf { it > 0 }?.let { words.getOrNull(it + 1) }.orEmpty()
            val label = words.last().takeIf { !v6 && words.size > words.indexOf("scope") + 2 && words.indexOf("scope") > 0 }.orEmpty()
            mapOf("ifname" to words[1].removeSuffix(":").substringBefore('@'), "local" to local, "prefixlen" to prefix, "scope" to scope, "label" to label, "dynamic" to "${"dynamic" in words}")
        }
    }

    private suspend fun addresses(v6: Boolean): List<Item> = addressRows(v6).map { address ->
        val local = address["local"].orEmpty()
        val prefix = address["prefixlen"].orEmpty()
        val name = address["ifname"].orEmpty()
        Item("$name/$local/$prefix", buildMap {
            put("address", "$local/$prefix")
            if (!v6) prefix.toIntOrNull()?.let { put("network", network(local, it)) }
            put("interface", address["label"].orEmpty().ifEmpty { name })
            put("scope", address["scope"].orEmpty())
            put("dynamic", "${address["dynamic"] == "true"}")
        })
    }

    private suspend fun addAddress(values: Map<String, String>, v6: Boolean): String {
        root.output(addressCommand(values, v6))
        val address = values["address"].orEmpty()
        val name = values["interface"].orEmpty()
        if (values["persist"] in ValueType.Flag.on) config.addAddress(name, address)
        return "$name/$address"
    }

    private fun addressCommand(values: Map<String, String>, v6: Boolean): String {
        val address = values["address"].orEmpty().also { if (!validPrefix(it, v6)) throw DeviceException(ErrorCategory.ArgumentValue, "address: $it is not an address with its prefix, as 192.0.2.5/24") }
        val name = values["interface"].orEmpty().also { if (!DEVICE.matches(it)) throw DeviceException(ErrorCategory.ArgumentValue, "interface: $it is no interface") }
        return "ip ${if (v6) "-6" else "-4"} addr add $address dev ${quote(name)}"
    }

    // what setAddress runs: the new address, then the old one away
    private fun addressShown(kind: EditKind, values: Map<String, String?>, rows: List<Item>, v6: Boolean): String? = when (kind) {
        EditKind.Add -> addressCommand(values.present(), v6)
        EditKind.Set -> rows.singleOrNull()?.let { old ->
            val name = old.id.substringBefore('/')
            val address = values["address"]?.ifEmpty { null } ?: old["address"].orEmpty()
            val face = values["interface"]?.ifEmpty { null } ?: name
            if (address == old["address"] && face == name) "" else "${addressCommand(mapOf("address" to address, "interface" to face), v6)} && ip addr del ${old["address"]} dev ${quote(name)}"
        }
        else -> null
    }

    // the new address goes on first, so one the host refuses leaves the old in place
    private suspend fun setAddress(id: String?, changes: Map<String, String?>, v6: Boolean) {
        val old = addresses(v6).firstOrNull { it.id == id } ?: throw DeviceException(ErrorCategory.MissingItem, "the host has no address $id")
        val name = old.id.substringBefore('/')
        val address = changes["address"]?.ifEmpty { null } ?: old["address"].orEmpty()
        val face = changes["interface"]?.ifEmpty { null } ?: name
        if (address != old["address"] || face != name) {
            if (old["address"].orEmpty().substringBefore('/') == sessionAddress()) throw DeviceException(ErrorCategory.ArgumentValue, "this session came to ${old["address"]}, and it would end with it")
            addAddress(mapOf("address" to address, "interface" to face), v6)
            root.output("ip addr del ${old["address"]} dev ${quote(name)}")
        }
        // the address as the form has it is what the host comes up with, in place of the old one
        if (changes["persist"] in ValueType.Flag.on) {
            alsoKept { config.removeAddress(name, old["address"].orEmpty()) }
            config.addAddress(face, address)
        }
    }

    private suspend fun sessionAddress(): String? = ssh.exec("echo \$SSH_CONNECTION").output.trim().split(' ').getOrNull(2)?.removePrefix("::ffff:")

    private suspend fun removeAddresses(ids: List<String>) {
        val local = sessionAddress()
        val steps = ids.map { id ->
            val name = id.substringBefore('/')
            val address = id.substringAfter('/')
            if (!DEVICE.matches(name) || !PREFIXED.matches(address)) throw DeviceException(ErrorCategory.MissingItem, "the host has no address $id")
            if (address.substringBefore('/') == local) throw DeviceException(ErrorCategory.ArgumentValue, "this session came to $address, and it would end with it")
            "ip addr del $address dev ${quote(name)}"
        }
        root.output(steps.joinToString(" && "))
        for (id in ids) alsoKept { config.removeAddress(id.substringBefore('/'), id.substringAfter('/')) }
    }

    private suspend fun routeRows(v6: Boolean): List<Map<String, String>> = if (iproute()) {
        json("ip -j ${if (v6) "-6" else "-4"} route show table all").filterIsInstance<JsonObject>().map { route ->
            val metrics = (route["metrics"] as? JsonArray)?.singleOrNull() as? JsonObject
            val mtu = metrics?.takeIf { it.size == 1 }?.get("mtu")?.let(::plain)?.toUIntOrNull()
            val values = route.mapValues { plain(it.value) }
            if (mtu == null) values else values + ("mtu" to mtu.toString())
        }
    } else {
        output("ip ${if (v6) "-6" else "-4"} route show table all").lines().map { it.trim().split(blanks) }.filter { it.isNotEmpty() && it[0].isNotEmpty() }.map { words ->
            val typed = words[0] in routeTypes
            val rest = words.drop(if (typed) 2 else 1)
            val named = rest.zipWithNext().filter { it.first in routeKeys }.associate { (key, value) -> routeKeys.getValue(key) to value }
            named + mapOf("type" to if (typed) words[0] else "", "dst" to words.getOrElse(if (typed) 1 else 0) { "" })
        }
    }

    private suspend fun routes(v6: Boolean): List<Item> = routeRows(v6)
        .filter { it["table"] != "local" && it["type"] !in setOf("local", "broadcast", "anycast", "multicast") }
        .map { route ->
            val destination = route["dst"].orEmpty().let { if (it == "default") (if (v6) "::/0" else "0.0.0.0/0") else if ('/' in it) it else "$it/${if (v6) 128 else 32}" }
            val protocol = route["protocol"].orEmpty()
            val gateway = route["gateway"].orEmpty()
            val static = protocol == "static" || protocol == "boot" || protocol.isEmpty() && gateway.isNotEmpty()
            val table = route["table"].orEmpty().ifEmpty { "main" }
            val from = (route["from"] ?: route["src"])?.takeUnless { it.isBlank() || it == "all" }
            val key = listOfNotNull(destination, gateway, route["dev"].orEmpty(), table, route["metric"].orEmpty(), from)
            Item(key.joinToString("/"), buildMap {
                if (from != null) put("from", from)
                put("dst-address", destination)
                put("gateway", gateway)
                put("interface", route["dev"].orEmpty())
                put("protocol", protocol)
                put("metric", route["metric"].orEmpty())
                put("routing-table", table)
                put("pref-src", route["prefsrc"].orEmpty())
                route["mtu"]?.let { put("mtu", it) }
                if (route.keys.any { it in complexRouteKeys } || "metrics" in route && "mtu" !in route ||
                    route["flags"]?.contains("onlink") == true || route["pref"] in setOf("high", "low")) put("complex", "true")
                put("type", route["type"].orEmpty().ifEmpty { "unicast" })
                put("active", "true")
                put("connect", "${(protocol == "kernel" || protocol.isEmpty()) && route["scope"] == "link" && gateway.isEmpty()}")
                put("static", "$static")
                put("dynamic", "${!static}")
            })
        }

    private suspend fun addRoute(values: Map<String, String>, v6: Boolean): String {
        changeRoutes(v6, emptyList(), values)
        if (values["persist"] in ValueType.Flag.on) keepRoute(values)
        return values["dst-address"].orEmpty()
    }

    private fun routeCommand(values: Map<String, String>, v6: Boolean, replace: Boolean = false, old: Item? = null): String {
        if (!values["from"].isNullOrEmpty()) throw DeviceException(ErrorCategory.Unsupported, "routes with a source prefix are read-only")
        val destination = values["dst-address"].orEmpty().also { if (it != "default" && !validPrefix(it, v6)) throw DeviceException(ErrorCategory.ArgumentValue, "dst-address: $it is not a network, as 192.0.2.0/24") }
        val gateway = values["gateway"].orEmpty().also { if (it.isNotEmpty() && !validAddress(it, v6)) throw DeviceException(ErrorCategory.ArgumentValue, "gateway: $it is no address") }
        val name = values["interface"].orEmpty().also { if (it.isNotEmpty() && !DEVICE.matches(it)) throw DeviceException(ErrorCategory.ArgumentValue, "interface: $it is no interface") }
        if (gateway.isEmpty() && name.isEmpty()) throw DeviceException(ErrorCategory.ArgumentValue, "a route goes through a gateway or an interface")
        val action = if (replace) "replace" else "add"
        val tail = routeTail(gateway, name, values["metric"].orEmpty(), values["routing-table"].orEmpty())
        return "ip ${if (v6) "-6" else "-4"} route $action $destination$tail" + (old?.let { routeAttributes(it, v6) } ?: "")
    }

    private fun routeAttributes(row: Item, v6: Boolean) = buildString {
        if (row["complex"] == "true") throw DeviceException(ErrorCategory.Unsupported, "this route has attributes that cannot be changed here")
        val source = row["pref-src"].orEmpty()
        if (source.isNotEmpty()) {
            if (!validAddress(source, v6)) throw DeviceException(ErrorCategory.ArgumentValue, "pref-src: $source is no address")
            append(" src $source")
        }
        val protocol = row["protocol"]
        when {
            protocol.isNullOrEmpty() -> Unit
            protocol == "static" || protocol == "boot" || protocol.toUByteOrNull() != null -> append(" proto $protocol")
            else -> throw DeviceException(ErrorCategory.Unsupported, "this route has attributes that cannot be changed here")
        }
        row["mtu"]?.toUIntOrNull()?.let { append(" mtu $it") }
    }

    // what setRoute runs: replace under the same key, else the new route and then the old one away
    private fun routeValues(old: Item, changes: Map<String, String?>): Map<String, String> {
        if (changes["persist"] in ValueType.Flag.on && (old["complex"] == "true" || !old["pref-src"].isNullOrEmpty() ||
                old["mtu"] != null || old["protocol"] !in setOf("", "boot", "static"))) {
            throw DeviceException(ErrorCategory.Unsupported, "this route has attributes that cannot be changed here")
        }
        return ROUTE_ARGUMENTS.associate {
            it.name to (if (it.name in changes) changes[it.name] else old[it.name]).orEmpty()
        }
    }

    private fun routeShown(kind: EditKind, values: Map<String, String?>, rows: List<Item>, v6: Boolean): String? = when (kind) {
        EditKind.Add -> routeCommand(values.present(), v6)
        EditKind.Set -> rows.singleOrNull()?.takeIf { it["type"] == "unicast" && it["from"] == null }?.let { old ->
            val merged = routeValues(old, values)
            when {
                merged.all { (name, value) -> value == old[name].orEmpty() } -> ""
                listOf("dst-address", "metric", "routing-table").all { merged[it] == old[it].orEmpty() } -> routeCommand(merged, v6, replace = true, old = old)
                else -> "${routeCommand(merged, v6, old = old)} && ${routeRemoval(old, v6)}"
            }
        }
        else -> null
    }

    private fun routeRemoval(route: Item, v6: Boolean): String {
        if (route["complex"] == "true") throw DeviceException(ErrorCategory.Unsupported, "this route has attributes that cannot be changed here")
        if (route["from"] != null) throw DeviceException(ErrorCategory.Unsupported, "routes with a source prefix are read-only")
        val destination = route["dst-address"].orEmpty()
        val gateway = route["gateway"].orEmpty()
        if (route["type"] !in routeTypes || !validPrefix(destination, v6) || gateway.isNotEmpty() && !validAddress(gateway, v6)) {
            throw DeviceException(ErrorCategory.Unsupported, "this route has attributes that cannot be changed here")
        }
        val type = route["type"]?.takeIf { it != "unicast" }?.let { "$it " }.orEmpty()
        return "ip ${if (v6) "-6" else "-4"} route del $type$destination${routeTail(gateway, route["interface"].orEmpty(), route["metric"].orEmpty(), route["routing-table"].orEmpty())}"
    }

    // a route keeps its place in the table under the same destination, metric and table; another key is a new route, and the old one goes after it is in
    private suspend fun setRoute(id: String?, changes: Map<String, String?>, v6: Boolean) {
        val old = routes(v6).firstOrNull { it.id == id } ?: throw DeviceException(ErrorCategory.MissingItem, "the host has no route $id")
        if (old["from"] != null) throw DeviceException(ErrorCategory.Unsupported, "routes with a source prefix are read-only")
        if (old["type"] != "unicast") throw DeviceException(ErrorCategory.ArgumentValue, "a ${old["type"]} route is removed and added again")
        val merged = routeValues(old, changes)
        if (merged.any { (name, value) -> value != old[name].orEmpty() }) {
            val replace = listOf("dst-address", "metric", "routing-table").all { merged[it] == old[it].orEmpty() }
            changeRoutes(v6, listOf(old), merged, replace)
            if (!replace && changes["persist"] !in ValueType.Flag.on) alsoKept { forgetRoute(old.values) }
        }
        if (changes["persist"] in ValueType.Flag.on) {
            alsoKept { forgetRoute(old.values) }
            keepRoute(merged)
        }
    }

    // the configuration names the main table by leaving it out, and a default route as default
    private fun routeOf(values: Map<String, String>) = listOf(
        values["dst-address"].orEmpty().let { if (it == "0.0.0.0/0" || it == "::/0") "default" else it },
        values["gateway"].orEmpty(), values["interface"].orEmpty(), values["metric"].orEmpty(), values["routing-table"].orEmpty().takeIf { it != "main" }.orEmpty(),
    )

    private suspend fun keepRoute(values: Map<String, String>) = routeOf(values).let { (destination, gateway, name, metric, table) -> config.addRoute(destination, gateway, name, metric, table) }

    private suspend fun forgetRoute(values: Map<String, String>) = routeOf(values).let { (destination, gateway, name, metric, table) -> config.removeRoute(destination, gateway, name, metric, table) }

    private suspend fun removeRoutes(ids: List<String>, v6: Boolean) {
        val rows = routes(v6).associateBy { it.id }
        changeRoutes(v6, ids.distinct().map { id -> rows[id] ?: throw DeviceException(ErrorCategory.MissingItem, "the host has no route $id") })
        for (id in ids) rows[id]?.takeIf { it["type"] == "unicast" }?.let { route -> alsoKept { forgetRoute(route.values) } }
    }

    private suspend fun changeRoutes(v6: Boolean, old: List<Item>, new: Map<String, String>? = null, replace: Boolean = false) {
        val install = new?.let { routeCommand(it, v6, replace, old.singleOrNull()) }
        val remove = old.map { routeRemoval(it, v6) }
        if (install == null && remove.isEmpty()) return
        val ip = if (v6) "ip -6 route" else "ip -4 route"
        val binary = old.isNotEmpty() && iproute()
        val save = if (binary) old.mapIndexed { index, row ->
            "$ip save table ${quote(row["routing-table"].orEmpty())} exact ${quote(row["dst-address"].orEmpty())} > \"\$B/$index\""
        }.joinToString(" && ") else ":"
        // keep the original attributes, including preferred source and protocol, where iproute2 can save them
        val restore = buildList {
            if (install != null) {
                val drop = install.replaceFirst(if (replace) " route replace " else " route add ", " route del ")
                add("if [ -f \"\$1/added\" ]; then $drop || failed=1; fi")
            }
            for ((index, line) in remove.withIndex()) {
                if (binary) add("$ip restore < \"\$1/$index\" || failed=1")
                else {
                    val undo = line.replaceFirst(" route del ", if (replace) " route replace " else " route add ") + routeAttributes(old[index], v6)
                    val flag = if (replace) "added" else "removed$index"
                    add("if [ -f \"\$1/$flag\" ]; then $undo || failed=1; fi")
                }
            }
        }
        val backup = LinuxGuard.Backup("route", save, "failed=0; ${restore.joinToString("; ")}; test \"\$failed\" = 0")
        guard.guarded(backup) { folder ->
            val steps = buildList {
                if (install != null) add("$install && touch ${quote("$folder/added")}")
                if (!replace) remove.forEachIndexed { index, line ->
                    add(if (binary) line else "$line && touch ${quote("$folder/removed$index")}")
                }
            }
            root.output(steps.joinToString(" && "))
        }
    }

    private fun routeTail(gateway: String, name: String, metric: String, table: String): String = buildString {
        if (gateway.isNotEmpty()) append(" via $gateway")
        if (name.isNotEmpty()) append(" dev ${quote(name)}")
        metric.ifEmpty { null }?.let { raw ->
            val value = raw.toLongOrNull()?.takeIf { it in 0L..4_294_967_295L } ?: throw DeviceException(ErrorCategory.ArgumentValue, "metric: $raw is no number")
            append(" metric $value")
        }
        table.ifEmpty { null }?.takeIf { it != "main" }?.let { if (DEVICE.matches(it)) append(" table $it") else throw DeviceException(ErrorCategory.ArgumentValue, "routing-table: $it is no table") }
    }

    private suspend fun neighbourRows(v6: Boolean): List<Map<String, String>> = if (iproute()) {
        json(if (v6) "ip -j -6 neigh show" else "ip -j -4 neigh show").mapNotNull { it as? JsonObject }.map { neighbour ->
            neighbour.mapValues { plain(it.value) } + ("state" to neighbour.strings("state").joinToString(","))
        }
    } else {
        output(if (v6) "ip -6 neigh show" else "ip -4 neigh show").lines().map { it.trim().split(blanks) }.filter { it.size >= 3 }.map { words ->
            val named = words.zipWithNext().filter { it.first == "dev" || it.first == "lladdr" }.associate { it }
            buildMap {
                put("dst", words[0])
                put("dev", named["dev"].orEmpty())
                put("lladdr", named["lladdr"].orEmpty())
                put("state", words.last().takeIf { word -> word.all { it.isUpperCase() } }.orEmpty())
                if ("router" in words) put("router", "true")
            }
        }
    }

    private suspend fun neighbours(v6: Boolean): List<Item> = neighbourRows(v6).map { neighbour ->
        val states = neighbour["state"].orEmpty().split(',').filter { it.isNotEmpty() }
        val mac = neighbour["lladdr"].orEmpty().uppercase()
        Item("${neighbour["dev"]}/${neighbour["dst"]}", buildMap {
            put("address", neighbour["dst"].orEmpty())
            put("mac-address", mac)
            put("interface", neighbour["dev"].orEmpty())
            put("status", states.joinToString(",") { it.lowercase() })
            put("dynamic", "${"PERMANENT" !in states}")
            put("complete", "${mac.isNotEmpty()}")
            if (v6) put("router", "${neighbour["router"] == "true"}")
        })
    }

    private suspend fun addNeighbour(values: Map<String, String>, v6: Boolean): String {
        root.output(neighbourCommand(values, v6))
        return "${values["interface"]}/${values["address"]}"
    }

    private fun neighbourCommand(values: Map<String, String>, v6: Boolean): String {
        val address = values["address"].orEmpty().also { if (!validAddress(it, v6)) throw DeviceException(ErrorCategory.ArgumentValue, "address: $it is no address") }
        val mac = values["mac-address"].orEmpty().also { if (!MAC.matches(it)) throw DeviceException(ErrorCategory.ArgumentValue, "mac-address: $it is no MAC address") }
        val name = values["interface"].orEmpty().also { if (!DEVICE.matches(it)) throw DeviceException(ErrorCategory.ArgumentValue, "interface: $it is no interface") }
        return "ip ${if (v6) "-6" else "-4"} neigh replace $address lladdr $mac dev ${quote(name)} nud permanent"
    }

    // what setNeighbour runs: the entry as the form has it, and the old one away where its address or interface changed
    private fun neighbourShown(kind: EditKind, values: Map<String, String?>, rows: List<Item>, v6: Boolean): String? = when (kind) {
        EditKind.Add -> neighbourCommand(values.present(), v6)
        EditKind.Set -> rows.singleOrNull()?.let { old ->
            val merged = NEIGHBOUR_ARGUMENTS.associate { it.name to (values[it.name]?.ifEmpty { null } ?: old[it.name].orEmpty()) }
            neighbourCommand(merged, v6) + if (merged["address"] != old["address"] || merged["interface"] != old["interface"]) " && ${neighbourRemoval(old.id, v6)}" else ""
        }
        else -> null
    }

    private suspend fun setNeighbour(id: String?, changes: Map<String, String?>, v6: Boolean) {
        val old = neighbours(v6).firstOrNull { it.id == id } ?: throw DeviceException(ErrorCategory.MissingItem, "the host has no neighbour $id")
        val values = NEIGHBOUR_ARGUMENTS.associate { it.name to (changes[it.name]?.ifEmpty { null } ?: old[it.name].orEmpty()) }
        addNeighbour(values, v6)
        if (values["address"] != old["address"] || values["interface"] != old["interface"]) removeNeighbours(listOf(old.id), v6)
    }

    private suspend fun removeNeighbours(ids: List<String>, v6: Boolean) {
        root.output(ids.joinToString(" && ") { neighbourRemoval(it, v6) })
    }

    private fun neighbourRemoval(id: String, v6: Boolean): String {
        val name = id.substringBefore('/')
        val address = id.substringAfter('/')
        if (!DEVICE.matches(name) || !ADDRESS.matches(address)) throw DeviceException(ErrorCategory.MissingItem, "the host has no neighbour $id")
        return "ip ${if (v6) "-6" else "-4"} neigh del $address dev ${quote(name)}"
    }

    private suspend fun sockets(): List<Item> = parseSockets(output("ss -H -tunap"))

    // the ports something waits on and what: root sees the processes of every user, a login without it its own
    private suspend fun listening(): List<Item> {
        val command = "ss -H -tulnpe || echo $UNAVAILABLE; echo $SECTION; cat /etc/passwd"
        val text = try {
            root.output(command)
        } catch (e: DeviceException) {
            if (e.category != ErrorCategory.PermissionDenied) throw e
            output(command)
        }
        val (sockets, passwd) = text.split("$SECTION\n").let { it[0] to it.getOrElse(1) { "" } }
        if (UNAVAILABLE in sockets) throw DeviceException(ErrorCategory.Api, "ss -H -tulnpe failed")
        return parseListening(sockets, passwd)
    }

    private suspend fun sections(vararg commands: String): List<String> =
        output(commands.joinToString("; echo $SECTION; ") { "$it 2>/dev/null" }).split("$SECTION\n")

    private suspend fun resource(parts: List<String>): Map<String, String> = sampling.withLock {
        if (parts.size < 4) throw DeviceException(ErrorCategory.Api, "Incomplete Linux resource data")
        val (uptime, load, memory, stat) = parts
        val (release, machine, count, model) = parts.drop(4) + List(4) { "" }
        val meminfo = memory.lineSequence().mapNotNull { line ->
            line.substringAfter(':').trim().substringBefore(' ').toLongOrNull()?.let { line.substringBefore(':') to it }
        }.toMap()
        val times = stat.trim().split(blanks).drop(1).mapNotNull(String::toLongOrNull)
        val previous = cpu
        if (previous == null || times.size < 8 || previous.size < 8) {
            cpu = times
            cpuLoad = null
        } else {
            val busy = listOf(0, 1, 2, 5, 6, 7).sumOf { times[it] - previous[it] }
            val all = busy + times[3] - previous[3] + times[4] - previous[4]
            // windows that read the resources a moment apart would see a few ticks, most of them the reading itself: the load
            // comes from half a second of every core at least, and the sample before stays until then
            if (all < 0 || busy !in 0L..all) {
                cpu = times
                cpuLoad = null
            } else if (all >= SAMPLE_TICKS * (count.trim().toIntOrNull() ?: 1).coerceAtLeast(1)) {
                cpuLoad = "${busy * 100 / all}"
                cpu = times
            }
        }
        buildMap {
            uptime.trim().substringBefore(' ').substringBefore('.').toLongOrNull()?.let { put("uptime", duration(it)) }
            put("load", load.trim().split(blanks).take(3).joinToString(" "))
            cpuLoad?.let { put("cpu-load", it) }
            put("cpu-count", count.trim())
            meminfo["MemTotal"]?.let { put("total-memory", "${it * 1024}") }
            (meminfo["MemAvailable"] ?: meminfo["MemFree"])?.let { put("free-memory", "${it * 1024}") }
            meminfo["SwapTotal"]?.let { put("total-swap", "${it * 1024}") }
            meminfo["SwapFree"]?.let { put("free-swap", "${it * 1024}") }
            put("version", release.lines().firstOrNull { it.startsWith("PRETTY_NAME=") }?.substringAfter('=')?.trim('"').orEmpty())
            put("architecture-name", machine.trim())
            put("board-name", model.trim().trimEnd('\u0000'))
        }
    }

    private suspend fun status(): Map<String, String> {
        val parts = sections(
            *RESOURCE_COMMANDS,
            "hostname", "uname -r", "systemd-detect-virt", "grep -m1 -i -E '^(model name|hardware|cpu model)' /proc/cpuinfo", DISK_SIZES, "cat /proc/mounts",
            "ip route show default", "grep '^[[:space:]]*nameserver' /etc/resolv.conf", "ip -o addr show",
            "if command -v systemctl >/dev/null; then systemctl --failed --type=service --no-legend --plain --no-pager; else rc-status -a; fi 2>/dev/null || echo $UNAVAILABLE",
            counted("systemctl list-units --type=service --state=running --no-legend --plain --no-pager"),
            "who 2>/dev/null || echo $UNAVAILABLE", busiest("pcpu"), busiest("rss"),
            "for z in /sys/class/thermal/thermal_zone*; do [ -r \$z/temp ] && echo \"\$(cat \$z/type) \$(cat \$z/temp)\"; done",
            counted("ss -H -tuln"),
            "for s in firewalld ufw nftables; do echo \"\$s \$(systemctl is-active \$s)\"; done",
            "if [ -f /var/run/reboot-required ]; then echo yes; elif [ -f /etc/debian_version ]; then echo no; fi",
            "date '+%Y-%m-%d %H:%M:%S'",
        )
        return resource(parts.take(RESOURCE_COMMANDS.size)) + parseHostStatus(parts.drop(RESOURCE_COMMANDS.size))
    }

    private suspend fun clock(): Map<String, String> {
        val now = output("date '+%Y-%m-%d %H:%M:%S %z'").trim().split(' ')
        if (now.size < 3) return emptyMap()
        return mapOf("date" to now[0], "time" to now[1], "gmt-offset" to now[2])
    }

    private suspend fun processes(): List<Item> {
        val full = ssh.exec("ps -eo pid=,user=,pcpu=,rss=,stat=,args=")
        if (full.exitStatus == 0 && full.output.isNotBlank()) {
            return full.output.lines().map { it.trim().split(blanks, limit = 6) }.filter { it.size >= 6 }.map { row ->
                Item(row[0], mapOf("pid" to row[0], "user" to row[1], "cpu" to row[2], "memory" to (row[3].toLongOrNull()?.times(1024)?.toString().orEmpty()), "stat" to row[4], "command" to row[5]))
            }
        }
        // busybox: Alpine prints the columns asked for, OpenWrt only those of ps w
        val busybox = ssh.exec("ps -o pid,user,vsz,stat,args").takeIf { it.exitStatus == 0 && it.output.isNotBlank() }?.output ?: output("ps w")
        return busybox.lines().drop(1).map { it.trim().split(blanks, limit = 5) }.filter { it.size >= 5 }.map { row ->
            Item(row[0], mapOf("pid" to row[0], "user" to row[1], "vsz" to (row[2].toLongOrNull()?.times(1024)?.toString() ?: row[2]), "stat" to row[3], "command" to row[4]))
        }
    }

    private suspend fun signal(command: String, arguments: Map<String, String>): List<Item> {
        val pids = arguments["numbers"].orEmpty().split(',').distinct()
        if (pids.any { pid -> (pid.toIntOrNull() ?: 0) <= 0 || !pid.all { it in '0'..'9' } }) throw DeviceException(ErrorCategory.ArgumentValue, "$pids are not process numbers")
        root.output("kill -${SIGNALS.getValue(command)} ${pids.joinToString(" ")}")
        return emptyList()
    }

    private suspend fun services(): List<Item> = if ("systemctl" in tools()) systemdServices() else openRcServices()

    // the units systemd has loaded, then the ones it only has files of, which enable and start as well
    private suspend fun systemdServices(): List<Item> {
        val (units, files) = sections(
            "systemctl list-units --type=service --all --no-legend --plain --no-pager 2>/dev/null || echo $UNAVAILABLE",
            "systemctl list-unit-files --type=service --no-legend --plain --no-pager 2>/dev/null || echo $UNAVAILABLE",
        ) + List(2) { "" }
        if (UNAVAILABLE in units) throw DeviceException(ErrorCategory.Api, "systemctl list-units failed")
        val listed = files.lines().map { it.trim().split(blanks) }.filter { it.size >= 2 && it[0].endsWith(".service") }.associate { it[0] to it[1] }
        val loaded = units.lines().map { it.trim().split(blanks, limit = 5) }.filter { it.size >= 4 && it[0].endsWith(".service") && it[1] != "not-found" }
        val loadedNames = loaded.mapTo(HashSet()) { it[0] }
        // the files name the template of an instance like wg-quick@wg0, never the instance
        val instances = loadedNames.filter { '@' in it && it !in listed }
        val states = if (instances.isEmpty()) listed else listed + instances.zip(ssh.exec("systemctl is-enabled ${instances.joinToString(" ", transform = ::quote)}").output.lines())
        val unloaded = states.filterKeys { name -> !name.endsWith("@.service") && name !in loadedNames }.filterValues { it != "alias" }
        return loaded.map { row ->
            Item(row[0], linkedMapOf(
                "name" to row[0].removeSuffix(".service"),
                "enabled" to states[row[0]].orEmpty(),
                "load" to row[1],
                "status" to "${row[2]} (${row[3]})",
                "running" to "${row[3] == "running"}",
                "disabled" to "${row[1] == "masked"}",
                "description" to row.getOrElse(4) { "" },
            ))
        } + unloaded.map { (name, state) ->
            Item(name, linkedMapOf("name" to name.removeSuffix(".service"), "enabled" to state, "load" to "", "status" to "inactive (dead)", "running" to "false", "disabled" to "${state == "masked" || state == "masked-runtime"}", "description" to ""))
        }
    }

    // OpenRC: rc-status has the state of what ran, rc-update the runlevels of every service
    private suspend fun openRcServices(): List<Item> {
        val (status, levels) = sections("rc-status -a 2>/dev/null || echo $UNAVAILABLE", "rc-update show -v 2>/dev/null || echo $UNAVAILABLE") + List(2) { "" }
        if (UNAVAILABLE in status || UNAVAILABLE in levels) throw DeviceException(ErrorCategory.Api, "rc-status or rc-update failed")
        val states = openRcStates(status)
        return levels.lines().filter { '|' in it }.map { line ->
            val name = line.substringBefore('|').trim()
            val state = states[name] ?: "stopped"
            Item(name, linkedMapOf(
                "name" to name,
                "enabled" to line.substringAfter('|').trim().split(blanks).filter { it.isNotEmpty() }.joinToString(" "),
                "load" to "",
                "status" to state,
                "running" to "${state == "started"}",
                "disabled" to "false",
                "description" to "",
            ))
        }
    }

    private suspend fun service(command: String, arguments: Map<String, String>): List<Item> {
        val names = arguments["numbers"].orEmpty().split(',').filter { it.isNotEmpty() }.distinct()
        names.firstOrNull { it.startsWith('-') || !DEVICE.matches(it) }?.let { throw DeviceException(ErrorCategory.ArgumentValue, "$it is no service") }
        if (names.isEmpty()) return emptyList()
        val line = if ("systemctl" in tools()) {
            "systemctl $command ${names.joinToString(" ")}"
        } else {
            names.joinToString(" && ") { name ->
                when (command) {
                    "enable" -> "rc-update add $name default"
                    // -a fails over each runlevel the service is not in
                    "disable" -> "{ rc-update -a del $name || ! rc-update show | grep -q '^ *$name |'; }"
                    else -> "rc-service $name $command"
                }
            }
        }
        root.output(line)
        return emptyList()
    }

    private companion object {
        val INTERFACE = listOf(
            "name", "type", "mtu", "mac-address", "running", "disabled", "comment", "master", "parent", "rx-byte", "tx-byte", "rx-packet", "tx-packet",
            "rx-drop", "tx-drop", "rx-error", "tx-error",
        )
        val INTERFACE_ARGUMENTS = listOf(
            Argument("mtu", ValueType.Integer(min = 68, max = 65535)),
            Argument("disabled", ValueType.YesNo),
            Argument("comment", ValueType.Text()),
        )
        val ADDRESS_ARGUMENTS = listOf(
            Argument("address", ValueType.Ip4Prefix, description = "192.0.2.5/24"),
            Argument("interface", ValueType.Text()),
        )
        val ROUTE = listOf("dst-address", "gateway", "interface", "protocol", "metric", "routing-table", "pref-src", "mtu", "from", "type", "active", "connect", "static", "dynamic")
        val ROUTE_ARGUMENTS = listOf(
            Argument("dst-address", ValueType.Text(), description = "192.0.2.0/24 or default"),
            Argument("gateway", ValueType.Ip4, optional = true),
            Argument("interface", ValueType.Text(), optional = true),
            Argument("metric", ValueType.Integer(min = 0, max = 4_294_967_295), optional = true),
            Argument("routing-table", ValueType.Text(), optional = true),
        )
        val PERSIST = Argument("persist", ValueType.YesNo, optional = true)
        val VIRTUAL_KINDS = listOf("vlan", "bridge", "dummy") + TUNNEL_KINDS
        val VIRTUAL = listOf("name", "type", "parent", "vlan-id", "local", "remote", "tunnel-id", "port", "mtu", "mac-address", "running", "disabled", "comment")
        val VIRTUAL_ARGUMENTS = listOf(
            Argument("type", ValueType.Enumeration(closed = true), VIRTUAL_KINDS, default = "vlan"),
            Argument("name", ValueType.Text()),
            Argument("parent", ValueType.Text(), optional = true, depends = listOf(mapOf("type" to "vlan"), mapOf("type" to "vxlan"))),
            Argument("vlan-id", ValueType.Integer(min = 1, max = 4094), optional = true, depends = listOf(mapOf("type" to "vlan"))),
            Argument("local", ValueType.Ip4, optional = true, depends = TUNNEL_KINDS.filter { it != "geneve" }.map { mapOf("type" to it) }),
            Argument("remote", ValueType.Ip4, optional = true, depends = TUNNEL_KINDS.map { mapOf("type" to it) }),
            Argument("tunnel-id", ValueType.Integer(min = 0, max = 4_294_967_295), optional = true, depends = listOf("gre", "gretap", "vxlan", "geneve").map { mapOf("type" to it) }),
            Argument("port", ValueType.Integer(min = 1, max = 65535), optional = true, depends = listOf("vxlan", "geneve").map { mapOf("type" to it) }),
        )
        val NEIGHBOUR = listOf("address", "mac-address", "interface", "status", "dynamic", "complete")
        val NEIGHBOUR_ARGUMENTS = listOf(
            Argument("address", ValueType.Ip4),
            Argument("mac-address", ValueType.Mac),
            Argument("interface", ValueType.Text()),
        )
        val SOCKET = listOf("protocol", "state", "local-address", "local-port", "remote-address", "remote-port", "process", "receive-queue", "send-queue")
        val LISTEN = listOf("protocol", "address", "port", "process", "pid", "user", "interface")
        val STATUS = listOf(
            "hostname", "version", "kernel", "architecture-name", "virtualization", "cpu-model", "cpu-count", "cpu-load", "load", "uptime", "time",
            "total-memory", "free-memory", "total-swap", "free-swap", "gateway", "gateway-interface", "dns-servers", "failed", "running-services", "users",
            "listening", "firewall", "reboot-required",
        )
        val SIGNALS = linkedMapOf("hang-up" to "HUP", "terminate" to "TERM", "kill" to "KILL")
        val DEVICE = Regex("[A-Za-z0-9_.@:-]+")
        val ADDRESS = Regex("[0-9A-Fa-f.:]+")
        val PREFIXED = Regex("[0-9A-Fa-f.:]+/\\d{1,3}")
        val MAC = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

        fun validAddress(text: String, v6: Boolean) = ADDRESS.matches(text) && if (v6) Ipv6Address.parse(text) != null else Ipv4.parse(text) != null

        fun validPrefix(text: String, v6: Boolean) = PREFIXED.matches(text) && if (v6) Ipv6Address.parseWithPrefix(text) != null else Ipv4.parseSubnet(text) != null
    }
}

private const val SECTION = "--rd-section--"
private const val UNAVAILABLE = "--nh-unavailable--"

private fun counted(command: String) =
    "{ $command 2>/dev/null || echo $UNAVAILABLE; } | awk '/^$UNAVAILABLE$/{error=1} END{if(error) print \"$UNAVAILABLE\"; else print NR}'"

// all but the session of the command itself: ps and the shell around it, a moment old, would head the list
internal fun busiest(by: String) = "ps -N -s \$(ps -o sid= -p \$\$) -o pid=,user=,pcpu=,rss=,comm= --sort=-$by 2>/dev/null | head -n 5"

private fun openRcStates(text: String) = text.lineSequence().filter { it.startsWith(" ") && '[' in it }.associate {
    it.trim().substringBefore(' ') to it.substringAfter('[').substringBefore(']').trim()
}

private val RESOURCE_COMMANDS = arrayOf(
    "cat /proc/uptime", "cat /proc/loadavg", "cat /proc/meminfo", "head -1 /proc/stat", "cat /etc/os-release", "uname -m", "grep -c ^processor /proc/cpuinfo",
    "cat /proc/device-tree/model 2>/dev/null || cat /sys/class/dmi/id/product_name",
)

// half a second of one core at USER_HZ 100
private const val SAMPLE_TICKS = 50

private val HOST_TOOLS = listOf(
    "ufw", "firewall-cmd", "nft", "iptables-save", "ip6tables-save", "ipset", "conntrack", "apt-get", "dnf", "yum", "zypper", "pacman", "checkupdates", "apk", "systemctl", "rc-service", "journalctl",
    "ss", "findmnt", "lsblk", "smartctl", "nmcli", "netplan", "networkctl", "ifup",
)

private val TOOLS = "for t in ${(HOST_TOOLS + VPN_TOOLS + DOCKER_TOOLS + PROXMOX_TOOLS).joinToString(" ")}; do " +
    $$"""for d in $(echo "$PATH" | tr : ' ') /usr/local/sbin /usr/local/bin /usr/sbin /sbin /usr/bin /bin; do if [ -f "$d/$t" ]; then echo "$t"; break; fi; done; done"""

private val blanks = Regex("\\s+")

private val types = mapOf("ether" to "ether", "loopback" to "loopback", "wireguard" to "wg", "bridge" to "bridge", "vlan" to "vlan", "bond" to "bond", "none" to "tunnel", "wlan" to "wlan")

private val arphrd = mapOf("1" to "ether", "772" to "loopback", "65534" to "none")

private const val SYSFS = $$"""for d in /sys/class/net/*; do n=${d##*/}; s=$d/statistics; m=$(readlink $d/master 2>/dev/null); """ +
    $$"""t=$(sed -n 's/^DEVTYPE=//p' $d/uevent 2>/dev/null); echo "$n|$(cat $d/ifindex)|$(cat $d/type)|$(cat $d/flags)|$(cat $d/mtu)|$(cat $d/operstate)|""" +
    $$"""$(cat $d/address)|$(cat $s/rx_bytes)|$(cat $s/tx_bytes)|$(cat $s/rx_packets)|$(cat $s/tx_packets)|$(cat $s/rx_dropped)|$(cat $s/tx_dropped)|""" +
    $$"""$(cat $s/rx_errors)|$(cat $s/tx_errors)|${m##*/}|$t|$(cat $d/ifalias 2>/dev/null)"; done"""

private val routeTypes = setOf("unicast", "unreachable", "blackhole", "prohibit", "local", "broadcast", "anycast", "multicast", "throw", "nat")
private val complexRouteKeys = setOf("nexthops", "multipath", "nhid", "encap", "via", "tos", "expires")
private val routeKeys = mapOf("from" to "from", "via" to "gateway", "dev" to "dev", "proto" to "protocol", "scope" to "scope", "src" to "prefsrc", "metric" to "metric", "table" to "table", "mtu" to "mtu")

private val facilities = listOf("kern", "user", "mail", "daemon", "auth", "syslog", "lpr", "news", "uucp", "cron", "authpriv", "ftp", "ntp", "security", "console", "solaris-cron", "local0", "local1", "local2", "local3", "local4", "local5", "local6", "local7")
private val levels = listOf("emerg", "alert", "crit", "err", "warning", "notice", "info", "debug")

private val REAL_FILE_SYSTEMS = setOf("ext2", "ext3", "ext4", "xfs", "btrfs", "zfs", "f2fs", "vfat", "exfat", "ntfs", "ntfs3", "fuseblk", "jfs", "reiserfs", "hfsplus", "nfs", "nfs4", "cifs", "smb3")

// the sections of the dashboard command in its order; a disk is a file system of a device or a share, the root whatever it is
internal fun parseHostStatus(parts: List<String>): Map<String, String> {
    fun part(index: Int) = parts.getOrElse(index) { "" }
    fun available(index: Int) = index in parts.indices && UNAVAILABLE !in parts[index]
    val types = part(5).lines().map { it.split(' ') }.filter { it.size >= 3 }.associate { unescape(it[1]) to it[2] }
    return buildMap {
        put("hostname", part(0).trim())
        put("kernel", part(1).trim())
        put("virtualization", part(2).trim().takeIf { it != "none" }.orEmpty())
        put("cpu-model", part(3).substringAfter(':').trim())
        part(4).lineSequence().drop(1).map { it.trim().split(blanks, limit = 6) }.filter { it.size == 6 }.filter { row ->
            val mount = row[5]
            mount == "/" || row[0].startsWith("/") && types[mount] != "squashfs" || types[mount] in REAL_FILE_SYSTEMS
        }.forEachIndexed { index, row ->
            val mount = row[5]
            put("disk.$index.mount", mount)
            put("disk.$index.device", row[0])
            put("disk.$index.type", types[mount].orEmpty())
            put("disk.$index.size", row[1].toLongOrNull()?.times(1024)?.toString().orEmpty())
            put("disk.$index.used", row[2].toLongOrNull()?.times(1024)?.toString().orEmpty())
            put("disk.$index.free", row[3].toLongOrNull()?.times(1024)?.toString().orEmpty())
            row[4].removeSuffix("%").toIntOrNull()?.let { put("disk.$index.use", it.toString()) }
        }
        val route = part(6).lineSequence().map { it.trim() }.firstOrNull { it.startsWith("default") }.orEmpty().split(blanks)
        fun after(words: List<String>, word: String) = words.indexOf(word).takeIf { it >= 0 }?.let { words.getOrNull(it + 1) }.orEmpty()
        put("gateway", after(route, "via"))
        put("gateway-interface", after(route, "dev").substringBefore('@'))
        put("dns-servers", part(7).lines().mapNotNull { it.trim().split(blanks).getOrNull(1) }.joinToString(", "))
        part(8).lines().map { it.substringBefore('\\').trim().split(blanks) }.filter { it.size >= 4 && "link" != after(it, "scope") && it[1] != "lo" }
            .groupBy({ it[1].substringBefore('@') }, { it[3] }).forEach { (name, addresses) -> put("net.$name.addresses", addresses.joinToString(", ")) }
        val openRc = if (available(9) && '[' in part(9)) openRcStates(part(9)) else emptyMap()
        if (openRc.isNotEmpty()) {
            put("failed", openRc.filterValues { it == "crashed" || it == "failed" }.keys.joinToString(", "))
            put("running-services", openRc.values.count { it == "started" }.toString())
        } else if (available(9)) {
            val failed = part(9).lines().mapNotNull { line -> line.trim().split(blanks, limit = 3).firstOrNull { it.endsWith(".service") } }
            put("failed", failed.joinToString(", ") { it.removeSuffix(".service") })
        }
        if (openRc.isEmpty() && available(10)) {
            val running = part(10).trim()
            if (running.isNotEmpty()) put("running-services", (running.toIntOrNull() ?: running.lineSequence().count { it.isNotBlank() }).toString())
        }
        if (available(11)) put("users", part(11).lines().mapNotNull { it.trim().split(blanks).firstOrNull()?.ifEmpty { null } }.distinct().joinToString(", "))
        for ((key, index) in listOf("top-cpu" to 12, "top-memory" to 13)) {
            part(index).lines().map { it.trim().split(blanks, limit = 5) }.filter { it.size == 5 }.take(5).forEachIndexed { place, row ->
                put("$key.$place.pid", row[0])
                put("$key.$place.user", row[1])
                put("$key.$place.cpu", row[2])
                put("$key.$place.memory", row[3].toLongOrNull()?.times(1024)?.toString().orEmpty())
                put("$key.$place.name", row[4])
            }
        }
        part(14).lines().map { it.trim().split(' ') }.filter { it.size == 2 && it[1].toLongOrNull() != null }.forEachIndexed { index, (zone, milli) ->
            put("temperature.$index.zone", zone)
            put("temperature.$index.celsius", "${milli.toLong() / 1000}")
        }
        val ports = part(15).trim()
        if (available(15) && ports.isNotEmpty()) put("listening", (ports.toIntOrNull() ?: ports.lineSequence().count { it.isNotBlank() }).toString())
        val firewall = part(16).lines().map { it.trim().split(blanks) }.filter { it.size == 2 }
        if (firewall.isNotEmpty()) put("firewall", firewall.filter { it[1] == "active" }.joinToString(", ") { it[0] })
        when (part(17).trim()) {
            "yes" -> put("reboot-required", "true")
            "no" -> put("reboot-required", "false")
        }
        put("time", part(18).trim())
    }
}

private val socketProcess = Regex("""\("([^"]*)",pid=(\d+)""")
private val socketUid = Regex("""\buid:(\d+)""")

internal fun socketFields(lines: Sequence<String>) = lines.map { it.trim().split(blanks, limit = 7) }
    .filter { it.size >= 6 && ':' in it[4] && ':' in it[5] }

internal fun socketAddress(value: String) = value.substringBeforeLast(':').removePrefix("[").removeSuffix("]").removePrefix("::ffff:")

internal fun socketOwners(details: String) = socketProcess.findAll(details).map { "${it.groupValues[1]} (${it.groupValues[2]})" }.distinct()

// udp UNCONN 0 0 0.0.0.0:68 0.0.0.0:* users:(("dhclient",pid=94,fd=7)), without root ss names the processes of the login only
internal fun parseSockets(text: String): List<Item> {
    val seen = HashMap<String, Int>()
    return socketFields(text.lineSequence()).map { row ->
        val process = socketOwners(row.getOrElse(6) { "" }).joinToString(", ")
        val key = "${row[0]} ${row[4]} ${row[5]}"
        val count = (seen[key] ?: 0) + 1
        seen[key] = count
        Item(
            if (count == 1) key else "$key#$count",
            linkedMapOf(
                "protocol" to row[0], "state" to row[1].lowercase(), "local-address" to socketAddress(row[4]), "local-port" to row[4].substringAfterLast(':'),
                "remote-address" to socketAddress(row[5]), "remote-port" to row[5].substringAfterLast(':'), "process" to process, "receive-queue" to row[2], "send-queue" to row[3],
            ),
        )
    }.toList()
}

// tcp LISTEN 0 4096 [::]:22 [::]:* users:(("sshd",pid=1,fd=4)) ino:7812 sk:9 v6only:1 <->; ss -e leaves out the uid of root
internal fun parseListening(sockets: String, passwd: String): List<Item> {
    val users = passwd.lines().map { it.split(':') }.filter { it.size > 2 }.associate { it[2] to it[0] }
    val seen = HashMap<String, Int>()
    return sockets.lineSequence().map { it.trim().split(blanks, limit = 7) }.filter { it.size >= 5 && ':' in it[4] }.map { row ->
        val local = row[4]
        val address = local.substringBeforeLast(':').removePrefix("[").replace("]", "")
        val rest = row.getOrElse(6) { "" }
        val processes = socketProcess.findAll(rest).map { it.groupValues[1] to it.groupValues[2] }.distinct().toList()
        val uid = socketUid.find(rest)?.groupValues?.get(1) ?: if ("ino:" in rest) "0" else null
        val protocol = row[0] + if (':' in address.substringBefore('%')) "6" else ""
        val key = "$protocol $local"
        val count = (seen[key] ?: 0) + 1
        seen[key] = count
        Item(
            if (count == 1) key else "$key#$count",
            linkedMapOf(
                "protocol" to protocol,
                "address" to address.substringBefore('%').removePrefix("::ffff:"),
                "port" to local.substringAfterLast(':'),
                "process" to processes.map { it.first }.distinct().joinToString(", "),
                "pid" to processes.map { it.second }.distinct().joinToString(", "),
                "user" to uid?.let { users[it] ?: it }.orEmpty(),
                "interface" to address.substringAfter('%', ""),
            ),
        )
    }.toList()
}

private fun JsonObject.text(key: String) = this[key]?.let(::plain).orEmpty()

private fun JsonObject.strings(key: String) = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()

private fun plain(value: JsonElement) = (value as? JsonPrimitive)?.contentOrNull ?: value.toString()

private fun network(address: String, prefix: Int): String {
    val bytes = address.split('.').mapNotNull(String::toIntOrNull)
    if (bytes.size != 4) return ""
    return bytes.mapIndexed { i, byte -> byte and (0xFF shl (8 - (prefix - i * 8).coerceIn(0, 8))) and 0xFF }.joinToString(".")
}

internal fun journalEntry(line: String, offset: String, index: Int = 0): Item? {
    val entry = try {
        Json.parseToJsonElement(line) as? JsonObject ?: return null
    } catch (e: SerializationException) {
        return null
    }
    val micros = entry.text("__REALTIME_TIMESTAMP").toLongOrNull() ?: return null
    val priority = entry.text("PRIORITY").toIntOrNull()
    val facility = entry.text("SYSLOG_FACILITY").toIntOrNull()
    val message = when (val value = entry["MESSAGE"]) {
        is JsonArray -> {
            val bytes = value.mapNotNull { (it as? JsonPrimitive)?.longOrNull?.takeIf { n -> n in 0L..255L }?.toByte() }
            if (bytes.size == value.size) bytes.toByteArray().decodeToString() else value.joinToString("\n") { plain(it) }
        }
        else -> value?.let(::plain).orEmpty()
    }
    val identifier = entry.text("SYSLOG_IDENTIFIER")
    return Item(entry.text("__CURSOR").ifEmpty { "time:$micros:$index" }, mapOf(
        "time" to local(micros / 1_000_000, offset),
        "topics" to listOfNotNull(facility?.let { facilities.getOrNull(it) }, priority?.let { levels.getOrNull(it) }).joinToString("."),
        "message" to if (identifier.isEmpty()) message else "$identifier: $message",
    ))
}

internal fun local(seconds: Long, offset: String): String {
    val sign = if (offset.startsWith("-")) -1 else 1
    val digits = offset.trimStart('+', '-')
    val shift = sign * ((digits.take(2).toLongOrNull() ?: 0) * 3600 + (digits.drop(2).take(2).toLongOrNull() ?: 0) * 60)
    return Instant.fromEpochSeconds(seconds + shift).toString().removeSuffix("Z").replace('T', ' ')
}
