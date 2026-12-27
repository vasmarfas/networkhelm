package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.ssh.RemoteFile
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.SshSession

internal class HostFiles(private val ssh: SshSession) {
    private var places: Places? = null

    private class Places(val home: String?, val offset: String)

    // the root of the host, whose folders the window lists as they open. The home folder comes first with place=home for the button that leads to it
    suspend fun read(): List<Item> {
        val places = places()
        val home = places.home?.let { Item(it, mapOf("name" to it, "type" to "directory", "place" to "home")) }
        val root = sftp { client ->
            try {
                client.list("/").map { item(it.name, it, places.offset) }
            } catch (e: DeviceException) {
                if (home == null || e.category != ErrorCategory.PermissionDenied) throw e
                emptyList()
            }
        }
        return listOfNotNull(home) + root
    }

    suspend fun remove(names: List<String>) = sftp { client -> names.forEach { client.remove("/$it") } }

    private fun item(path: String, file: RemoteFile, offset: String) = Item(path, mapOf(
        "name" to path,
        "type" to if (file.directory) "directory" else "file",
        "size" to "${file.size}",
        "last-modified" to local(file.modifiedEpochSeconds, offset),
    ))

    private suspend fun places(): Places {
        places?.let { return it }
        val found = try {
            val lines = ssh.exec("pwd; date +%z").output.lines().map(String::trim)
            Places(lines.getOrNull(0)?.takeIf { it.startsWith("/") && it.length > 1 }?.drop(1), lines.getOrNull(1).orEmpty())
        } catch (e: DeviceException) {
            if (e.category != ErrorCategory.Unsupported) throw e
            Places(null, "")
        }
        return found.also { places = it }
    }

    private suspend fun <T> sftp(block: suspend (SftpClient) -> T): T {
        val client = ssh.sftp()
        return try {
            block(client)
        } finally {
            client.close()
        }
    }
}
