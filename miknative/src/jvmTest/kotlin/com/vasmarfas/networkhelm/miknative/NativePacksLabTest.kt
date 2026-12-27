package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.packs.PackFieldsSession
import com.vasmarfas.networkhelm.packs.bundledPacks
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class NativePacksLabTest {

    @Test
    fun routerOs6UsesBundledAddressFieldsOverPort8291() = runBlocking<Unit> {
        val lab = Lab.require("chr6.host", "chr6.user", "chr6.password")
        withTimeout(120.seconds) {
            val session = connectNativeHost(lab.getValue("chr6.host"), 8291, lab.getValue("chr6.user"), lab.getValue("chr6.password"), this)
            try {
                assertFalse(session.capabilities.menuContents)
                val fields = PackFieldsSession(session, bundledPacks().values)
                val addresses = fields.describe(MenuPath.parse("ip/address"))
                assertNotNull(addresses.argument("address"))
                assertNotNull(addresses.argument("interface"))
            } finally {
                session.close()
            }
        }
    }

    @Test
    fun theWindowsOfTheRouterAreMadeFromItsDescriptionsOverPort8291() = runBlocking<Unit> {
        val lab = Lab.require("chr.host", "chr.user", "chr.password")
        withTimeout(240.seconds) {
            val session = connectNativeHost(lab.getValue("chr.host"), 8291, lab.getValue("chr.user"), lab.getValue("chr.password"), this)
            try {
                assertTrue(session.packs(null).isNotEmpty())
            } finally {
                session.close()
            }
        }
    }
}
