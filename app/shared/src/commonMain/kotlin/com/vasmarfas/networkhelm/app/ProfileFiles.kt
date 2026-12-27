package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.session.failureOf
import com.vasmarfas.networkhelm.session.keep
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun menuCache(name: String) = name.endsWith(".json") && (
    name.startsWith("ui-packs-") || name.startsWith("ui-mirrors-") || name.startsWith("ui-verdicts-") || name.startsWith("mirrors-")
)

// migrate an entry only after the file took it. Cache keys include the router build and may never be read again.
internal class ProfileFiles(
    private val files: Storage,
    private val previous: (String) -> String?,
    private val forget: (String) -> Unit,
    private val names: () -> List<String>,
) : Storage {
    private val lock = Mutex()
    private var checked = false

    override suspend fun read(name: String): String? = lock.withLock {
        if (!checked) {
            for (key in names().filter(::menuCache)) {
                if (key != name) failureOf { migrate(key) }
            }
            checked = true
        }
        migrate(name)
    }

    private suspend fun migrate(name: String): String? {
        val text = files.read(name)
        val old = previous(name) ?: return text
        if (text != null || files.keep(name, old)) forget(name)
        return text ?: old
    }

    override suspend fun write(name: String, text: String) = lock.withLock {
        files.write(name, text)
        if (previous(name) != null) forget(name)
    }
}
