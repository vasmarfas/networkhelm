package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.routeros.LoginTimeoutException
import com.vasmarfas.networkhelm.routeros.api.ApiEncoding
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SftpClient
import com.vasmarfas.networkhelm.ssh.ShellChannel
import com.vasmarfas.networkhelm.ssh.SshSession
import com.vasmarfas.networkhelm.transport.ByteStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

private val RETRANSMIT_INTERVALS_MS = longArrayOf(15, 20, 30, 50, 90, 170, 330, 660, 1000)
private const val START_RETRANSMIT_MS = 250L
private const val NATIVE_RETRANSMIT_MS = 100L
private const val NATIVE_RETRIES = 30
private const val WRITE_CHUNK = 1024
private const val NATIVE_WRITE_CHUNK = 1450
private const val NATIVE_WINDOW = 16
private const val RECEIVE_BYTES = NATIVE_WINDOW * NATIVE_WRITE_CHUNK
private const val COUNTER_MASK = 0xFFFFFFFFL
private const val NATIVE_START_MS = 4_000L
private const val KEEPALIVE_MS = 5_000L

private val clock = TimeSource.Monotonic.markNow()

private fun now() = clock.elapsedNow().inWholeMilliseconds

internal fun randomKey() = secureRandomBytes(2).let { ((it[0].toInt() and 0xFF) shl 8) or (it[1].toInt() and 0xFF) }

class MacTelnetSession internal constructor(
    private val sink: MacTelnetTransport,
    val sourceMac: MacAddress,
    val destinationMac: MacAddress,
    private val user: String,
    private val password: String,
    val sessionKey: Int = randomKey(),
    private var terminalWidth: Int = 80,
    private var terminalHeight: Int = 24,
    private val terminalType: String = "vt102",
    private val offerMtwei: Boolean = true,
    private val native: Boolean = false,
    private val destinationAddress: String = BROADCAST,
    private val keepAliveMillis: Long = KEEPALIVE_MS,
    private val scope: CoroutineScope,
    private val radius: Boolean = false,
) : ShellChannel {

    private enum class State {
        INIT,
        SESSION_START_SENT,
        AUTH_BEGIN_SENT,
        AUTH_SENT,
        AUTH_COMPLETE,
        READY,
        CLOSED,
    }

    private val writeLock = Mutex()
    private val stateLock = reentrantLock()
    private var state = State.INIT
    private var outCounter = 0L
    private var expectedInCounter = 0L
    private val ahead = HashMap<Long, ByteArray>()
    private var srpClient: EcSrp5Client? = null
    private val clientType = if (native) MAC_NATIVE_CLIENT_TYPE else MAC_TELNET_CLIENT_TYPE

    private class PendingFrame(
        val bytes: ByteArray,
        val ackTarget: Long,
        val ackDeferred: CompletableDeferred<Unit>? = null,
        var attempts: Int = 0,
    )
    private val changed = Channel<Unit>(Channel.CONFLATED)
    private val sent = ArrayDeque<PendingFrame>()

    private val incomingChunks = Channel<ByteArray>(Channel.UNLIMITED)
    private var currentChunk: ByteArray? = null
    private var currentOffset = 0
    private var ended = false
    private var failure: Throwable? = null

    @Volatile
    private var lastSent = now()

    val readyDeferred = CompletableDeferred<Unit>()
    val closedDeferred = CompletableDeferred<Unit>()

    override val connected get() = !closedDeferred.isCompleted

    private val retransmitJob = scope.launch {
        retransmissionLoop()
    }

    init {
        retransmitJob.invokeOnCompletion { close() }
    }

    private suspend fun retransmissionLoop() {
        while (true) {
            val (frame, waitMs) = stateLock.locked {
                if (state == State.CLOSED) return
                val frame = sent.firstOrNull()
                frame to when {
                    state == State.SESSION_START_SENT -> START_RETRANSMIT_MS
                    frame != null && native -> NATIVE_RETRANSMIT_MS
                    frame != null -> RETRANSMIT_INTERVALS_MS.getOrElse(frame.attempts) { 1000L }
                    state == State.READY -> (keepAliveMillis - (now() - lastSent)).coerceAtLeast(1)
                    else -> keepAliveMillis
                }
            }
            if (withTimeoutOrNull(waitMs) { changed.receive() } != null) continue
            stateLock.locked {
                if (sent.firstOrNull() !== frame || state == State.CLOSED) return@locked
                try {
                    if (frame == null) {
                        if (state == State.READY && now() - lastSent >= keepAliveMillis) acknowledge(expectedInCounter)
                    } else if (frame.attempts >= (if (native && state == State.READY) NATIVE_RETRIES else 15)) {
                        fail(DeviceException(ErrorCategory.ConnectionLost, "MAC-Telnet peer not responding"))
                    } else {
                        frame.attempts++
                        if (sent.size == 1) emit(frame.bytes) else for (part in sent.toList()) emit(part.bytes)
                    }
                } catch (e: Exception) {
                    fail(e)
                }
            }
        }
    }

    fun start() {
        stateLock.locked {
            if (state != State.INIT) return
            state = State.SESSION_START_SENT
            val frame = packet(MacTelnetPacketType.SESSION_START, outCounter)
            sent.addLast(PendingFrame(frame, ackTarget = 0))
            changed.trySend(Unit)
            emit(frame)
        }
    }

    fun handlePacket(bytes: ByteArray) {
        val header = try {
            decodeHeader(bytes, fromServer = true)
        } catch (e: DeviceException) {
            return
        }

        stateLock.locked {
            if (state == State.CLOSED) return
            if (header.version != 1 || header.sessionKey != sessionKey) return
            if (header.sourceMac != destinationMac || header.destinationMac != sourceMac) return

            when (header.type) {
                MacTelnetPacketType.ACK -> onAck(header)
                MacTelnetPacketType.DATA -> onData(header, bytes)
                MacTelnetPacketType.END -> onEnd()
                MacTelnetPacketType.PING -> onPing(header)
            }
        }
    }

    private fun onPing(header: MacTelnetHeader) {
        emit(packet(MacTelnetPacketType.PONG, header.counter))
    }

    private fun onAck(header: MacTelnetHeader) {
        val last = sent.indexOfFirst { it.ackTarget == header.counter }
        if (last < 0) return
        repeat(last + 1) { sent.removeFirst().ackDeferred?.complete(Unit) }
        changed.trySend(Unit)
        if (state != State.SESSION_START_SENT) return

        if (native) {
            state = State.READY
            readyDeferred.complete(Unit)
            return
        }
        state = State.AUTH_BEGIN_SENT
        var blocks = encodeControlBlock(MacTelnetControlType.BEGIN_AUTH)
        if (offerMtwei) {
            val client = EcSrp5Client(identityUser(), password, radius = radius)
            srpClient = client
            blocks += encodeControlBlock(MacTelnetControlType.PASSWORD_SALT, client.hello())
        }
        sendData(blocks)
    }

    private fun identityUser(): String = user.substringBefore('+')

    private fun onData(header: MacTelnetHeader, bytes: ByteArray) {
        // the native stream can have a window of packets in flight, the ack counts only contiguous bytes
        if (native) {
            val distance = (header.counter - expectedInCounter) and COUNTER_MASK
            if (distance == 0L) {
                var part = bytes.copyOfRange(MAC_TELNET_HEADER_LEN, bytes.size)
                while (part.isNotEmpty()) {
                    expectedInCounter = (expectedInCounter + part.size) and COUNTER_MASK
                    incomingChunks.trySend(part)
                    part = ahead.remove(expectedInCounter) ?: break
                }
                if (ahead.isNotEmpty()) ahead.keys.removeAll { ((it - expectedInCounter) and COUNTER_MASK) > RECEIVE_BYTES }
            } else if (distance <= RECEIVE_BYTES && ahead.size < NATIVE_WINDOW &&
                bytes.size - MAC_TELNET_HEADER_LEN in 1..NATIVE_WRITE_CHUNK && header.counter !in ahead
            ) {
                ahead[header.counter] = bytes.copyOfRange(MAC_TELNET_HEADER_LEN, bytes.size)
                return
            }
            acknowledge(expectedInCounter)
            return
        }
        if (header.counter == expectedInCounter) {
            val payload = bytes.copyOfRange(MAC_TELNET_HEADER_LEN, bytes.size)
            expectedInCounter = (expectedInCounter + payload.size) and COUNTER_MASK
            acknowledge(expectedInCounter)
            val blocks = try {
                parseControlBlocks(payload)
            } catch (e: Exception) {
                fail(e)
                return
            }
            for (block in blocks) {
                handleControlBlock(block)
            }
        } else {
            acknowledge(expectedInCounter)
        }
    }

    private fun handleControlBlock(block: ParsedControlBlock) {
        if (block.isPlainData) {
            handleTerminalData(block.value)
            return
        }
        when (block.type) {
            MacTelnetControlType.PASSWORD_SALT -> handlePasswordSalt(block.value)
            MacTelnetControlType.END_AUTH -> {
                if (state == State.AUTH_SENT) {
                    state = State.AUTH_COMPLETE
                }
            }
            MacTelnetControlType.PACKET_ERROR -> {
                val message = block.value.decodeToString()
                fail(DeviceException(ErrorCategory.General, "MAC-Telnet error from router: $message"))
            }
        }
    }

    private fun handlePasswordSalt(salt: ByteArray) {
        if (state != State.AUTH_BEGIN_SENT) return

        val passwordValue = when {
            salt.size == 16 -> macTelnetMd5(password, salt)
            // 33 bytes are a key without a salt, the answer of a router whose user is checked by RADIUS
            salt.size == 49 || salt.size == 33 -> {
                val client = srpClient ?: run {
                    fail(DeviceException(ErrorCategory.Unsupported, "router requested EC-SRP5 but MTWEI was not initialized"))
                    return
                }
                try {
                    client.confirm(salt)
                } catch (e: Exception) {
                    fail(e)
                    return
                }
            }
            else -> {
                fail(DeviceException(ErrorCategory.Unsupported, "unsupported salt size: ${salt.size} bytes"))
                return
            }
        }

        val blocks = encodeControlBlock(MacTelnetControlType.PASSWORD, passwordValue) +
            encodeControlBlock(MacTelnetControlType.USERNAME, user.encodeToByteArray()) +
            encodeControlBlock(MacTelnetControlType.TERMINAL_TYPE, terminalType.encodeToByteArray()) +
            encodeControlBlock(MacTelnetControlType.TERMINAL_WIDTH, encodeTerminalDimension(terminalWidth)) +
            encodeControlBlock(MacTelnetControlType.TERMINAL_HEIGHT, encodeTerminalDimension(terminalHeight))

        state = State.AUTH_SENT
        sendData(blocks)
    }

    private fun handleTerminalData(data: ByteArray) {
        if (state == State.AUTH_COMPLETE) {
            val text = data.decodeToString()
            if (text.contains("login failed", ignoreCase = true)) {
                fail(DeviceException(ErrorCategory.PermissionDenied, "MAC-Telnet login failed: invalid user or password"))
                return
            }
            state = State.READY
            readyDeferred.complete(Unit)
            if (data.isNotEmpty()) {
                incomingChunks.trySend(data)
            }
            return
        }
        if (state == State.READY && data.isNotEmpty()) {
            incomingChunks.trySend(data)
        }
    }

    private fun onEnd() {
        emit(packet(MacTelnetPacketType.END, 0))
        if (state == State.AUTH_COMPLETE || state == State.AUTH_SENT) {
            fail(DeviceException(ErrorCategory.PermissionDenied, "MAC-Telnet login failed: session closed by router"))
            return
        }
        if (state != State.READY) {
            fail(DeviceException(ErrorCategory.ConnectionLost, "MAC-Telnet session closed by router before ready"))
            return
        }
        close()
    }

    override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        var read = 0
        while (read < length) {
            val chunk = currentChunk
            if (chunk != null && currentOffset < chunk.size) {
                val count = minOf(length - read, chunk.size - currentOffset)
                chunk.copyInto(buffer, offset + read, currentOffset, currentOffset + count)
                currentOffset += count
                read += count
                if (!native || read == length) return read
            }
            if (ended) return -1
            val received = if (read == 0) {
                incomingChunks.receiveCatching().getOrNull()
            } else {
                incomingChunks.tryReceive().getOrNull() ?: return read
            }
            if (received == null) {
                ended = true
                failure?.let { throw it }
                return -1
            }
            currentChunk = received
            currentOffset = 0
        }
        return read
    }

    override suspend fun write(bytes: ByteArray) {
        readyDeferred.await()
        writeLock.withLock {
            if (native) {
                stateLock.locked { sent.lastOrNull()?.ackDeferred }?.await()
                enqueueNative(bytes)?.await()
            } else for (start in bytes.indices step WRITE_CHUNK) {
                sendAndAwaitAck(bytes.copyOfRange(start, minOf(start + WRITE_CHUNK, bytes.size)))
            }
        }
    }

    // the caller serializes whole writes, only the wait for the last ack can overlap another write
    internal suspend fun enqueueNative(bytes: ByteArray): Deferred<Unit>? {
        var last: Deferred<Unit>? = null
        for (start in bytes.indices step NATIVE_WRITE_CHUNK) {
            try {
                stateLock.locked { if (sent.size == NATIVE_WINDOW) sent.first().ackDeferred else null }?.await()
                val part = if (bytes.size <= NATIVE_WRITE_CHUNK) bytes else bytes.copyOfRange(start, minOf(start + NATIVE_WRITE_CHUNK, bytes.size))
                last = enqueue(part)
            } catch (e: CancellationException) {
                if (last != null) close()
                throw e
            }
        }
        return last
    }

    override fun resize(columns: Int, rows: Int) {
        terminalWidth = columns
        terminalHeight = rows
        val ready = stateLock.locked { state == State.READY }
        if (!ready) return
        val blocks = encodeControlBlock(MacTelnetControlType.TERMINAL_WIDTH, encodeTerminalDimension(columns)) +
            encodeControlBlock(MacTelnetControlType.TERMINAL_HEIGHT, encodeTerminalDimension(rows))
        scope.launch {
            try {
                writeLock.withLock { sendAndAwaitAck(blocks) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    private suspend fun sendAndAwaitAck(payload: ByteArray) {
        stateLock.locked { sent.lastOrNull()?.ackDeferred }?.await()
        enqueue(payload).await()
    }

    private fun enqueue(payload: ByteArray): Deferred<Unit> {
        val ackDeferred = CompletableDeferred<Unit>()
        stateLock.locked {
            failure?.let { throw it }
            if (state == State.CLOSED) throw DeviceException(ErrorCategory.ConnectionLost, "MAC-Telnet session is closed")
            try {
                sendData(payload, ackDeferred)
            } catch (e: Exception) {
                fail(e)
                throw e
            }
        }
        return ackDeferred
    }

    override fun close() {
        stateLock.locked {
            if (state == State.CLOSED) return
            val started = state != State.INIT
            state = State.CLOSED
            retransmitJob.cancel()
            if (!readyDeferred.isCompleted) {
                readyDeferred.completeExceptionally(DeviceException(ErrorCategory.ConnectionLost, "MAC-Telnet session closed before ready"))
            }
            failWrites(DeviceException(ErrorCategory.ConnectionLost, "MAC-Telnet session closed"))
            if (started) {
                val _ = runCatching { emit(packet(MacTelnetPacketType.END, outCounter)) }
            }
            sink.close()
            incomingChunks.close()
            closedDeferred.complete(Unit)
        }
    }

    private fun fail(error: Throwable) {
        stateLock.locked {
            if (state == State.CLOSED) return
            state = State.CLOSED
            failure = error
            retransmitJob.cancel()
            if (!readyDeferred.isCompleted) {
                readyDeferred.completeExceptionally(error)
            }
            failWrites(error)
            sink.close()
            incomingChunks.close()
            closedDeferred.complete(Unit)
        }
    }

    private fun acknowledge(counter: Long) {
        emit(packet(MacTelnetPacketType.ACK, counter))
    }

    private fun failWrites(error: Throwable) {
        while (sent.isNotEmpty()) sent.removeFirst().ackDeferred?.completeExceptionally(error)
        ahead.clear()
    }

    private fun sendData(payload: ByteArray, ack: CompletableDeferred<Unit>? = null) {
        val frame = packet(MacTelnetPacketType.DATA, outCounter) + payload
        outCounter = (outCounter + payload.size) and COUNTER_MASK
        if (!native) sent.clear()
        sent.addLast(PendingFrame(frame, ackTarget = outCounter, ackDeferred = ack))
        if (sent.size == 1) changed.trySend(Unit)
        emit(frame)
    }

    private fun packet(type: Int, counter: Long) = encodeHeader(type, sourceMac, destinationMac, sessionKey, counter, clientType = clientType)

    private fun emit(bytes: ByteArray) {
        sink.send(bytes, destinationAddress, MAC_TELNET_PORT)
        lastSent = now()
    }
}

// a terminal is a login of its own: the first shell takes the session that opened the connection,
// the others log in again with a key and a socket of their own
class MacTelnetSsh internal constructor(
    first: MacTelnetSession,
    private val open: suspend (
        term: String,
        columns: Int,
        rows: Int,
        key: Int,
        register: (MacTelnetSession) -> Unit,
    ) -> MacTelnetSession,
) : SshSession {
    override val macTransport get() = true

    override val supportsWritePlan get() = false

    private class Login(val key: Int, var session: MacTelnetSession? = null)

    private val lock = reentrantLock()
    private val sessions = mutableListOf(Login(first.sessionKey, first))
    private var spare: MacTelnetSession? = first
    private var closed = false

    override suspend fun exec(command: String): ExecResult = throw unsupported("exec")

    override suspend fun process(command: String): ByteStream = throw unsupported("process")

    private fun checkOpen() {
        if (closed) throw DeviceException(ErrorCategory.ConnectionLost, "the MAC-Telnet connection is closed")
    }

    override suspend fun shell(term: String, columns: Int, rows: Int): ShellChannel {
        val reused = lock.locked {
            checkOpen()
            spare.also { spare = null }
        }
        if (reused != null) {
            reused.resize(columns, rows)
            return reused
        }
        val login = lock.locked {
            checkOpen()
            sessions.removeAll { it.session?.closedDeferred?.isCompleted == true }
            var candidate: Int
            do {
                candidate = randomKey()
            } while (sessions.any { it.key == candidate })
            Login(candidate).also { sessions += it }
        }
        val session = try {
            open(term, columns, rows, login.key) { pending ->
                lock.locked {
                    checkOpen()
                    login.session = pending
                }
            }
        } catch (e: Throwable) {
            lock.locked { sessions.remove(login) }
            throw e
        }
        lock.locked { checkOpen() }
        return session
    }

    override suspend fun sftp(): SftpClient = throw unsupported("sftp")

    override suspend fun forward(host: String, port: Int): ByteStream = throw unsupported("port forwarding")

    override val canForward = false

    override fun close() {
        val current = lock.locked {
            if (closed) return
            closed = true
            spare = null
            sessions.mapNotNull { it.session }.also { sessions.clear() }
        }
        current.forEach { it.close() }
    }

    private fun unsupported(what: String) =
        DeviceException(ErrorCategory.Unsupported, "MAC-Telnet does not support $what (terminal console only)")
}

suspend fun connectMacTelnet(
    destinationMac: MacAddress,
    user: String,
    password: String,
    scope: CoroutineScope,
    sourceMac: MacAddress,
    transport: MacTelnetTransport = macTelnetTransport(),
    destinationAddress: String = BROADCAST,
    terminalWidth: Int = 80,
    terminalHeight: Int = 24,
    timeoutMillis: Long = 10_000L,
    transports: () -> MacTelnetTransport = ::macTelnetTransport,
    terminalType: String = "vt102",
    keepAliveMillis: Long = KEEPALIVE_MS,
    radius: Boolean = false,
): MacTelnetSsh {
    suspend fun login(
        sink: MacTelnetTransport,
        term: String,
        columns: Int,
        rows: Int,
        key: Int,
        register: (MacTelnetSession) -> Unit = {},
    ): MacTelnetSession {
        val session = MacTelnetSession(
            sink = sink,
            sourceMac = sourceMac,
            destinationMac = destinationMac,
            user = user,
            password = password,
            sessionKey = key,
            terminalWidth = columns,
            terminalHeight = rows,
            terminalType = term,
            destinationAddress = destinationAddress,
            keepAliveMillis = keepAliveMillis,
            scope = scope,
            radius = radius,
        )
        try {
            sink.onMessage { bytes, _, _ -> session.handlePacket(bytes) }
            register(session)
            session.start()
            withTimeoutOrNull(timeoutMillis) { session.readyDeferred.await() } ?: throw LoginTimeoutException()
            return session
        } catch (t: Throwable) {
            session.close()
            throw t
        }
    }
    val first = login(transport, terminalType, terminalWidth, terminalHeight, randomKey())
    return MacTelnetSsh(first) { term, columns, rows, key, register -> login(transports(), term, columns, rows, key, register) }
}

// the stream of port 8291 carried by the packets of MAC-Telnet: the router takes an empty start of the other client type
// and then answers the frames of the login as it does on TCP
suspend fun connectMacNative(
    destinationMac: MacAddress,
    user: String,
    password: String,
    scope: CoroutineScope,
    sourceMac: MacAddress,
    transport: MacTelnetTransport = macTelnetTransport(),
    destinationAddress: String = BROADCAST,
    timeoutMillis: Long = NATIVE_START_MS,
    radius: Boolean = false,
    encoding: ApiEncoding = ApiEncoding.Utf8,
): NativeConnection {
    val session = MacTelnetSession(
        sink = transport,
        sourceMac = sourceMac,
        destinationMac = destinationMac,
        user = user,
        password = password,
        native = true,
        destinationAddress = destinationAddress,
        scope = scope,
    )
    try {
        transport.onMessage { bytes, _, _ -> session.handlePacket(bytes) }
        session.start()
        withTimeoutOrNull(timeoutMillis) { session.readyDeferred.await() }
            ?: throw DeviceException(ErrorCategory.ConnectionLost, "MAC-Telnet connection to $destinationMac timed out")
        return NativeConnection.open(session, user, password, scope, radius = radius, encoding = encoding)
    } catch (t: Throwable) {
        session.close()
        throw t
    }
}
