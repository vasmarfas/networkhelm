package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.duration
import com.vasmarfas.networkhelm.nettools.Ipv6Address
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.BufferedStream
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

// the connections the kernel tracks for NAT and for the rules that ask for their state, as conntrack or /proc print them, with what the
// host knows of each besides: which way it goes and the process that holds it. A table of them is asked for every few seconds, so while
// a window is open the questions go over one command of root, which sudo logs once with all it runs, and which ends with the last window
internal class LinuxConnections(
    private val ssh: SshSession,
    private val root: Root,
    private val tools: suspend () -> Set<String>,
    private val packages: LinuxPackages,
    private val time: TimeSource,
) {
    val tables: Map<String, HostTable> = mapOf(
        "firewall/connection" to HostTable(
            CONNECTION, ::connections, arguments = { listOf(MARK) }, set = ::setMark, remove = ::remove, commands = listOf("install", "count-traffic"), run = { command, _ -> run(command) },
            present = ::present, offers = ::offers, live = ::followed,
            shown = { kind, ids, changes, _ -> ids.singleOrNull()?.takeIf { kind == EditKind.Set }?.let { id -> markOf(changes)?.let { marking(id, it) } } },
        ),
        "firewall/connection/tracking" to HostTable(
            TRACKING, { listOf(Item("", tracking())) }, settings = true, arguments = { TRACKING_ARGUMENTS }, set = { _, changes -> setTracking(changes) }, present = ::present,
            shown = { kind, _, changes, _ -> if (kind == EditKind.Set) sysctls(changes).takeIf { it.isNotEmpty() }?.let(::setting) else null },
        ),
    )

    private class Channel(val stream: BufferedStream, val script: String)

    // what a row was at the last read: its bytes each way with the uptime they were read at, and its process, which a connection that
    // waits for its last packets has no more
    private class Known(val process: String?, val bytes: List<Long>?, val at: Double, val rates: List<Long>?)

    private val lock = Mutex()
    private var windows = 0
    private var channel: Channel? = null
    private var known = emptyMap<String, Known>()
    private var before: Double? = null
    private var last: Pair<List<Item>, TimeMark>? = null

    private suspend fun present() = tools().any { it in FIREWALL_TOOLS }

    private fun followed(rows: Flow<ListEvent>): Flow<ListEvent> = flow {
        lock.withLock { windows++ }
        try {
            emitAll(rows)
        } finally {
            withContext(NonCancellable) {
                lock.withLock {
                    if (--windows == 0) {
                        close()
                        known = emptyMap()
                        before = null
                        last = null
                    }
                }
            }
        }
    }

    // the table and the forms of its rows ask each for themselves, and share what was read a moment ago
    private suspend fun connections(): List<Item> = lock.withLock {
        last?.takeIf { it.second.elapsedNow() < SHARED }?.let { return@withLock it.first }
        val answer = ask("connections")
        val split = answer.indexOf(SECTION).coerceAtLeast(0)
        val uptime = answer.first().substringBefore(' ').toDoubleOrNull() ?: 0.0
        val host = Addresses(answer.subList(1, split.coerceAtLeast(1)))
        val read = answer.subList(split + 1, answer.size).mapNotNull(::parseConnection).associateBy { it.id }
        // the session of the app is a connection too, so an empty list is one the kernel does not keep
        if (read.isEmpty()) throw untracked()
        // the kernel lists them by the buckets of its hash: a row stays where it was, and the new ones come at the end
        val rows = known.keys.mapNotNull(read::get) + read.values.filter { it.id !in known }
        val ways = rows.map { host.way(it) }
        val unnamed = rows.indices.any { ways[it] != null && ways[it] != FORWARD && rows[it]["protocol"] in SOCKETS && rows[it].id !in known }
        val holders = if (unnamed && "ss" in tools()) holders(parseSockets(ask("sockets").joinToString("\n"))) else null
        val now = LinkedHashMap<String, Known>()
        val items = rows.mapIndexed { index, row ->
            val was = known[row.id]
            val one = counted(row, was, was?.process ?: holders?.let { process(row, ways[index], it) }, uptime)
            now[row.id] = one
            Item(row.id, buildMap {
                putAll(row.values)
                ways[index]?.let { put("direction", it) }
                one.process?.let { put("process", it) }
                one.rates?.let { (sent, answered) ->
                    put("orig-rate", "$sent")
                    put("repl-rate", "$answered")
                }
            })
        }
        if (windows > 0) {
            known = now
            before = uptime
            last = items to time.markNow()
        }
        items
    }

    // bits a second since the last read; a connection the table did not have then has sent all its bytes since
    private fun counted(row: Item, was: Known?, process: String?, uptime: Double): Known {
        val bytes = listOfNotNull(row["orig-bytes"]?.toLongOrNull(), row["repl-bytes"]?.toLongOrNull()).takeIf { it.size == 2 }
        val since = was?.at ?: before
        if (bytes == null || since == null) return Known(process, bytes, uptime, null)
        val passed = uptime - since
        if (passed < 1) return Known(process, was?.bytes ?: bytes, was?.at ?: uptime, was?.rates)
        val rates = bytes.mapIndexed { side, count ->
            val then = was?.bytes?.get(side) ?: 0
            ((if (count < then) count else count - then) * 8 / passed).toLong()
        }
        return Known(process, bytes, uptime, rates)
    }

    private suspend fun ask(question: String): List<String> {
        val script = script(CONNTRACK in tools())
        if (windows == 0) {
            val result = root.exec(script, "$question\n")
            if (END !in result.output) throw DeviceException(ErrorCategory.Api, result.error.trim().ifEmpty { "exit ${result.exitStatus}" })
            return answered(result.output.lines())
        }
        if (channel?.script != script) close()
        val stream = (channel ?: Channel(BufferedStream(root.process(script)), script).also { channel = it }).stream
        val lines = ArrayList<String>()
        try {
            stream.write("$question\n".encodeToByteArray())
            do {
                lines += stream.readLine(MAX_LINE) ?: throw DeviceException(ErrorCategory.ConnectionLost, "the server closed the connection without an answer")
            } while (!lines.last().startsWith(END))
        } finally {
            // the rest of an answer left half read would be taken for the next one
            if (lines.lastOrNull()?.startsWith(END) != true) close()
        }
        return answered(lines)
    }

    private fun answered(lines: List<String>): List<String> {
        val end = lines.indexOfLast { it.startsWith(END) }
        val problem = lines[end].removePrefix(END).trim()
        when {
            problem.isEmpty() -> return lines.subList(0, end)
            problem == HIDDEN -> throw lacking()
            problem.startsWith(MANY) -> throw DeviceException(ErrorCategory.Unsupported, "the host tracks ${problem.substringAfter(' ')} connections, more than the $LIMIT this table shows")
            else -> throw DeviceException(ErrorCategory.Api, problem)
        }
    }

    private fun close() {
        channel?.stream?.close()
        channel = null
    }

    private fun lacking() = DeviceException(ErrorCategory.Unsupported, "this needs conntrack, which the host lacks: the button Install conntrack adds it")

    private fun untracked() = DeviceException(ErrorCategory.Unsupported, "the kernel of this host tracks no connections, as no rule of a firewall or of NAT asks for them")

    private suspend fun changed() = lock.withLock { last = null }

    private suspend fun remove(ids: List<String>) {
        val lines = ids.map { "drop ${selecting(it, zones = true)}" }
        if (CONNTRACK !in tools()) throw lacking()
        val session = ssh.exec("echo \$SSH_CONNECTION").output.trim().split(' ')
        val from = session.first().substringBefore('%')
        val port = session.getOrNull(1)
        if (ids.any { it.startsWith("tcp src=$from ") && " sport=$port " in it }) {
            throw DeviceException(ErrorCategory.ArgumentValue, "this session goes over $from:$port, and it would end with it")
        }
        alone(ids)
        try {
            for (part in lines.chunked(BATCH)) root.output("$DROP\n${part.joinToString("\n")}")
        } finally {
            changed()
        }
    }

    private suspend fun setMark(id: String?, changes: Map<String, String?>) {
        val mark = markOf(changes) ?: return
        val line = marking(id.orEmpty(), mark)
        if (CONNTRACK !in tools()) throw lacking()
        alone(listOf(id.orEmpty()))
        val result = root.exec(line)
        changed()
        // conntrack passes over one that has the mark already, as over one that is gone
        if (NONE in result.error) {
            if (connections().none { it.id == id && (it[MARK.name] ?: "0x0") == mark }) throw DeviceException(ErrorCategory.MissingItem, "the host has no connection $id")
        } else if (result.exitStatus != 0) {
            throw DeviceException(ErrorCategory.Api, result.error.trim().ifEmpty { "exit ${result.exitStatus}" })
        }
    }

    private fun markOf(changes: Map<String, String?>): String? {
        if (MARK.name !in changes) return null
        val text = changes[MARK.name].orEmpty().ifEmpty { "0" }
        val mark = MARKS.number(text)?.takeIf { it in 0..MAX_MARK } ?: throw DeviceException(ErrorCategory.ArgumentValue, "${MARK.name}: $text is not a value it takes")
        return "0x${mark.toString(16)}"
    }

    // conntrack changes a connection only in the zone the host has by default, and there it would find another one of the same addresses
    private fun marking(id: String, mark: String): String {
        if (" zone" in id) throw DeviceException(ErrorCategory.Unsupported, "conntrack sets no mark on a connection in a zone")
        return "conntrack -U ${selecting(id)} -m $mark"
    }

    // conntrack passes over the keys of GRE and would take every tunnel between the two addresses
    private suspend fun alone(ids: List<String>) {
        fun ends(id: String) = id.split(' ').filterNot { "key=" in it }
        val tunnels = ids.filter { it.startsWith("gre ") }.map(::ends).toSet()
        if (tunnels.isNotEmpty() && connections().any { it.id !in ids && ends(it.id) in tunnels }) {
            throw DeviceException(ErrorCategory.Unsupported, "conntrack cannot tell this connection from another one between the same addresses")
        }
    }

    private suspend fun offers(command: String) = if (command == "install") CONNTRACK !in tools() else ssh.exec("cat /proc/sys/net/netfilter/nf_conntrack_acct 2>/dev/null").output.trim() == "0"

    private suspend fun run(command: String): List<Item> {
        if (command == "count-traffic") {
            setTracking(mapOf(command to "yes"))
            return emptyList()
        }
        val said = packages.install(listOf(if ("apt-get" in tools()) CONNTRACK else "conntrack-tools"))
        changed()
        return listOf(Item("", mapOf("output" to said)))
    }

    private suspend fun tracking(): Map<String, String> {
        val (files, stat) = ssh.exec("grep -H '' /proc/sys/net/netfilter/nf_conntrack_* 2>/dev/null; echo $SECTION; cat /proc/net/stat/nf_conntrack 2>/dev/null").output.split("$SECTION\n") + ""
        val kernel = files.lines().filter { ':' in it }.associate { it.substringBefore(':').substringAfterLast("nf_conntrack_") to it.substringAfter(':') }
        val count = kernel["count"] ?: throw untracked()
        val counters = parseTrackingCounters(stat)
        return buildMap {
            put("total-entries", count)
            for ((name, key) in SYSCTLS) kernel[key]?.let { put(name, if (name in SWITCHES) "${it != "0"}" else it) }
            for ((name, key) in COUNTERS) counters[key]?.let { put(name, "$it") }
        }
    }

    // a limit under what is tracked already drops every new connection, the next login too; 0 is no limit
    private suspend fun setTracking(changes: Map<String, String?>) {
        val settings = sysctls(changes)
        changes["max-entries"]?.toLongOrNull()?.takeIf { it > 0 }?.let { limit ->
            val count = tracking()["total-entries"]?.toLongOrNull() ?: 0
            if (limit <= count) throw DeviceException(ErrorCategory.ArgumentValue, "max-entries: $limit is not above the $count connections tracked now")
        }
        if (settings.isNotEmpty()) {
            // of a key that is read-only there, as the limits in a container, sysctl only complains and ends well
            val said = root.output("${setting(settings)} 2>&1 || :").trim()
            if (said.isNotEmpty()) throw DeviceException(ErrorCategory.Api, said)
        }
        // with nothing else changed it keeps the settings as they are now
        if (changes["persist"] in ValueType.Flag.on) root.output(keeping(settings.ifEmpty { sysctls(tracking()) }))
    }

    private fun sysctls(changes: Map<String, String?>): List<String> = SYSCTLS.mapNotNull { (name, key) ->
        val value = (if (name in changes) changes[name].orEmpty() else null) ?: return@mapNotNull null
        val number = if (name in SWITCHES) (if (value in ValueType.Flag.on) 1L else 0L) else value.toLongOrNull()?.takeIf { it in least(name)..Int.MAX_VALUE }
        "net.netfilter.nf_conntrack_$key=${number ?: throw DeviceException(ErrorCategory.ArgumentValue, "$name: $value is not a value it takes")}"
    }

    private fun setting(settings: List<String>) = "sysctl -q -w ${settings.joinToString(" ")}"

    // these keys are there only once the tracking is loaded, which a firewall does after sysctl.d is read, so it is loaded at the start
    private fun keeping(settings: List<String>) = "f=/etc/sysctl.d/99-networkhelm-conntrack.conf; mkdir -p /etc/sysctl.d /etc/modules-load.d && touch \"\$f\" && " +
        "{ grep -v ${settings.joinToString(" ") { "-e '^${it.substringBefore('=')}='" }} \"\$f\"; printf '%s\\n' ${settings.joinToString(" ")}; } > \"\$f.new\" && mv -f \"\$f.new\" \"\$f\" && " +
        "echo nf_conntrack > /etc/modules-load.d/networkhelm-conntrack.conf"

    // the addresses of the host tell which way a connection goes
    private class Addresses(lines: List<String>) {
        private val own = HashSet<String>()
        private val everyone = hashSetOf("255.255.255.255")

        init {
            for ((name, value) in lines.flatMap { it.trim().split(' ').zipWithNext() }) {
                if (name == "inet" || name == "inet6") own += value.substringBefore('/')
                if (name == "brd") everyone += value
            }
        }

        fun way(row: Item): String? {
            if (own.isEmpty()) return null
            val from = mine(row["src-address"].orEmpty())
            val target = row["reply-src-address"].orEmpty()
            return when {
                from && mine(target) -> LOCAL
                from -> OUT
                mine(target) || group(target) -> IN
                else -> FORWARD
            }
        }

        private fun mine(address: String) = address in own || address.startsWith("127.")

        private fun group(address: String) = address in everyone || if (':' in address) address.startsWith("ff") else address.substringBefore('.').toIntOrNull() in 224..239
    }

    private companion object {
        const val CONNTRACK = "conntrack"
        val SOCKETS = setOf("tcp", "udp")
        val SHARED = 2.seconds
        const val BATCH = 200
        // ss names every process of a socket on one line
        const val MAX_LINE = 1 shl 20
        const val MAX_MARK = 4_294_967_295
        val CONNECTION = listOf(
            "protocol", "src-address", "src-port", "dst-address", "dst-port", "direction", "process", "tcp-state", "timeout", "age", "orig-rate", "repl-rate",
            "orig-bytes", "repl-bytes", "orig-packets", "repl-packets", "reply-src-address", "reply-src-port", "reply-dst-address", "reply-dst-port",
            "connection-mark", "labels", "connection-type", "zone", "orig-zone", "reply-zone", "icmp-type", "icmp-code", "icmp-id", "src-key", "dst-key", "security-context",
            "seen-reply", "assured", "fasttrack", "hw-offload", "srcnat", "dstnat",
        )
        val MARKS = ValueType.Integer(min = 0, max = MAX_MARK, scaled = true)
        val MARK = Argument("connection-mark", MARKS, optional = true)

        // the settings of the window by what the kernel calls them after nf_conntrack_
        val SYSCTLS = linkedMapOf(
            "max-entries" to "max", "buckets" to "buckets", "count-traffic" to "acct", "keep-start" to "timestamp", "loose-tcp-tracking" to "tcp_loose",
            "liberal-tcp-tracking" to "tcp_be_liberal", "tcp-syn-sent-timeout" to "tcp_timeout_syn_sent", "tcp-syn-received-timeout" to "tcp_timeout_syn_recv",
            "tcp-established-timeout" to "tcp_timeout_established", "tcp-fin-wait-timeout" to "tcp_timeout_fin_wait", "tcp-close-wait-timeout" to "tcp_timeout_close_wait",
            "tcp-last-ack-timeout" to "tcp_timeout_last_ack", "tcp-time-wait-timeout" to "tcp_timeout_time_wait", "tcp-close-timeout" to "tcp_timeout_close",
            "tcp-max-retrans-timeout" to "tcp_timeout_max_retrans", "tcp-unacked-timeout" to "tcp_timeout_unacknowledged", "udp-timeout" to "udp_timeout",
            "udp-stream-timeout" to "udp_timeout_stream", "icmp-timeout" to "icmp_timeout", "icmpv6-timeout" to "icmpv6_timeout", "generic-timeout" to "generic_timeout",
        )
        val SWITCHES = setOf("count-traffic", "keep-start", "loose-tcp-tracking", "liberal-tcp-tracking")
        val COUNTERS = linkedMapOf("dropped" to "drop", "early-dropped" to "early_drop", "insert-failed" to "insert_failed", "invalid" to "invalid")
        val TRACKING = listOf("total-entries") + SYSCTLS.keys + COUNTERS.keys
        val TRACKING_ARGUMENTS = SYSCTLS.keys.map { name ->
            Argument(name, if (name in SWITCHES) ValueType.YesNo else ValueType.Integer(min = least(name), max = Int.MAX_VALUE.toLong(), unit = "s".takeIf { name.endsWith("-timeout") }))
        } + Argument("persist", ValueType.YesNo, optional = true)

        fun least(name: String) = if (name == "max-entries") 0L else 1L
    }
}

private const val IN = "in"
private const val OUT = "out"
private const val LOCAL = "local"
private const val FORWARD = "forward"

private const val LIMIT = 30_000
private const val SECTION = "--nh-section--"
private const val END = "--nh-end--"
private const val HIDDEN = "--nh-hidden--"
private const val MANY = "--nh-many--"
private const val NONE = " 0 flow entries have been "

// answers a line of its input at a time till the input ends. What a command prints goes out as it comes and what it says of a failure at the
// end of the answer: conntrack counts its rows on stderr every time. Its older versions list one family alone, and it names labels only
// where the host has names for them
private fun script(conntrack: Boolean) = $$"""exec 3>&1
try() { m=$("$@" 2>&1 >&3) || e="$e $m"; }
while read -r what; do
e=
if [ "$what" = sockets ]; then try ss -H -tunap; else
cat /proc/uptime; ip -o addr show; echo $$SECTION
n=$(cat /proc/sys/net/netfilter/nf_conntrack_count 2>/dev/null)
if [ "${n:-0}" -gt $$LIMIT ]; then e="$$MANY $n"
""" + (if (conntrack) CONNTRACK_LIST else PROC_LIST) + $$"""
fi; fi
echo "$$END $(printf %s "$e" | tr '\n' ' ')"
done"""

private const val CONNTRACK_LIST = $$"""elif [ -n "$n" ] || [ -d /sys/module/nf_conntrack ]; then o=extended; [ -f /etc/xtables/connlabel.conf ] && o=extended,labels
try conntrack -L -f ipv4 -o $o; try conntrack -L -f ipv6 -o $o"""

private const val PROC_LIST = $$"""elif [ -f /proc/net/nf_conntrack ]; then try cat /proc/net/nf_conntrack
elif [ -n "$n" ]; then e=$$HIDDEN"""

// one that ended by itself meanwhile is gone as asked
private const val DROP = $$"""drop() { m=$(conntrack -D "$@" 2>&1 >/dev/null) || case "$m" in *"$$NONE"*) ;; *) echo "$m" >&2; exit 1;; esac; }"""

// the protocols conntrack knows by name and filters by their ports, types or keys
private val NAMED = setOf("tcp", "udp", "udplite", "sctp", "dccp", "icmp", "icmpv6", "gre")

private val PROTOCOLS = mapOf(
    "2" to "igmp", "4" to "ipip", "41" to "ipv6", "50" to "esp", "51" to "ah", "88" to "eigrp", "89" to "ospf", "94" to "ipip", "97" to "etherip", "103" to "pim",
    "112" to "vrrp", "115" to "l2tp",
)

// the words of a connection by what the window calls them, the first time for the way it was opened and the second for the way back
private val ORIGINAL = mapOf(
    "src" to "src-address", "dst" to "dst-address", "sport" to "src-port", "dport" to "dst-port", "type" to "icmp-type", "code" to "icmp-code", "id" to "icmp-id",
    "srckey" to "src-key", "dstkey" to "dst-key", "zone-orig" to "orig-zone", "packets" to "orig-packets", "bytes" to "orig-bytes",
)
private val REPLY = mapOf(
    "src" to "reply-src-address", "dst" to "reply-dst-address", "sport" to "reply-src-port", "dport" to "reply-dst-port", "zone-reply" to "reply-zone",
    "packets" to "repl-packets", "bytes" to "repl-bytes", "helper" to "connection-type", "labels" to "labels", "secctx" to "security-context",
)
private val COUNTS = setOf("packets", "bytes")

// ipv4 2 tcp 6 431999 ESTABLISHED src=… dst=… sport=… dport=… packets=… bytes=… src=… dst=… … [ASSURED] mark=0 zone=0 use=2. One the flow
// table took over has neither a timeout nor a state, one with no answer yet has [UNREPLIED] before the way back, and /proc gives GRE words of
// its own before the addresses. The id is what conntrack finds the connection by again
internal fun parseConnection(line: String): Item? {
    val words = line.split(' ').filter { it.isNotEmpty() }
    if (words.size < 6 || !words[0].startsWith("ipv")) return null
    val named = words[2] in NAMED
    val id = StringBuilder(if (named) words[2] else words[3])
    val values = linkedMapOf("protocol" to if (named) words[2] else PROTOCOLS[words[3]] ?: words[3])
    val states = HashSet<String>()
    var ways = 0
    for (word in words.subList(4, words.size)) {
        val name = word.substringBefore('=')
        if (name == "src") ways++
        val value = word.substringAfter('=', "").let { if (it.length == FULL_IPV6) Ipv6Address.parse(it)?.compressed() ?: it else it }
        when {
            word.startsWith("[") -> states += word
            ways == 0 -> when {
                word.all { it in '0'..'9' } -> values["timeout"] = duration(word.toLong())
                name == word -> values["tcp-state"] = word.lowercase().replace('_', '-')
            }
            ways == 1 -> ORIGINAL[name]?.let {
                values[it] = value
                if (name !in COUNTS) id.append(" $name=$value")
            }
            name == "zone" -> if (value != "0") {
                values["zone"] = value
                id.append(" zone=$value")
            }
            name == "mark" -> value.toLongOrNull()?.takeIf { it != 0L }?.let { values["connection-mark"] = "0x${it.toString(16)}" }
            name == "delta-time" -> value.toLongOrNull()?.let { values["age"] = duration(it) }
            ways == 2 -> REPLY[name]?.let { values[it] = value }
        }
    }
    if (ways != 2) return null
    fun same(one: String, other: String) = values[one] == values[other]
    values["seen-reply"] = "${"[UNREPLIED]" !in states}"
    values["assured"] = "${"[ASSURED]" in states}"
    values["fasttrack"] = "${"[OFFLOAD]" in states}"
    values["hw-offload"] = "${"[HW_OFFLOAD]" in states}"
    values["srcnat"] = "${!same("src-address", "reply-dst-address") || !same("src-port", "reply-dst-port")}"
    values["dstnat"] = "${!same("dst-address", "reply-src-address") || !same("dst-port", "reply-src-port")}"
    return Item(id.toString(), values)
}

private const val FULL_IPV6 = 39

private val FILTERS = mapOf("src" to "-s", "dst" to "-d", "sport" to "--sport", "dport" to "--dport", "zone" to "-w", "zone-orig" to "--orig-zone")
private val ICMP_FILTERS = setOf("type", "code", "id")
private val FILTER_VALUE = Regex("[0-9a-fA-F.:]+")
private val PROTOCOL = Regex("[a-z0-9]+")

// what conntrack finds one connection by; a removal names its zone too, and -w 0 is the one a host has by default
private fun selecting(id: String, zones: Boolean = false): String {
    val protocol = id.substringBefore(' ')
    val given = id.split(' ').drop(1).associate { it.substringBefore('=') to it.substringAfter('=', "") } - setOf("srckey", "dstkey")
    if (!PROTOCOL.matches(protocol) || "src" !in given || "dst" !in given || given.any { (name, value) -> name !in FILTERS && name !in ICMP_FILTERS || !FILTER_VALUE.matches(value) }) {
        throw DeviceException(ErrorCategory.MissingItem, "the host has no connection $id")
    }
    val (zone, ends) = given.toList().partition { it.first.startsWith("zone") }
    val chosen = ends + if (zones) zone.ifEmpty { listOf("zone" to "0") } else emptyList()
    return "-f ${if (':' in given.getValue("src")) "ipv6" else "ipv4"} -p $protocol " + chosen.joinToString(" ") { (name, value) -> "${FILTERS[name] ?: "--$protocol-$name"} $value" }
}

// the processes by both ends of their sockets, and by the near one alone where a socket waits or takes from anyone
private fun holders(sockets: List<Item>): Map<String, String> = buildMap {
    for (socket in sockets) {
        val names = socket["process"].orEmpty().split(", ").filter { it.isNotEmpty() }
        if (names.isEmpty()) continue
        val near = side(socket["protocol"], socket["local-address"], socket["local-port"])
        val far = socket["remote-port"]
        val process = names.singleOrNull() ?: names.map { it.substringBeforeLast(" (") }.distinct().joinToString(", ")
        put(if (far == "*") near else side(near, socket["remote-address"], far), process)
    }
}

private fun side(start: String?, address: String?, port: String?): String {
    val host = address.orEmpty().substringBefore('%').removeSuffix("]")
    return "$start ${if (host == "0.0.0.0" || host == "::") "*" else host} $port"
}

// a socket has the addresses from before the NAT of what goes out, and from after the NAT of what comes in
private fun process(row: Item, way: String?, holders: Map<String, String>): String? {
    fun holder(address: String, port: String, farAddress: String, farPort: String): String? {
        val near = side(row["protocol"], row[address], row[port])
        return holders[side(near, row[farAddress], row[farPort])] ?: holders[near] ?: holders[side(row["protocol"], "*", row[port])]
    }
    val opened = if (way == OUT || way == LOCAL) holder("src-address", "src-port", "dst-address", "dst-port") else null
    val answers = if (way == IN || way == LOCAL) holder("reply-src-address", "reply-src-port", "reply-dst-address", "reply-dst-port") else null
    return listOfNotNull(opened, answers).distinct().joinToString(" → ").ifEmpty { null }
}

// a line of names and a line of hexadecimal numbers for each processor
internal fun parseTrackingCounters(text: String): Map<String, Long> {
    val lines = text.lines().map { line -> line.trim().split(' ').filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }
    return lines.firstOrNull().orEmpty().mapIndexed { index, name -> name to lines.drop(1).sumOf { it.getOrNull(index)?.toLongOrNull(16) ?: 0 } }.toMap()
}
