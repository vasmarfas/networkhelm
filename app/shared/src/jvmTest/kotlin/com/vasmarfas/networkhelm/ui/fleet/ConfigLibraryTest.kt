package com.vasmarfas.networkhelm.ui.fleet

import com.vasmarfas.networkhelm.FakeRouter
import com.vasmarfas.networkhelm.app.FileStorage
import com.vasmarfas.networkhelm.app.MemorySecrets
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.RefusingStorage
import com.vasmarfas.networkhelm.app.Secrets
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.Storage
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.main.RouterTab
import com.vasmarfas.networkhelm.ui.table.TableLayouts
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigLibraryTest {
    private val index = "config-copies-v1.json"
    private val text = "/system identity\nset name=lab\n"
    private val secrets = MemorySecrets()
    private val storage = MemoryStorage()
    private val router = object : DeviceSession by FakeRouter() {
        override suspend fun export(path: MenuPath) = text
    }
    private val tab = RouterTab(router, "demo", emptyList(), storage, TableLayouts(storage))

    private fun library(store: Storage, vault: Secrets = secrets) = ConfigLibrary(Services(store, MemoryTrustStore(), neighbors = null, secrets = vault))

    @Test
    fun aPartialExportDoesNotReplaceAGoodCopy() = runTest {
        val copies = library(storage)
        assertEquals(Result.Saved, copies.save(tab))
        val first = copies.entries.single()
        val partial = object : DeviceSession by router {
            override suspend fun export(path: MenuPath) = text + "#error exporting /ip firewall filter"
        }
        assertEquals(Result.Incomplete, copies.save("demo", partial) { true })
        assertEquals(listOf(first), copies.entries)
        assertEquals(text, copies.read(first))
    }

    @Test
    fun twoOpenLibrariesSeeNewEntriesAndDoNotRestoreRemovedOnes() = runTest {
        val folder = createTempDirectory("networkhelm-copies").toFile()
        val left = library(FileStorage(folder))
        val right = library(FileStorage(folder))
        left.load()
        right.load()
        assertEquals(Result.Saved, left.save(tab))
        val first = left.entries.single()
        assertEquals(Result.Saved, right.save(tab))
        val second = right.entries.first()
        assertEquals(listOf(second, first), right.entries)
        left.remove(first)
        assertEquals(listOf(second), left.entries)
        right.remove(first)
        assertEquals(listOf(second), right.entries)
        assertNull(right.read(first))
        assertEquals(text, left.read(second))
        val contents = File(folder, index).readText()
        assertFalse(contents.contains(text))
        assertFalse(contents.contains("set name=lab"))
        assertTrue(File(folder, "$index.lock").isFile)
    }

    @Test
    fun theLockCoversReadingTheIndexAndWritingTheSecret() = runTest {
        val folder = createTempDirectory("networkhelm-copies").toFile()
        val vault = object : Secrets by secrets {
            override suspend fun put(key: String, value: String) {
                RandomAccessFile(File(folder, "$index.lock"), "rw").use { other ->
                    assertFailsWith<OverlappingFileLockException> { other.channel.tryLock()?.release() }
                }
                secrets.put(key, value)
            }
        }
        val lib = library(FileStorage(folder), vault)
        assertEquals(Result.Saved, lib.save(tab))
        RandomAccessFile(File(folder, "$index.lock"), "rw").use { other -> other.channel.lock().release() }
    }

    @Test
    fun concurrentInMemoryWritersShareTheSameLock() = runTest {
        val shared = object : Storage by storage {
            override suspend fun read(name: String): String? = storage.read(name).also { yield() }
        }
        val libraries = List(8) { library(shared) }
        libraries.map { async { it.save(tab) } }.awaitAll()
        val reader = libraries.first()
        reader.load()
        assertEquals(libraries.size, reader.entries.map { it.key }.distinct().size)
        for (entry in reader.entries) assertEquals(text, reader.read(entry))
    }

    @Test
    fun failedSecretRemovalRestoresTheCurrentIndexVerbatim() = runTest {
        val vault = object : Secrets by secrets {
            override suspend fun delete(key: String) = throw IOException("locked")
        }
        val left = library(storage, vault)
        val right = library(storage)
        left.save(tab)
        val first = left.entries.single()
        right.save(tab)
        val source = storage.read(index).orEmpty().replaceFirst("{", "{\"extra\":1,")
        storage.write(index, source)
        assertFailsWith<IOException> { left.remove(first) }
        assertEquals(source, storage.read(index))
        assertEquals(right.entries, left.entries)
        assertEquals(text, left.read(first))
    }

    @Test
    fun anErrorAfterWritingTheIndexRestoresItsPriorContents() = runTest {
        val lib = library(storage)
        lib.save(tab)
        val first = lib.entries.single()
        val previous = storage.read(index)
        val failing = object : Storage by storage {
            var fail = true

            override suspend fun write(name: String, text: String) {
                storage.write(name, text)
                if (fail) {
                    fail = false
                    throw IOException("write failed")
                }
            }
        }
        val other = library(failing)
        assertFailsWith<IOException> { other.remove(first) }
        assertEquals(previous, storage.read(index))
        assertEquals(text, other.read(first))
    }

    @Test
    fun failedIndexWriteDropsOnlyTheNewSecret() = runTest {
        var written = ""
        val vault = object : Secrets by secrets {
            override suspend fun put(key: String, value: String) {
                written = key
                secrets.put(key, value)
            }
        }
        val store = RefusingStorage(null)
        val lib = library(store, vault)
        lib.save(tab)
        val first = lib.entries.single()
        store.refused = index
        assertFailsWith<IOException> { lib.save(tab) }
        assertNull(secrets.get(written))
        assertEquals(listOf(first), lib.entries)
        assertEquals(text, lib.read(first))
    }
}
