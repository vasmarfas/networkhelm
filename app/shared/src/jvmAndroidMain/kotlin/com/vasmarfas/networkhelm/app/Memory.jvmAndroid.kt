package com.vasmarfas.networkhelm.app

internal actual fun usedMemory(): Long? = Runtime.getRuntime().run { totalMemory() - freeMemory() }

internal actual val defaultMemoryLimit: Int? = (Runtime.getRuntime().maxMemory() * 6 / 10 / (1024 * 1024)).toInt()
