package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.session.writeToDisk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.util.concurrent.ConcurrentHashMap

class FileStorage(private val directory: File, private val replace: (File, File) -> Unit = ::replaceFile) : LockingStorage {
    private val writing = ConcurrentHashMap<String, Mutex>()

    // a replacement changes the file itself, so the lock stays on a separate file
    override suspend fun <T> exclusive(name: String, action: suspend () -> T): T = withContext(Dispatchers.IO) {
        directory.mkdirs()
        RandomAccessFile(File(directory, "$name.lock"), "rw").use { file ->
            var held: FileLock? = null
            while (held == null) {
                held = try {
                    file.channel.tryLock()
                } catch (e: OverlappingFileLockException) {
                    null
                }
                if (held == null) delay(50)
            }
            held.use { action() }
        }
    }

    override suspend fun read(name: String): String? = withContext(Dispatchers.IO) {
        File(directory, name).takeIf { it.isFile }?.readText()
    }

    // one writer at a time for a name: two of them share the temporary file, and Windows refuses a replacement of a file that another one is replacing
    override suspend fun write(name: String, text: String) = writing.getOrPut(name) { Mutex() }.withLock {
        withContext(Dispatchers.IO) {
            directory.mkdirs()
            val file = File(directory, name)
            val temporary = File(directory, "$name.tmp")
            try {
                temporary.writeToDisk(text.encodeToByteArray())
                // an antivirus or the indexer of Windows holds a file it reads for a fraction of a second, and the replacement is refused for that time
                var refused = 0
                while (true) {
                    try {
                        replace(temporary, file)
                        break
                    } catch (e: IOException) {
                        if (++refused == REPLACE_ATTEMPTS) throw e
                        delay(REPLACE_PAUSE_MILLIS)
                    }
                }
            } finally {
                if (temporary.exists() && !temporary.delete()) throw IOException("could not remove the temporary file")
            }
        }
    }
}

private const val REPLACE_ATTEMPTS = 5
private const val REPLACE_PAUSE_MILLIS = 100L

internal expect fun replaceFile(temporary: File, target: File)
