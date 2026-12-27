package com.vasmarfas.networkhelm.app

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileFilesTest {
    private val previous = mutableMapOf<String, String>()
    private val files = RefusingStorage(null)

    private fun open() = ProfileFiles(files, previous::get, { previous.remove(it) }) { previous.keys.toList() }

    @Test
    fun anOldProfileMovesWithLargeMenuCachesAndKeepsTrustSeparate() = runTest {
        val switch = SavedRouter("192.0.2.27", "", Access.SwOs, "Дом/Сеть", "Коммутатор")
        val old = MemoryStorage()
        SavedRouters(old).save(switch)
        val name = "ui-packs-old-build.json"
        val cache = "x".repeat(5 * 1024 * 1024)
        previous[name] = cache
        previous[SavedRouters.FILE] = requireNotNull(old.read(SavedRouters.FILE))
        previous["trust/Tls/router/443"] = "fingerprint"
        val routers = SavedRouters(open())
        routers.load()
        assertEquals(listOf(switch), routers.routers.value)
        assertEquals(cache, files.read(name))
        assertEquals(setOf("trust/Tls/router/443"), previous.keys)
        val again = SavedRouters(open())
        again.load()
        assertEquals(listOf(switch), again.routers.value)
        assertTrue(menuCache("ui-verdicts-1-key.json"))
        assertFalse(menuCache("known-key.json"))
    }

    @Test
    fun aFullDiskKeepsTheOldValueUntilTheFileCanBeWritten() = runTest {
        val storage = open()
        val name = "settings.json"
        files.refused = name
        previous[name] = "before"
        assertEquals("before", storage.read(name))
        assertFailsWith<IOException> { storage.write(name, "after") }
        assertEquals("before", previous[name])
        assertNull(files.read(name))
        files.refused = null
        storage.write(name, "after")
        assertNull(previous[name])
        assertEquals("after", open().read(name))
    }

    @Test
    fun aMigrationInterruptedAfterReplacementNeverRestoresAnOlderCopy() = runTest {
        val storage = open()
        val name = "sync-memory.json"
        previous[name] = "before"
        files.write(name, "")
        assertEquals("", storage.read(name))
        assertNull(previous[name])
        previous[name] = "stale"
        repeat(10) { launch { storage.read(name) } }
        storage.write(name, "after")
        assertEquals("after", open().read(name))
        assertNull(previous[name])
    }
}
