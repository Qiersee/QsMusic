package app.qsmusic.core.data.backup

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal object BackupArchive {
    const val MAX_BYTES = 192L * 1024 * 1024
    const val MAX_COVERS = 500
    private val cover = Regex("cover-[0-9]{1,3}[.]img")
    private val required = setOf("qsmusic.json", "listening.bin")

    private fun limit(name: String): Long = when {
        name == "qsmusic.json" -> 8L shl 20
        name == "listening.bin" -> 128L shl 20
        cover.matches(name) -> 32L shl 20
        else -> error("Unexpected entry")
    }

    fun copyBounded(input: InputStream, output: OutputStream, max: Long): Long {
        val buffer = ByteArray(32768)
        var count = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            count += n
            require(count <= max)
            output.write(buffer, 0, n)
        }
        return count
    }

    fun write(entries: Map<String, File>, output: OutputStream) {
        require(entries.keys.containsAll(required) && entries.size <= MAX_COVERS + required.size)
        require(entries.values.sumOf { it.length() } <= MAX_BYTES)
        ZipOutputStream(output.buffered()).use { zip ->
            entries.forEach { (name, file) ->
                require(file.length() in 1L..limit(name))
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { copyBounded(it, zip, limit(name)) }
                zip.closeEntry()
            }
        }
    }

    fun unpack(input: InputStream, work: File): Map<String, File> {
        val archive = File(work, "input.zip")
        archive.outputStream().use { copyBounded(input, it, MAX_BYTES + (2L shl 20)) }
        val result = mutableMapOf<String, File>()
        ZipFile(archive).use { zip ->
            require(zip.size() in required.size..(required.size + MAX_COVERS))
            var remaining = MAX_BYTES
            for (entry in zip.entries()) {
                val name = entry.name
                require(!entry.isDirectory && name !in result)
                require(entry.size in 1L..minOf(limit(name), remaining))
                remaining -= entry.size
                // Never interpret archive paths as filesystem paths.
                val file = File(work, "part-" + result.size)
                val crc = CRC32()
                zip.getInputStream(entry).use { raw ->
                    java.util.zip.CheckedInputStream(raw, crc).use { source ->
                        file.outputStream().use { require(copyBounded(source, it, entry.size) == entry.size) }
                    }
                }
                require(crc.value == entry.crc)
                result[name] = file
            }
        }
        require(result.keys.containsAll(required))
        return result
    }
}
