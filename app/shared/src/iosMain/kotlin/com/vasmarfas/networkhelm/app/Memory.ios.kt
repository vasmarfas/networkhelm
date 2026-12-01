package com.vasmarfas.networkhelm.app

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.Foundation.NSProcessInfo
import platform.darwin.KERN_SUCCESS
import platform.darwin.TASK_VM_INFO
import platform.darwin.integer_tVar
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.task_info
import platform.darwin.task_vm_info_data_t

// the footprint iOS counts against the app, the number it ends an app for
@OptIn(ExperimentalForeignApi::class)
internal actual fun usedMemory(): Long? = memScoped {
    val info = alloc<task_vm_info_data_t>()
    val count = alloc<mach_msg_type_number_tVar>().apply { value = (sizeOf<task_vm_info_data_t>() / sizeOf<integer_tVar>()).toUInt() }
    if (task_info(mach_task_self_, TASK_VM_INFO.toUInt(), info.ptr.reinterpret(), count.ptr) == KERN_SUCCESS) info.phys_footprint.toLong() else null
}

internal actual val defaultMemoryLimit: Int? = (NSProcessInfo.processInfo.physicalMemory / 4u / (1024u * 1024u)).toInt()
