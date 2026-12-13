package app.qsmusic.core.data.backup

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupArchiveTest {
    @get:Rule val temp = TemporaryFolder()

    private fun zip(vararg names: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(1)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun rejects(bytes: ByteArray) {
        val dir = temp.newFolder()
        assertTrue(runCatching { BackupArchive.unpack(bytes.inputStream(), dir) }.isFailure)
    }

    @Test fun preservesAllFiles() {
        val files = listOf("qsmusic.json", "listening.bin", "cover-0.img").associateWith { name ->
            temp.newFile(name).apply { writeBytes(name.encodeToByteArray() + byteArrayOf(0, -1)) }
        }
        val out = ByteArrayOutputStream()
        BackupArchive.write(files, out)
        val restored = BackupArchive.unpack(out.toByteArray().inputStream(), temp.newFolder())
        assertEquals(files.keys, restored.keys)
        files.forEach { (name, file) -> assertArrayEquals(file.readBytes(), restored.getValue(name).readBytes()) }
    }

    @Test fun rejectsMissingOrUnexpectedEntries() {
        rejects(zip("qsmusic.json"))
        rejects(zip("qsmusic.json", "listening.bin", "../escaped"))
        rejects(zip("qsmusic.json", "listening.bin", "credentials"))
        assertTrue(!File(temp.root, "escaped").exists())
    }

    @Test fun rejectsTruncationAndBadChecksum() {
        val bytes = zip("qsmusic.json", "listening.bin")
        rejects(bytes.copyOf(bytes.size - 15))
        val index = bytes.indices.first { bytes[it] == 80.toByte() && bytes[it + 1] == 75.toByte() &&
            bytes[it + 2] == 1.toByte() && bytes[it + 3] == 2.toByte() }
        bytes[index + 16] = bytes[index + 16].inc()
        rejects(bytes)
    }
}
