package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.ssh.ExecResult
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

// the lines the windows of proxies run on the host, run by a real sh in a directory of the test
class LinuxProxyShellTest {

    private val sh = if (System.getProperty("os.name").startsWith("Windows")) File(System.getenv("ProgramFiles"), "Git/bin/sh.exe").path else "sh"
    private val directory = Files.createTempDirectory("linux-proxy-").toFile()

    private fun output(command: String, input: String = ""): String {
        assumeTrue("sh or sed is unavailable", runCatching { ProcessBuilder(sh, "-c", "PATH=/usr/bin:/bin; command -v sed >/dev/null").start().waitFor() == 0 }.getOrDefault(false))
        val script = Files.createTempFile("nh-proxy-", ".sh").toFile()
        script.deleteOnExit()
        script.writeText("PATH=\"\$PWD:/usr/bin:/bin\"\n$command\n")
        val process = ProcessBuilder(sh, script.invariantSeparatorsPath).directory(directory).redirectErrorStream(true).start()
        process.outputStream.use { it.write(input.encodeToByteArray()) }
        return process.inputStream.bufferedReader().use { it.readText() }.trimEnd().also { process.waitFor() }
    }

    private fun program(name: String, text: String) = File(directory, name).run {
        writeText("#!/bin/sh\n$text\n")
        setExecutable(true)
    }

    @Test
    fun aPasswordWithAQuoteOrABackslashIsMaskedWhole() {
        val config = """{ "password": "rd\"te\\st\\", "users": [ { "uuid": "", "password": "\"" }, { "id": "a", "name": "b\"c" } ] }"""
        val masked = """{ "password": "(hidden)", "users": [ { "uuid": "(hidden)", "password": "(hidden)" }, { "id": "(hidden)", "name": "b\"c" } ] }"""
        assertEquals(listOf(masked, masked, masked), listOf(output(JSON_MASK, config), output(PROXY_MASK, config), proxyHidden(config)))
    }

    // Xray opens the log files of the config it checks, and makes those there are none of
    @Test
    fun theCheckOfXrayLeavesNoLogFileOfItsOwn() {
        program("xray", ": >> old.log; : >> new.log; echo Configuration OK.")
        File(directory, "old.log").writeText("kept\n")
        val check = checkLine(JSON_KINDS.first { !it.sing }, "config.json", """{ "log": { "access": "new.log", "error": "old.log" } }""")
        assertEquals("Configuration OK.", output(check))
        assertEquals(listOf("old.log", "xray"), directory.list().orEmpty().sorted())
        assertEquals("kept\n", File(directory, "old.log").readText())
    }

    // a certificate may be named from the directory the service runs in, which only the packages of sing-box make
    @Test
    fun theCheckOfSingBoxRunsWhereItsServiceDoes() {
        program("sing-box", "ls")
        val check = checkLine(JSON_KINDS.first { it.sing }, "config.json").replace("/var/lib/sing-box", "home")
        assertEquals("sing-box", output(check))
        File(directory, "home").mkdirs()
        File(directory, "home/cert.pem").writeText("")
        assertEquals("cert.pem", output(check))
    }

    // danted.conf of Debian logs to syslog, and -V tells what is wrong there alone
    @Test
    fun whatDanteFindsWrongIsReadWhereverItLogs() {
        File(directory, "danted.conf").writeText("user.privileged: root\n logoutput: syslog\nexternal: rd0\n")
        program("danted", "echo run >> runs; grep -q '^logoutput: stderr' \"$3\" && echo \"error: $3: problem on line $(grep -n rd0 \"$3\" | cut -d: -f1)\" >&2; exit 1")
        assertEquals("error: danted.conf: problem on line 3\n1", output("(${danteFileCheck("danted", "danted.conf")}); echo $?"))
        program("danted", "echo run >> runs; echo 'error: syntax error' >&2; exit 1")
        assertEquals("error: syntax error", output(danteFileCheck("danted", "danted.conf")))
        assertEquals(3, File(directory, "runs").readLines().size)
    }

    // a unit systemd starts again at once is active whenever it is asked, so a service with a port to open is up once the port is open
    @Test
    fun aServiceThatNeverOpensItsPortDidNotStart() = runTest {
        val host = VpnHost(listOf("id -u" to ExecResult("0\n", "", 0), "systemctl" to ExecResult("", "", 0)))
        val service = ProxyService(Root(host, null), { setOf("systemctl") }, "sing-box")
        service.restart(JSON_KINDS.first { it.sing }.ready(configJson("""{ "inbounds": [ { "type": "mixed", "listen_port": 1080 } ], "route": { "rule_set": [ { "type": "remote" } ] } }""", "config.json")))
        val waiting = host.ran.last()
        program("systemctl", "exit 0")
        program("journalctl", "echo initial rule-set: i/o timeout")
        program("sleep", "echo >> waits")
        program("ss", "[ $(wc -l < waits) -ge 5 ] && echo 'tcp LISTEN 0 4096 *:1080 *:*'")
        assertEquals("up", output("($waiting) && echo up"))
        assertEquals(5, File(directory, "waits").readLines().size)
        program("ss", "echo 'tcp LISTEN 0 4096 *:10800 *:*'")
        assertEquals("initial rule-set: i/o timeout", output("($waiting) && echo up"))
        service.restart()
        assertEquals("up", output("(${host.ran.last()}) && echo up"))
    }
}
