package com.vasmarfas.networkhelm.app

import eu.anifantakis.lib.ksafe.KSafe
import eu.anifantakis.lib.ksafe.KSafeProtectionInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// KSafe reads its file when it opens and does not see what a copy of the app started beside this one saves later, so the
// password of a router saved there would not fill in here before a restart: the store opens again when a file in its
// folder changed since this copy last read or wrote it
class FolderSecrets(private val folder: File, private val open: () -> KSafe) : Secrets {
    private val lock = Mutex()

    // opened on first use, so that KSafe with its key under DPAPI does not hold back the first window of the app
    private var store: KSafe? = null
    private var seen = emptyList<String>()

    override val protection: KSafeProtectionInfo get() = opened().protectionInfo

    override suspend fun get(key: String): String? = held { it.get<String?>(key, null) }

    override suspend fun put(key: String, value: String) = held { store ->
        store.put(key, value)
        seen = stamp()
    }

    override suspend fun delete(key: String) = held { store ->
        store.delete(key)
        seen = stamp()
    }

    private suspend fun <T> held(use: suspend (KSafe) -> T): T = lock.withLock {
        withContext(Dispatchers.IO) {
            val now = stamp()
            store?.takeIf { now != seen }?.let {
                it.close()
                store = null
            }
            use(opened())
        }
    }

    private fun opened(): KSafe = store ?: open().also {
        store = it
        seen = stamp()
    }

    private fun stamp(): List<String> = folder.walkTopDown().filter { it.isFile }.map { "${it.path} ${it.length()} ${it.lastModified()}" }.sorted().toList()
}
