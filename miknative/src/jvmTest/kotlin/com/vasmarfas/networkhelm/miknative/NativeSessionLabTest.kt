package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.ListEvent
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.model.NodeKind
import com.vasmarfas.networkhelm.routeros.RouterOsLogin
import com.vasmarfas.networkhelm.routeros.RouterOsProtocol
import com.vasmarfas.networkhelm.routeros.connectRouterOs
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.session.Stages
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.transport.TrustPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class NativeSessionLabTest {

    private val devices = MenuPath.parse("cmr/device")
    private val resources = MenuPath.parse("native/167/44")
    private val step = AtomicReference("login")

    private suspend fun checkController(session: DeviceSession) {
        step.set("loading windows")
        val pack = session.packs(null).first { it.menu == listOf("Controller", "Devices") }
        assertEquals(listOf("Devices", "Resources"), pack.window.tabs.map { it.title })
        val names = assertNotNull(pack.paths.getValue("cmr/device").native).fields.map { it.name }
        val pairing = "pairing-status" in names
        assertTrue((pairing || "upgrade-job" in names) && "identity" !in names, names.toString())
        step.set("get cmr/device")
        val device = assertNotNull(session.get(devices, "*1", null))
        val field = if (pairing) "pairing-status" else "controller"
        val expected = if (pairing) "paired" else "true"
        assertEquals(expected, device[field])
        assertTrue(device["identity"].orEmpty().isNotEmpty())
        step.set("describe resources")
        assertEquals(NodeKind.List, session.describe(resources).kind)
        step.set("count resources")
        assertEquals(1, session.count(resources))
        step.set("watch resources")
        val used = session.watch(resources).filterIsInstance<ListEvent.Snapshot>().first().items.single()
        assertEquals(device["identity"], used["device"])
        for (name in listOf("cpu", "memory", "hdd")) assertTrue(used[name].orEmpty().endsWith("%"), used.toString())
        step.set("wait for $field in cmr/device")
        val listed = session.watch(devices).mapNotNull { event ->
            when (event) {
                is ListEvent.Snapshot -> event.items.firstOrNull { it.id == device.id && field in it.values }
                is ListEvent.Upsert -> event.item.takeIf { it.id == device.id && field in it.values }
                is ListEvent.Removed, is ListEvent.Progress -> null
            }
        }.first()
        assertEquals(expected, listed[field])
    }

    private fun controller(open: suspend CoroutineScope.() -> DeviceSession) = runBlocking<Unit>(Stages { step.set(it.toString()) }) {
        val done = withTimeoutOrNull(240.seconds) {
            val session = open()
            try {
                checkController(session)
                step.set("close")
            } finally {
                session.close()
            }
            true
        }
        assertTrue(done == true, "Controller timed out at ${step.get()}")
    }

    @Test
    fun theDevicesHaveTheFieldsOfWinBoxAndTheResourcesATabOfTheirOwn() = controller {
        val lab = Lab.require("chr.host", "chr.user", "chr.password")
        val login = RouterOsLogin(lab.getValue("chr.host"), lab.getValue("chr.user"), lab.getValue("chr.password"), RouterOsProtocol.ApiSsl)
        connectRouterOs(login, TrustPolicy(MemoryTrustStore()) { true }, this, native = login.nativeSide(this))
    }

    @Test
    fun theSameOverPort8291() = controller {
        val lab = Lab.require("chr.host", "chr.user", "chr.password")
        connectNativeHost(lab.getValue("chr.host"), 8291, lab.getValue("chr.user"), lab.getValue("chr.password"), this)
    }
}
