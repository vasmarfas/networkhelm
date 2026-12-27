package com.vasmarfas.networkhelm.update

import com.vasmarfas.networkhelm.sync.Pinning
import com.vasmarfas.networkhelm.sync.httpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray

const val RELEASES_URL = "https://api.github.com/repos/vasmarfas/networkhelm/releases?per_page=20"
const val RELEASES_LIMIT = 4 * 1024 * 1024

suspend fun fetchReleaseList(): String? {
    val client = httpClient(Pinning(null))
    try {
        return client.prepareGet(RELEASES_URL) {
            timeout { requestTimeoutMillis = 10_000 }
        }.execute { response ->
            if (response.status.value != 200) return@execute null
            val channel = response.bodyAsChannel()
            val bytes = channel.readBuffer(RELEASES_LIMIT + 1L).readByteArray()
            if (channel.closedCause == null && bytes.size <= RELEASES_LIMIT) bytes.decodeToString() else null
        }
    } finally {
        client.close()
    }
}
