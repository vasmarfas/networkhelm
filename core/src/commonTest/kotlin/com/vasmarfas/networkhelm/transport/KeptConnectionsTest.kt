package com.vasmarfas.networkhelm.transport

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class KeptConnectionsTest {

    // answers every request on a connection and keeps it, unless lost
    private class Server(private val lost: Boolean = false) {
        var opened = 0

        fun connect(): ByteStream {
            opened++
            return object : ByteStream {
                private var pending = ByteArray(0)

                override suspend fun write(bytes: ByteArray) {
                    if (!lost) pending = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".encodeToByteArray()
                }

                override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (pending.isEmpty()) return -1
                    val count = minOf(length, pending.size)
                    pending.copyInto(buffer, offset, 0, count)
                    pending = pending.copyOfRange(count, pending.size)
                    return count
                }

                override fun close() {}
            }
        }
    }

    private suspend fun KeptConnections.get(reading: Boolean = true) = exchange("GET", "/", emptyMap(), ByteArray(0), reading, 1.minutes).body.decodeToString()

    @Test
    fun readsShareAConnectionAndAChangeGoesOnANewOne() = runTest {
        val server = Server()
        val connections = KeptConnections("router", { server.connect() }, 2, 30.seconds)
        repeat(3) { assertEquals("ok", connections.get()) }
        assertEquals(1, server.opened)
        assertEquals("ok", connections.get(reading = false))
        assertEquals(2, server.opened)
    }

    @Test
    fun aChangeWithoutAnAnswerHasAnUnknownOutcomeAndOneNeverSentDoesNot() = runTest {
        val lost = Server(lost = true)
        assertFailsWith<RequestOutcomeUnknownException> { KeptConnections("router", { lost.connect() }, 2, 30.seconds).get(reading = false) }
        val refused = KeptConnections("router", { throw DeviceException(ErrorCategory.ConnectionLost, "refused") }, 2, 30.seconds)
        val failure = assertFailsWith<DeviceException> { refused.get(reading = false) }
        assertTrue(failure !is RequestOutcomeUnknownException)
    }
}
