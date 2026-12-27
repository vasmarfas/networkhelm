package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.DeviceInfo
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.Platform
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinuxGuardShellTest {

    private val sh = if (System.getProperty("os.name").startsWith("Windows")) File(System.getenv("ProgramFiles"), "Git/bin/sh.exe").path else "sh"

    // the copies of the guard stand in a directory of the test, and the minute it waits lasts a tenth of a second
    private inner class Host(private val wait: String) : SshSession {
        val directory: File = Files.createTempDirectory("linux-guard-").toFile()
        val conf = File(directory, "wg0.conf")

        init {
            assumeTrue("sh or nohup is unavailable", runCatching { ProcessBuilder(sh, "-c", "PATH=/usr/bin:/bin; command -v nohup mktemp >/dev/null").start().waitFor() == 0 }.getOrDefault(false))
            conf.writeText(OLD)
        }

        fun kept() = directory.listFiles().orEmpty().filter { it.name.startsWith("networkhelm-") }

        fun script(name: String, text: String) = File(directory, name).run {
            writeText("#!/bin/sh\n$text\n")
            setExecutable(true)
        }

        fun awaitGuard() {
            val end = System.nanoTime() + 10_000_000_000
            while (kept().none { File(it, "restored").exists() || File(it, "failed").exists() }) {
                check(System.nanoTime() < end) { "the guard did not finish in 10 s" }
                Thread.sleep(20)
            }
        }

        override suspend fun exec(command: String) = exec(command, "")

        override suspend fun exec(command: String, input: String): ExecResult {
            if (command == "id -u") return ExecResult("0\n", "", 0)
            val local = command.replace("/tmp/networkhelm-", "./networkhelm-").replace("/etc/", "etc/").replace("sleep 60", "sleep $wait")
            val script = Files.createTempFile(directory.toPath(), "command", ".sh").toFile()
            script.writeText("PATH=.:/usr/bin:/bin\n$local\n")
            val process = ProcessBuilder(sh, script.name).directory(directory).start()
            process.outputStream.use { it.write(input.encodeToByteArray()) }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            return ExecResult(output.replace("./networkhelm-", "/tmp/networkhelm-"), process.errorStream.bufferedReader().use { it.readText() }, process.waitFor())
        }

        override suspend fun process(command: String): ByteStream = error("no process")
        override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel = error("no shell")
        override suspend fun sftp(): SftpClient = error("no SFTP")
        override suspend fun forward(host: String, port: Int): ByteStream = error("no forwarding")
        override fun close() = Unit
    }

    // as the backup of a WireGuard interface: a file there was no copy of is taken for one the change made
    private val backup = LinuxGuard.Backup("vpn", "if [ -e wg0.conf ]; then cp -p wg0.conf \"\$B/0\"; fi", "if [ -e \"\$1/0\" ]; then cp -p \"\$1/0\" wg0.conf; else rm -f wg0.conf; fi")

    private fun guard(host: Host, login: (suspend () -> Unit)? = null) = LinuxGuard(host, Root(host, null), login)

    @Test
    fun aFailedBackupDoesNotReplaceTheOriginalWithAPartialCopy() = runTest {
        val host = Host("1")
        host.script("cp", "echo partial > \"$3\"; exit 1")
        assertFailsWith<DeviceException> { Root(host, null).write("./wg0.conf", "changed", "true") }
        assertEquals(OLD, host.conf.readText())
    }

    @Test
    fun aRefusedFileRestoresTheOriginalAndAPrivateWriteClosesPublicRead() = runTest {
        val host = Host("1")
        val root = Root(host, null)
        assertFailsWith<DeviceException> { root.write("./wg0.conf", "bad", "exit 1") }
        assertEquals(OLD, host.conf.readText())
        root.masked("chmod 644 ./wg0.conf")
        root.write("./wg0.conf", "private", "true", restrictOthers = true)
        assertEquals("private\n", host.conf.readText())
        if (File.separatorChar == '/') assertEquals("---", root.masked("ls -l ./wg0.conf").substring(7, 10))
    }

    // the host lets a new login in before the first change and none after it
    private fun refused(host: Host): SshHostSession {
        var logins = 0
        return SshHostSession(host, DeviceInfo(Platform.Ssh, "rd-test", "Linux 6.8.4", "x86_64", "", emptySet(), setOf("read", "write")), linux = true) { if (++logins > 1) error("refused") }
    }

    @Test
    fun aChangeThatFailsAfterTheGuardPutTheFileBackLeavesTheFile() = runTest {
        val host = Host("0.1")
        val failed = assertFailsWith<IllegalStateException> {
            guard(host).guarded(backup) {
                host.conf.writeText(NEW)
                host.awaitGuard()
                error("the name of the server is not known")
            }
        }
        assertEquals("the name of the server is not known", failed.message)
        assertEquals(OLD, host.conf.readText())
    }

    @Test
    fun aChangeTheGuardTookBackIsNotToldToBeDone() = runTest {
        val host = Host("0.1")
        assertFailsWith<DeviceException> {
            guard(host).guarded(backup) {
                host.conf.writeText(NEW)
                host.awaitGuard()
            }
        }
        assertEquals(OLD, host.conf.readText())
    }

    @Test
    fun whenTheTimerCannotRestoreTheFilesItKeepsTheCopyAndDoesNotRunTwice() = runTest {
        val host = Host("0.1")
        val broken = LinuxGuard.Backup("vpn", backup.save, "echo tried >> attempts; echo 'restore refused' >&2; false")
        val error = assertFailsWith<DeviceException> {
            guard(host).guarded(broken) {
                host.conf.writeText(NEW)
                host.awaitGuard()
            }
        }
        val saved = host.kept().single()
        assertTrue(saved.name in error.message.orEmpty())
        assertTrue("restore refused" in error.message.orEmpty())
        assertEquals(OLD, File(saved, "0").readText())
        assertEquals(listOf("tried"), File(host.directory, "attempts").readLines())
    }

    @Test
    fun aChangeInTimeStaysAndTheCopyGoes() = runTest {
        val host = Host("30")
        guard(host).guarded(backup) { host.conf.writeText(NEW) }
        assertEquals(NEW, host.conf.readText())
        assertTrue(host.kept().isEmpty(), "${host.kept()}")
    }

    @Test
    fun aRefusedLoginBringsTheFileBackAtOnce() = runTest {
        val host = Host("30")
        var logins = 0
        assertFailsWith<DeviceException> { guard(host) { if (++logins > 1) error("refused") }.guarded(backup) { host.conf.writeText(NEW) } }
        assertEquals(OLD, host.conf.readText())
        assertTrue(host.kept().isEmpty(), "${host.kept()}")
    }

    @Test
    fun aCopyThatWasNotTakenStopsTheChange() = runTest {
        val host = Host("30")
        assertFailsWith<DeviceException> { guard(host).guarded(LinuxGuard.Backup("vpn", "cp -p missing.conf \"\$B/0\"", "true")) { host.conf.delete() } }
        assertTrue(host.conf.exists())
        assertFalse(host.kept().isNotEmpty(), "${host.kept()}")
    }

    // iptables-save names only the tables in use, and iptables-restore leaves the others as they are
    @Test
    fun aRuleInATableTheHostDidNotHaveYetGoesAsWell() = runTest {
        val host = Host("30")
        val rules = "*filter\n:INPUT ACCEPT [0:0]\nCOMMIT\n"
        for ((name, script) in listOf("iptables-save" to "cat rules", "iptables-restore" to "cat > restored", "iptables" to "true")) host.script(name, script)
        File(host.directory, "rules").writeText(rules)
        assertFailsWith<DeviceException> { refused(host).add(MenuPath.parse("firewall/iptables"), mapOf("table" to "mangle", "chain" to "PREROUTING", "rule" to "-p tcp --dport 22 -j DROP")) }
        assertEquals("$rules*mangle\nCOMMIT\n", File(host.directory, "restored").readText())
    }

    // ufw that is on stays as it runs after enable, and its default policies have a file of their own
    @Test
    fun ufwGoesBackWithItsPoliciesAndReadsBothAgain() = runTest {
        for ((enabled, command) in listOf("yes" to "reload", "no" to "disable")) {
            val host = Host("30").apply { script("ufw", "echo \"$*\" >> calls") }
            val files = mapOf("etc/ufw/ufw.conf" to "ENABLED=$enabled\n", "etc/ufw/user.rules" to "22\n", "etc/default/ufw" to "DEFAULT_INPUT_POLICY=\"ACCEPT\"\n")
            for ((name, text) in files) File(host.directory, name).run { parentFile.mkdirs(); writeText(text) }
            assertFailsWith<IllegalStateException> {
                guard(host).guarded(UFW_BACKUP) {
                    host.exec("echo 80 > /etc/ufw/user.rules; echo 'DEFAULT_INPUT_POLICY=\"DROP\"' > /etc/default/ufw")
                    throw IllegalStateException("ufw failed")
                }
            }
            assertEquals(files, files.keys.associateWith { File(host.directory, it).readText() })
            assertEquals(command, File(host.directory, "calls").readText().trim())
        }
    }

    // a reload of ufw adds the rules of before.rules to the nat table once more and takes none out
    @Test
    fun masqueradeOfUfwIsInTheKernelOnceAndGoesWithTheNatOfItsTunnel() = runTest {
        val host = Host("30").apply {
            for (name in listOf("ufw/before.rules", "ufw/before6.rules", "ufw/ufw.conf", "default/ufw")) File(directory, "etc/$name").run { parentFile.mkdirs(); writeText("*filter\nCOMMIT\nENABLED=yes\n") }
            script("ufw", "[ \"$1\" != reload ] || for f in before before6; do sed -n '/^-A POSTROUTING/p' etc/ufw/\$f.rules >> \$f; done")
            for ((tool, table) in listOf("iptables" to "before", "ip6tables" to "before6")) {
                script(tool, "shift 4; grep -qxF -- \"-A $*\" $table || exit 1; awk -v rule=\"-A $*\" '$0 == rule && !gone++ { next } 1' $table > new; mv new $table")
            }
        }
        fun nat(login: (suspend () -> Unit)? = null) = LinuxVpnNat(Root(host, null), { setOf("ufw") }, guard(host, login))
        fun kernel() = listOf("before", "before6").flatMap { File(host.directory, it).readLines() }
        val rules = listOf("-A POSTROUTING -s 10.9.0.0/24 ! -o wg0 -j MASQUERADE", "-A POSTROUTING -s fd08::/64 ! -o wg0 -j MASQUERADE")

        nat().set("ufw", "wg0", listOf("10.8.0.0/24", "fd08::/64"), emptyList(), on = true)
        nat().set("ufw", "wg0", listOf("10.9.0.0/24", "fd08::/64"), emptyList(), on = true)
        assertEquals(rules, kernel())
        var logins = 0
        assertFailsWith<DeviceException> { nat { if (++logins > 1) error("refused") }.set("ufw", "wg0", listOf("10.10.0.0/24"), emptyList(), on = true) }
        assertEquals(rules, kernel())
        nat().set("ufw", "wg0", emptyList(), emptyList(), on = false)
        assertEquals(emptyList(), kernel())
    }

    private fun firewalld(vararg now: String) = Host("30").apply {
        script("firewall-cmd", FIREWALLD)
        File(directory, "etc/firewalld").mkdirs()
        for ((list, entries) in listOf("now" to now.asList(), "etc/firewalld/kept" to KEPT)) File(directory, list).writeText(entries.joinToString("") { "$it\n" })
    }

    private suspend fun assertPutBack(host: Host, now: List<String>, change: suspend () -> Unit) {
        val told = assertFailsWith<DeviceException> { change() }.message.orEmpty()
        assertTrue("no new SSH session" in told, told)
        for ((list, entries) in listOf("now" to now, "etc/firewalld/kept" to KEPT)) assertEquals(entries.sorted(), File(host.directory, list).readLines().sorted(), list)
        assertTrue(host.kept().isEmpty(), "${host.kept()}")
    }

    // a reload would drop what only runs, and NetworkManager would give its interface back to the zone the change wrote into its profile
    @Test
    fun anEntryOfFirewalldGoesBackWhereItWasWithoutAReload() = runTest {
        val now = listOf("public interface=eth0", "public port=2222/tcp", "public port=80/tcp")
        val host = firewalld(*now.toTypedArray())
        val session = refused(host)
        assertPutBack(host, now) { session.add(TABLE, mapOf("zone" to "drop", "kind" to "interface", "value" to "eth0")) }
        assertPutBack(host, now) { session.add(TABLE, mapOf("zone" to "public", "kind" to "port", "value" to "8080/tcp")) }
        assertPutBack(host, now) { session.add(TABLE, mapOf("zone" to "public", "kind" to "port", "value" to "2222/tcp")) }
        assertPutBack(host, now) { session.remove(TABLE, listOf("public|interface|eth0", "public|port|2222/tcp", "public|port|80/tcp")) }
        assertPutBack(host, now) { session.set(ZONES, "public", mapOf("masquerade" to "yes")) }

        val calls = File(host.directory, "calls").readLines()
        assertTrue("--reload" !in calls, "$calls")
        assertEquals("Error: INVALID_PORT: 99999", assertFailsWith<DeviceException> { session.add(TABLE, mapOf("zone" to "public", "kind" to "port", "value" to "99999/tcp")) }.message)
        assertEquals(listOf("--zone=public --query-port=99999/tcp"), File(host.directory, "calls").readLines().drop(calls.size))
    }

    @Test
    fun whatOnlyRanInFirewalldRunsAgainAfterAReloadThatIsTakenBack() = runTest {
        val now = listOf(
            "public interface=eth0", "public service=ssh", "public port=2222/tcp", "public masquerade", "public forward-port=port=80:proto=tcp:toport=8080:toaddr=",
            "public rich-rule=rule family=\"ipv4\" source address=\"192.0.2.7\" reject", "drop source=198.51.100.0/24",
        )
        val host = firewalld(*now.toTypedArray())
        val session = refused(host)
        assertPutBack(host, now) { session.run(TABLE, "reload", emptyMap()).collect {} }
        assertPutBack(host, now) { session.set(ZONES, "public", mapOf("target" to "DROP")) }
    }

    // a rich rule carries no mark, so the NAT of a tunnel goes again by what its service notes, also when the tunnel has other networks by then
    @Test
    fun natThroughFirewalldGoesAgainByTheNoteOfItsService() = runTest {
        val host = firewalld()
        val nat = LinuxVpnNat(Root(host, null), { setOf("firewall-cmd") }, guard(host))
        fun kept() = File(host.directory, "etc/firewalld/kept").readLines() - KEPT.toSet()
        fun rule(family: String, network: String) = "public rich-rule=rule family=$family source address=$network masquerade"

        nat.set("firewalld", "wg.home", listOf("10.9.0.0/24", "fd09::1/64"), listOf("500/udp", "esp"), on = true)
        val service = "service/networkhelm-nat-wg_2ehome"
        assertEquals(
            listOf(
                "trusted interface=wg.home", "$service port=500/udp", "$service protocol=esp", "public service=networkhelm-nat-wg_2ehome", "$service short=networkhelm-nat-wg.home", "$service description=public 10.9.0.0/24 fd09::1/64",
                rule("ipv4", "10.9.0.0/24"), rule("ipv6", "fd09::1/64"),
            ),
            kept(),
        )
        nat.set("firewalld", "wg.home", listOf("10.10.0.0/24"), emptyList(), on = true)
        assertEquals(listOf(rule("ipv4", "10.10.0.0/24")), kept().filter { "rich-rule" in it })
        nat.set("firewalld", "wg.home", emptyList(), emptyList(), on = false)
        assertEquals(emptyList(), kept())

        File(host.directory, "etc/firewalld/services").mkdir()
        File(host.directory, "etc/firewalld/services/networkhelm-nat-wg_home.xml").writeText("<service>\n  <short>networkhelm-nat-wg.home</short>\n  <description>public 10.9.0.0/24</description>\n</service>\n")
        assertEquals("--nh-nat-- networkhelm-nat-wg.home\n", host.exec(NAT_STATE).output)
    }

    @Test
    fun serviceNamesThatUsedToCollideOnlyTakeAwayTheirOwnRules() = runTest {
        val host = firewalld()
        val nat = LinuxVpnNat(Root(host, null), { setOf("firewall-cmd") }, guard(host))
        val kept = File(host.directory, "etc/firewalld/kept")
        val older = "networkhelm-nat-wg_1"
        val rule = "public rich-rule=rule family=ipv4 source address=10.9.0.0/24 masquerade"
        kept.appendText("trusted interface=wg.1\npublic service=$older\nservice/$older short=networkhelm-nat-wg.1\nservice/$older description=public 10.9.0.0/24\n$rule\n")
        nat.set("firewalld", "wg_1", listOf("10.10.0.0/24"), emptyList(), on = true)
        assertTrue(rule in kept.readLines())
        assertTrue("public service=$older" in kept.readLines())
        nat.set("firewalld", "wg.1", emptyList(), emptyList(), on = false)
        assertFalse(rule in kept.readLines())
        assertTrue("public service=networkhelm-nat-wg_5f1" in kept.readLines())
        nat.set("firewalld", "wg_1", emptyList(), emptyList(), on = false)
        assertEquals(KEPT, kept.readLines())
    }

    @Test
    fun anUnlabelledPortRuleWithAnAmbiguousNameIsLeftAlone() = runTest {
        val host = firewalld()
        val nat = LinuxVpnNat(Root(host, null), { setOf("firewall-cmd") }, guard(host))
        val kept = File(host.directory, "etc/firewalld/kept")
        val old = "public service=networkhelm-port-wg_1"
        kept.appendText("$old\n")
        val error = assertFailsWith<DeviceException> { nat.open("wg.1", listOf("51820/udp")) }
        assertTrue("networkhelm-port-wg_1" in error.message.orEmpty())
        assertEquals(KEPT + old, kept.readLines())
    }

    private companion object {
        val TABLE = MenuPath.parse("firewall/firewalld")
        val ZONES = MenuPath.parse("firewall/firewalld/zone")
        val KEPT = listOf("public port=80/tcp", "public service=ssh")

        // firewall-cmd with an entry a line, those that run in the file now and those that are kept in the file kept
        val FIREWALLD = $$"""
            echo "$*" >> calls
            tab=$(printf '\t')
            list=now
            for word; do
                entry=${word#--*-}
                case $word in
                    --permanent) list=etc/firewalld/kept ;;
                    --state) echo running ;;
                    --info-service=*) grep -qF "service=${word#*=}" $list || exit 101 ;;
                    --zone=*) zone=${word#*=} ;;
                    --reload) cp etc/firewalld/kept now ;;
                    --set-target=*) ;;
                    --service=*) zone=service/${word#*=} ;;
                    --new-service=*) ;;
                    --delete-service=*) grep -v "^service/${word#*=} " $list > new; mv new $list ;;
                    --get-zones) echo drop public trusted ;;
                    --get-default-zone) echo public ;;
                    --get-description) sed -n "s|^$zone description=||p" $list ;;
                    --get-short) sed -n "s|^$zone short=||p" $list ;;
                    --set-*) echo "$zone $entry" >> $list ;;
                    --list-all-zones) for zone in drop public; do
                        echo "$zone (active)"
                        for kind in interface source service port; do echo "  ${kind}s: $(sed -n "s/^$zone $kind=//p" $list | tr '\n' ' ')"; done
                        if grep -qx "$zone masquerade" $list; then echo "  masquerade: yes"; else echo "  masquerade: no"; fi
                        echo "  forward-ports: "; sed -n "s/^$zone forward-port=/$tab/p" $list
                        echo "  rich rules: "; sed -n "s/^$zone rich-rule=/$tab/p" $list
                        echo
                    done ;;
                    --get-zone-of-interface=*) grep " interface=${word#*=}$" $list | cut -d ' ' -f 1 | grep . || { echo "no zone" >&2; exit 2; } ;;
                    *=99999/tcp) echo "Error: INVALID_PORT: 99999" >&2; exit 102 ;;
                    --query-*) grep -qxF "$zone $entry" $list ;;
                    --add-*) grep -qxF "$zone $entry" $list || echo "$zone $entry" >> $list ;;
                    --change-*) grep -v " $entry$" $list > new; echo "$zone $entry" >> new; mv new $list ;;
                    --remove-*) grep -vxF "$zone $entry" $list > new; mv new $list ;;
                esac
            done
        """.trimIndent()
        const val OLD = "[Interface]\nListenPort = 51820\n"
        const val NEW = "[Interface]\nListenPort = 51821\n"
    }
}
