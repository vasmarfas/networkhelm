package com.vasmarfas.networkhelm.session

import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

// what the dashboard of a Linux host asks for, run by a real sh in a session of its own, as sshd runs it
class LinuxStatusShellTest {

    private fun output(command: String): String = ProcessBuilder("setsid", "sh", "-c", command).start().inputStream.bufferedReader().use { it.readText() }

    // the loop makes the shell itself the busiest process there is
    @Test
    fun theBusiestProcessesLeaveOutTheCommandThatListsThem() {
        assumeTrue("ps of procps is unavailable", runCatching { "procps" in output("ps --version") }.getOrDefault(false))
        for (by in listOf("pcpu", "rss")) {
            val lines = output("echo \$\$; i=0; while [ \$i -lt 100000 ]; do i=\$((i+1)); done; ${busiest(by)}").trimEnd().lines()
            val pids = lines.drop(1).map { it.trim().substringBefore(' ') }
            assertEquals(5, pids.size)
            assertFalse(lines.first() in pids, by)
        }
    }

    // a df that asks the shares waits here as for a server that is gone
    @Test
    fun aShareThatDoesNotAnswerLeavesTheSizesOfTheLocalDisks() {
        val sh = if (System.getProperty("os.name").startsWith("Windows")) File(System.getenv("ProgramFiles"), "Git/bin/sh.exe").path else "sh"
        assumeTrue("sh or timeout is unavailable", runCatching { ProcessBuilder(sh, "-c", "PATH=/usr/bin:/bin; command -v timeout >/dev/null").start().waitFor() == 0 }.getOrDefault(false))
        val folder = createTempDirectory("nh-df").toFile()
        try {
            fun sizes(df: String): String {
                File(folder, "df").apply { writeText("#!/bin/sh\n$df\n") }.setExecutable(true)
                val process = ProcessBuilder(sh, "-s").directory(folder).start()
                process.outputStream.bufferedWriter().use { it.write("PATH=.:/usr/bin:/bin\n$DISK_SIZES\n") }
                return process.inputStream.bufferedReader().use { it.readText() }
            }
            assertEquals("-P -k\n", sizes("echo \"\$*\""))
            assertEquals("-P -k -l\n", sizes("[ \"\$*\" != '-P -k' ] || exec sleep 60; echo \"\$*\""))
            assertEquals("-P -k /\n", sizes("[ \"\$*\" != '-P -k' ] || kill \$\$; [ \"\$3\" != -l ] || exit 1; echo \"\$*\""))
        } finally {
            folder.deleteRecursively()
        }
    }
}
