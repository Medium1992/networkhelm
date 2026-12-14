package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.appVersion
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableCopiesTest {

    private fun unpack(root: File, name: String): File {
        val copy = File(root, name)
        File(copy, "app").mkdirs()
        File(copy, "NetworkHelm.exe").writeText("launcher")
        File(copy, "app/desktopApp.jar").writeText("jar")
        File(copy, ".unpacked").writeText(name.removeSuffix("-legacy").removeSuffix("-arm64"))
        File(copy, ".image-files").writeText("NetworkHelm.exe\napp\napp/desktopApp.jar\n")
        return copy
    }

    @Test
    fun theRunningVersionLaterVersionsOtherFoldersAndPortableProfilesStay() {
        val root = Files.createTempDirectory("portable").toFile()
        val keep = listOf(appVersion, "$appVersion-legacy", "$appVersion-arm64", "999.0.0-rc2", "1.5.0", "1.6.0", "notes")
        for (name in keep) unpack(root, name)
        File(root, "1.5.0/.unpacked").writeText("1.4.0")
        File(root, "1.6.0/NetworkHelm data").mkdirs()
        File(root, "1.6.0/.image-files").appendText("NetworkHelm data\n")
        val old = unpack(root, "1.4.8-legacy")
        removeUnpackedCopies(root, File(root, "profile"))
        assertFalse(old.exists())
        for (name in keep) assertEquals("launcher", File(root, "$name/NetworkHelm.exe").readText())
    }

    @Test
    fun theActualProfileProtectsItsCopyEvenBeforeTheDirectoryExists() {
        val root = Files.createTempDirectory("portable").toFile()
        val copy = unpack(root, "1.5.1-arm64")
        val profile = File(copy, "app/custom")
        removeUnpackedCopies(root, profile)
        assertTrue(File(copy, "NetworkHelm.exe").isFile)
        profile.mkdirs()
        File(copy, ".image-files").appendText("app/custom\n")
        removeUnpackedCopies(root, profile)
        assertTrue(File(copy, "NetworkHelm.exe").isFile)
    }

    @Test
    fun extraFilesAtAnyDepthAndMissingOrInvalidListsKeepTheWholeCopy() {
        val root = Files.createTempDirectory("portable").toFile()
        val nested = unpack(root, "1.5.1")
        File(nested, "app/backup.rsc").writeText("keep")
        val top = unpack(root, "1.5.2")
        File(top, "notes.txt").writeText("keep")
        val missing = unpack(root, "1.5.3")
        File(missing, ".image-files").delete()
        val invalid = unpack(root, "1.5.4")
        File(invalid, ".image-files").appendText("../other.txt\n")
        File(root, "other.txt").writeText("keep")
        removeUnpackedCopies(root, File(root, "profile"))
        for (copy in listOf(nested, top, missing, invalid)) {
            assertTrue(File(copy, "NetworkHelm.exe").isFile)
            assertTrue(File(copy, "app/desktopApp.jar").isFile)
        }
        assertEquals("keep", File(nested, "app/backup.rsc").readText())
        assertEquals("keep", File(top, "notes.txt").readText())
        assertEquals("keep", File(root, "other.txt").readText())
    }

    @Test
    fun linksInTheListProtectTheCopyAndTheTarget() {
        val root = Files.createTempDirectory("portable").toFile()
        val copy = unpack(root, "1.5.1")
        val target = File(root, "target").also { it.mkdirs() }
        File(target, "other.txt").writeText("keep")
        val link = File(copy, "app/link").toPath()
        assumeTrue("links cannot be made here", runCatching { Files.createSymbolicLink(link, target.toPath()) }.isSuccess)
        File(copy, ".image-files").appendText("app/link\napp/link/other.txt\n")
        removeUnpackedCopies(root, File(root, "profile"))
        assertTrue(File(copy, "NetworkHelm.exe").isFile)
        assertTrue(Files.isSymbolicLink(link))
        assertEquals("keep", File(target, "other.txt").readText())
    }

    @Test
    fun aBrokenTimestampDoesNotStopTheNextJarOrChangeFilesOutsideTheApp() {
        val root = Files.createTempDirectory("portable").toFile()
        val app = File(root, "app").also { it.mkdirs() }
        val other = File(root, "other.jar").also { it.writeText("other") }
        val old = other.lastModified()
        val jar = File(app, "file-1.0.jar").also { it.writeText("jar") }
        val time = "2024-01-02T03:04:06Z"
        File(app, "jar-times.txt").writeText("broken.jar\t202x\nempty.jar\nmissing.jar\t$time\n../other.jar\t$time\n..\\other.jar\t$time\nfile-1.0.jar\t$time\n")
        restoreJarTimes(app)
        assertEquals(old, other.lastModified())
        assertEquals(Instant.parse(time).toEpochMilli(), jar.lastModified())
    }

    @Test
    fun aLinkedJarDoesNotChangeTheTargetTimestamp() {
        val root = Files.createTempDirectory("portable").toFile()
        val app = File(root, "app").also { it.mkdirs() }
        val target = File(root, "other.jar").also { it.writeText("original") }
        val before = target.lastModified()
        assumeTrue("links cannot be made here", runCatching { Files.createSymbolicLink(File(app, "link.jar").toPath(), target.toPath()) }.isSuccess)
        File(app, "jar-times.txt").writeText("link.jar\t2024-01-02T03:04:06Z\n")
        restoreJarTimes(app)
        assertEquals(before, target.lastModified())
    }

    @Test
    fun anOldImageGoesAndAnUnrelatedFolderStays() {
        val root = Files.createTempDirectory("portable").toFile()
        val copy = unpack(root, "1.4.6")
        val other = File(root, "mine").also { it.mkdirs() }
        File(other, "notes.txt").writeText("keep")
        removeUnpackedCopies(root, File(root, "profile"))
        assertFalse(copy.exists(), "the unpacked copy stayed")
        assertTrue(File(other, "notes.txt").isFile, "a folder the old EXE did not unpack went")
        File(other, "notes.txt").delete()
        other.delete()
        removeUnpackedCopies(root, File(root, "profile"))
        assertFalse(root.exists(), "the empty folder of the copies stayed")
    }

    @Test
    fun aCopyThatRunsKeepsItsMarkAndGoesAtALaterStart() {
        val root = Files.createTempDirectory("portable").toFile()
        val copy = unpack(root, "1.4.6")
        val jar = File(copy, "app/desktopApp.jar")
        jar.inputStream().use { removeUnpackedCopies(root, File(root, "profile")) }
        assertTrue(!copy.exists() || File(copy, ".unpacked").isFile, "a copy that stayed lost its mark")
        removeUnpackedCopies(root, File(root, "profile"))
        assertFalse(copy.exists(), "the copy stayed after it closed")
    }
}
