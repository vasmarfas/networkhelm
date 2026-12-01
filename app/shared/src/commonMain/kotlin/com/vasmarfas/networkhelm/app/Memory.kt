package com.vasmarfas.networkhelm.app

// the memory the app holds in bytes, where the platform tells it: the Java heap on a computer and Android, the footprint of the process on iOS
internal expect fun usedMemory(): Long?

// the memory in megabytes the tabs of other routers are kept within when the settings leave the limit to the app; null where it is not measured
internal expect val defaultMemoryLimit: Int?
