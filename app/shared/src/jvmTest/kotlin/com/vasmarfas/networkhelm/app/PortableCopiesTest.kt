package com.vasmarfas.networkhelm.app

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableCopiesTest {

    @Test
    fun theCopiesTheOldPortableUnpackedGoAndAFolderOfAnythingElseStays() {
        val root = Files.createTempDirectory("portable").toFile()
        val copy = File(root, "1.4.6").also { File(it, "app").mkdirs() }
        File(copy, ".unpacked").writeText("1.4.6")
        File(copy, "app/desktopApp.jar").writeText("jar")
        val other = File(root, "mine").also { it.mkdirs() }
        File(other, "notes.txt").writeText("keep")
        removeUnpackedCopies(root)
        assertFalse(copy.exists(), "the unpacked copy stayed")
        assertTrue(File(other, "notes.txt").isFile, "a folder the old EXE did not unpack went")
        File(other, "notes.txt").delete()
        other.delete()
        removeUnpackedCopies(root)
        assertFalse(root.exists(), "the empty folder of the copies stayed")
    }

    @Test
    fun aCopyThatRunsKeepsItsMarkAndGoesAtALaterStart() {
        val root = Files.createTempDirectory("portable").toFile()
        val copy = File(root, "1.4.6").also { File(it, "app").mkdirs() }
        File(copy, ".unpacked").writeText("1.4.6")
        val jar = File(copy, "app/desktopApp.jar").also { it.writeText("jar") }
        // Windows does not remove a file that is open, other systems do
        jar.inputStream().use { removeUnpackedCopies(root) }
        assertTrue(!copy.exists() || File(copy, ".unpacked").isFile, "a copy that stayed lost its mark")
        removeUnpackedCopies(root)
        assertFalse(copy.exists(), "the copy stayed after it closed")
    }
}
