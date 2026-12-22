package app.qsmusic.core.data.alignment

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AlignmentRuntimeTest {
    @get:Rule val dir = TemporaryFolder()

    @Test fun selectsOnlyPinnedLibrariesInDependencyOrder() {
        for (abi in listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")) {
            val entries = AlignmentRuntime.libraries(abi)
            assertEquals("libsherpa-onnx-jni.so", entries.last().name)
            if (abi == "x86") assertEquals("libonnxruntime.so", entries.first().name)
            assertEquals(if (abi == "x86") 2 else 1, entries.size)
            assertTrue(entries.all { it.digest.matches(Regex("[0-9a-f]{64}")) && it.bytes > 0 })
        }
        assertTrue(AlignmentRuntime.libraries("unknown").isEmpty())
    }

    @Test fun rejectsTamperingAndRedirectedFiles() {
        val file = dir.newFile("sample.so")
        val spec = AlignmentRuntime.Library(file.name, 3,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        file.writeText("abc")
        assertTrue(spec.valid(file))
        file.writeText("abd")
        assertFalse(spec.valid(file))
        file.writeText("ab")
        assertFalse(spec.valid(file))
        val other = dir.newFile("other.so").apply { writeText("abc") }
        if (System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        Files.delete(file.toPath())
        Files.createSymbolicLink(file.toPath(), other.toPath())
        assertFalse(spec.valid(file))
    }

    @Test fun ignoresUnexpectedPathsAndRejectsInvalidArchive() {
        val zip = dir.newFile("test.aar")
        ZipOutputStream(zip.outputStream()).use {
            it.putNextEntry(ZipEntry("../bad.so"))
            it.write(1)
            it.closeEntry()
        }
        val target = dir.newFolder()
        val result = runCatching { runBlocking { AlignmentRuntime.extract(zip, target, "x86") } }
        assertTrue(result.isFailure)
        assertFalse(File(dir.root, "bad.so").exists())
        assertTrue(target.listFiles()!!.isEmpty())
    }
}
