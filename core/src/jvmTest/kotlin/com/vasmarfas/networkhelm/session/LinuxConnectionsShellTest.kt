package com.vasmarfas.networkhelm.session

import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinuxConnectionsShellTest {
    private val sh = if (System.getProperty("os.name").startsWith("Windows")) File(System.getenv("ProgramFiles"), "Git/bin/sh.exe").path else "sh"

    private fun read(questions: String, commands: String): List<String> {
        assumeTrue("sh or awk is unavailable", runCatching { ProcessBuilder(sh, "-c", "PATH=/usr/bin:/bin; command -v awk").start().waitFor() == 0 }.getOrDefault(false))
        val script = """
            PATH=/usr/bin:/bin
            cat() { echo 5000; }
            ip() { echo '1: dev inet 192.0.2.1/24'; }
            $commands
        """.trimIndent() + "\n" + connectionScript(true).replace("/etc/xtables/connlabel.conf", "nh-test-no-labels")
        val process = ProcessBuilder(sh, "-s").redirectErrorStream(true).start()
        process.outputStream.bufferedWriter().use { it.write("$script <<'QUESTIONS'\n$questions\nQUESTIONS\n") }
        val lines = process.inputStream.bufferedReader().use { it.readLines() }
        assertEquals(0, process.waitFor(), lines.takeLast(5).joinToString("\n"))
        return lines
    }

    @Test
    fun oneChannelReturnsOnlyRequestedMatchesCountsAndNamedSockets() {
        val commands = $$"""
            conntrack() {
                if [ "$3" = ipv4 ]; then
                    awk 'BEGIN { for (i=1; i<=4100; i++) print "ipv4 2 tcp 6 300 src=192.0.2.1 dst=192.0.2.2 sport=" i " dport=443" }'
                fi
            }
            ss() {
                echo 'tcp ESTAB 0 0 192.0.2.1:42 192.0.2.2:443'
                echo 'tcp ESTAB 0 0 192.0.2.1:43 192.0.2.2:443 users:(("web",pid=1,fd=7))'
            }
        """
        val lines = read("page 4096\ncount 0 TCP\nlookup 0 sport=4 dport=443\npage 0 .*[abc]\nsockets", commands)
        assertEquals(listOf(4100, 4100, 1, 0), lines.filter { it.startsWith("--nh-total-- ") }.map { it.substringAfter(' ').toInt() })
        assertEquals(listOf(4097, 4098, 4099, 4100, 4), lines.filter { it.startsWith("ipv4 ") }.map { it.substringAfter("sport=").substringBefore(' ').toInt() })
        assertEquals(5, lines.count { it.trimEnd() == "--nh-end--" })
        assertTrue("users:" in lines.single { it.startsWith("tcp ") })
    }

    @Test
    fun aFailedDumpIsReportedEvenAfterRowsAndAnUnavailableSsDoesNotBreakTheNextCount() {
        val lines = read("connections\nsockets\ncount", $$"""
            conntrack() {
                if [ "$3" = ipv6 ]; then echo denied >&2; return 1; fi
                echo 'ipv4 2 tcp 6 300 src=192.0.2.1 dst=192.0.2.2 sport=43 dport=443'
            }
            ss() { return 1; }
        """)
        assertEquals(listOf("denied", "", "denied"), lines.filter { it.startsWith("--nh-end--") }.map { it.removePrefix("--nh-end--").trim() })
        assertEquals(1, lines.count { it.startsWith("ipv4 ") })
    }
}
