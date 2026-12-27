package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinuxAdminTest {

    // answers a command, or the command sudo runs, by how it starts; records what ran as root and what went to sudo -S
    private class Host(private val answers: List<Pair<String, ExecResult>>) : SshSession {
        val ran = mutableListOf<String>()
        val rooted = mutableListOf<String>()
        val given = mutableListOf<String>()

        override suspend fun exec(command: String): ExecResult {
            val sudo = listOf("sudo -n sh -c ", "sudo -S -p '' sh -c ").firstOrNull { command.startsWith(it) }
            val inner = if (sudo == null) command else unquote(command.removePrefix(sudo))
            ran += inner
            if (sudo != null) rooted += inner
            return answers.firstOrNull { inner.startsWith(it.first) }?.second ?: ExecResult("", "not found", 127)
        }

        override suspend fun exec(command: String, input: String): ExecResult {
            given += input
            return exec(command)
        }

        override suspend fun process(command: String): ByteStream = error("no process")
        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = error("no shell")
        override suspend fun sftp(): SftpClient = error("no sftp")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forward")
        override fun close() = Unit

        private fun unquote(text: String) = text.removePrefix("'").removeSuffix("'").replace("'\\''", "'")
    }

    private fun ok(output: String = "") = ExecResult(output, "", 0)

    private val device = DeviceInfo(Platform.Ssh, "rd-test", "Linux 6.8.4", "x86_64", "", emptySet(), setOf("read", "write"))

    private suspend fun SshHostSession.rows(path: String) = (watch(MenuPath.parse(path)).first() as ListEvent.Snapshot).items

    @Test
    fun theWordsOfALineAreSplitAsShSplitsThem() {
        assertEquals(listOf("-p", "tcp", "-m", "comment", "--comment", "rd ssh", "-j", "ACCEPT"), words("""-p tcp -m comment --comment "rd ssh" -j ACCEPT"""))
        assertEquals(listOf("a b", "c'd", ""), words("""'a b' c\'d """""))
        assertFailsWith<DeviceException> { words("--comment \"open") }
    }

    @Test
    fun ufwRulesAreNumberedAsUfwDeleteNumbersThemOnOrOff() {
        val rules = parseUfwTuples(
            "*filter\n### tuple ### allow tcp 80 0.0.0.0/0 1000:2000 192.0.2.0/24 in_eth0 comment=72642062\n### tuple ### allow tcp 22 0.0.0.0/0 any 0.0.0.0/0 OpenSSH - in\n" +
                "### tuple ### route:allow any any 0.0.0.0/0 any 0.0.0.0/0 in_eth0!out_eth1\n",
            "### tuple ### deny any 25 ::/0 any ::/0 out\n",
        )
        assertEquals(listOf("1", "2", "3", "4"), rules.map { it["number"] })
        assertEquals("allow tcp 80 0.0.0.0/0 1000:2000 192.0.2.0/24 in_eth0", rules[0].id)
        assertEquals(
            listOf("allow", "in", "tcp", "", "80", "192.0.2.0/24", "1000:2000", "eth0", "rd b", "false"),
            listOf("action", "direction", "protocol", "to", "to-port", "from", "from-port", "interface", "comment", "v6").map { rules[0][it] },
        )
        assertEquals("OpenSSH", rules[1]["to-port"])
        assertEquals(listOf("allow", "route", "in eth0, out eth1"), listOf("action", "direction", "interface").map { rules[2][it] })
        assertEquals(listOf("deny", "out", "25", "true"), listOf("action", "direction", "to-port", "v6").map { rules[3][it] })
    }

    // ufw allow Samba writes a tuple for udp and one for tcp, and ufw status numbered counts them as one rule
    @Test
    fun aUfwProfileOfTwoProtocolsIsOneRuleWithOneNumber() {
        fun samba(any: String) = "### tuple ### allow udp 137,138 $any any $any Samba - in\n### tuple ### allow tcp 139,445 $any any $any Samba - in\n"
        val rules = parseUfwTuples(
            "${samba("0.0.0.0/0")}### tuple ### allow tcp 139,445 0.0.0.0/0 any 192.0.2.0/24 Samba - in\n### tuple ### allow tcp 22 0.0.0.0/0 any 0.0.0.0/0 in\n",
            "${samba("::/0")}### tuple ### allow tcp 22 ::/0 any ::/0 in\n",
        )
        assertEquals(
            listOf("1 Samba udp, tcp false", "2 Samba tcp false", "3 22 tcp false", "4 Samba udp, tcp true", "5 22 tcp true"),
            rules.map { rule -> listOf("number", "to-port", "protocol", "v6").joinToString(" ") { rule[it].orEmpty() } },
        )
    }

    // ssh and web for any address, 8080 for one network, 9090 for IPv4 alone, then ssh and web of IPv6 and mail for IPv6 alone
    private fun ufwHost() = Host(
        listOf(
            "for t in" to ok("ufw\n"), "id -u" to ok("0\n"), "B=\$(mktemp" to ok("4242 /tmp/networkhelm-firewall.Ab12Cd\n"), "ufw" to ok(), "true" to ok(), "kill" to ok(),
            "cat /etc/ufw/user.rules" to ok(
                "### tuple ### allow tcp 22 0.0.0.0/0 any 0.0.0.0/0 in\n### tuple ### allow tcp 80 0.0.0.0/0 any 0.0.0.0/0 in\n### tuple ### allow tcp 9090 0.0.0.0/0 any 0.0.0.0/0 in\n" +
                    "### tuple ### allow tcp 8080 0.0.0.0/0 any 192.0.2.0/24 in\n--nh-section--\n" +
                    "### tuple ### allow tcp 22 ::/0 any ::/0 in\n### tuple ### allow tcp 80 ::/0 any ::/0 in\n### tuple ### allow tcp 25 ::/0 any ::/0 in\n",
            ),
        ),
    )

    private val ufw = MenuPath.parse("firewall/ufw")

    // the id of the rule the window shows under this number
    private suspend fun SshHostSession.ufwRule(number: Int) = rows("firewall/ufw").single { it["number"] == "$number" }.id

    private suspend fun ufwSteps(change: suspend (SshHostSession) -> Unit): List<String> {
        val host = ufwHost()
        change(SshHostSession(host, device, linux = true))
        return host.ran.single { it.startsWith("ufw ") }.split(" && ")
    }

    @Test
    fun aUfwRuleEditedKeepsItsPlaceAmongTheRulesOfItsFamily() = runTest {
        assertEquals(
            listOf(
                "ufw --force delete 6", "ufw --force delete 2",
                "ufw insert 5 allow in proto tcp from ::/0 to any port 80 comment 'rd web'", "ufw insert 2 allow in proto tcp from 0.0.0.0/0 to any port 80 comment 'rd web'",
            ),
            ufwSteps { it.set(ufw, it.ufwRule(2), mapOf("comment" to "rd web")) },
        )
        assertEquals(
            listOf("ufw --force delete 4", "ufw allow in proto tcp from 192.0.2.0/24 to any port 8080 comment 'rd proxy'"),
            ufwSteps { it.set(ufw, it.ufwRule(4), mapOf("comment" to "rd proxy")) },
            "ufw takes no number of an IPv6 rule for one of IPv4",
        )
        assertEquals(
            listOf("ufw --force delete 6", "ufw --force delete 2", "ufw insert 2 allow in proto tcp from 198.51.100.0/24 to any port 80"),
            ufwSteps { it.set(ufw, it.ufwRule(2), mapOf("from" to "198.51.100.0/24")) },
            "an IPv4 address leaves nothing for IPv6",
        )
        assertEquals(
            listOf("ufw --force delete 3", "ufw allow in proto tcp from 2001:db8::/32 to any port 9090"),
            ufwSteps { it.set(ufw, it.ufwRule(3), mapOf("from" to "2001:db8::/32")) },
        )
    }

    @Test
    fun aUfwRuleOfOneFamilyOpensNothingForTheOther() = runTest {
        assertEquals(listOf("ufw --force delete 3", "ufw insert 3 allow in proto tcp from 0.0.0.0/0 to any port 9091"), ufwSteps { it.set(ufw, it.ufwRule(3), mapOf("to-port" to "9091")) })
        assertEquals(listOf("ufw --force delete 7", "ufw allow in proto tcp from ::/0 to any port 587"), ufwSteps { it.set(ufw, it.ufwRule(7), mapOf("to-port" to "587")) })
        assertEquals(
            listOf("ufw --force delete 7", "ufw insert 5 allow in proto tcp from ::/0 to any port 25"),
            ufwSteps { it.move(ufw, listOf(it.ufwRule(7)), it.ufwRule(5)) },
        )
    }

    @Test
    fun movedUfwRulesKeepTheirOrderAndStayInTheirFamily() = runTest {
        assertEquals(
            listOf(
                "ufw --force delete 4", "ufw --force delete 3",
                "ufw insert 1 allow in proto tcp from 0.0.0.0/0 to any port 9090", "ufw insert 2 allow in proto tcp from 192.0.2.0/24 to any port 8080",
            ),
            ufwSteps { it.move(ufw, listOf(it.ufwRule(3), it.ufwRule(4)), it.ufwRule(1)) },
        )
        assertEquals(
            listOf(
                "ufw --force delete 5", "ufw --force delete 1",
                "ufw allow in proto tcp from ::/0 to any port 22", "ufw allow in proto tcp from 0.0.0.0/0 to any port 22",
            ),
            ufwSteps { it.move(ufw, listOf(it.ufwRule(1)), it.ufwRule(5)) },
            "put above the first IPv6 rule is put at the end of the IPv4 ones",
        )
        assertEquals(
            listOf("ufw --force delete 7", "ufw --force delete 6", "ufw insert 5 allow in proto tcp from ::/0 to any port 80", "ufw insert 6 allow in proto tcp from ::/0 to any port 25"),
            ufwSteps { it.move(ufw, listOf(it.ufwRule(6), it.ufwRule(7)), it.ufwRule(5)) },
        )
    }

    @Test
    fun firewalldZonesGiveOneRowAnEntryRichRulesIncluded() {
        val zones = parseFirewalldZones(
            "block\n  target: %%REJECT%%\n  services: \n  rich rules: \n\npublic (default, active)\n  target: default\n  interfaces: eth0\n  services: dhcpv6-client ssh\n" +
                "  ports: 8080/tcp\n  masquerade: no\n  rich rules: \n\trule family=\"ipv4\" source address=\"192.0.2.0/24\" drop\n",
        )
        assertEquals(listOf("block", "public"), zones.map { it.name })
        val public = zones[1]
        assertTrue(public.default && public.active && !zones[0].active)
        assertEquals(
            listOf("interface" to "eth0", "service" to "dhcpv6-client", "service" to "ssh", "port" to "8080/tcp", "rich-rule" to "rule family=\"ipv4\" source address=\"192.0.2.0/24\" drop"),
            public.entries,
        )
        // a port forward has a line of its own below the name, as a rich rule has; before firewalld 0.9 the first one stood beside it
        for (head in listOf("  forward-ports: \n\t", "  forward-ports: ")) {
            val forwards = parseFirewalldZones(
                "public\n  ports: 8080/tcp\n${head}port=80:proto=tcp:toport=8080:toaddr=\n\tport=443:proto=tcp:toport=8443:toaddr=192.0.2.7\n  source-ports: 53/udp\n  rich rules: \n\trule protocol value=\"gre\" accept\n",
            ).single().entries.groupBy({ it.first }, { it.second })
            assertEquals(listOf("port=80:proto=tcp:toport=8080:toaddr=", "port=443:proto=tcp:toport=8443:toaddr=192.0.2.7"), forwards["forward-port"])
            assertEquals(listOf(listOf("8080/tcp"), listOf("53/udp"), listOf("rule protocol value=\"gre\" accept")), listOf("port", "source-port", "rich-rule").map { forwards[it] })
        }
    }

    @Test
    fun theNftRulesetGivesChainsAndRulesWithTheirHandles() {
        val (chains, rules) = parseNftRuleset(
            "table inet filter { # handle 1\n\tchain input { # handle 1\n\t\ttype filter hook input priority filter; policy accept;\n" +
                "\t\ttcp dport 22 counter packets 20 bytes 4682 accept comment \"rd ssh\" # handle 4\n\t\tip saddr 192.0.2.0/24 drop # handle 5\n\t}\n\n" +
                "\tset blocked { # handle 6\n\t\ttype ipv4_addr\n\t\telements = { 192.0.2.7 } # handle 7\n\t}\n}\n" +
                "table ip rdnat { # handle 2\n\tchain post { # handle 1\n\t\ttype nat hook postrouting priority srcnat; policy accept;\n\t\toifname \"eth0\" masquerade # handle 4\n\t}\n}\n",
        )
        assertEquals(listOf("inet/filter/input", "ip/rdnat/post"), chains.map { it.id })
        assertEquals(listOf("filter", "input", "filter", "accept", "2"), listOf("type", "hook", "priority", "policy", "rules").map { chains[0][it] })
        assertEquals(listOf("inet/filter/input/4", "inet/filter/input/5", "ip/rdnat/post/4"), rules.map { it.id })
        assertEquals(listOf("tcp dport 22 counter accept", "rd ssh", "20", "4682"), listOf("rule", "comment", "packets", "bytes").map { rules[0][it] })
    }

    @Test
    fun iptablesSaveGivesRulesByTheirPlaceInTheChain() {
        val (chains, rules) = parseIptablesSave(
            "# Generated by iptables-save v1.8.13 (nf_tables)\n*filter\n:INPUT ACCEPT [0:0]\n:RDTEST - [0:0]\n" +
                "[22:4854] -A INPUT -p tcp -m tcp --dport 22 -m comment --comment \"rd ssh\" -j ACCEPT\n[0:0] -A INPUT -j RDTEST\n[0:0] -A RDTEST -s 192.0.2.0/24 -j DROP\nCOMMIT\n" +
                "*nat\n:POSTROUTING ACCEPT [0:0]\n[1:108] -A POSTROUTING -o eth0 -j MASQUERADE\nCOMMIT\n",
        )
        assertEquals(listOf("filter/INPUT", "filter/RDTEST", "nat/POSTROUTING"), chains.map { it.id })
        assertEquals(listOf("ACCEPT", "2"), listOf("policy", "rules").map { chains[0][it] })
        assertEquals("", chains[1]["policy"])
        assertEquals(listOf("INPUT 1", "INPUT 2", "RDTEST 1", "POSTROUTING 1"), rules.map { "${it["chain"]} ${it["number"]}" })
        assertEquals("nat/POSTROUTING/-o eth0 -j MASQUERADE", rules[3].id)
        assertEquals(listOf("ACCEPT", "rd ssh", "22", "4854"), listOf("target", "comment", "packets", "bytes").map { rules[0][it] })
        assertEquals("-o eth0 -j MASQUERADE", rules[3]["rule"])
    }

    @Test
    fun thePackagesOfEachManagerAreReadTheSameWay() {
        assertEquals(
            listOf("bash", "5.2.15-2+b7", "amd64", "7335936", "GNU Bourne Again SHell"),
            parseDpkg("ii \tbash\t5.2.15-2+b7\tamd64\t7164\tGNU Bourne Again SHell\nrc \told\t1\tall\t1\tremoved\n").single().let { row -> listOf("name", "version", "architecture", "size", "description").map { row[it] } },
        )
        assertEquals(listOf("libgcc"), parseRpm("libgcc\t16.1.1-2.fc44\tx86_64\t277148\tGCC support\ngpg-pubkey\t1-1\t(none)\t0\tkey\n").map { it.id })
        assertEquals(listOf("acl", "2.4.0-1", "1258291"), parsePacman("Name            : acl\nVersion         : 2.4.0-1\nInstalled Size  : 1.20 MiB\n\nName : b\n").first().let { listOf(it.id, it["version"], it["size"]) })
        assertEquals(listOf("alpine-baselayout-data", "3.7.2-r1"), parseApk("alpine-baselayout-data-3.7.2-r1 x86_64 {alpine-baselayout} (GPL-2.0-only) [installed]\n").single().let { listOf(it.id, it["version"]) })

        assertEquals(
            listOf("apt", "2.6.1", "2.6.2", "oldstable-security"),
            parseAptUpgradable("Listing...\napt/oldstable-security 2.6.2 amd64 [upgradable from: 2.6.1]\n").single().let { row -> listOf(row.id, row["version"], row["new-version"], row["repository"]) },
        )
        assertEquals(
            listOf("NetworkManager" to "1:1.54.4-3.el9", "coreutils" to "9.10-5.fc44"),
            parseDnfUpdates("\nUpgrades\nNetworkManager.x86_64   1:1.54.4-3.el9   baseos\ncoreutils.x86_64  9.10-5.fc44  updates\nObsoleting Packages\nold.x86_64 1 updates\n").map { it.id to it["new-version"] },
        )
        assertEquals(
            listOf("aaa_base", "84.87+git1", "84.87+git2", "repo-oss (16.0)"),
            parseZypperUpdates("S  | Repository      | Name     | Current Version | Available Version | Arch\n---+-\nv  | repo-oss (16.0) | aaa_base | 84.87+git1 | 84.87+git2 | x86_64\n")
                .single().let { row -> listOf(row.id, row["version"], row["new-version"], row["repository"]) },
        )
        assertEquals(listOf("zlib", "1.3.2-r1", "1.4-r0"), parseApkUpdates("zlib-1.4-r0 x86_64 {zlib} (Zlib) [upgradable from: zlib-1.3.2-r1]\n").single().let { listOf(it.id, it["version"], it["new-version"]) })
        assertEquals(listOf("linux" to "6.17.8.arch1-1"), parsePacmanUpdates("linux 6.17.7.arch1-1 -> 6.17.8.arch1-1\n").map { it.id to it["new-version"] })
    }

    @Test
    fun aChangeGoesAsRootThroughSudoWithoutAPasswordOrWithTheOneOfTheLogin() = runTest {
        val free = Host(listOf("id -u" to ok("1000\n"), "sudo -n true" to ok(), "ip -j link show lo" to ok("[]"), "ip -j -d -s link show" to ok("""[{"ifindex":2,"ifname":"eth0","flags":["UP"],"mtu":1500}]"""), "ip link set" to ok()))
        SshHostSession(free, device, linux = true).set(MenuPath.parse("interface"), "2", mapOf("mtu" to "1400", "comment" to "rd test"))
        assertEquals(listOf("ip link set dev 'eth0' mtu 1400 && ip link set dev 'eth0' alias 'rd test'"), free.rooted)

        val asking = Host(listOf("id -u" to ok("1000\n"), "sudo -n true" to ExecResult("", "sudo: a password is required", 1), "sudo -S -p '' true" to ok(), "ip -4 addr add" to ok()))
        SshHostSession(asking, device, linux = true, password = "rd-test-pw").add(MenuPath.parse("ip/address"), mapOf("address" to "192.0.2.5/24", "interface" to "eth0"))
        assertEquals(listOf("ip -4 addr add 192.0.2.5/24 dev 'eth0'"), asking.rooted)
        assertEquals(listOf("rd-test-pw\n", "rd-test-pw\n"), asking.given)

        val keyed = Host(listOf("id -u" to ok("1000\n"), "sudo -n true" to ExecResult("", "sudo: a password is required", 1)))
        val refused = assertFailsWith<DeviceException> { SshHostSession(keyed, device, linux = true).add(MenuPath.parse("ip/address"), mapOf("address" to "192.0.2.5/24", "interface" to "eth0")) }
        assertEquals(ErrorCategory.PermissionDenied, refused.category)
    }

    @Test
    fun theLinesOfSyslogKeepTheirTimeLevelAndMessageInEachForm() {
        assertEquals(
            mapOf("time" to "Nov 17 11:41:29", "topics" to "authpriv.info", "message" to "sshd[1]: Accepted"),
            syslogLine("Nov 17 11:41:29 nh-alpine324 authpriv.info sshd[1]: Accepted"),
        )
        assertEquals(
            mapOf("time" to "2026-11-17 11:41:29", "topics" to "", "message" to "sshd[1]: Accepted"),
            syslogLine("2026-11-17T11:41:29.123456+03:00 nh-ubuntu2404 sshd[1]: Accepted"),
        )
        assertEquals(
            mapOf("time" to "Fri Oct 23 17:41:46 2026", "topics" to "authpriv.info", "message" to "dropbear[2657]: Child connection"),
            syslogLine("Fri Oct 23 17:41:46 2026 authpriv.info dropbear[2657]: Child connection"),
        )
    }

    @Test
    fun expiredJournalCursorFallsBackToTheLastPage() = runTest {
        val journal = "+0000\n--rd-section--\n" + """{"__CURSOR":"c1","__REALTIME_TIMESTAMP":"1792766506000000","MESSAGE":"worker started"}"""
        val prefix = "date +%z; echo --rd-section--; journalctl -o json "
        val host = Host(listOf(
            "for t in" to ok("journalctl\n"), "journalctl -q" to ok("init"),
            "${prefix}-n 500" to ok(journal), "${prefix}--after-cursor" to ExecResult("", "Failed to seek to cursor", 1),
        ))
        val session = SshHostSession(host, device, linux = true)
        assertEquals("c1", session.rows("log").single().id)
        assertEquals("worker started", session.rows("log").single()["message"])
        assertEquals(listOf("-n 500 --no-pager", "--after-cursor='c1' --no-pager", "-n 500 --no-pager"), host.ran.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) })
    }

    @Test
    fun aJournalThatCanSendFewerFieldsSendsThoseOfTheLogAndALongMessageWhole() = runTest {
        val journal = "+0000\n--rd-section--\n" + """{"__CURSOR":"c1","__REALTIME_TIMESTAMP":"1792766506000000","MESSAGE":"worker started"}"""
        val prefix = "date +%z; echo --rd-section--; journalctl -o json "
        val host = Host(listOf(
            "for t in" to ok("journalctl\n"), "journalctl -q" to ok("init"), prefix to ok(journal),
            "journalctl --all --output-fields=MESSAGE,PRIORITY,SYSLOG_FACILITY,SYSLOG_IDENTIFIER --version" to ok("systemd 257 (257.13-1~deb13u1)\n"),
        ))
        val session = SshHostSession(host, device, linux = true)
        session.rows("log")
        session.rows("log/errors")
        val fields = "--all --output-fields=MESSAGE,PRIORITY,SYSLOG_FACILITY,SYSLOG_IDENTIFIER"
        assertEquals(listOf("-n 500 --no-pager $fields", "-n 500 --no-pager $fields -p err"), host.ran.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) })
        assertEquals(1, host.ran.count { it.endsWith("--version") }, "the journal is asked once what it can do")
    }

    @Test
    fun aLoginOutsideTheGroupsOfTheJournalReadsTheLogsThroughSudoEveryHalfMinute() = runTest {
        val journal = "+0300\n--rd-section--\n" +
            """{"__CURSOR":"c1","__REALTIME_TIMESTAMP":"1792766506000000","PRIORITY":"6","SYSLOG_FACILITY":"4","SYSLOG_IDENTIFIER":"sshd","MESSAGE":"Accepted password for rd-test"}""" + "\n"
        val host = Host(
            listOf(
                "for t in" to ok("journalctl\n"),
                "journalctl -q -n 1 -o cat --no-pager _PID=1" to ok(""),
                "id -u" to ok("1000\n"),
                "sudo -n true" to ok(),
                "date +%z" to ok(journal),
            ),
        )
        val session = SshHostSession(host, device, linux = true)
        val auth = session.rows("log/auth").single()
        assertEquals(listOf("auth.info", "sshd: Accepted password for rd-test"), listOf("topics", "message").map { auth[it] })
        assertEquals(listOf("date +%z; echo --rd-section--; journalctl -o json -n 500 --no-pager SYSLOG_FACILITY=4 SYSLOG_FACILITY=10"), host.rooted)
        session.rows("log/auth")
        assertEquals(1, host.rooted.size, "a log read through sudo is kept for half a minute")
    }

    @Test
    fun onlyAnAddressAskedToBeKeptGoesToTheNetworkConfigurationAndARemovalSpendsNoErrorOnOneThatIsNotThere() = runTest {
        val host = Host(listOf("id -u" to ok("0\n"), "ip -4 addr add" to ok(), "ip addr del" to ok(), "echo \$SSH_CONNECTION" to ok("198.51.100.7 50000 192.0.2.1 22\n")))
        val session = SshHostSession(host, device, linux = true)
        val addresses = MenuPath.parse("ip/address")
        session.add(addresses, mapOf("address" to "192.0.2.5/24", "interface" to "eth0"))
        assertEquals(listOf("id -u", "ip -4 addr add 192.0.2.5/24 dev 'eth0'"), host.ran)

        val kept = assertFailsWith<DeviceException> { session.add(addresses, mapOf("address" to "192.0.2.6/24", "interface" to "eth0", "persist" to "yes")) }
        assertEquals(ErrorCategory.Unsupported, kept.category)
        assertTrue("until a reboot" in kept.message.orEmpty(), kept.message)
        assertTrue("ip -4 addr add 192.0.2.6/24 dev 'eth0'" in host.ran)

        session.remove(addresses, listOf("eth0/192.0.2.5/24"))
        assertTrue("ip addr del 192.0.2.5/24 dev 'eth0'" in host.ran)
    }

    @Test
    fun theInterfaceOfTheSessionIsNotTurnedOff() = runTest {
        val host = Host(
            listOf(
                "id -u" to ok("0\n"), "echo \$SSH_CONNECTION" to ok("192.0.2.2 51956 192.0.2.50 22\n"), "ip -j link show lo" to ok("[]"),
                "ip -j -d -s link show" to ok("""[{"ifindex":2,"ifname":"eth0","flags":["UP"],"mtu":1500}]"""),
                "ip -j -4 addr show" to ok("""[{"ifname":"eth0","addr_info":[{"local":"192.0.2.50","prefixlen":24}]}]"""), "ip -j -6 addr show" to ok("[]"),
            ),
        )
        val session = SshHostSession(host, device, linux = true)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { session.set(MenuPath.parse("interface"), "2", mapOf("disabled" to "yes")) }.category)
        assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { session.remove(MenuPath.parse("ip/address"), listOf("eth0/192.0.2.50/24")) }.category)
        assertTrue(host.ran.none { it.startsWith("ip link set") || it.startsWith("ip addr del") }, "${host.ran}")
    }

    @Test
    fun aRuleOfTheFirewallComesWithAGuardThatTheAnswerOfTheHostTakesOff() = runTest {
        val host = Host(
            listOf(
                "for t in" to ok("iptables-save\nip6tables-save\nsystemctl\n"), "id -u" to ok("0\n"), "B=\$(mktemp" to ok("4242 /tmp/networkhelm-firewall.Ab12Cd\n"),
                "iptables -w" to ok(), "true" to ok(), "kill" to ok(),
                "iptables-save -c" to ok("*filter\n:INPUT ACCEPT [0:0]\n[0:0] -A INPUT -s 192.0.2.0/24 -j DROP\n[0:0] -A INPUT -i lo -j ACCEPT\n[0:0] -A INPUT -s 192.0.2.0/24 -j DROP\nCOMMIT\n"),
            ),
        )
        val session = SshHostSession(host, device, linux = true)
        assertEquals(listOf("filter/INPUT/-s 192.0.2.0/24 -j DROP", "filter/INPUT/-i lo -j ACCEPT", "filter/INPUT/-s 192.0.2.0/24 -j DROP#2"), session.rows("firewall/iptables").map { it.id })
        session.add(MenuPath.parse("firewall/iptables"), mapOf("table" to "filter", "chain" to "INPUT", "rule" to "-p tcp --dport 22 -m comment --comment \"rd ssh\" -j ACCEPT", "position" to "1"))
        val guard = host.ran.single { it.startsWith("B=") }
        assertTrue("iptables-save > \"\$B/rules\" && { grep -qx '\\*filter' " in guard && "sleep 60; { if rm \"\$1/armed\"; then if ( iptables-restore < \"\$1/rules\" )" in guard, guard)
        val change = host.ran.indexOfFirst { it.startsWith("iptables -w") }
        assertEquals("iptables -w -t filter -I INPUT 1 '-p' 'tcp' '--dport' '22' '-m' 'comment' '--comment' 'rd ssh' '-j' 'ACCEPT'", host.ran[change])
        assertEquals("kill 4242; rm '/tmp/networkhelm-firewall.Ab12Cd/armed' && rm -rf '/tmp/networkhelm-firewall.Ab12Cd'", host.ran.last())

        session.remove(MenuPath.parse("firewall/iptables"), listOf("filter/INPUT/-s 192.0.2.0/24 -j DROP", "filter/INPUT/-s 192.0.2.0/24 -j DROP#2"))
        assertTrue("iptables -w -t filter -D INPUT 3 && iptables -w -t filter -D INPUT 1" in host.ran, "${host.ran}")
        assertEquals(listOf("connection", "ip6tables", "iptables"), session.describe(MenuPath.parse("firewall")).children)
    }

    @Test
    fun aRuleIsTheOneTheWindowShowsThoughAnotherCameInAbove() = runTest {
        fun host(rules: String, tuples: String) = Host(
            listOf(
                "for t in" to ok("iptables-save\nufw\n"), "id -u" to ok("0\n"), "B=\$(mktemp" to ok("4242 /tmp/networkhelm-firewall.Ab12Cd\n"),
                "iptables -w" to ok(), "ufw --force" to ok(), "true" to ok(), "kill" to ok(),
                "iptables-save -c" to ok("*filter\n:INPUT ACCEPT [0:0]\n${rules}COMMIT\n"), "cat /etc/ufw/user.rules" to ok("$tuples--nh-section--\n"),
            ),
        )
        val iptables = MenuPath.parse("firewall/iptables")
        val rules = "[0:0] -A INPUT -p tcp -m tcp --dport 22 -j ACCEPT\n[0:0] -A INPUT -p tcp -m tcp --dport 80 -j ACCEPT\n"
        val tuples = "### tuple ### allow tcp 22 0.0.0.0/0 any 0.0.0.0/0 in\n### tuple ### allow tcp 80 0.0.0.0/0 any 0.0.0.0/0 in\n"
        val shown = SshHostSession(host(rules, tuples), device, linux = true)
        val web = shown.rows("firewall/iptables")[1].id
        val webOfUfw = shown.ufwRule(2)

        val host = host("[0:0] -A INPUT -p tcp -m tcp --dport 22 -j f2b-sshd\n$rules", "### tuple ### deny any any 0.0.0.0/0 any 198.51.100.7 in\n$tuples")
        val session = SshHostSession(host, device, linux = true)
        session.remove(iptables, listOf(web))
        session.set(iptables, web, mapOf("rule" to "-p tcp --dport 8080 -j ACCEPT"))
        session.remove(ufw, listOf(webOfUfw))
        assertEquals(
            listOf("iptables -w -t filter -D INPUT 3", "iptables -w -t filter -R INPUT 3 '-p' 'tcp' '--dport' '8080' '-j' 'ACCEPT'", "ufw --force delete 3"),
            host.ran.filter { it.startsWith("iptables -w") || it.startsWith("ufw ") },
        )
        val gone = assertFailsWith<DeviceException> { session.remove(iptables, listOf("filter/INPUT/-p tcp -m tcp --dport 443 -j ACCEPT")) }
        assertEquals(ErrorCategory.MissingItem, gone.category)
    }

    @Test
    fun aChangeAfterWhichANewLoginGetsNoFurtherIsTakenBackAtOnce() = runTest {
        fun host() = Host(
            listOf(
                "for t in" to ok("iptables-save\n"), "id -u" to ok("0\n"), "B=\$(mktemp" to ok("4242 /tmp/networkhelm-firewall.Ab12Cd\n"),
                "iptables -w" to ok(), "true" to ok(), "kill" to ok(),
            ),
        )
        val rule = mapOf("table" to "filter", "chain" to "INPUT", "rule" to "-p tcp --dport 22 -m conntrack --ctstate NEW -j DROP", "position" to "1")
        val locked = host()
        var logins = 0
        val session = SshHostSession(locked, device, linux = true) { if (++logins > 1) throw DeviceException(ErrorCategory.ConnectionLost, "timed out") }
        val refused = assertFailsWith<DeviceException> { session.add(MenuPath.parse("firewall/iptables"), rule) }
        assertTrue("no new SSH session" in refused.message.orEmpty(), refused.message)
        assertEquals(2, logins)
        assertEquals(
            "kill 4242; sh -c 'rm \"\$1/armed\" || exit 75; { iptables-restore < \"\$1/rules\"; } && rm -rf \"\$1\"' restore '/tmp/networkhelm-firewall.Ab12Cd'",
            locked.ran.last(),
        )

        val single = host()
        var tried = 0
        SshHostSession(single, device, linux = true) {
            tried++
            throw DeviceException(ErrorCategory.PermissionDenied, "a second session is refused")
        }.add(MenuPath.parse("firewall/iptables"), rule)
        assertEquals(1, tried)
        assertEquals("kill 4242; rm '/tmp/networkhelm-firewall.Ab12Cd/armed' && rm -rf '/tmp/networkhelm-firewall.Ab12Cd'", single.ran.last())
    }

    @Test
    fun ufwIsNotTurnedOnWithoutARuleForThePortOfTheSession() = runTest {
        val host = Host(listOf("for t in" to ok("ufw\n"), "id -u" to ok("0\n"), "echo \$SSH_CONNECTION" to ok("192.0.2.2 51956 192.0.2.50 2222\n"), "ufw show added" to ok("Added user rules:\nufw allow 22/tcp\n")))
        val session = SshHostSession(host, device, linux = true)
        val refused = assertFailsWith<DeviceException> { session.set(MenuPath.parse("firewall/ufw/settings"), null, mapOf("enabled" to "yes")) }
        assertTrue("2222/tcp" in refused.message.orEmpty(), refused.message)
        assertTrue(host.ran.none { it.startsWith("ufw --force enable") || it.startsWith("B=") }, "${host.ran}")
    }

    @Test
    fun packagesAndServicesGoThroughTheManagerTheHostHas() = runTest {
        val host = Host(
            listOf(
                "for t in" to ok("apt-get\nrc-service\n"), "id -u" to ok("0\n"), "DEBIAN_FRONTEND=noninteractive apt-get" to ok("Setting up rd-test (1.0) ...\n"),
                "LC_ALL=C apt-get -s install" to ok(), "rc-service" to ok(), "{ rc-update" to ok(),
            ),
        )
        val session = SshHostSession(host, device, linux = true)
        val menuAgain = async(start = CoroutineStart.UNDISPATCHED) { session.structure.first() }
        assertEquals("rd-test", session.add(MenuPath.parse("system/package"), mapOf("name" to "rd-test")))
        assertEquals("DEBIAN_FRONTEND=noninteractive apt-get -y -o DPkg::Lock::Timeout=60 -o DPkg::Options::=--force-confdef -o DPkg::Options::=--force-confold --no-remove install 'rd-test' 2>&1", host.ran.last())
        menuAgain.await()
        val upgraded = session.run(MenuPath.parse("system/package/update"), "upgrade", mapOf("numbers" to "bash,apt")).toList()
        assertEquals("Setting up rd-test (1.0) ...", upgraded.single()["output"])
        assertTrue(host.ran.last().contains("--no-remove install --only-upgrade 'bash' 'apt'"), host.ran.last())
        session.run(MenuPath.parse("system/package/update"), "upgrade-all", emptyMap()).toList()
        assertTrue(host.ran.last().endsWith("--no-remove upgrade 2>&1"), host.ran.last())
        assertFailsWith<DeviceException> { session.add(MenuPath.parse("system/package"), mapOf("name" to "rd;rm")) }

        session.run(MenuPath.parse("system/service"), "restart", mapOf("numbers" to "sshd")).toList()
        session.run(MenuPath.parse("system/service"), "disable", mapOf("numbers" to "crond")).toList()
        assertEquals(listOf("rc-service sshd restart", "{ rc-update -a del crond || ! rc-update show | grep -q '^ *crond |'; }"), host.ran.takeLast(2))
    }

    @Test
    fun whatNeedsAPackageGoesOnlyWhenItWasChosenToo() = runTest {
        val path = MenuPath.parse("system/package")
        val apt = Host(
            listOf(
                "for t in" to ok("apt-get\n"), "id -u" to ok("0\n"), "DEBIAN_FRONTEND=noninteractive apt-get" to ok("Removing libwtmpdb0 ...\n"),
                "LC_ALL=C apt-get -s remove" to ok("NOTE: This is only a simulation!\nRemv openssh-server [1:10.0p1-7]\nRemv libwtmpdb0 [0.73.0-3]\n"),
            ),
        )
        val debian = SshHostSession(apt, device, linux = true)
        val kept = assertFailsWith<DeviceException> { debian.remove(path, listOf("libwtmpdb0:amd64")) }
        assertEquals("this would also remove openssh-server: choose them as well if they are to go", kept.message)
        assertTrue(apt.ran.none { it.startsWith("DEBIAN_FRONTEND") }, "${apt.ran}")
        debian.remove(path, listOf("libwtmpdb0:amd64", "openssh-server"))
        assertTrue(apt.ran.last().endsWith(" remove 'libwtmpdb0:amd64' 'openssh-server' 2>&1"), apt.ran.last())

        val needed = "error: Failed dependencies:\n\tlibwtmpdb.so.0()(64bit) is needed by (installed) openssh-server-9.9p1-7.el9.x86_64\n"
        val dnf = Host(listOf("for t in" to ok("dnf\n"), "id -u" to ok("0\n"), "LC_ALL=C rpm -e --test 'libwtmpdb'" to ExecResult(needed, "", 1), "LC_ALL=C rpm -e --test 'tree'" to ok(), "dnf -y remove" to ok()))
        val fedora = SshHostSession(dnf, device, linux = true)
        assertEquals(kept.message, assertFailsWith<DeviceException> { fedora.remove(path, listOf("libwtmpdb")) }.message)
        fedora.remove(path, listOf("tree"))
        assertEquals("dnf -y remove --setopt=clean_requirements_on_remove=False 'tree' 2>&1", dnf.ran.last())

        val left = "World updated, but the following packages are not removed due to:\n  libcrypto3: openssh syslinux\n              openssl\n  libssl3: openssh\n\nOK: 78.4 MiB in 71 packages\n"
        val apk = Host(listOf("for t in" to ok("apk\n"), "id -u" to ok("0\n"), "apk del -s 'libcrypto3' 'libssl3'" to ok(left), "apk del -s 'tree'" to ok("(1/1) Purging tree (2.3.2-r0)\n"), "apk del 'tree'" to ok()))
        val alpine = SshHostSession(apk, device, linux = true)
        assertEquals("this would also remove openssh, syslinux, openssl: choose them as well if they are to go", assertFailsWith<DeviceException> { alpine.remove(path, listOf("libcrypto3", "libssl3")) }.message)
        alpine.remove(path, listOf("tree"))
        assertEquals("apk del 'tree' 2>&1", apk.ran.last())
    }

    // ufw of Debian 13 breaks the packages that load the rules of iptables at boot
    @Test
    fun aPackageThatDoesNotGoWithOthersIsNotInstalledInTheirPlace() = runTest {
        val apt = Host(
            listOf(
                "for t in" to ok("apt-get\n"), "id -u" to ok("0\n"), "DEBIAN_FRONTEND=noninteractive apt-get" to ok("Setting up tree (2.2.1-1) ...\n"),
                "LC_ALL=C apt-get -s install 'ufw'" to ok(
                    "NOTE: This is only a simulation!\nRemv iptables-persistent [1.0.23]\nRemv netfilter-persistent [1.0.23]\nInst ufw (0.36.2-9 Debian:13.8/stable [all])\n",
                ),
                "LC_ALL=C apt-get -s install" to ok("NOTE: This is only a simulation!\nInst tree (2.2.1-1 Debian:13.8/stable [amd64])\n"),
            ),
        )
        val debian = SshHostSession(apt, device, linux = true)
        val path = MenuPath.parse("system/package")
        val kept = assertFailsWith<DeviceException> { debian.add(path, mapOf("name" to "ufw")) }
        assertEquals("this would remove iptables-persistent, netfilter-persistent: remove them first if they are to go", kept.message)
        assertTrue(apt.ran.none { it.startsWith("DEBIAN_FRONTEND") }, "${apt.ran}")
        debian.add(path, mapOf("name" to "tree"))
        assertTrue(apt.ran.last().endsWith(" install 'tree' 2>&1"), apt.ran.last())
    }

    @Test
    fun aFailedSimulationNeverRunsTheTransaction() = runTest {
        val path = MenuPath.parse("system/package")
        val update = MenuPath.parse("system/package/update")
        for ((tool, check) in listOf(
            "apt-get" to "LC_ALL=C apt-get -s", "dnf" to "LC_ALL=C rpm -e --test", "yum" to "LC_ALL=C rpm -e --test",
            "zypper" to "LC_ALL=C rpm -e --test", "apk" to "apk del -s",
        )) {
            val host = Host(listOf("for t in" to ok("$tool\n"), "id -u" to ok("0\n"), check to ExecResult("partial output", "check failed", 1)))
            val session = SshHostSession(host, device, linux = true)
            assertEquals("check failed", assertFailsWith<DeviceException> { session.remove(path, listOf("tree")) }.message)
            if (tool == "apt-get") {
                assertEquals("check failed", assertFailsWith<DeviceException> { session.add(path, mapOf("name" to "tree")) }.message)
                assertEquals("check failed", assertFailsWith<DeviceException> { session.run(update, "upgrade", mapOf("numbers" to "tree")).toList() }.message)
            }
            assertTrue(host.ran.all { it.startsWith("for t in") || it == "id -u" || it.startsWith(check) }, "${host.ran}")
        }
    }

    @Test
    fun aptMustKeepOtherArchitecturesOfTheSamePackage() = runTest {
        val host = Host(listOf("for t in" to ok("apt-get\n"), "LC_ALL=C apt-get -s remove" to ok("Remv libfoo [1]\nRemv libfoo:i386 [1]\n")))
        val session = SshHostSession(host, device, linux = true)
        val kept = assertFailsWith<DeviceException> { session.remove(MenuPath.parse("system/package"), listOf("libfoo:amd64")) }
        assertEquals("this would also remove libfoo:i386: choose them as well if they are to go", kept.message)
    }

    @Test
    fun aCheckForUpdatesThatFailedIsNoEmptyList() = runTest {
        fun session(check: ExecResult) = SshHostSession(
            Host(listOf("for t in" to ok("dnf\n"), "id -u" to ok("0\n"), "LC_ALL=C dnf -q check-update" to check, "rpm -qa" to ok("coreutils\t9.9-1.fc44\tx86_64\t1\tGNU\n"))), device, linux = true,
        )
        val found = session(ExecResult("coreutils.x86_64  9.10-5.fc44  updates\n", "", 100)).rows("system/package/update").single()
        assertEquals("9.9-1.fc44" to "9.10-5.fc44", found["version"] to found["new-version"])
        assertEquals(emptyList(), session(ok()).rows("system/package/update"))
        val failed = assertFailsWith<DeviceException> { session(ExecResult("", "Error: Failed to download metadata for repo 'rd-test'\n", 1)).rows("system/package/update") }
        assertEquals("Error: Failed to download metadata for repo 'rd-test'", failed.message)
    }

    @Test
    fun archChecksForUpdatesWithoutSyncingTheSystemDatabase() = runTest {
        val path = MenuPath.parse("system/package/update")
        val host = Host(listOf(
            "for t in" to ok("pacman\ncheckupdates\n"), "id -u" to ok("0\n"),
            "LC_ALL=C checkupdates" to ok("nano 7.0-1 -> 7.1-1\n"), "pacman --noconfirm -Syu" to ok(),
        ))
        val session = SshHostSession(host, device, linux = true)
        session.run(path, "refresh", emptyMap()).toList()
        assertEquals("7.1-1", session.rows("system/package/update").single()["new-version"])
        assertFailsWith<DeviceException> { session.run(path, "upgrade", mapOf("numbers" to "nano")).toList() }
        session.run(path, "upgrade-all", emptyMap()).toList()
        assertEquals(listOf("pacman --noconfirm -Syu 2>&1"), host.ran.filter { it.startsWith("pacman ") })
        val plain = Host(listOf("for t in" to ok("pacman\n")))
        val other = SshHostSession(plain, device, linux = true)
        assertFailsWith<DeviceException> { other.run(path, "refresh", emptyMap()).toList() }
        assertTrue(plain.ran.none { it.startsWith("pacman ") })
    }

    @Test
    fun theFormOfAPackageShowsTheCommandOfTheManagerOfTheHost() = runTest {
        val session = SshHostSession(Host(listOf("for t in" to ok("pacman\nsystemctl\n"), "id -u" to ok("0\n"))), device, linux = true)
        val packages = MenuPath.parse("system/package")
        val wireguard = mapOf("name" to "wireguard-tools")
        assertEquals(null, session.hostCommand(packages, EditKind.Add, emptyList(), wireguard), "the manager is not known before the table is read")
        session.describe(packages)
        assertEquals("pacman --noconfirm -S 'wireguard-tools'", session.hostCommand(packages, EditKind.Add, emptyList(), wireguard))
        assertEquals("pacman --noconfirm -R 'nano'", session.hostCommand(packages, EditKind.Remove, listOf("nano"), emptyMap()))
        assertEquals(null, session.hostCommand(packages, EditKind.Add, emptyList(), mapOf("name" to "rd;rm")))
        assertEquals(null, session.hostCommand(MenuPath.parse("system/service"), EditKind.Add, emptyList(), wireguard))
    }

    // nft -a list ruleset of nftables 1.0.9 with sets of each kind: timeouts on the elements, ranges that go on over a line, a set
    // filled by the rules, a map and a comment with a comma in an element
    private val ruleset = "table inet filter { # handle 1\n" +
        "\tset blackhole { # handle 3\n\t\ttype ipv4_addr\n\t\tflags timeout\n\t\ttimeout 1h\n" +
        "\t\telements = { 192.0.2.7 timeout 1h expires 59m48s, 198.51.100.9 timeout 1h expires 31m2s }\n\t}\n\n" +
        "\tset ports { # handle 4\n\t\ttype inet_service\n\t\tflags interval\n\t\telements = { 22, 80, 443,\n\t\t\t     8000-8100 }\n\t}\n\n" +
        "\tset dynamic_hosts { # handle 5\n\t\ttypeof ip saddr\n\t\tsize 65535\n\t\tflags dynamic,timeout\n\t\ttimeout 5m\n\t}\n\n" +
        "\tmap redirects { # handle 6\n\t\ttype inet_service : ipv4_addr\n\t\telements = { 80 : 192.0.2.10, 443 : 192.0.2.11 }\n\t}\n\n" +
        "\tchain input { # handle 7\n\t\ttype filter hook input priority filter; policy drop;\n" +
        "\t\tip saddr @blackhole drop # handle 8\n\t\ttcp dport @ports accept # handle 9\n\t}\n}\n" +
        "table ip rdnat { # handle 2\n\tset guests { # handle 1\n\t\ttype ipv4_addr\n\t\telements = { 192.0.2.20 comment \"rd, test\" }\n\t}\n}\n"

    @Test
    fun theSetsOfNftablesComeWithTheirKeysAndTheRulesetKeepsItsChains() {
        val sets = parseNftSets(ruleset)
        assertEquals(listOf("inet/filter/blackhole", "inet/filter/ports", "inet/filter/dynamic_hosts", "ip/rdnat/guests"), sets.map { it.id })
        val columns = listOf("family", "table", "name", "type", "flags", "timeout", "count", "elements")
        assertEquals(listOf("inet", "filter", "blackhole", "ipv4_addr", "timeout", "1h", "2", "192.0.2.7, 198.51.100.9"), columns.map { sets[0][it] })
        assertEquals(listOf("inet_service", "interval", "", "4", "22, 80, 443, 8000-8100"), columns.drop(3).map { sets[1][it] })
        assertEquals(listOf("typeof ip saddr", "dynamic,timeout", "5m", "0", ""), columns.drop(3).map { sets[2][it] })
        assertEquals(listOf("1", "192.0.2.20"), listOf("count", "elements").map { sets[3][it] })
        val (chains, rules) = parseNftRuleset(ruleset)
        assertEquals(listOf("inet/filter/input"), chains.map { it.id })
        assertEquals(listOf("inet/filter/input/8", "inet/filter/input/9"), rules.map { it.id })
    }

    @Test
    fun theFormOfAnEditShowsTheCommandsTheHostRunsForIt() = runTest {
        val host = Host(
            listOf(
                "for t in" to ok("nft\nsystemctl\n"), "id -u" to ok("0\n"), "ip -j link show lo" to ok("[]\n"),
                "ip -j -4 addr show" to ok("""[{"ifname":"eth0","addr_info":[{"family":"inet","local":"192.0.2.5","prefixlen":24,"scope":"global"}]}]"""),
                "nft -a list ruleset" to ok(ruleset),
            ),
        )
        val session = SshHostSession(host, device, linux = true)
        val addresses = MenuPath.parse("ip/address")
        assertEquals("ip -4 addr add 198.51.100.7/24 dev 'eth0'", session.hostCommand(addresses, EditKind.Add, emptyList(), mapOf("address" to "198.51.100.7/24", "interface" to "eth0")))
        assertNull(session.hostCommand(addresses, EditKind.Add, emptyList(), mapOf("address" to "198.51.100.7")), "a form half filled in has no command yet")
        assertEquals(listOf("eth0/192.0.2.5/24"), session.rows("ip/address").map { it.id })
        assertEquals(
            "ip -4 addr add 192.0.2.6/24 dev 'eth0' && ip addr del 192.0.2.5/24 dev 'eth0'",
            session.hostCommand(addresses, EditKind.Set, listOf("eth0/192.0.2.5/24"), mapOf("address" to "192.0.2.6/24")),
        )

        val sets = MenuPath.parse("firewall/nftables/set")
        assertEquals(
            "nft add set inet filter rdtest '{ type ipv4_addr; flags interval; }' && nft add element inet filter rdtest '{ 192.0.2.1, 198.51.100.0/24 }'",
            session.hostCommand(sets, EditKind.Add, emptyList(), mapOf("table" to "filter", "name" to "rdtest", "type" to "ipv4_addr", "flags" to "interval", "elements" to "192.0.2.1, 198.51.100.0/24")),
        )
        assertEquals(4, session.rows("firewall/nftables/set").size)
        val blackhole = listOf("inet/filter/blackhole")
        assertEquals(
            "nft delete element inet filter blackhole '{ 192.0.2.7 }' && nft add element inet filter blackhole '{ 203.0.113.5 }'",
            session.hostCommand(sets, EditKind.Set, blackhole, mapOf("elements" to "198.51.100.9, 203.0.113.5")),
        )
        assertNull(session.hostCommand(sets, EditKind.Set, blackhole, mapOf("type" to "ipv6_addr")), "a set keeps its type")
        assertNull(session.hostCommand(sets, EditKind.Add, emptyList(), mapOf("table" to "filter", "name" to "rdtest", "type" to "ipv4_addr", "elements" to "192.0.2.1; flush ruleset")))
    }

    private fun nftHost(vararg answers: Pair<String, ExecResult>) = Host(
        answers.toList() + listOf(
            "for t in" to ok("nft\n"), "id -u" to ok("0\n"), "nft -a list ruleset" to ok(ruleset), "nft --debug=netlink" to ok(),
            "B=\$(mktemp" to ok("4242 /tmp/networkhelm-firewall.Ab12Cd\n"), "nft" to ok(), "true" to ok(), "kill" to ok(),
        ),
    )

    @Test
    fun aChangeOfNftablesKeepsAndPutsBackItsTableAlone() = runTest {
        val host = nftHost()
        val session = SshHostSession(host, device, linux = true)
        session.remove(MenuPath.parse("firewall/nftables"), listOf("inet/filter/input/8", "inet/filter/input/9"))
        val guard = host.ran.single { it.startsWith("B=") }
        assertTrue("{ echo 'add table inet filter; delete table inet filter' && nft list table inet filter; } > \"\$B/rules\" && nft -c -f \"\$B/rules\"" in guard, guard)
        assertTrue("( nft -f \"\$1/rules\" )" in guard && "ruleset" !in guard, guard)

        session.remove(MenuPath.parse("firewall/nftables/set"), listOf("inet/filter/ports", "ip/rdnat/guests"))
        assertTrue("nft list table inet filter && echo 'add table ip rdnat; delete table ip rdnat' && nft list table ip rdnat; }" in host.ran.last { it.startsWith("B=") }, "${host.ran}")
    }

    @Test
    fun aTableMadeByIptablesIsNotEditedWithNft() = runTest {
        val host = nftHost("nft --debug=netlink" to ok("ip rdnat\n"))
        val session = SshHostSession(host, device, linux = true)
        val refused = assertFailsWith<DeviceException> { session.add(MenuPath.parse("firewall/nftables"), mapOf("family" to "ip", "table" to "rdnat", "chain" to "post", "rule" to "ct state new accept")) }
        assertEquals(ErrorCategory.Unsupported, refused.category)
        assertTrue("ip rdnat" in refused.message.orEmpty(), refused.message)
        assertTrue(host.ran.none { it.startsWith("B=") || it.startsWith("nft add") }, "${host.ran}")
    }

    @Test
    fun theBootFileOfNftablesHasNoTableOfIptablesAndIsCheckedBeforeItTakesThePlace() = runTest {
        val host = nftHost("nft list tables" to ok("table ip nat\ntable inet filter\ntable ip rdnat\n"), "nft --debug=netlink" to ok("ip nat\n"), "s=nftables; " to ok())
        SshHostSession(host, device, linux = true).run(MenuPath.parse("firewall/nftables"), "save", emptyMap()).toList()
        val save = host.ran.last()
        val tables = "echo 'add table inet filter; delete table inet filter' && nft list table inet filter && echo 'add table ip rdnat; delete table ip rdnat' && nft list table ip rdnat"
        assertTrue("{ echo '#!/usr/sbin/nft -f' && $tables; } > \"\$f.new\" && nft -c -f \"\$f.new\" && " in save, save)

        val docker = nftHost("nft list tables" to ok("table ip nat\n"), "nft --debug=netlink" to ok("ip nat\n"))
        val refused = assertFailsWith<DeviceException> { SshHostSession(docker, device, linux = true).run(MenuPath.parse("firewall/nftables"), "save", emptyMap()).toList() }
        assertEquals(ErrorCategory.Unsupported, refused.category)
    }

    @Test
    fun aSaveForBootTellsWhenNothingWouldLoadIt() = runTest {
        val host = Host(
            listOf(
                "for t in" to ok("iptables-save\nip6tables-save\nipset\n"), "id -u" to ok("0\n"),
                "s=iptables; " to ok("iptables-persistent\n"), "s=ip6tables; " to ok(), "s=ipset; " to ok("ipset\n"),
            ),
        )
        val session = SshHostSession(host, device, linux = true)
        suspend fun save(path: String) = session.run(MenuPath.parse(path), "save", emptyMap()).toList()
        val rules = assertFailsWith<DeviceException> { save("firewall/iptables") }
        assertEquals("saved, but not loaded at boot: iptables-persistent is not installed or not enabled", rules.message)
        assertEquals("saved, but not loaded at boot: ipset is not installed or not enabled", assertFailsWith<DeviceException> { save("firewall/ipset") }.message)
        assertEquals(emptyList(), save("firewall/ip6tables"))
        for (command in host.ran.filter { it.startsWith("s=iptables;") || it.startsWith("s=ip6tables;") }) {
            assertTrue(command.indexOf("DOCKER|f2b|fail2ban") in 1 until command.indexOf("mv \"\$tmp\""), command)
        }
    }

    private val ipsetSave = "create blocked hash:net family inet hashsize 1024 maxelem 65536 timeout 600 bucketsize 12 initval 0x62bbba81\n" +
        "add blocked 198.51.100.7 timeout 99\nadd blocked 192.0.2.0/24 timeout 599\ncreate ports bitmap:port range 0-1023\nadd ports 22\nadd ports 80\n" +
        "create pairs hash:ip,port family inet hashsize 1024 maxelem 65536 counters comment bucketsize 12 initval 0x1d46a591\n" +
        "add pairs 192.0.2.10,tcp:80 packets 0 bytes 0 comment \"web, test\"\ncreate both list:set size 8\nadd both ports\n"

    @Test
    fun theSetsOfIpsetComeWithTheirKeysAndOptions() {
        val sets = parseIpsetSave(ipsetSave)
        assertEquals(listOf("blocked", "ports", "pairs", "both"), sets.map { it.id })
        val columns = listOf("name", "type", "family", "timeout", "options", "count", "elements")
        assertEquals(listOf("blocked", "hash:net", "inet", "600", "hashsize 1024 maxelem 65536 bucketsize 12 initval 0x62bbba81", "2", "198.51.100.7, 192.0.2.0/24"), columns.map { sets[0][it] })
        assertEquals(listOf("bitmap:port", "", "", "range 0-1023", "2", "22, 80"), columns.drop(1).map { sets[1][it] })
        assertEquals(listOf("hashsize 1024 maxelem 65536 counters comment bucketsize 12 initval 0x1d46a591", "1", "192.0.2.10,tcp:80"), listOf("options", "count", "elements").map { sets[2][it] })
        assertEquals(listOf("list:set", "size 8", "ports"), listOf("type", "options", "elements").map { sets[3][it] })
    }

    @Test
    fun anIpsetIsCreatedRenamedAndSavedByTheCommandsItsFormShows() = runTest {
        val host = Host(listOf("for t in" to ok("ipset\niptables-save\n"), "id -u" to ok("0\n"), "ipset save" to ok(ipsetSave), "s=ipset; " to ok()))
        val session = SshHostSession(host, device, linux = true)
        val sets = MenuPath.parse("firewall/ipset")
        assertEquals(
            "ipset create office hash:net family inet timeout 600 counters && ipset add office 192.0.2.0/24 && ipset add office 198.51.100.7",
            session.hostCommand(
                sets, EditKind.Add, emptyList(),
                mapOf("name" to "office", "type" to "hash:net", "family" to "inet", "timeout" to "600", "options" to "counters", "elements" to "192.0.2.0/24, 198.51.100.7"),
            ),
        )
        assertEquals(4, session.rows("firewall/ipset").size)
        assertEquals(
            "ipset rename pairs web && ipset del web 192.0.2.10,tcp:80 && ipset add web 192.0.2.11,tcp:443 && ipset add web 192.0.2.12,udp:53",
            session.hostCommand(sets, EditKind.Set, listOf("pairs"), mapOf("name" to "web", "elements" to "192.0.2.11,tcp:443 192.0.2.12,udp:53")),
        )
        assertEquals("ipset del blocked 198.51.100.7", session.hostCommand(sets, EditKind.Set, listOf("blocked"), mapOf("elements" to "192.0.2.0/24")))
        assertNull(session.hostCommand(sets, EditKind.Set, listOf("blocked"), mapOf("type" to "hash:ip")), "a set keeps its type")
        assertNull(session.hostCommand(sets, EditKind.Add, emptyList(), mapOf("name" to "rdtest", "type" to "hash:ip", "elements" to "192.0.2.1; reboot")))
        session.run(sets, "save", emptyMap()).toList()
        assertTrue(host.ran.any { "if [ -x /usr/libexec/ipset/ipset.start-stop ]; then /usr/libexec/ipset/ipset.start-stop save;" in it })
    }

    @Test
    fun networkFormsRefuseOutOfRangeValuesBeforeWriting() = runTest {
        val host = Host(listOf(
            "ip -j link show lo" to ok("[]"),
            "ip -j -d -s link show" to ok("""[{"ifindex":2,"ifname":"eth0","flags":["UP"],"mtu":1500}]"""),
        ))
        val session = SshHostSession(host, device, linux = true)
        val invalid = listOf(
            "ip/address" to mapOf("address" to "192.0.2.999/24", "interface" to "eth0"),
            "ip/address" to mapOf("address" to "192.0.2.1/33", "interface" to "eth0"),
            "ipv6/address" to mapOf("address" to "2001:db8::1/129", "interface" to "eth0"),
            "ipv6/neighbor" to mapOf("address" to "192.0.2.1", "interface" to "eth0", "mac-address" to "02:22:33:44:55:66"),
            "ip/route" to mapOf("dst-address" to "default", "gateway" to "2001:db8::1"),
            "ip/route" to mapOf("dst-address" to "default", "gateway" to "192.0.2.1", "metric" to "-1"),
        )
        for ((path, values) in invalid) {
            assertEquals(ErrorCategory.ArgumentValue, assertFailsWith<DeviceException> { session.add(MenuPath.parse(path), values) }.category)
        }
        val error = assertFailsWith<DeviceException> { session.set(MenuPath.parse("interface"), "2", mapOf("mtu" to "65536")) }
        assertEquals(ErrorCategory.ArgumentValue, error.category)
        assertTrue(host.ran.all { it.startsWith("ip -j ") })
    }

    @Test
    fun clearingAnOptionalRouteFieldAffectsThePreviewAndTheEdit() = runTest {
        val host = Host(listOf(
            "id -u" to ok("0\n"),
            "ip -j link show lo" to ok("[]"),
            "ip -j -4 route show table all" to ok("""[{"dst":"192.0.2.0/24","dev":"eth0","gateway":"198.51.100.1","protocol":"static","prefsrc":"198.51.100.2","metrics":[{"mtu":1390}]}]"""),
            "B=\$(mktemp" to ok("4242 /tmp/networkhelm-route.Ab12Cd\n"), "true" to ok(), "kill" to ok(),
            "ip -4 route replace" to ok(),
        ))
        val session = SshHostSession(host, device, linux = true)
        val path = MenuPath.parse("ip/route")
        val id = session.rows("ip/route").single().id
        val changes = mapOf("gateway" to null)
        val expected = "ip -4 route replace 192.0.2.0/24 dev 'eth0' src 198.51.100.2 proto static mtu 1390"
        assertEquals(expected, session.hostCommand(path, EditKind.Set, listOf(id), changes))
        session.set(path, id, changes)
        val backup = host.ran.single { it.startsWith("B=") }
        assertTrue("ip -4 route save table 'main' exact '192.0.2.0/24'" in backup && "ip -4 route restore" in backup, backup)
        assertTrue(host.ran.any { it.startsWith("$expected && touch ") })
        assertTrue(host.ran.last().startsWith("kill 4242; rm "))
        val refused = assertFailsWith<DeviceException> { session.set(path, id, mapOf("persist" to "true")) }
        assertEquals(ErrorCategory.Unsupported, refused.category)
    }

    @Test
    fun editingTheGatewayDoesNotFlattenMultipathOrDiscardOtherMetrics() = runTest {
        val host = Host(listOf(
            "ip -j link show lo" to ok("[]"),
            "ip -j -4 route show table all" to ok("""[{"dst":"default","nexthops":[{"dev":"eth0"},{"dev":"eth1"}]},
                {"dst":"192.0.2.0/24","dev":"eth0","metrics":[{"mtu":1390},{"advmss":1300}]},
                {"dst":"203.0.113.0/24","dev":"eth1","protocol":"dhcp"}]"""),
        ))
        val session = SshHostSession(host, device, linux = true)
        val path = MenuPath.parse("ip/route")
        val rows = session.rows("ip/route")
        assertEquals(3, rows.size)
        for (row in rows) {
            val failure = assertFailsWith<DeviceException> { session.set(path, row.id, mapOf("gateway" to "198.51.100.1")) }
            assertEquals(ErrorCategory.Unsupported, failure.category)
        }
        assertTrue(host.ran.none { "route replace" in it })
    }

    @Test
    fun aFailedRouteAddDoesNotDeleteTheRouteThatBlockedIt() = runTest {
        val host = Host(listOf(
            "id -u" to ok("0\n"), "B=\$(mktemp" to ok("4242 /tmp/networkhelm-route.Ab12Cd\n"),
            "ip -6 route add" to ExecResult("", "File exists", 2), "kill" to ok(),
        ))
        val session = SshHostSession(host, device, linux = true)
        val failure = assertFailsWith<DeviceException> {
            session.add(MenuPath.parse("ipv6/route"), mapOf("dst-address" to "2001:db8::/64", "interface" to "eth0"))
        }
        assertEquals("File exists", failure.message)
        assertTrue(host.ran.any { it.startsWith("ip -6 route add") && "&& touch " in it })
        assertTrue("if [ -f \"\$1/added\" ]; then ip -6 route del" in host.ran.last(), host.ran.last())
    }

    @Test
    fun dashboardReadsOnlyItsOwnDataInOneRoundTrip() = runTest {
        val resources = listOf("105.0 400.0", "0.01 0.02 0.00", "MemTotal: 2048 kB\nMemFree: 1024 kB", "cpu 1 1 1 1 1 1 1 1", "", "aarch64", "0", "")
        val summary = MutableList(19) { "" }
        summary[0] = "test-host"
        summary[4] = "Filesystem 1024-blocks Used Available Capacity Mounted on\n/dev/sda1 200 151 10 94% /mnt/two words"
        summary[5] = "/dev/sda1 /mnt/two\\040words ext4 rw 0 0"
        summary[6] = "default via    192.0.2.1  dev  eth0@if3"
        summary[8] = "2: eth0@if3 inet 192.0.2.2/24 scope global"
        summary[15] = "1234"
        val host = Host(listOf("cat /proc/uptime" to ok((resources + summary).joinToString("\n--rd-section--\n"))))
        val session = SshHostSession(host, device, linux = true)
        val path = MenuPath.parse("status")
        session.outline(path)
        session.describe(path)
        val status = session.rows("status").single()
        val command = host.ran.single()
        assertTrue("hostname" in command && "head -n 5" in command)
        assertEquals(listOf("test-host", "aarch64", "1048576", "1234"), listOf("hostname", "architecture-name", "free-memory", "listening").map { status[it] })
        assertEquals(listOf("192.0.2.1", "eth0", "192.0.2.2/24"), listOf("gateway", "gateway-interface", "net.eth0.addresses").map { status[it] })
        assertEquals(listOf("/mnt/two words", "ext4", "94", "10240"), listOf("disk.0.mount", "disk.0.type", "disk.0.use", "disk.0.free").map { status[it] })
        assertEquals(null, session.rows("status").single()["cpu-load"])
    }

    @Test
    fun openRcAndSystemdExposeCountsAndFailedServices() {
        val parts = MutableList(19) { "" }
        parts[9] = "Runlevel: default\n sshd       [ started ]\n logger     [ crashed ]\n"
        parts[10] = "--nh-unavailable--"
        val openRc = parseHostStatus(parts)
        assertEquals("logger", openRc["failed"])
        assertEquals("1", openRc["running-services"])
        parts[9] = "logger.service loaded failed failed Logger\n"
        parts[10] = "512\n"
        val systemd = parseHostStatus(parts)
        assertEquals("logger", systemd["failed"])
        assertEquals("512", systemd["running-services"])
    }

    @Test
    fun failedProbesDoNotReportHealthyServicesAndZeroPorts() = runTest {
        val parts = MutableList(19) { "" }
        for (i in listOf(9, 10, 11, 15)) parts[i] = "--nh-unavailable--\n"
        parts[16] = "firewalld \nufw \nnftables \n"
        val status = parseHostStatus(parts)
        for (field in listOf("failed", "running-services", "users", "listening", "firewall")) assertNull(status[field], field)
        val host = Host(listOf(
            "for t in" to ok("systemctl\nss\n"), "id -u" to ok("0\n"),
            "systemctl list-units" to ok("--nh-unavailable--\n--rd-section--\nssh.service enabled\n"),
            "ss -H -tulnpe" to ok("--nh-unavailable--\n--rd-section--\nroot:x:0:0:root:/root:/bin/bash\n"),
            "cat /proc/uptime" to ok("12 13\n"),
        ))
        val session = SshHostSession(host, device, linux = true)
        for (path in listOf("system/service", "ip/socket/listen", "system/resource")) {
            assertEquals(ErrorCategory.Api, assertFailsWith<DeviceException> { session.rows(path) }.category)
        }
    }

    @Test
    fun processGroupsAndServiceOptionsCannotBeSelectedAsRows() = runTest {
        val host = Host(listOf("for t in" to ok("systemctl\n"), "id -u" to ok("0\n"), "kill " to ok()))
        val session = SshHostSession(host, device, linux = true)
        for (pid in listOf("", "0", "000", "-1", "42,0", "999999999999999")) {
            val error = assertFailsWith<DeviceException> { session.run(MenuPath.parse("system/process"), "terminate", mapOf("numbers" to pid)).toList() }
            assertEquals(ErrorCategory.ArgumentValue, error.category)
        }
        val error = assertFailsWith<DeviceException> { session.run(MenuPath.parse("system/service"), "restart", mapOf("numbers" to "-foo")).toList() }
        assertEquals(ErrorCategory.ArgumentValue, error.category)
        assertTrue(host.ran.none { it.startsWith("kill ") || it.startsWith("systemctl ") })
        session.run(MenuPath.parse("system/process"), "terminate", mapOf("numbers" to "42,42,99")).toList()
        assertEquals("kill -TERM 42 99", host.ran.last())
    }

    @Test
    fun journalWithRepeatedFieldsAndScopedSocketsKeepTheirData() {
        val row = journalEntry("""{"__REALTIME_TIMESTAMP":"1234567890","MESSAGE":["first","second"]}""", "+0000")
        assertEquals("first\nsecond", row?.get("message"))
        val sockets = parseListening("tcp LISTEN 0 16 [fe80::1]%eth0:22 [::]:* uid:42\n", "user:x:42:42:::")
        assertEquals(listOf("fe80::1", "eth0", "22", "user"), listOf("address", "interface", "port", "user").map { sockets.single()[it] })
    }

    @Test
    fun listeningPortsNameTheirProcessesAndUsers() {
        val rows = parseListening(
            "tcp   LISTEN 0      4096         0.0.0.0:22        0.0.0.0:*    users:((\"sshd\",pid=812,fd=3)) ino:7810 sk:7 <->\n" +
                "udp   UNCONN 0      0      127.0.0.53%lo:53        0.0.0.0:*    users:((\"systemd-resolve\",pid=152,fd=16)) uid:991 ino:1234 sk:1 <->\n" +
                "tcp   LISTEN 0      511             [::]:80           [::]:*    users:((\"nginx\",pid=900,fd=7),(\"nginx\",pid=901,fd=7)) ino:5 sk:2 v6only:1 <->\n" +
                "tcp   LISTEN 0      128        127.0.0.1:631       0.0.0.0:*\n",
            "root:x:0:0:root:/root:/bin/bash\nsystemd-resolve:x:991:991::/:/usr/sbin/nologin\n",
        )
        val fields = listOf("protocol", "address", "port", "process", "pid", "user", "interface")
        assertEquals(listOf("tcp", "0.0.0.0", "22", "sshd", "812", "root", ""), fields.map { rows[0][it] })
        assertEquals(listOf("udp", "127.0.0.53", "53", "systemd-resolve", "152", "systemd-resolve", "lo"), fields.map { rows[1][it] })
        assertEquals(listOf("tcp6", "::", "80", "nginx", "900, 901", "root", ""), fields.map { rows[2][it] })
        assertEquals(listOf("tcp", "127.0.0.1", "631", "", "", "", ""), fields.map { rows[3][it] })
    }

    @Test
    fun theDashboardOfAHostShowsItsDisksNetworkAndServices() {
        val status = parseHostStatus(
            listOf(
                "rd-test\n", "6.8.4-2-pve\n", "lxc\n", "model name\t: AMD Ryzen 7 5700U\n",
                "Filesystem 1024-blocks Used Available Capacity Mounted on\n/dev/mapper/pve-vm--1--disk--0 4044016 1500000 2300000 40% /\n" +
                    "tmpfs 1000 0 1000 0% /run\n/dev/sdb1 1000000 250000 750000 25% /srv/data\n",
                "/dev/mapper/pve-vm--1--disk--0 / ext4 rw 0 0\ntmpfs /run tmpfs rw 0 0\n/dev/sdb1 /srv/data xfs rw 0 0\n",
                "default via 192.0.2.1 dev eth0 proto dhcp src 192.0.2.10 metric 100\n", "nameserver 192.0.2.1\nnameserver 2001:db8::1\n",
                "1: lo    inet 127.0.0.1/8 scope host lo\\       valid_lft forever\n2: eth0    inet 192.0.2.10/24 brd 192.0.2.255 scope global dynamic eth0\\       valid_lft 1\n" +
                    "2: eth0    inet6 fe80::1/64 scope link \\       valid_lft forever\n",
                "rd-test.service loaded failed failed RD test\n", "ssh.service loaded active running OpenSSH\ncron.service loaded active running Cron\n",
                "nhtest   pts/0        2026-11-17 10:00 (192.0.2.2)\nnhtest   pts/1        2026-11-17 10:05 (192.0.2.2)\n",
                "  812 root      3.5  7340 sshd\n", "  900 www-data  0.1 51200 nginx\n", "x86_pkg_temp 47000\n", "tcp LISTEN 0 4096 0.0.0.0:22 0.0.0.0:*\n",
                "firewalld inactive\nufw active\nnftables inactive\n", "yes\n", "2026-11-17 12:00:00\n",
            ),
        )
        assertEquals(listOf("rd-test", "6.8.4-2-pve", "lxc", "AMD Ryzen 7 5700U"), listOf("hostname", "kernel", "virtualization", "cpu-model").map { status[it] })
        assertEquals(listOf("/", "ext4", "/srv/data", "xfs"), listOf("disk.0.mount", "disk.0.type", "disk.1.mount", "disk.1.type").map { status[it] })
        assertEquals(null, status["disk.2.mount"])
        assertEquals(listOf("192.0.2.1", "eth0", "192.0.2.1, 2001:db8::1", "192.0.2.10/24"), listOf("gateway", "gateway-interface", "dns-servers", "net.eth0.addresses").map { status[it] })
        assertEquals(null, status["net.lo.addresses"])
        assertEquals(listOf("rd-test", "2", "nhtest", "1", "ufw", "true"), listOf("failed", "running-services", "users", "listening", "firewall", "reboot-required").map { status[it] })
        assertEquals(listOf("sshd", "3.5", "${7340 * 1024}", "nginx"), listOf("top-cpu.0.name", "top-cpu.0.cpu", "top-cpu.0.memory", "top-memory.0.name").map { status[it] })
        assertEquals(listOf("x86_pkg_temp", "47"), listOf("temperature.0.zone", "temperature.0.celsius").map { status[it] })
    }
}
