package com.vasmarfas.networkhelm.ui.table

import androidx.compose.runtime.snapshots.Snapshot
import com.vasmarfas.networkhelm.app.LockingStorage
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Storage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TableLayoutsTest {
    private val file = "tables.json"

    @Test
    fun damagedSortAndViewLeaveLayoutsFrom160AndUnknownFieldsIntact() = runTest {
        val source = """{
            "ip/address":{"widths":{"address":140.0},"sort":[{"column":"address","ascending":true}],"future":"keep"},
            "ip/route":{"sort":[{"column":"dst-address"}]},
            "connect/saved":{"tree":true,"expanded":["office"]},
            "interface":{"views":{"bad":{"columns":[]}}},
            "other":"keep"
        }"""
        val storage = MemoryStorage()
        storage.write(file, source)
        val tables = TableLayouts(storage)
        backgroundScope.launch { tables.keep() }
        delay(1)
        val address = requireNotNull(tables["ip/address"])
        assertEquals(140f, address.widths["address"])
        assertTrue(address.sort.single().ascending)
        assertEquals(listOf("office"), tables["connect/saved"]?.expanded)
        assertNull(tables["ip/route"])
        assertNull(tables["interface"])

        tables["ip/address"] = address.copy(widths = mapOf("address" to 226f))
        Snapshot.sendApplyNotifications()
        delay(600)
        val before = Json.parseToJsonElement(source).jsonObject
        val after = Json.parseToJsonElement(requireNotNull(storage.read(file))).jsonObject
        assertEquals(before - "ip/address", after - "ip/address")
        assertEquals(before.getValue("ip/address").jsonObject - "widths", after.getValue("ip/address").jsonObject - "widths")
        val reopened = TableLayouts(storage)
        backgroundScope.launch { reopened.keep() }
        delay(1)
        assertEquals(226f, reopened["ip/address"]?.widths?.get("address"))
        assertEquals(true, reopened["connect/saved"]?.tree)
    }

    @Test
    fun failedReadKeepsTheFileAndPendingChanges() = runTest {
        val disk = MemoryStorage()
        var fail = false
        val storage = object : Storage by disk {
            override suspend fun read(name: String): String? {
                if (fail) error("Read failed")
                return disk.read(name)
            }
        }
        val source = """{"ip/address":{"detail":true}}"""
        disk.write(file, source)
        val tables = TableLayouts(storage)
        backgroundScope.launch { tables.keep() }
        delay(1)
        fail = true
        tables["ip/route"] = TableLayout(detail = true)
        Snapshot.sendApplyNotifications()
        delay(600)
        assertEquals(source, disk.read(file))
        fail = false
        tables["interface"] = TableLayout(categories = true)
        Snapshot.sendApplyNotifications()
        delay(600)
        val saved = Json.parseToJsonElement(requireNotNull(disk.read(file))).jsonObject
        assertEquals(setOf("ip/address", "ip/route", "interface"), saved.keys)
    }

    @Test
    fun aTruncatedFileOrAnUnexpectedRootIsNeverReplaced() = runTest {
        for (source in listOf("""{"ip/route":""", "[]", "null")) {
            val storage = MemoryStorage()
            storage.write(file, source)
            val tables = TableLayouts(storage)
            backgroundScope.launch { tables.keep() }
            delay(1)
            assertTrue(tables.loaded)
            tables["interface"] = TableLayout(detail = true)
            Snapshot.sendApplyNotifications()
            delay(600)
            assertEquals(source, storage.read(file))
        }
    }

    @Test
    fun anEmptyFileIsWrittenAnew() = runTest {
        val storage = MemoryStorage()
        storage.write(file, "")
        val tables = TableLayouts(storage)
        backgroundScope.launch { tables.keep() }
        delay(1)
        tables["interface"] = TableLayout(detail = true)
        Snapshot.sendApplyNotifications()
        delay(600)
        assertEquals("""{"interface":{"detail":true}}""", storage.read(file))
    }

    @Test
    fun twoCopiesMergeTheirTablesAndFieldsUnderTheFileLock() = runTest {
        val lock = Mutex()
        var source = """{"ip/address":{"detail":true}}"""
        var writes = 0
        val storage = object : LockingStorage {
            override suspend fun <T> exclusive(name: String, action: suspend () -> T): T = lock.withLock {
                assertEquals(file, name)
                action()
            }

            override suspend fun read(name: String): String {
                val value = source
                delay(5)
                return value
            }

            override suspend fun write(name: String, text: String) {
                assertTrue(lock.isLocked)
                writes++
                source = text
            }
        }
        val first = TableLayouts(storage)
        val second = TableLayouts(storage)
        backgroundScope.launch { first.keep() }
        backgroundScope.launch { second.keep() }
        delay(20)
        first["ip/address"] = TableLayout()
        first["ip/route"] = TableLayout(detail = true)
        second["ip/address"] = TableLayout(detail = true, widths = mapOf("address" to 90f))
        second["interface"] = TableLayout(categories = true)
        Snapshot.sendApplyNotifications()
        delay(600)
        assertEquals(2, writes)
        val saved = Json.parseToJsonElement(source).jsonObject
        assertEquals(setOf("ip/address", "ip/route", "interface"), saved.keys)
        assertEquals(Json.parseToJsonElement("""{"widths":{"address":90.0}}"""), saved["ip/address"])
    }
}
