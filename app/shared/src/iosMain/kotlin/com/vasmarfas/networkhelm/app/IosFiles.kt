@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.vasmarfas.networkhelm.app

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSCocoaErrorDomain
import platform.Foundation.NSData
import platform.Foundation.NSDataWritingAtomic
import platform.Foundation.NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileNoSuchFileError
import platform.Foundation.NSFileReadNoSuchFileError
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToURL
import platform.posix.memcpy

internal class IosFiles : Storage {
    private val manager = NSFileManager.defaultManager

    private fun directory(name: String): NSURL {
        require(name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\u0000' !in name)
        val domain = if (menuCache(name)) NSCachesDirectory else NSApplicationSupportDirectory
        val root = manager.URLsForDirectory(domain, NSUserDomainMask).first() as NSURL
        return checkNotNull(root.URLByAppendingPathComponent("NetworkHelm"))
    }

    override suspend fun read(name: String): String? = withContext(Dispatchers.IO) {
        val file = checkNotNull(directory(name).URLByAppendingPathComponent(name))
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            val data = NSData.dataWithContentsOfURL(file, 0u, error.ptr)
            if (data == null) {
                val issue = error.value
                if (issue != null && issue.domain == NSCocoaErrorDomain &&
                    (issue.code == NSFileNoSuchFileError || issue.code == NSFileReadNoSuchFileError)
                ) return@memScoped null
                throw IllegalStateException(issue?.localizedDescription ?: "$name was not read")
            }
            val bytes = ByteArray(data.length.toInt())
            if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
            bytes.decodeToString(throwOnInvalidSequence = true)
        }
    }

    override suspend fun write(name: String, text: String) = withContext(Dispatchers.IO) {
        val parent = directory(name)
        val file = checkNotNull(parent.URLByAppendingPathComponent(name))
        val bytes = text.encodeToByteArray()
        val data = bytes.usePinned { NSData.create(bytes = if (bytes.isEmpty()) null else it.addressOf(0), length = bytes.size.convert()) }
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            val options = NSDataWritingAtomic or NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication
            if (!manager.createDirectoryAtURL(parent, true, null, error.ptr) || !data.writeToURL(file, options, error.ptr)) {
                throw IllegalStateException(error.value?.localizedDescription ?: "$name was not written")
            }
        }
    }
}
