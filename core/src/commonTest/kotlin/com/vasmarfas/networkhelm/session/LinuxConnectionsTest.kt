package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LinuxConnectionsTest {
    // answers the questions of the table by what the host tracks now, over a channel or a command each, and records the commands it runs
    private class Host(var tools: String = "nft\nss\nconntrack", var rows: List<String> = emptyList()) : SshSession {
        val ran = mutableListOf<String>()
        val asked = mutableListOf<String>()
        val channels = mutableListOf<Channel>()
        var uptime = 1000.0
        var sockets = ""
        var problem = ""
        var total: Int? = null
        var login = ExecResult("192.0.2.10 40004 192.0.2.1 22\n", "", 0)
        var cut = false
        var user = "0"
        var kernel = "nf_conntrack_count:3\nnf_conntrack_max:262144\nnf_conntrack_acct:1"
        val answers = mutableMapOf<String, ExecResult>()

        private fun answer(question: String): String {
            asked += question
            if (question == PASSWORD) return ""
            val body = if (question == "sockets") sockets else "$uptime 9.9\n$ADDRESSES\n--nh-section--\n${rows.joinToString("\n")}\n"
            val count = if (question != "sockets" && total != null) "--nh-total-- $total\n" else ""
            return if (cut) body else "$body$count--nh-end-- $problem\n"
        }

        override suspend fun exec(command: String): ExecResult {
            if (command.startsWith("for t in")) return ExecResult(tools, "", 0)
            if (command == "id -u") return ExecResult("$user\n", "", 0)
            if (command == "sudo -n true") return ExecResult("", "sudo: a password is required", 1)
            if (command == "echo \$SSH_CONNECTION") return login
            if (command.startsWith("grep -H")) return ExecResult(kernel.lines().joinToString("") { "/proc/sys/net/netfilter/$it\n" } + "--nh-section--\n$STATISTICS", "", 0)
            if (command.startsWith("cat /proc/sys/net/netfilter/nf_conntrack_acct")) return ExecResult(kernel.substringAfter("acct:").take(1), "", 0)
            ran += command
            return answers.entries.firstOrNull { command.startsWith(it.key) }?.value ?: ExecResult("", "", 0)
        }

        override suspend fun exec(command: String, input: String): ExecResult = ExecResult(if (command == "sudo -S -p '' true") "" else answer(input.trim()), "", 0)

        override suspend fun process(command: String): ByteStream = Channel(command).also { channels += it }

        inner class Channel(val command: String) : ByteStream {
            private var pending = ByteArray(0)
            var closed = false

            override suspend fun write(bytes: ByteArray) {
                pending += answer(bytes.decodeToString().trim()).encodeToByteArray()
            }

            override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (pending.isEmpty()) return -1
                val count = minOf(length, pending.size)
                pending.copyInto(buffer, offset, 0, count)
                pending = pending.copyOfRange(count, pending.size)
                return count
            }

            override fun close() {
                closed = true
            }
        }

        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = error("no shell")
        override suspend fun sftp(): SftpClient = error("no sftp")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forward")
        override fun close() = Unit
    }

    private val device = DeviceInfo(Platform.Ssh, "rd-test", "Linux 6.8.4", "x86_64", "", emptySet(), setOf("read", "write"))
    private val table = MenuPath.parse("firewall/connection")
    private val tracking = MenuPath.parse("firewall/connection/tracking")

    private fun TestScope.session(host: Host) = SshHostSession(host, device, linux = true, time = testScheduler.timeSource)

    private suspend fun SshHostSession.rows() = (watch(table).first() as ListEvent.Snapshot).items

    private fun read(line: String): Item = assertNotNull(parseConnection(line))

    @Test
    fun aConnectionBehindNatIsReadFromTheLineOfTheHost() {
        val out = read(
            "ipv4     2 tcp      6 431997 ESTABLISHED src=192.0.2.10 dst=198.51.100.20 sport=40001 dport=80 packets=4 bytes=222 " +
                "src=198.51.100.20 dst=198.51.100.1 sport=80 dport=40001 packets=3 bytes=170 [ASSURED] mark=42 delta-time=2 use=1",
        )
        assertEquals("tcp src=192.0.2.10 dst=198.51.100.20 sport=40001 dport=80", out.id)
        assertEquals(
            mapOf(
                "protocol" to "tcp", "timeout" to "4d23h59m57s", "tcp-state" to "established", "src-address" to "192.0.2.10", "dst-address" to "198.51.100.20", "src-port" to "40001", "dst-port" to "80",
                "orig-packets" to "4", "orig-bytes" to "222", "reply-src-address" to "198.51.100.20", "reply-dst-address" to "198.51.100.1", "reply-src-port" to "80", "reply-dst-port" to "40001",
                "repl-packets" to "3", "repl-bytes" to "170", "connection-mark" to "0x2a", "age" to "2s", "seen-reply" to "true", "assured" to "true", "fasttrack" to "false", "hw-offload" to "false",
                "srcnat" to "true", "dstnat" to "false", "confirmed" to "true", "use" to "1",
            ),
            out.values,
        )
        val published = read("ipv4     2 tcp      6 431997 ESTABLISHED src=192.0.2.10 dst=192.0.2.1 sport=40002 dport=8080 src=198.51.100.20 dst=198.51.100.1 sport=80 dport=40002 [ASSURED] mark=0 use=1")
        assertEquals("true" to "true", published["srcnat"] to published["dstnat"])
        assertNull(published["connection-mark"])
        assertNull(published["orig-bytes"])
        val waiting = read("ipv4     2 tcp      6 117 SYN_SENT src=192.0.2.10 dst=198.51.100.99 sport=40007 dport=81 [UNREPLIED] src=198.51.100.99 dst=192.0.2.10 sport=81 dport=40007 mark=0 use=4")
        assertEquals(listOf("syn-sent", "false", "false", "false"), listOf("tcp-state", "seen-reply", "assured", "srcnat").map { waiting[it] })
    }

    @Test
    fun procAndConntrackNameAConnectionAlike() {
        val proc = read(
            "ipv6     10 icmpv6   58 29 src=2001:0db8:0001:0000:0000:0000:0000:0010 dst=2001:0db8:0002:0000:0000:0000:0000:0020 type=128 code=0 id=34650 " +
                "src=2001:0db8:0002:0000:0000:0000:0000:0020 dst=2001:0db8:0001:0000:0000:0000:0000:0010 type=129 code=0 id=34650 mark=0 zone=0 use=2",
        )
        val tool = read("ipv6     10 icmpv6   58 29 src=2001:db8:1::10 dst=2001:db8:2::20 type=128 code=0 id=34650 src=2001:db8:2::20 dst=2001:db8:1::10 type=129 code=0 id=34650 mark=0 use=1")
        assertEquals("2" to "1", proc["use"] to tool["use"])
        assertEquals(tool.values - "use", proc.values - "use")
        assertEquals(tool.id, proc.id)
        assertEquals("icmpv6 src=2001:db8:1::10 dst=2001:db8:2::20 type=128 code=0 id=34650", tool.id)
        assertEquals(listOf("129", "0", "34650"), listOf("reply-icmp-type", "reply-icmp-code", "reply-icmp-id").map { tool[it] })
        assertEquals("false" to "false", tool["srcnat"] to tool["dstnat"])
        val tunnel = read("ipv4     2 gre      47 29 timeout=30, stream_timeout=180 src=192.0.2.10 dst=198.51.100.20 srckey=0x0 dstkey=0x9 [UNREPLIED] src=198.51.100.20 dst=192.0.2.10 srckey=0x9 dstkey=0x0 mark=0 zone=0 use=2")
        assertEquals("gre src=192.0.2.10 dst=198.51.100.20 srckey=0x0 dstkey=0x9", tunnel.id)
        assertEquals(listOf("29s", "0x0", "0x9", null), listOf("timeout", "src-key", "dst-key", "tcp-state").map { tunnel[it] })
        assertEquals("0x9" to "0x0", tunnel["reply-src-key"] to tunnel["reply-dst-key"])
    }

    // the flow table keeps neither the timeout nor the state of what it took over
    @Test
    fun anOffloadedConnectionAndAProtocolWithoutANameAreReadToo() {
        val flow = read("ipv4     2 tcp      6 src=192.0.2.10 dst=198.51.100.20 sport=40001 dport=80 packets=14 bytes=772 src=198.51.100.20 dst=198.51.100.1 sport=80 dport=40001 packets=8 bytes=460 [OFFLOAD] mark=0 use=2")
        assertEquals(listOf("true", "false", null, null, "772"), listOf("fasttrack", "hw-offload", "timeout", "tcp-state", "orig-bytes").map { flow[it] })
        assertNull(flow["assured"])
        val esp = read("ipv4     2 unknown  50 599 src=192.0.2.10 dst=198.51.100.20 [UNREPLIED] src=198.51.100.20 dst=192.0.2.10 mark=0 use=1")
        assertEquals("50 src=192.0.2.10 dst=198.51.100.20" to "esp", esp.id to esp["protocol"])
        assertEquals("253", read("ipv4     2 unknown  253 599 src=192.0.2.10 dst=198.51.100.20 [UNREPLIED] src=198.51.100.20 dst=192.0.2.10 mark=0 use=1")["protocol"])
        assertNull(parseConnection("conntrack v1.4.8 (conntrack-tools): 7 flow entries have been shown."))
        assertNull(parseConnection(""))
    }

    @Test
    fun labelsAndSecurityContextsCannotSetFlagsOrChangeTheConnectionKey() {
        val pair = "ipv4 2 tcp 6 src=192.0.2.10 dst=198.51.100.20 sport=40001 dport=80 src=198.51.100.20 dst=192.0.2.10 sport=80 dport=40001"
        val hardware = read("$pair [HW_OFFLOAD] mark=42 use=1")
        val flags = listOf("seen-reply", "assured", "confirmed", "fasttrack", "hw-offload")
        assertEquals(listOf("true", null, "true", "true", "true"), flags.map { hardware[it] })
        val names = "Office users,Guest wifi [HW_OFFLOAD] [UNREPLIED] [ASSURED] mark=45 zone=2"
        val labelled = read("$pair mark=42 secmark=13 secctx=test:[OFFLOAD] use=1 labels=$names ")
        assertEquals(listOf("true", "false", "true", "false", "false"), flags.map { labelled[it] })
        assertEquals(hardware.id, labelled.id)
        assertEquals(listOf("0x2a", "13", "test:[OFFLOAD]", names), listOf("connection-mark", "secmark", "security-context", "labels").map { labelled[it] })
    }

    @Test
    fun zonesLabelsAndHelpersComeAfterTheAddresses() {
        val zoned = read("ipv4     2 udp      17 29 src=192.0.2.10 dst=198.51.100.20 sport=41001 dport=54 [UNREPLIED] src=198.51.100.20 dst=192.0.2.10 sport=54 dport=41001 mark=0 zone=5 use=1")
        assertEquals("udp src=192.0.2.10 dst=198.51.100.20 sport=41001 dport=54 zone=5" to "5", zoned.id to zoned["zone"])
        val one = read("ipv4     2 udp      17 29 src=192.0.2.10 dst=198.51.100.20 sport=41002 dport=54 zone-orig=7 [UNREPLIED] src=198.51.100.20 dst=192.0.2.10 sport=54 dport=41002 mark=0 use=1")
        assertEquals("udp src=192.0.2.10 dst=198.51.100.20 sport=41002 dport=54 zone-orig=7" to "7", one.id to one["orig-zone"])
        val back = read("ipv4     2 udp      17 29 src=192.0.2.10 dst=198.51.100.20 sport=41003 dport=54 src=198.51.100.20 dst=192.0.2.10 sport=54 dport=41003 zone-reply=3 mark=0 helper=sip use=1 labels=rd-guest,rd-voip")
        assertEquals("udp src=192.0.2.10 dst=198.51.100.20 sport=41003 dport=54 zone-reply=3", back.id)
        assertEquals(listOf("3", "sip", "rd-guest,rd-voip"), listOf("reply-zone", "connection-type", "labels").map { back[it] })
    }

    @Test
    fun anOpenWindowAsksOverOneChannelAndCountsRates() = runTest {
        val host = Host(rows = listOf(WEB, SSH))
        host.sockets = "tcp ESTAB 0 0 192.0.2.1:22 192.0.2.10:40004 users:((\"sshd\",pid=812,fd=4))\n"
        val session = session(host)
        val seen = mutableListOf<List<Item>>()
        val window = launch { session.watch(table).collect { seen += (it as ListEvent.Snapshot).items } }
        advanceTimeBy(2000)
        assertEquals(listOf("forward", "in"), seen.single().map { it["direction"] })
        assertEquals(listOf(null, "sshd (812)"), seen.single().map { it["process"] })
        assertTrue(seen.single().all { it["orig-rate"] == null })
        // the hash of the kernel brings them in another order, one has gone on, one is new, and the socket of the login is there no more
        host.uptime += 4
        host.sockets = ""
        host.rows = listOf(NAME, SSH, WEB.replace("bytes=222", "bytes=1222"))
        advanceTimeBy(3000)
        assertEquals(listOf("40001", "40004", "40005"), seen.last().map { it["src-port"] })
        assertEquals(listOf("2000", "0", "60"), seen.last().map { it["orig-rate"] })
        assertEquals("sshd (812)", seen.last()[1]["process"])
        assertEquals(1, host.channels.size)
        assertEquals(listOf("connections", "sockets", "connections"), host.asked)
        window.cancel()
        testScheduler.runCurrent()
        assertTrue(host.channels.single().closed)
        // a window opened again starts over: what passed while it was closed is no rate
        assertNull(session.rows().first()["orig-rate"])
        assertEquals(2, host.channels.size)
        assertEquals(emptyList(), host.ran)
    }

    @Test
    fun aLoginWithoutRootAsksOverOneCommandOfSudo() = runTest {
        val host = Host(rows = listOf(WEB, SSH)).apply { user = "1000" }
        val session = SshHostSession(host, device, linux = true, time = testScheduler.timeSource, password = PASSWORD)
        val window = launch { session.watch(table).collect {} }
        advanceTimeBy(5000)
        assertEquals(listOf(PASSWORD, "connections", "sockets", "connections"), host.asked)
        assertTrue(host.channels.single().command.startsWith("sudo -k -S -p '' sh -c "), host.channels.single().command)
        window.cancel()
    }

    @Test
    fun countersThatWentBackCountFromZero() = runTest {
        val host = Host(rows = listOf(WEB))
        val rows = mutableListOf<Item>()
        val window = launch { session(host).watch(table).collect { rows += (it as ListEvent.Snapshot).items.single() } }
        advanceTimeBy(1000)
        host.uptime += 2
        host.rows = listOf(WEB.replace("bytes=222", "bytes=100"))
        advanceTimeBy(3000)
        assertEquals("400" to "0", rows.last()["orig-rate"] to rows.last()["repl-rate"])
        window.cancel()
    }

    // the table and the form of a row are two watches of the same path
    @Test
    fun theTableAndTheFormOfARowShareAReading() = runTest {
        val host = Host(rows = listOf(WEB, SSH))
        val session = session(host)
        val windows = List(2) { launch { session.watch(table).collect {} } }
        advanceTimeBy(1000)
        assertEquals(listOf("connections", "sockets"), host.asked)
        windows[0].cancel()
        advanceTimeBy(3000)
        assertEquals(1, host.channels.size)
        assertEquals(false, host.channels.single().closed)
        windows[1].cancel()
        testScheduler.runCurrent()
        assertTrue(host.channels.single().closed)
    }

    @Test
    fun theProcessIsFoundOnTheSideOfTheHost() = runTest {
        val host = Host(
            rows = listOf(
                "ipv4 2 udp 17 29 src=192.0.2.1 dst=198.51.100.71 sport=41641 dport=41641 src=198.51.100.71 dst=192.0.2.1 sport=41641 dport=41641 [ASSURED] mark=0 use=1",
                "ipv4 2 tcp 6 99 ESTABLISHED src=192.0.2.10 dst=192.0.2.1 sport=40010 dport=443 src=192.0.2.1 dst=192.0.2.10 sport=8443 dport=40010 [ASSURED] mark=0 use=1",
                "ipv4 2 tcp 6 99 ESTABLISHED src=127.0.0.1 dst=127.0.0.1 sport=52344 dport=85 src=127.0.0.1 dst=127.0.0.1 sport=85 dport=52344 [ASSURED] mark=0 use=1",
                "ipv4 2 udp 17 29 src=192.0.2.10 dst=192.0.2.255 sport=137 dport=137 [UNREPLIED] src=192.0.2.255 dst=192.0.2.10 sport=137 dport=137 mark=0 use=1",
                "ipv6 10 tcp 6 99 ESTABLISHED src=2001:db8:1::10 dst=2001:db8:1::1 sport=50844 dport=22 src=2001:db8:1::1 dst=2001:db8:1::10 sport=22 dport=50844 [ASSURED] mark=0 use=1",
            ),
        )
        host.sockets = """
            udp UNCONN 0 0 0.0.0.0:41641 0.0.0.0:* users:(("tailscaled",pid=1102,fd=12))
            tcp ESTAB 0 0 192.0.2.1:8443 192.0.2.10:40010 users:(("nginx",pid=31,fd=9),("nginx",pid=30,fd=9))
            tcp ESTAB 0 0 127.0.0.1:52344 127.0.0.1:85 users:(("pveproxy worker",pid=1688,fd=11))
            tcp ESTAB 0 0 127.0.0.1:85 127.0.0.1:52344 users:(("pvedaemon worke",pid=1651,fd=8))
            udp UNCONN 0 0 0.0.0.0:137 0.0.0.0:* users:(("nmbd",pid=77,fd=17))
            tcp LISTEN 0 128 [::]:22 [::]:* users:(("sshd",pid=1,fd=4))
        """.trimIndent() + "\n"
        val rows = session(host).rows()
        assertEquals(listOf("out", "in", "local", "in", "in"), rows.map { it["direction"] })
        assertEquals(listOf("tailscaled (1102)", "nginx", "pveproxy worker (1688) → pvedaemon worke (1651)", "nmbd (77)", "sshd (1)"), rows.map { it["process"] })
    }

    @Test
    fun largeTablesAndSearchUseOnePagePerRequest() = runTest {
        val host = Host("nft", listOf(WEB))
        val session = session(host)
        host.total = 190469
        val page = session.watch(table, ConnectionPage(46).filter()).first() as ListEvent.Snapshot
        assertEquals(190469, page.total)
        assertEquals(read(WEB).id, page.items.single().id)
        assertEquals("page 188416", host.asked.single().trimEnd())
        host.rows = emptyList()
        host.total = 0
        val empty = session.watch(table, ConnectionPage(search = "src=192.0.2.50").filter()).first() as ListEvent.Snapshot
        assertEquals(0, empty.total)
        assertTrue(empty.items.isEmpty())
        assertEquals("page 0 src=192.0.2.50", host.asked.last())
        for (invalid in listOf(ConnectionPage(-1), ConnectionPage(Int.MAX_VALUE), ConnectionPage(search = "a\nsockets"), ConnectionPage(search = "a".repeat(161)))) {
            assertFailsWith<DeviceException> { session.watch(table, invalid.filter()).first() }
        }
        assertEquals(2, host.asked.size)
    }

    @Test
    fun countDoesNotReadTheFirstPageOrItsSockets() = runTest {
        val host = Host(rows = listOf(SSH)).apply { total = 190469 }
        val session = session(host)
        assertEquals(190469, session.count(table))
        assertEquals("count 0", host.asked.single())
        val page = ConnectionPage(index = 1, search = "sport=40004")
        val window = launch { session.watch(table, page.filter()).collect {} }
        advanceTimeBy(1000)
        assertEquals(190469, session.count(table, page.filter()))
        assertEquals(listOf("count 0", "page 4096 sport=40004", "sockets"), host.asked)
        window.cancel()
    }

    @Test
    fun openPagesKeepSeparateSamplesAndDoNotCountOldTrafficOfANewlyVisibleRow() = runTest {
        val host = Host(rows = listOf(WEB)).apply { total = 190469 }
        val session = session(host)
        val seen = mutableListOf<List<Item>>()
        val first = launch { session.watch(table).collect { seen += (it as ListEvent.Snapshot).items } }
        advanceTimeBy(500)
        val second = launch { session.watch(table, ConnectionPage(1).filter()).collect {} }
        advanceTimeBy(500)
        host.rows = listOf(WEB.replace("bytes=222", "bytes=322"), NAME)
        host.uptime += 2
        advanceTimeBy(3000)
        assertEquals(listOf("400", null), seen.last().map { it["orig-rate"] })
        assertEquals(1, host.channels.size)
        first.cancel()
        testScheduler.runCurrent()
        assertNull(session.rows().first()["orig-rate"])
        second.cancel()
        testScheduler.runCurrent()
        assertTrue(host.channels.single().closed)
    }

    @Test
    fun processLookupIsLimitedAndCatchesUpWhenTheTableChanges() = runTest {
        val host = Host(rows = listOf(SSH))
        val session = session(host)
        val seen = mutableListOf<Item>()
        val window = launch { session.watch(table).collect { seen += (it as ListEvent.Snapshot).items.single() } }
        advanceTimeBy(1000)
        host.rows = listOf(SSH.replace("40004", "40005"))
        host.sockets = "tcp ESTAB 0 0 192.0.2.1:22 192.0.2.10:40005 users:((\"sshd\",pid=812,fd=4))\n"
        advanceTimeBy(13000)
        assertEquals(1, host.asked.count { it == "sockets" })
        assertNull(seen.last()["process"])
        advanceTimeBy(3000)
        assertEquals(2, host.asked.count { it == "sockets" })
        assertEquals("sshd (812)", seen.last()["process"])
        window.cancel()
    }

    @Test
    fun addressesAreSearchedInTheNotationOfTheHost() = runTest {
        val host = Host("nft", listOf(WEB))
        val session = session(host)
        session.watch(table, ConnectionPage(search = "src=2001:db8::1").filter()).first()
        assertEquals("page 0 src=2001:0db8:0000:0000:0000:0000:0000:0001", host.asked.single())
        val other = Host(rows = listOf(WEB))
        session(other).watch(table, ConnectionPage(search = "2001:0db8:0000:0000:0000:0000:0000:0001").filter()).first()
        assertEquals("page 0 2001:db8::1", other.asked.single())
        assertEquals(read(WEB), session.get(table, read(WEB).id))
        assertEquals("lookup 0 src=192.0.2.10 dst=198.51.100.20 sport=40001 dport=80", host.asked.last())
    }

    @Test
    fun removingTcpRequiresAnIdentifiableLoginAndChecksTheTranslatedReply() = runTest {
        val translated = SSH.replaceFirst("dst=192.0.2.1 sport=40004 dport=22", "dst=198.51.100.40 sport=40004 dport=2222")
        val host = Host(rows = listOf(translated))
        val session = session(host)
        suspend fun refused(row: String) = assertFailsWith<DeviceException> { session.remove(table, listOf(read(row).id)) }
        assertEquals(ErrorCategory.ArgumentValue, refused(translated).category)
        assertEquals("guard 40004 22", host.asked.single())
        host.login = ExecResult("::ffff:192.0.2.10 40004 ::ffff:192.0.2.1 22", "", 0)
        assertEquals(ErrorCategory.ArgumentValue, refused(SSH).category)
        host.login = ExecResult("192.0.2.10 40004 192.0.2.1 22", "", 1)
        assertEquals(ErrorCategory.Unsupported, refused(WEB).category)
        host.login = ExecResult("", "", 0)
        assertEquals(ErrorCategory.Unsupported, refused(WEB).category)
        assertTrue(host.ran.isEmpty())
    }

    @Test
    fun aListTheHostCannotGiveSaysWhy() = runTest {
        val host = Host()
        val session = session(host)
        suspend fun said() = assertFailsWith<DeviceException> { session.rows() }.message
        assertEquals("the kernel of this host tracks no connections, as no rule of a firewall or of NAT asks for them", said())
        host.problem = "--nh-hidden--"
        assertEquals("The host does not expose /proc/net/nf_conntrack. Install the Netfilter utility conntrack on this Linux host to read connections.", said())
        host.problem = "conntrack v1.4.8 (conntrack-tools): Operation failed: such conntrack doesn't exist"
        assertEquals(host.problem, said())
        // an answer that breaks off closes its channel, and the next question opens another
        host.problem = ""
        host.rows = listOf(WEB)
        host.cut = true
        assertEquals("the server closed the connection without an answer", said())
        assertTrue(host.channels.all { it.closed })
        host.cut = false
        assertEquals(1, session.rows().size)
    }

    @Test
    fun aReplyZoneKeepsIdenticalTuplesApartForReadingAndRemoval() = runTest {
        val row = "ipv4 2 udp 17 29 src=192.0.2.10 dst=198.51.100.20 sport=41003 dport=54 src=198.51.100.20 dst=192.0.2.10 sport=54 dport=41003"
        val host = Host(rows = listOf("$row mark=0 use=1", "$row zone-reply=3 mark=0 use=1"))
        val session = session(host)
        val rows = session.rows()
        assertEquals(2, rows.size)
        val id = rows.single { it["reply-zone"] == "3" }.id
        assertEquals("3", session.get(table, id)?.get("reply-zone"))
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { session.set(table, id, mapOf("connection-mark" to "1")) }.category)
        assertNull(session.hostCommand(table, EditKind.Set, listOf(id), mapOf("connection-mark" to "1")))
        session.remove(table, listOf(id))
        assertEquals("drop -f ipv4 -p udp -s 192.0.2.10 -d 198.51.100.20 --sport 41003 --dport 54 --reply-zone 3", host.ran.single().lines().last())
    }

    @Test
    fun removingFindsEachConnectionByItsAddressesAndZone() = runTest {
        val host = Host(rows = listOf(WEB))
        session(host).remove(
            table,
            listOf(
                "tcp src=192.0.2.10 dst=198.51.100.20 sport=40001 dport=80", "icmpv6 src=2001:db8:1::10 dst=2001:db8:2::20 type=128 code=0 id=34650",
                "udp src=192.0.2.10 dst=198.51.100.20 sport=41001 dport=54 zone=5", "udp src=192.0.2.10 dst=198.51.100.20 sport=41002 dport=54 zone-orig=7", "50 src=192.0.2.10 dst=198.51.100.20",
            ),
        )
        assertEquals(
            listOf(
                "drop -f ipv4 -p tcp -s 192.0.2.10 -d 198.51.100.20 --sport 40001 --dport 80 -w 0",
                "drop -f ipv6 -p icmpv6 -s 2001:db8:1::10 -d 2001:db8:2::20 --icmpv6-type 128 --icmpv6-code 0 --icmpv6-id 34650 -w 0",
                "drop -f ipv4 -p udp -s 192.0.2.10 -d 198.51.100.20 --sport 41001 --dport 54 -w 5",
                "drop -f ipv4 -p udp -s 192.0.2.10 -d 198.51.100.20 --sport 41002 --dport 54 --orig-zone 7",
                "drop -f ipv4 -p 50 -s 192.0.2.10 -d 198.51.100.20 -w 0",
            ),
            host.ran.single().lines().drop(1),
        )
    }

    @Test
    fun theConnectionOfTheSessionAndWhatConntrackCannotTellApartStay() = runTest {
        val tunnels = listOf("0x0", "0x9").map { "ipv4 2 gre 47 29 src=192.0.2.10 dst=198.51.100.20 srckey=0x0 dstkey=$it src=198.51.100.20 dst=192.0.2.10 srckey=$it dstkey=0x0 mark=0 use=1" }
        val host = Host(rows = listOf(SSH) + tunnels)
        val session = session(host)
        val ids = tunnels.map { read(it).id }
        suspend fun refused(vararg id: String) = assertFailsWith<DeviceException> { session.remove(table, id.toList()) }
        assertEquals("this session goes over 192.0.2.10:40004, and it would end with it", refused(ids[0], read(SSH).id).message)
        assertEquals("conntrack cannot tell this connection from another one between the same addresses", refused(ids[0]).message)
        assertEquals(ErrorCategory.MissingItem, refused("tcp src=192.0.2.10;reboot dst=192.0.2.1").category)
        assertEquals(ErrorCategory.MissingItem, refused("tcp src=192.0.2.10 dst=192.0.2.1 flags=1").category)
        assertEquals(ErrorCategory.MissingItem, refused("").category)
        assertEquals(emptyList(), host.ran)
        session.remove(table, ids)
        assertEquals(3, host.ran.single().lines().size)
        host.tools = "nft"
        assertEquals(ErrorCategory.Unsupported, assertFailsWith<DeviceException> { session(host).remove(table, ids) }.category)
    }

    @Test
    fun aMarkIsSetOnOneConnection() = runTest {
        val host = Host(rows = listOf(WEB))
        val session = session(host)
        val id = read(WEB).id
        session.set(table, id, mapOf("connection-mark" to "0x10"))
        session.set(table, id, mapOf("connection-mark" to ""))
        assertEquals(listOf("0x10", "0x0").map { "conntrack -U -f ipv4 -p tcp -s 192.0.2.10 -d 198.51.100.20 --sport 40001 --dport 80 -m $it" }, host.ran)
        assertEquals(host.ran.first(), session.hostCommand(table, EditKind.Set, listOf(id), mapOf("connection-mark" to "16")))
        suspend fun refused(id: String, mark: String) = assertFailsWith<DeviceException> { session.set(table, id, mapOf("connection-mark" to mark)) }.message
        assertEquals("connection-mark: 4294967296 is not a value it takes", refused(id, "4294967296"))
        assertEquals("connection-mark: web is not a value it takes", refused(id, "web"))
        assertEquals("conntrack sets no mark on a connection in a zone", refused("$id zone=5", "1"))
        assertNull(session.hostCommand(table, EditKind.Set, listOf("$id zone=5"), mapOf("connection-mark" to "1")))
        // conntrack counts neither one that is gone nor one that has the mark already
        host.answers["conntrack -U"] = ExecResult("", "conntrack v1.4.8 (conntrack-tools): 0 flow entries have been updated.", 1)
        session.set(table, id, mapOf("connection-mark" to "42"))
        assertEquals("the host has no connection $id", refused(id, "43"))
        host.answers["conntrack -U"] = ExecResult("", "conntrack v1.4.8 (conntrack-tools): Operation failed: Operation not permitted", 1)
        assertEquals("conntrack v1.4.8 (conntrack-tools): Operation failed: Operation not permitted", refused(id, "43"))
    }

    @Test
    fun theButtonsStandWhereTheHostNeedsThem() = runTest {
        val host = Host()
        assertEquals(listOf("print", "set", "remove"), session(host).describe(table).commands)
        host.tools = "nft\napt-get"
        host.kernel = host.kernel.replace("acct:1", "acct:0")
        val session = session(host)
        assertEquals(listOf("print", "install", "count-traffic"), session.describe(table).commands)
        assertTrue(session.describe(table).arguments.all { it.readOnly })
        session.run(table, "count-traffic", emptyMap()).toList()
        assertEquals("sysctl -q -w net.netfilter.nf_conntrack_acct=1 2>&1 || :", host.ran.single())
        session.run(table, "install", emptyMap()).toList()
        assertTrue("install 'conntrack'" in host.ran.last(), host.ran.last())
        host.tools = "nft\ndnf"
        assertEquals(listOf("print", "install-tools", "count-traffic"), session(host).describe(table).commands)
        host.tools = "nft"
        assertEquals(listOf("print", "count-traffic"), session(host).describe(table).commands)
        host.tools = "ip"
        assertEquals(ErrorCategory.MissingItem, assertFailsWith<DeviceException> { session(host).describe(table) }.category)
    }

    @Test
    fun theSettingsOfTheKernelAreReadAndChanged() = runTest {
        val host = Host()
        val session = session(host)
        val now = (session.watch(tracking).first() as ListEvent.Snapshot).items.single()
        assertEquals(listOf("3", "262144", "true", null), listOf("total-entries", "max-entries", "count-traffic", "udp-timeout").map { now[it] })
        assertEquals(listOf("0", "0", "272", "17"), listOf("dropped", "early-dropped", "invalid", "insert-failed").map { now[it] })
        session.set(tracking, null, mapOf("max-entries" to "300000", "keep-start" to "yes"))
        assertEquals("sysctl -q -w net.netfilter.nf_conntrack_max=300000 net.netfilter.nf_conntrack_timestamp=1 2>&1 || :", host.ran.single())
        assertEquals("sysctl -q -w net.netfilter.nf_conntrack_max=300000", session.hostCommand(tracking, EditKind.Set, emptyList(), mapOf("max-entries" to "300000")))
        suspend fun refused(vararg changes: Pair<String, String?>) = assertFailsWith<DeviceException> { session.set(tracking, null, changes.toMap()) }.message
        assertEquals("max-entries: 3 is not above the 3 connections tracked now", refused("max-entries" to "3"))
        assertEquals("udp-timeout: 0 is not a value it takes", refused("udp-timeout" to "0"))
        assertEquals("udp-timeout:  is not a value it takes", refused("udp-timeout" to null))
        assertEquals(1, host.ran.size)
        // 0 is no limit at all
        session.set(tracking, null, mapOf("max-entries" to "0"))
        // sysctl ends well when a key is read-only, as in a container
        host.answers["sysctl"] = ExecResult("sysctl: setting key \"net.netfilter.nf_conntrack_max\": Operation not permitted\n", "", 0)
        assertEquals("sysctl: setting key \"net.netfilter.nf_conntrack_max\": Operation not permitted", refused("max-entries" to "400000", "persist" to "yes"))
        assertTrue(host.ran.none { "sysctl.d" in it })
        host.kernel = "nf_conntrack_acct:1"
        assertEquals("the kernel of this host tracks no connections, as no rule of a firewall or of NAT asks for them", assertFailsWith<DeviceException> { session.watch(tracking).first() }.message)
    }

    @Test
    fun whatIsKeptAfterARebootIsWhatWasChangedOrAllOfIt() = runTest {
        val host = Host()
        val session = session(host)
        session.set(tracking, null, mapOf("count-traffic" to "no", "persist" to "yes"))
        assertEquals("sysctl -q -w net.netfilter.nf_conntrack_acct=0 2>&1 || :", host.ran[0])
        assertTrue("printf '%s\\n' net.netfilter.nf_conntrack_acct=0;" in host.ran[1] && "/etc/sysctl.d/99-networkhelm-conntrack.conf" in host.ran[1] && "/etc/modules-load.d/" in host.ran[1], host.ran[1])
        session.set(tracking, null, mapOf("persist" to "yes"))
        assertTrue("printf '%s\\n' net.netfilter.nf_conntrack_max=262144 net.netfilter.nf_conntrack_acct=1;" in host.ran[2], host.ran[2])
        assertEquals(3, host.ran.size)
    }

    private companion object {
        const val PASSWORD = "rd-secret"
        const val WEB = "ipv4     2 tcp      6 431997 ESTABLISHED src=192.0.2.10 dst=198.51.100.20 sport=40001 dport=80 packets=4 bytes=222 src=198.51.100.20 dst=198.51.100.1 sport=80 dport=40001 packets=3 bytes=170 [ASSURED] mark=42 use=1"
        const val SSH = "ipv4     2 tcp      6 431997 ESTABLISHED src=192.0.2.10 dst=192.0.2.1 sport=40004 dport=22 packets=4 bytes=222 src=192.0.2.1 dst=192.0.2.10 sport=22 dport=40004 packets=3 bytes=170 [ASSURED] mark=0 use=1"
        const val NAME = "ipv4     2 udp      17 27 src=192.0.2.10 dst=198.51.100.20 sport=40005 dport=53 packets=1 bytes=30 src=198.51.100.20 dst=198.51.100.1 sport=53 dport=40005 packets=1 bytes=30 mark=7 use=1"
        const val ADDRESSES = "1: lo    inet 127.0.0.1/8 scope host lo\\       valid_lft forever preferred_lft forever\n" +
            "2: vc    inet 192.0.2.1/24 brd 192.0.2.255 scope global vc\\       valid_lft forever preferred_lft forever\n" +
            "2: vc    inet6 2001:db8:1::1/64 scope global nodad \\       valid_lft forever preferred_lft forever"
        const val STATISTICS = "entries  clashres found new invalid ignore delete chainlength insert insert_failed drop early_drop icmp_error  expect_new expect_create expect_delete search_restart\n" +
            "00000003  00000000 00000000 00000000 00000100 00000000 00000000 00000002 00000000 00000010 00000000 00000000 00000000  00000000 00000000 00000000 00000000\n" +
            "00000003  00000000 00000000 00000000 00000010 00000000 00000000 00000003 00000000 00000001 00000000 00000000 00000000  00000000 00000000 00000000 00000000\n"
    }
}
