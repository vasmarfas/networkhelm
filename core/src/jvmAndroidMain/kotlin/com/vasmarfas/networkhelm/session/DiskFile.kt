package com.vasmarfas.networkhelm.session

import java.io.File
import java.io.FileOutputStream

// some file systems, as XFS, keep the new name or length of a file before its text, and a power cut between the two leaves the file empty
fun File.writeToDisk(bytes: ByteArray) = FileOutputStream(this).use { stream ->
    stream.write(bytes)
    stream.fd.sync()
}
