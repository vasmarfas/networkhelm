package com.vasmarfas.networkhelm.transport

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class RequestOutcomeUnknownException(cause: Throwable? = null) : DeviceException(
    ErrorCategory.ConnectionLost,
    MESSAGE,
    cause,
) {
    companion object {
        const val MESSAGE = "the connection was lost after sending the request; its outcome is unknown"
    }
}

// the connections to one HTTP server kept for the next request. A read takes a kept one and goes again on a new one when that one turns out closed. A
// change goes on a new one, since a kept one that proves dead would leave it unknown whether the change was made
class KeptConnections(
    private val host: String,
    private val open: suspend () -> ByteStream,
    most: Int,
    private val idle: Duration,
    private val time: TimeSource = TimeSource.Monotonic,
) {
    private val slots = Semaphore(most)
    private val lock = Mutex()
    private val kept = ArrayDeque<Pair<BufferedStream, TimeMark>>()

    suspend fun exchange(method: String, target: String, headers: Map<String, String>, body: ByteArray, reading: Boolean, wait: Duration): HttpResponse = slots.withPermit {
        if (reading) taken()?.let { connection -> answer(connection, method, target, headers, body, true, wait)?.let { return@withPermit it } }
        answer(BufferedStream(open()), method, target, headers, body, reading, wait)
            ?: throw if (reading) DeviceException(ErrorCategory.ConnectionLost, "the server closed the connection without an answer") else RequestOutcomeUnknownException()
    }

    private suspend fun taken(): BufferedStream? = lock.withLock {
        while (kept.isNotEmpty()) {
            val (connection, since) = kept.removeLast()
            if (since.elapsedNow() < idle) return@withLock connection
            connection.close()
        }
        null
    }

    private suspend fun answer(connection: BufferedStream, method: String, target: String, headers: Map<String, String>, body: ByteArray, reading: Boolean, wait: Duration): HttpResponse? {
        val answer = try {
            connection.closingUnanswered(wait) { httpExchange(connection, host, method, target, headers, body) }
        } catch (e: Throwable) {
            connection.close()
            if (!reading && e !is CancellationException && e is Exception && (e !is DeviceException || e.category == ErrorCategory.ConnectionLost)) throw RequestOutcomeUnknownException(e)
            throw e
        }
        when {
            answer == null -> connection.close()
            answer.keepsAlive() -> try {
                lock.withLock { kept.addLast(connection to time.markNow()) }
            } catch (e: CancellationException) {
                connection.close()
                throw e
            }
            else -> connection.close()
        }
        return answer
    }
}
