package app.qsmusic.soloist

import java.io.File
import java.nio.file.Files
import org.junit.*
import org.junit.Assert.*

class InstallTest {
    private val current get() = SoloistBuild.bundled
    private val previous get() = SoloistBuild.previous
    private lateinit var dir: File
    private lateinit var target: File

    @Before fun setup() {
        dir = Files.createTempDirectory("soloist-test").toFile()
        target = File(dir, "soloist")
    }
    @After fun clean() { dir.deleteRecursively() }

    @Test fun rejectsModifiedOrUnboundedMetadata() {
        val valid = current.signed
        for (input in listOf("", valid + "|extra", valid.replace("arm64","x64"),
            valid.replace(current.version, "9.9.9"), valid.replace(current.archiveHash,previous.archiveHash),
            valid.replace(current.executableHash, previous.executableHash), "x".repeat(1025))) {
            assertThrows(IllegalArgumentException::class.java) { SoloistBuild.verify(input) }
        }
    }

    @Test fun sameVersionStillUpdatesAndReplayCannotDowngrade() {
        assertEquals(current.version, previous.version)
        assertTrue(current.revision > previous.revision)
        assertEquals(current.revision, SoloistBuild.latest(previous, current).revision)
        assertEquals(current.revision, SoloistBuild.latest(current, previous).revision)
        assertEquals(current.revision, SoloistBuild.latest(null, null).revision)
    }

    @Test fun bundledUpdateWinsOverStaleFeedAndKeepsB18Recognizable() {
        val old = SoloistBuild.b20
        val builds = SoloistBuild.knownBuilds
        assertTrue(builds.contains(old))
        assertTrue(builds.any { it.revision == 20261223123435L })
        assertTrue(builds.zipWithNext().all { (newer, older) -> newer.revision > older.revision })
        assertTrue(current.revision > old.revision)
        assertEquals(current.revision, SoloistBuild.latest(null, old).revision)
        val records = File(dir, "builds").apply { mkdirs() }
        File(records, "b20.qsm").writeText(old.signed)
        File(records, "broken.qsm").writeText("invalid")
        assertEquals(current.revision, Install.newest(target).revision)
    }

    @Test fun wrongArchiveWithExpectedSizeDoesNotReplacePlayer() {
        val archive = File(dir, "invalid.gz")
        java.io.RandomAccessFile(archive, "rw").use { it.setLength(current.size) }
        target.writeText("keep")
        assertThrows(IllegalArgumentException::class.java) { Install.extract(archive, target, current) }
        assertEquals("keep", target.readText())
        assertNull(Install.installed(target))
    }

    private fun archive(name: String): File {
        val path = System.getenv(name)
        Assume.assumeNotNull(path)
        return File(path)
    }

    @Test fun rejectsStaleBuildAndUpgradesExistingOfficialFile() {
        val old = archive("SOLOIST_PREVIOUS")
        val next = archive("SOLOIST_ARCHIVE")
        java.util.zip.GZIPInputStream(old.inputStream().buffered()).use { gzip ->
            val input = java.io.DataInputStream(gzip)
            val header = ByteArray(512)
            while (true) {
                input.readFully(header)
                val length = String(header,124,12).trim { it.code <= 32 }.toInt(8)
                if (String(header,0,100).trimEnd(0.toChar()) == "soloist") {
                    val bytes = ByteArray(length)
                    input.readFully(bytes)
                    target.writeBytes(bytes)
                    break
                }
                input.skipBytes((length + 511) / 512 * 512)
            }
        }
        assertEquals(previous.revision, Install.installed(target)?.revision)
        val marker = File(dir, "session").apply { writeText("paired") }
        assertThrows(IllegalStateException::class.java) {
            Install.extract(next, target, current) { error("cancelled") }
        }
        assertEquals(previous.revision, Install.installed(target)?.revision)
        Install.extract(next, target, current)
        assertEquals(current.revision, Install.installed(target)?.revision)
        assertEquals("paired", marker.readText())
        assertThrows(IllegalArgumentException::class.java) { Install.extract(old, target, previous) }
        assertEquals(current.revision, Install.installed(target)?.revision)
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test fun freshInstallAndSameSizeTampering() {
        val signed = SoloistBuild.verify(current.signed)
        val archive = archive("SOLOIST_ARCHIVE")
        assertThrows(IllegalArgumentException::class.java) {
            Install.extract(archive, target, SoloistBuild.b18)
        }
        assertFalse(target.exists())
        Install.extract(archive, target, signed)
        assertEquals(signed.signed, File(dir, "builds/${signed.revision}.qsm").readText())
        assertEquals(current.revision, Install.installed(target)?.revision)
        java.io.RandomAccessFile(target,"rw").use { it.write(0) }
        assertNull(Install.installed(target))
    }
}
