package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Duration
import kotlin.time.TimeSource

internal class ApplySession(private val ubus: Ubus, private val uci: Uci, private val timeout: Duration) {
    private val lock = Mutex()
    private var applied: Pending? = null
    private var sshKey: String? = null

    // a new SSH connection gets a separate UCI session, so match the login and kernel boot
    private suspend fun owner(): String? = when {
        uci !is RpcdUci -> null
        ubus is HttpUbus -> ubus.applyOwner()
        ubus is SshUbus -> sshKey ?: ubus.sh("id -un && cat /proc/sys/kernel/random/boot_id").takeIf { it.exitStatus == 0 }
            ?.output?.trim()?.takeIf { it.matches(sshOwner) }?.also { sshKey = it }
        else -> null
    }

    private suspend fun pending(): Pending? {
        applied?.let { ticket ->
            if (ticket.alive && (ticket.owner == null || waiting.value[ticket.owner] === ticket)) return ticket
            forget(ticket)
        }
        if (waiting.value.values.any { !it.alive }) waiting.update { entries -> entries.filterValues { it.alive } }
        if (waiting.value.isEmpty()) return null
        val key = owner() ?: return null
        return waiting.value[key]?.takeIf { it.alive }?.also { applied = it }
    }

    suspend fun active(): Boolean = lock.withLock { pending() != null }

    suspend fun enter() = lock.withLock {
        if (pending() != null) throw UbusException(UbusStatus.PERMISSION_DENIED)
        val ticket = Pending(owner(), (uci as? RpcdUci)?.sshSession(), timeout)
        // the connection to the old address may still be waiting for its reply after a new login
        ticket.owner?.let { key ->
            val entries = waiting.updateAndGet { entries ->
                if (entries[key]?.alive == true) entries else entries.filterValues { it.alive } + (key to ticket)
            }
            if (entries[key] !== ticket) throw UbusException(UbusStatus.PERMISSION_DENIED)
        }
        applied = ticket
        try {
            send(ticket, "apply")
        } catch (e: Exception) {
            val lost = e is CancellationException || e is DeviceException && e.category == ErrorCategory.ConnectionLost ||
                e is UbusException && e.status in listOf(UbusStatus.CONNECTION_FAILED, UbusStatus.TIMEOUT)
            if (!lost) forget(ticket)
            throw e
        }
    }

    suspend fun finish(keep: Boolean) = lock.withLock {
        val ticket = pending() ?: throw UbusException(UbusStatus.NO_DATA)
        try {
            send(ticket, if (keep) "confirm" else "rollback")
        } catch (e: UbusException) {
            if (e.status != UbusStatus.NO_DATA) throw e
            forget(ticket)
            throw e
        }
        forget(ticket)
    }

    private fun forget(ticket: Pending) {
        applied = null
        ticket.owner?.let { key -> waiting.update { if (it[key] === ticket) it - key else it } }
    }

    private suspend fun send(ticket: Pending, method: String) {
        val seconds = timeout.inWholeSeconds.toInt()
        val args = if (method == "apply") mapOf("rollback" to JsonPrimitive(true), "timeout" to JsonPrimitive(seconds)) else emptyMap()
        when {
            ubus is HttpUbus && ticket.owner != null -> ubus.applyCall(ticket.owner, method, JsonObject(args))
            ticket.sid != null -> ubus.call("uci", method, JsonObject(args + ("ubus_rpc_session" to JsonPrimitive(ticket.sid))))
            method == "apply" -> uci.apply(seconds)
            method == "confirm" -> uci.confirm()
            else -> uci.rollback()
        }
    }

    private class Pending(val owner: String?, val sid: String?, val timeout: Duration) {
        private val started = TimeSource.Monotonic.markNow()
        val alive get() = started.elapsedNow() < timeout
    }

    private companion object {
        val sshOwner = Regex("""[^\s]+\n[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}""")
        val waiting = MutableStateFlow<Map<String, Pending>>(emptyMap())
    }
}
