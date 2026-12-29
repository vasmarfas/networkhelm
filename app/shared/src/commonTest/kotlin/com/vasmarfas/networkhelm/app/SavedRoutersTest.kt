package com.vasmarfas.networkhelm.app

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SavedRoutersTest {

    @Test
    fun savedRoutersSurviveAndTheSameAddressAndUserIsReplaced() = runTest {
        val storage = MemoryStorage()
        val routers = SavedRouters(storage)
        routers.save(SavedRouter("192.0.2.1", "admin", group = "lab"))
        routers.save(SavedRouter("192.0.2.2", "admin", Access.Rest))
        routers.save(SavedRouter("192.0.2.1", "admin", comment = "core", group = "lab"))
        val reread = SavedRouters(storage).also { it.load() }
        assertEquals(
            listOf(SavedRouter("192.0.2.2", "admin", Access.Rest), SavedRouter("192.0.2.1", "admin", group = "lab", comment = "core")),
            reread.routers.value,
        )
    }

    @Test
    fun forwardedPortsOfTheSameHostAndLoginStaySeparate() = runTest {
        val storage = MemoryStorage()
        val routers = SavedRouters(storage)
        for (port in listOf(2022, 22, 1022)) {
            routers.save(SavedRouter("192.168.99.50:$port", "admin", Access.Ssh, "Main_Work/Velsk"))
        }
        val reread = SavedRouters(storage).also { it.load() }
        assertEquals(setOf("192.168.99.50:22", "192.168.99.50:1022", "192.168.99.50:2022"), reread.routers.value.map { it.address }.toSet())
    }

    @Test
    fun aSaveReadsTheListAgainFirst() = runTest {
        val storage = MemoryStorage()
        val desktop = SavedRouters(storage).also { it.load() }
        val browser = SavedRouters(storage).also { it.load() }
        desktop.save(SavedRouter("192.0.2.1", "admin"))
        browser.save(SavedRouter("192.0.2.2", "admin"))
        desktop.save(SavedRouter("192.0.2.3", "admin"))
        assertEquals(listOf("192.0.2.1", "192.0.2.2", "192.0.2.3"), SavedRouters(storage).also { it.load() }.routers.value.map { it.address })
    }

    @Test
    fun confirmationDoesNotOverwriteANewerVersionOfTheSameConnection() = runTest {
        val storage = MemoryStorage()
        val desktop = SavedRouters(storage)
        val browser = SavedRouters(storage)
        val original = SavedRouter("192.0.2.1", "admin")
        desktop.save(original)
        val changed = original.copy(comment = "updated")
        browser.save(changed)
        desktop.save(original.copy(via = "192.0.2.2")) { it == original }
        assertEquals(changed, SavedRouters(storage).also { it.load() }.routers.value.single())
    }

    @Test
    fun unreadableFileIsNotOverwritten() = runTest {
        val storage = MemoryStorage()
        storage.write("routers.json", "[{\"address\": ")
        val routers = SavedRouters(storage).also { it.load() }
        assertNotNull(routers.failure)
        assertFailsWith<IllegalStateException> { routers.save(SavedRouter("192.0.2.1", "admin")) }
        assertEquals("[{\"address\": ", storage.read("routers.json"))
    }

    // the file of another user, as a start with the rights of root may leave it
    @Test
    fun aFileTheSystemDoesNotGiveIsToldAndReadOnceItDoes() = runTest {
        var refused = false
        val kept = MemoryStorage()
        val storage = object : Storage by kept {
            override suspend fun read(name: String): String? = if (refused && name == SavedRouters.FILE) error("Permission denied") else kept.read(name)
        }
        SavedRouters(storage).save(SavedRouter("192.0.2.1", "admin"))
        refused = true
        val routers = SavedRouters(storage).also { it.load() }
        assertEquals("Permission denied", routers.failure?.message)
        refused = false
        routers.load()
        assertNull(routers.failure)
        assertEquals(listOf("192.0.2.1"), routers.routers.value.map { it.address })
    }

    @Test
    fun onlyARouterBehindARoMonAgentWritesTheFlag() = runTest {
        val storage = MemoryStorage()
        val routers = SavedRouters(storage)
        routers.save(SavedRouter("192.0.2.31", "admin", Access.Tcp8291))
        routers.save(SavedRouter("00:00:5E:00:53:A3", "admin", Access.Tcp8291, via = "192.0.2.31", romon = true))
        assertEquals(1, Regex("\"romon\"").findAll(storage.read("routers.json").orEmpty()).count())
        assertEquals(mapOf("192.0.2.31" to false, "00:00:5E:00:53:A3" to true), SavedRouters(storage).also { it.load() }.routers.value.associate { it.address to it.romon })
    }
}
