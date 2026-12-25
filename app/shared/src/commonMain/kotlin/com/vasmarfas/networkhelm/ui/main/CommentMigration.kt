package com.vasmarfas.networkhelm.ui.main

import com.vasmarfas.networkhelm.routeros.RouterComments
import com.vasmarfas.networkhelm.session.TextStore
import com.vasmarfas.networkhelm.session.filled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import networkhelm.app.shared.generated.resources.Res
import kotlin.time.Clock

internal class CodePages(private val data: ByteArray) {
    private fun word(at: Int) = (data[at].toInt() and 255) + ((data[at + 1].toInt() and 255) shl 8)

    private val offsets = buildMap {
        var at = 0
        while (at < data.size) {
            put(word(at), at + 4)
            at += 4 + word(at + 2) * 2
        }
        require(at == data.size)
    }

    val pages = offsets.keys.toList()

    fun decode(bytes: ByteArray, page: Int): String? {
        val offset = offsets[page] ?: return null
        var i = 0
        return buildString {
            while (i < bytes.size) {
                val lead = bytes[i++].toInt() and 255
                var code = if (lead < 128) lead else word(offset + (lead - 128) * 2)
                if (code == 0 && lead >= 128 && page < 1000 && i < bytes.size) {
                    val trail = bytes[i++].toInt() and 255
                    if (trail < 64) return null
                    code = word(offset + (128 + (lead - 128) * 192 + trail - 64) * 2)
                }
                if (code == 0 || code.toChar().isISOControl() && code.toChar() !in "\r\n\t") return null
                append(code.toChar())
            }
        }
    }
}

internal suspend fun codePages() = CodePages(Res.readBytes("files/codepages.bin"))

internal data class LegacyComment(val path: String, val id: String, val hex: String) {
    val bytes = hex.hexToByteArray()
    val key = "$path $id"

    fun legacy() = try {
        val _ = bytes.decodeToString(throwOnInvalidSequence = true)
        false
    } catch (_: CharacterCodingException) {
        true
    }
}

@Serializable
internal data class CommentEdit(val path: String, val id: String, val original: String, val page: Int, val text: String)

@Serializable
internal data class CommentBackup(val time: String, val edits: List<CommentEdit>)

internal class CommentBackupFailed : IllegalStateException()

internal class CommentMigration(private val store: TextStore, device: String) {
    private val file = "comments-$device.json"

    suspend fun backups(): List<CommentBackup> = store.filled(file)?.let { Json.decodeFromString<List<CommentBackup>>(it) }.orEmpty()

    private suspend fun save(edits: List<CommentEdit>) = writing.withLock {
        require(edits.isNotEmpty())
        val backup = CommentBackup(Clock.System.now().toString(), edits)
        val text = Json.encodeToString(listOf(backup) + backups())
        store.write(file, text)
        if (store.read(file) != text) throw CommentBackupFailed()
    }

    suspend fun apply(
        router: RouterComments,
        edits: List<CommentEdit>,
        restore: Boolean,
        pages: CodePages,
        progress: (CommentEdit, Boolean) -> Unit,
    ) {
        for (edit in edits) {
            val row = LegacyComment(edit.path, edit.id, edit.original)
            require(row.legacy() && pages.decode(row.bytes, edit.page) == edit.text)
        }
        if (!restore) save(edits)
        for (edit in edits) {
            currentCoroutineContext().ensureActive()
            val utf8 = edit.text.encodeToByteArray().toHexString()
            val before = if (restore) utf8 else edit.original
            val after = if (restore) edit.original else utf8
            progress(edit, router.replace(edit.path, edit.id, before, after))
        }
    }

    companion object {
        private val writing = Mutex()
    }
}

internal suspend fun scanComments(
    router: RouterComments,
    paths: List<String>,
    progress: (String) -> Unit,
): Pair<List<LegacyComment>, List<String>> {
    val found = mutableListOf<LegacyComment>()
    val errors = mutableListOf<String>()
    for (path in paths) {
        progress(path)
        try {
            val rows = router.read(path).map { (id, hex) -> LegacyComment(path, id, hex) }
            found += rows.filter { it.legacy() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errors += "/$path  ${e.message.orEmpty()}"
        }
    }
    return found to errors
}
