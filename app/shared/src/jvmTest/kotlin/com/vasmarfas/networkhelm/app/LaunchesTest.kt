package com.vasmarfas.networkhelm.app

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
    fun aStartWhoseCopyIsGoneOpensTheRouterItself() = runBlocking {
        val directory = Files.createTempDirectory("rd-launches").toFile()
        val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        File(directory, "instance").writeText("$closed\nrd-test-key\n")
        val own = assertNotNull(launches(listOf("192.0.2.1"), directory))
        assertEquals(Launch("192.0.2.1"), own.receive())
    }
}
