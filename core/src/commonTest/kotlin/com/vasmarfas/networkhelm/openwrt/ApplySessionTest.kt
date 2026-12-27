package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.transport.HttpResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration

class ApplySessionTest {
    private class Server(key: String, val apply: suspend () -> Int = { 0 }) : UbusWeb {
        private val sid = key.encodeToByteArray().toHexString().padStart(32, '0')
        val calls = mutableListOf<String>()

        override suspend fun post(json: String): HttpResponse {
            val params = Json.parseToJsonElement(json).jsonObject.getValue("params").jsonArray
            val method = params[2].jsonPrimitive.content
            calls += method
            val answer = if (method == "login") {
                """[0,{"ubus_rpc_session":"$sid"}]"""
            } else {
                assertEquals(sid, params[0].jsonPrimitive.content)
                if (method == "apply") {
                    val args = params[3].jsonObject
                    assertEquals("true", args["rollback"]?.jsonPrimitive?.content)
                    "[${this.apply()}]"
                } else "[0]"
            }
            return HttpResponse(200, """{"result":$answer}""".encodeToByteArray())
        }

        override fun lines(target: String, headers: Map<String, String>) = emptyFlow<String>()
    }

    private suspend fun connect(server: Server, user: String = "root"): OpenWrtSession {
        val ubus = HttpUbus(user, "", server)
        ubus.call("system", "board")
        val empty = JsonObject(emptyMap())
        val facts = OpenWrtFacts(empty, empty, empty, setOf("uci"), emptySet(), emptySet(), true)
        return OpenWrtSession(ubus, RpcdUci(ubus), facts, null, encrypted = true)
    }

    @Test
    fun reclaimingTheApplySessionAfterDhcpOffersKeepWithoutApplyingAgain() = runTest {
        val original = connect(Server("pending"))
        assertTrue(original.safeMode.enter())
        original.close()
        val next = Server("pending")
        val mode = connect(next).safeMode
        assertTrue(mode.active.first())
        assertEquals(listOf("login", "board"), next.calls)
        mode.commit()
        assertEquals(listOf("login", "board", "confirm"), next.calls)
        assertFalse(original.safeMode.active.first())
        assertFalse(connect(Server("pending")).safeMode.active.first())
    }

    @Test
    fun anOpenTabSeesEachApplyForItsSession() = runTest {
        val first = connect(Server("tabs")).safeMode
        val next = Server("tabs")
        val second = connect(next).safeMode
        assertFalse(second.active.first())
        assertTrue(first.enter())
        assertTrue(second.active.first())
        second.commit()
        assertFalse(first.active.first())
        assertTrue(first.enter())
        assertTrue(second.active.first())
        second.rollback()
        assertFalse(first.active.first())
        assertEquals(listOf("login", "board", "confirm", "rollback"), next.calls)
    }

    @Test
    fun aDifferentSessionOrLoginCannotConfirmAndNoChangeIsRetried() = runTest {
        val original = connect(Server("owned")).safeMode
        assertTrue(original.enter())
        val other = Server("other") { UbusStatus.PERMISSION_DENIED }
        val mode = connect(other).safeMode
        assertFalse(mode.active.first())
        assertFalse(mode.enter())
        assertFailsWith<DeviceException> { mode.commit() }
        assertEquals(listOf("login", "board", "apply"), other.calls)
        assertFalse(connect(Server("owned"), "guest").safeMode.active.first())
        original.rollback()
    }

    @Test
    fun aLostReplyDoesNotPreventExplicitRollbackAtTheNewAddress() = runTest {
        val old = Server("moved") { throw DeviceException(ErrorCategory.ConnectionLost, "gone") }
        assertFailsWith<DeviceException> { connect(old).safeMode.enter() }
        val next = Server("moved")
        val mode = connect(next).safeMode
        assertTrue(mode.active.first())
        mode.rollback()
        assertEquals(listOf("login", "board", "rollback"), next.calls)
        assertFalse(mode.active.first())
    }

    @Test
    fun theOldRequestMayStillBeWaitingWhenTheConnectionMoves() = runTest {
        val arrived = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val server = Server("changing") {
            arrived.complete(Unit)
            release.await()
            0
        }
        val old = connect(server).safeMode
        val call = launch { old.enter() }
        arrived.await()
        val mode = connect(Server("changing")).safeMode
        assertTrue(mode.active.first())
        mode.commit()
        release.complete(Unit)
        call.join()
        assertFalse(old.active.first())
    }

    @Test
    fun reconnectDoesNotRestartTheRollbackTimer() = runTest {
        val ubus = HttpUbus("root", "", Server("expired"))
        val mode = ApplySession(ubus, RpcdUci(ubus), Duration.ZERO)
        mode.enter()
        assertFalse(mode.active())
        assertFalse(connect(Server("expired")).safeMode.active.first())
    }
}
