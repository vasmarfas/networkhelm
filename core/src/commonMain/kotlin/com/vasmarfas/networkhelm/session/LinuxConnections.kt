package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Filter
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.model.duration
import com.vasmarfas.networkhelm.nettools.Ipv4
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

data class ConnectionPage(val index: Int = 0, val search: String = "") {
    fun filter() = Filter.Equals(PAGE, "$index $search")

    companion object {
        const val SIZE = 4096
        const val SEARCH_LENGTH = 160
        val path = MenuPath.parse("firewall/connection")
        private const val PAGE = ".connection-page"

        internal fun from(filter: Filter?): ConnectionPage? {
            if (filter == null) return ConnectionPage()
            if (filter !is Filter.Equals || filter.property != PAGE) return null
            val index = filter.value.substringBefore(' ').toIntOrNull()
            val search = filter.value.substringAfter(' ', "")
            if (index == null || index !in 0..Int.MAX_VALUE / SIZE || search.length > SEARCH_LENGTH || search.any { it.isISOControl() }) {
                throw DeviceException(ErrorCategory.ArgumentValue, "invalid connection page")
            }
            return ConnectionPage(index, search)
        }
    }
}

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
            CONNECTION, { page(ConnectionPage()).items }, item = ::connection, arguments = { listOf(MARK) }, set = ::setMark, remove = ::remove,
            commands = listOf("install", "install-tools", "count-traffic"), run = { command, _ -> run(command) },
            present = ::present, offers = ::offers,
            shown = { kind, ids, changes, _ -> ids.singleOrNull()?.takeIf { kind == EditKind.Set }?.let { id -> markOf(changes)?.let { marking(id, it) } } },
        ),
        "firewall/connection/tracking" to HostTable(
            TRACKING, { listOf(Item("", tracking())) }, settings = true, arguments = { TRACKING_ARGUMENTS }, set = { _, changes -> setTracking(changes) }, present = ::present,
            shown = { kind, _, changes, _ -> if (kind == EditKind.Set) sysctls(changes).takeIf { it.isNotEmpty() }?.let(::setting) else null },
        ),
    )

    private class Channel(val stream: BufferedStream, val script: String)

    private class Page {
        var readers = 0
        var last: ListEvent.Snapshot? = null
        var readAt: TimeMark? = null
        var uptime = 0.0
        var socketsAt: TimeMark? = null
        var needSockets = false

        fun recent() = last?.takeIf { readAt?.let { it.elapsedNow() < SHARED } == true }
    }

    private val lock = Mutex()
    private var windows = 0
    private var channel: Channel? = null
    private val pages = mutableMapOf<ConnectionPage, Page>()

    private suspend fun present() = tools().any { it in FIREWALL_TOOLS }

    fun followed(request: ConnectionPage?, rows: Flow<ListEvent>): Flow<ListEvent> = flow {
        lock.withLock {
            windows++
            if (request != null) pages.getOrPut(request) { Page() }.readers++
        }
        try {
            emitAll(rows)
        } finally {
            withContext(NonCancellable) {
                lock.withLock {
                    if (request != null && --pages.getValue(request).readers == 0) pages.remove(request)
                    if (--windows == 0) close()
                }
            }
        }
    }

    private fun search(text: String, proc: Boolean): String {
        if (':' !in text) return text
        val address = Ipv6Address.parse(text.substringAfter('=')) ?: return text
        val prefix = if ('=' in text) text.substringBefore('=') + "=" else ""
        return prefix + if (proc) address.expanded() else address.compressed()
    }

    suspend fun count(request: ConnectionPage): Int = lock.withLock {
        pages[request]?.recent()?.total?.let { return@withLock it }
        val answer = ask("count 0 " + search(request.search, CONNTRACK !in tools()))
        answer.lastOrNull()?.removePrefix(TOTAL)?.toIntOrNull() ?: throw DeviceException(ErrorCategory.Api, "incomplete connection list")
    }

    suspend fun page(request: ConnectionPage): ListEvent.Snapshot = lock.withLock {
        val page = pages[request] ?: Page()
        page.recent()?.let { return@withLock it }
        val query = search(request.search, CONNTRACK !in tools())
        val answer = ask(if (request.index == 0 && query.isEmpty()) "connections" else "page ${request.index * ConnectionPage.SIZE} $query")
        val split = answer.indexOf(SECTION)
        if (split < 1) throw DeviceException(ErrorCategory.Api, "incomplete connection list")
        val uptime = answer.first().substringBefore(' ').toDoubleOrNull() ?: 0.0
        val host = Addresses(answer.subList(1, split))
        val durations = HashMap<Long, String>()
        val previous = page.last
        val known = previous?.items?.associateBy { it.id }.orEmpty()
        val reported = answer.last().removePrefix(TOTAL).toIntOrNull()
        val complete = request.index == 0 && query.isEmpty() && (reported ?: (answer.size - split - 1)) <= ConnectionPage.SIZE &&
            previous != null && (previous.total ?: previous.items.size) <= ConnectionPage.SIZE
        val read = LinkedHashMap<String, Item>(answer.size - split)
        val unnamed = ArrayList<String>()
        for (i in split + 1 until answer.size) {
            val item = connectionRow(answer[i], durations) { id ->
                val old = known[id]
                val way = host.way(this)
                if (way != null) put("direction", way)
                if (way != null && way != FORWARD && get("protocol") in SOCKETS) {
                    val process = old?.get("process")
                    if (process != null) put("process", process) else unnamed += id
                    if (old == null) page.needSockets = true
                }
                if (old != null || complete) rates(old, uptime - page.uptime)
            } ?: continue
            read[item.id] = item
        }
        if (read.isEmpty() && request.index == 0 && query.isEmpty()) throw untracked()
        if (page.needSockets && unnamed.isNotEmpty() && page.socketsAt?.let { it.elapsedNow() < SOCKET_INTERVAL } != true && "ss" in tools()) {
            val holders = holders(ask("sockets"))
            for (id in unnamed) {
                val row = read.getValue(id)
                val process = process(row, row["direction"], holders) ?: continue
                read[id] = Item(id, buildMap(row.values.size + 1) {
                    putAll(row.values)
                    put("process", process)
                })
            }
            page.needSockets = false
            page.socketsAt = time.markNow()
        }
        val rows = ArrayList<Item>(read.size)
        for (id in known.keys) read.remove(id)?.let(rows::add)
        rows.addAll(read.values)
        val result = ListEvent.Snapshot(rows, reported ?: rows.size)
        page.last = result
        page.uptime = uptime
        page.readAt = time.markNow()
        result
    }

    private suspend fun ask(question: String): List<String> {
        val script = connectionScript(CONNTRACK in tools())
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
            problem == HIDDEN -> throw DeviceException(ErrorCategory.Unsupported, "The host does not expose /proc/net/nf_conntrack. Install the Netfilter utility conntrack on this Linux host to read connections.")
            else -> throw DeviceException(ErrorCategory.Api, problem)
        }
    }

    private fun close() {
        channel?.stream?.close()
        channel = null
    }

    private fun lacking() = DeviceException(ErrorCategory.Unsupported, "this needs conntrack, which is unavailable on the host")

    private fun untracked() = DeviceException(ErrorCategory.Unsupported, "the kernel of this host tracks no connections, as no rule of a firewall or of NAT asks for them")

    private suspend fun changed() = lock.withLock { pages.values.forEach { it.readAt = null } }

    // a form may outlive its page, and a destructive command must check both directions on the host
    private suspend fun matching(question: String): List<Item> {
        val answer = ask(question)
        val total = answer.lastOrNull()?.removePrefix(TOTAL)?.toIntOrNull()
        if (total != null && total > ConnectionPage.SIZE) throw DeviceException(ErrorCategory.Unsupported, "too many matching connections to identify one safely")
        return answer.mapNotNull(::parseConnection)
    }

    private suspend fun connection(id: String): Item? = lock.withLock {
        for (page in pages.values) page.recent()?.items?.firstOrNull { it.id == id }?.let { return@withLock it }
        selecting(id)
        val proc = CONNTRACK !in tools()
        val target = id.split(' ').filter { it.substringBefore('=') in FILTERS }.joinToString(" ") { search(it, proc) }
        matching("lookup 0 $target").firstOrNull { it.id == id }
    }

    private suspend fun protectLogin(ids: List<String>) {
        val session = ssh.exec("echo \$SSH_CONNECTION")
        val parts = session.output.trim().split(Regex("\\s+"))
        fun unknown(): Nothing = throw DeviceException(ErrorCategory.Unsupported, "cannot identify the current SSH connection")
        if (session.exitStatus != 0 || parts.size != 4) unknown()
        val client = canonical(parts[0]) ?: unknown()
        val server = canonical(parts[2]) ?: unknown()
        val from = parts[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: unknown()
        val to = parts[3].toIntOrNull()?.takeIf { it in 1..65535 } ?: unknown()
        fun matches(src: String?, sport: String?, dst: String?, dport: String?) =
            sport?.toIntOrNull() == from && dport?.toIntOrNull() == to && canonical(src) == client && canonical(dst) == server
        fun refuse(): Nothing = throw DeviceException(ErrorCategory.ArgumentValue, "this session goes over $client:$from, and it would end with it")
        val targets = ids.toSet()
        for (id in targets) {
            val fields = id.split(' ').drop(1).associate { it.substringBefore('=') to it.substringAfter('=') }
            if (matches(fields["src"], fields["sport"], fields["dst"], fields["dport"])) refuse()
        }
        val rows = lock.withLock { matching("guard $from $to") }
        if (rows.any { it.id in targets && matches(it["reply-dst-address"], it["reply-dst-port"], it["reply-src-address"], it["reply-src-port"]) }) refuse()
    }

    private suspend fun remove(ids: List<String>) {
        val lines = ids.map { "drop ${selecting(it, zones = true)}" }
        if (CONNTRACK !in tools()) throw lacking()
        val tcp = ids.filter { it.startsWith("tcp ") }
        if (tcp.isNotEmpty()) protectLogin(tcp)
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
            val row = id?.let { connection(it) }
            if (row == null || (row[MARK.name] ?: "0x0") != mark) throw DeviceException(ErrorCategory.MissingItem, "the host has no connection $id")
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
        if (tunnels.isNotEmpty() && lock.withLock { matching("page 0 gre ").any { it.id !in ids && ends(it.id) in tunnels } }) {
            throw DeviceException(ErrorCategory.Unsupported, "conntrack cannot tell this connection from another one between the same addresses")
        }
    }

    private suspend fun offers(command: String) = when (command) {
        "install" -> CONNTRACK !in tools() && packages.conntrackPackage() == CONNTRACK
        "install-tools" -> CONNTRACK !in tools() && packages.conntrackPackage() == "conntrack-tools"
        else -> ssh.exec("cat /proc/sys/net/netfilter/nf_conntrack_acct 2>/dev/null").output.trim() == "0"
    }

    private suspend fun run(command: String): List<Item> {
        if (command == "count-traffic") {
            setTracking(mapOf(command to "yes"))
            return emptyList()
        }
        if (!offers(command)) throw DeviceException(ErrorCategory.Unsupported, "conntrack installation is unavailable")
        val said = packages.install(listOf(if (command == "install") CONNTRACK else "conntrack-tools"))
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

        fun way(row: Map<String, String>): String? {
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
        val SOCKET_INTERVAL = 15.seconds
        const val BATCH = 200
        // ss names every process of a socket on one line
        const val MAX_LINE = 1 shl 20
        const val MAX_MARK = 4_294_967_295
        val CONNECTION = listOf(
            "protocol", "src-address", "src-port", "dst-address", "dst-port", "direction", "process", "tcp-state", "timeout", "age", "orig-rate", "repl-rate",
            "orig-bytes", "repl-bytes", "orig-packets", "repl-packets", "reply-src-address", "reply-src-port", "reply-dst-address", "reply-dst-port",
            "connection-mark", "labels", "connection-type", "zone", "orig-zone", "reply-zone", "icmp-type", "icmp-code", "icmp-id", "src-key", "dst-key", "security-context",
            "reply-icmp-type", "reply-icmp-code", "reply-icmp-id", "reply-src-key", "reply-dst-key", "secmark", "use",
            "seen-reply", "assured", "confirmed", "fasttrack", "hw-offload", "srcnat", "dstnat",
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

private const val SECTION = "--nh-section--"
private const val END = "--nh-end--"
private const val HIDDEN = "--nh-hidden--"
private const val TOTAL = "--nh-total-- "
private const val NONE = " 0 flow entries have been "

// answers a line of its input at a time till the input ends. What a command prints goes out as it comes and what it says of a failure at the
// end of the answer: conntrack counts its rows on stderr every time. Its older versions list one family alone, and it names labels only
// where the host has names for them
internal fun connectionScript(conntrack: Boolean) = $$"""exec 3>&1
try() { m=$("$@" 2>&1 >&3) || e="$e ${m:-$1 failed (exit $?)}"; }
finish() {
    if [ -z "$e" ]; then echo "$$END "
    else echo "$$END $(printf %s "$e" | tr '\n' ' ')"
    fi
}
reader=awk
if command -v mawk >/dev/null 2>&1; then reader=mawk; fi
show() {
LC_ALL=C NH_FIND="$text" "$reader" -v mode="$what" -v start="${skip:-0}" -v source="$1" '
BEGIN {
    find = tolower(ENVIRON["NH_FIND"])
    if (mode == "lookup") fields = split(find, keys, " ")
    offset = mode == "page" ? start : 0
    limit = mode == "count" ? 0 : offset + $${ConnectionPage.SIZE}
    fold = find ~ /[a-z]/
}
/^ipv[46] / {
    if (mode == "guard") {
        if ($3 != "tcp" || !index($0 " ", "port=" start " ") || !index($0 " ", "port=" find " ")) next
    } else if (mode == "lookup") {
        for (i=1; i<=fields; i++) if (!index($0 " ", " " keys[i] " ")) next
    } else if (find != "" && !index(fold ? tolower($0) : $0, find)) next
    if (++count > offset && count <= limit) print
    next
}
/^$$END/ { print "$$TOTAL" (count+0); print; ended=1 }
END {
    if (source != "-") print "$$TOTAL" (count+0)
    else if (!ended) exit 1
}' "$1"
}
while read -r what skip text; do
e=
if [ "$what" = sockets ]; then
    ss -H -tunap 2>/dev/null | LC_ALL=C "$reader" '/users:/'
    finish
    continue
fi
cat /proc/uptime; ip -o addr show; echo $$SECTION
n=$(cat /proc/sys/net/netfilter/nf_conntrack_count 2>/dev/null)
""" + (if (conntrack) CONNTRACK_LIST else PROC_LIST) + $$"""
done"""

private const val CONNTRACK_LIST = $$"""if [ -n "$n" ] || [ -d /sys/module/nf_conntrack ]; then o=extended; [ -f /etc/xtables/connlabel.conf ] && o=extended,labels
    { exec 3>&1; try conntrack -L -f ipv4 -o $o; try conntrack -L -f ipv6 -o $o; finish; } | show - || echo "$$END incomplete connection list"
else finish
fi
"""

private const val PROC_LIST = $$"""if [ -f /proc/net/nf_conntrack ]; then try show /proc/net/nf_conntrack
elif [ -n "$n" ]; then e=$$HIDDEN
fi
finish
"""

// one that ended by itself meanwhile is gone as asked
private const val DROP = $$"""drop() { m=$(conntrack -D "$@" 2>&1 >/dev/null) || case "$m" in *"$$NONE"*) ;; *) echo "$m" >&2; exit 1;; esac; }"""

// the protocols conntrack knows by name and filters by their ports, types or keys
private val NAMED = listOf("tcp", "udp", "udplite", "sctp", "dccp", "icmp", "icmpv6", "gre").associateBy { it }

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
    "src" to "reply-src-address", "dst" to "reply-dst-address", "sport" to "reply-src-port", "dport" to "reply-dst-port",
    "type" to "reply-icmp-type", "code" to "reply-icmp-code", "id" to "reply-icmp-id", "srckey" to "reply-src-key", "dstkey" to "reply-dst-key",
    "packets" to "repl-packets", "bytes" to "repl-bytes", "helper" to "connection-type", "secctx" to "security-context", "secmark" to "secmark", "use" to "use",
)
private val COUNTS = setOf("packets", "bytes")
private val DIGITS = Array(10) { it.toString() }

private fun MutableMap<String, String>.rates(old: Item?, elapsed: Double) {
    if (elapsed < 1.0) return
    val sent = get("orig-bytes")?.toLongOrNull() ?: return
    val received = get("repl-bytes")?.toLongOrNull() ?: return
    fun rate(value: Long, name: String): String? {
        val before = if (old == null) 0L else old[name]?.toLongOrNull() ?: return null
        val bytes = if (value < before) value else value - before
        return (bytes * 8.0 / elapsed).toLong().toString()
    }
    rate(sent, "orig-bytes")?.let { put("orig-rate", it) }
    rate(received, "repl-bytes")?.let { put("repl-rate", it) }
}

internal fun parseConnection(line: String): Item? = connectionRow(line, null) {}

private inline fun connectionRow(line: String, durations: MutableMap<Long, String>?, enrich: MutableMap<String, String>.(String) -> Unit): Item? {
    if (!line.startsWith("ipv4 ") && !line.startsWith("ipv6 ")) return null
    val key: String
    val fields = buildMap<String, String>(if (" packets=" in line) 27 else 21) {
        key = connectionFields(line, durations, this) ?: return null
        enrich(key)
    }
    return Item(key, fields)
}

private fun connectionFields(line: String, durations: MutableMap<Long, String>?, values: MutableMap<String, String>): String? {
    val id = StringBuilder(80)
    var replied = true
    var assured = false
    var offload = false
    var hardware = false
    var ways = 0
    var field = 0
    var start = 0
    while (start < line.length) {
        if (line[start] == ' ') {
            start++
            continue
        }
        val from = start
        while (start < line.length && line[start] != ' ') start++
        when (field++) {
            0, 1 -> continue
            2 -> {
                val protocol = NAMED[line.substring(from, start)]
                if (protocol != null) {
                    id.append(protocol)
                    values["protocol"] = protocol
                }
                continue
            }
            3 -> {
                if (id.isEmpty()) {
                    val number = line.substring(from, start)
                    id.append(number)
                    values["protocol"] = PROTOCOLS[number] ?: number
                }
                continue
            }
        }
        if (line[from] == '[') {
            val length = start - from
            fun flag(text: String) = length == text.length && line.startsWith(text, from)
            when {
                flag("[UNREPLIED]") -> replied = false
                flag("[ASSURED]") -> assured = true
                flag("[OFFLOAD]") -> offload = true
                flag("[HW_OFFLOAD]") -> hardware = true
            }
            continue
        }
        var equals = from
        while (equals < start && line[equals] != '=') equals++
        val name = line.substring(from, equals)
        if (equals == start) {
            if (ways == 0) {
                val timeout = name.toLongOrNull()
                if (timeout != null) values["timeout"] = durations?.getOrPut(timeout) { duration(timeout) } ?: duration(timeout)
                else values["tcp-state"] = name.lowercase().replace('_', '-')
            }
            continue
        }
        if (name == "src") ways++
        // labels come last and may contain spaces
        if (ways == 2 && name == "labels") {
            values["labels"] = line.substring(equals + 1).trimEnd()
            break
        }
        val original = if (ways == 2) when (name) {
            "src" -> values["dst-address"]
            "dst" -> values["src-address"]
            "sport" -> values["dst-port"]
            "dport" -> values["src-port"]
            else -> null
        } else null
        val length = start - equals - 1
        val value = when {
            original != null && original.length == length && line.regionMatches(equals + 1, original, 0, length) -> original
            length == 1 && line[equals + 1] in '0'..'9' -> DIGITS[line[equals + 1] - '0']
            length == FULL_IPV6 && (name == "src" || name == "dst") -> line.substring(equals + 1, start).let { Ipv6Address.parse(it)?.compressed() ?: it }
            else -> line.substring(equals + 1, start)
        }
        when {
            ways == 1 -> ORIGINAL[name]?.let {
                values[it] = value
                if (name !in COUNTS) id.append(' ').append(name).append('=').append(value)
            }
            name == "zone" || name == "zone-reply" -> if (value != "0") {
                values[if (name == "zone") "zone" else "reply-zone"] = value
                id.append(' ').append(name).append('=').append(value)
            }
            name == "mark" -> value.toLongOrNull()?.takeIf { it != 0L }?.let { values["connection-mark"] = "0x${it.toString(16)}" }
            name == "delta-time" -> value.toLongOrNull()?.let { values["age"] = duration(it) }
            ways == 2 -> REPLY[name]?.let { values[it] = value }
        }
    }
    if (ways != 2 || "dst-address" !in values || "reply-dst-address" !in values) return null
    fun same(one: String, other: String) = values[one] == values[other]
    values["seen-reply"] = replied.toString()
    // both sources report offload in place of ASSURED and list only the confirmed table
    if (assured || !offload && !hardware) values["assured"] = assured.toString()
    values["confirmed"] = "true"
    values["fasttrack"] = (offload || hardware).toString()
    values["hw-offload"] = hardware.toString()
    values["srcnat"] = "${!same("src-address", "reply-dst-address") || !same("src-port", "reply-dst-port")}"
    values["dstnat"] = "${!same("dst-address", "reply-src-address") || !same("dst-port", "reply-src-port")}"
    return id.toString()
}

private const val FULL_IPV6 = 39

private val FILTERS = mapOf("src" to "-s", "dst" to "-d", "sport" to "--sport", "dport" to "--dport", "zone" to "-w", "zone-orig" to "--orig-zone", "zone-reply" to "--reply-zone")
private val ICMP_FILTERS = setOf("type", "code", "id")
private val FILTER_VALUE = Regex("[0-9a-fA-F.:]+")
private val PROTOCOL = Regex("[a-z0-9]+")

private fun canonical(address: String?): String? {
    val text = address?.substringBefore('%') ?: return null
    Ipv4.parse(text)?.let { return Ipv4.format(it) }
    val ipv6 = Ipv6Address.parse(text) ?: return null
    val parts = ipv6.groups
    if ((0..4).all { parts[it] == 0 } && parts[5] == 0xffff) return Ipv4.format(parts[6] * 65536L + parts[7])
    return ipv6.compressed()
}

// what conntrack finds one connection by; a removal names its zone too, and -w 0 is the one a host has by default
private fun selecting(id: String, zones: Boolean = false): String {
    val protocol = id.substringBefore(' ')
    val given = id.split(' ').drop(1).associate { it.substringBefore('=') to it.substringAfter('=', "") } - setOf("srckey", "dstkey")
    if (!PROTOCOL.matches(protocol) || protocol.toIntOrNull() == 6 || protocol == "tcp" && ("sport" !in given || "dport" !in given) ||
        "src" !in given || "dst" !in given || given.any { (name, value) -> name !in FILTERS && name !in ICMP_FILTERS || !FILTER_VALUE.matches(value) }
    ) {
        throw DeviceException(ErrorCategory.MissingItem, "the host has no connection $id")
    }
    val (zone, ends) = given.toList().partition { it.first.startsWith("zone") }
    val chosen = ends + if (zones) zone.ifEmpty { listOf("zone" to "0") } else emptyList()
    return "-f ${if (':' in given.getValue("src")) "ipv6" else "ipv4"} -p $protocol " + chosen.joinToString(" ") { (name, value) -> "${FILTERS[name] ?: "--$protocol-$name"} $value" }
}

// the processes by both ends of their sockets, and by the near one alone where a socket waits or takes from anyone
private fun holders(lines: List<String>): Map<String, String> = buildMap {
    for (socket in socketFields(lines.asSequence())) {
        val names = socketOwners(socket.getOrNull(6) ?: continue).toList()
        if (names.isEmpty()) continue
        val near = side(socket[0], socketAddress(socket[4]), socket[4].substringAfterLast(':'))
        val far = socket[5].substringAfterLast(':')
        val process = names.singleOrNull() ?: names.map { it.substringBeforeLast(" (") }.distinct().joinToString(", ")
        put(if (far == "*") near else side(near, socketAddress(socket[5]), far), process)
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
    return when {
        opened == null -> answers
        answers == null || opened == answers -> opened
        else -> "$opened \u2192 $answers"
    }
}

// a line of names and a line of hexadecimal numbers for each processor
internal fun parseTrackingCounters(text: String): Map<String, Long> {
    val lines = text.lines().map { line -> line.trim().split(' ').filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }
    return lines.firstOrNull().orEmpty().mapIndexed { index, name -> name to lines.drop(1).sumOf { it.getOrNull(index)?.toLongOrNull(16) ?: 0 } }.toMap()
}
