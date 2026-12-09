package com.vasmarfas.networkhelm.app

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LaunchesTest {

    @Test
    fun aLaterStartHandsItsRouterToTheCopyThatRunsAndEnds() = runBlocking {
        val directory = Files.createTempDirectory("rd-launches").toFile()
        val running = assertNotNull(launches(emptyList(), directory))
        assertNull(launches(listOf("192.0.2.1", "--user", "admin"), directory), "the router went to the copy that runs")
        assertEquals(Launch("192.0.2.1", user = "admin"), withTimeout(5_000) { running.receive() })

        val alone = assertNotNull(launches(listOf("--saved", "Office", "--new"), directory), "a copy of its own opens the router itself")
        assertEquals(Launch(saved = "Office", alone = true), alone.receive())
    }

    @Test
    fun aCopyInATabOfMobaXtermStandsAloneAndLeavesTheOtherCopyItsLaterStarts() = runBlocking {
        val directory = Files.createTempDirectory("rd-launches").toFile()
        val running = assertNotNull(launches(emptyList(), directory))
        val instance = File(directory, "instance").readText()
        val tab = assertNotNull(launches(listOf("192.0.2.1"), directory, inTab = true), "the copy in the tab opens the router itself")
        assertEquals(Launch("192.0.2.1", alone = true), tab.receive())
        assertEquals(instance, File(directory, "instance").readText(), "later starts still go to the copy that ran first")
        assertNull(launches(listOf("192.0.2.2"), directory))
        assertEquals(Launch("192.0.2.2"), withTimeout(5_000) { running.receive() })
    }

    @Test
    fun onlyMobaRteCountsAsTheHostOfATab() {
        assertTrue(isTabHost("C:\\Users\\u\\AppData\\Local\\Temp\\Mxt265\\mx86_64b\\bin\\MobaRTE.exe"))
        assertTrue(isTabHost("c:\\mxt\\mobarte.EXE"))
        assertFalse(isTabHost("C:\\Users\\u\\Desktop\\MobaXterm_26.5\\Portable\\MobaXterm_Personal_26.5.exe"))
        assertFalse(isTabHost("C:\\Windows\\explorer.exe"))
    }

    @Test
    fun aStartWhoseCopyIsGoneOpensTheRouterItself() = runBlocking {
        val directory = Files.createTempDirectory("rd-launches").toFile()
        val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        File(directory, "instance").writeText("$closed\nrd-test-key\n")
        val own = assertNotNull(launches(listOf("192.0.2.1"), directory))
        assertEquals(Launch("192.0.2.1"), own.receive())
    }
}
