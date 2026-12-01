package com.vasmarfas.networkhelm.app

import kotlin.test.Test
import kotlin.test.assertTrue

class MemoryTest {

    // a platform that keeps the tabs within a limit also tells how much the program holds
    @Test
    fun aPlatformWithALimitMeasuresTheMemoryTheProgramHolds() {
        val limit = defaultMemoryLimit ?: return
        val used = usedMemory()
        assertTrue(limit > 0, "limit $limit MB")
        assertTrue(used != null && used > 0, "used $used")
    }
}
