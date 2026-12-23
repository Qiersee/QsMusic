package app.qsmusic.soloist

import java.io.*
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

internal object Install {
    const val url = "https://soloist-builds.spotifycdn.com/soloist_release_arm64.tar.gz"
    const val feed = "https://qsmusic.qiersee.com/releases/soloist/arm64.qsm"
    private val replace = arrayOf(java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    private fun records(target: File) = File(target.parentFile, "builds")
    private fun cached(target: File) = records(target).listFiles().orEmpty().mapNotNull { file ->
        if (!file.name.endsWith(".qsm") || file.length() !in 1..SoloistBuild.LIMIT.toLong()) null
        else runCatching { SoloistBuild.verify(file.readText()) }.getOrNull()
    }

    fun newest(target: File) = SoloistBuild.latest(cached(target).maxByOrNull { it.revision }, null)

    fun installed(target: File): SoloistBuild? {
        if (!target.isFile || java.nio.file.Files.isSymbolicLink(target.toPath())) return null
        val matches = (cached(target) + SoloistBuild.bundled + SoloistBuild.previous + SoloistBuild.prior + SoloistBuild.legacy)
            .filter { it.executableSize == target.length() }
        if (matches.isEmpty()) return null
        val digest = hash(target)
        return matches.filter { it.executableHash == digest }.maxByOrNull { it.revision }
    }

    private fun remember(target: File, build: SoloistBuild) {
        val dir = records(target)
        check(dir.mkdirs() || dir.isDirectory)
        val record = File.createTempFile("signed", ".part", dir)
        try {
            record.outputStream().use { it.write(build.signed.toByteArray()); it.fd.sync() }
            java.nio.file.Files.move(record.toPath(), File(dir, "${build.revision}.qsm").toPath(), *replace)
        } finally { record.delete() }
    }

    private fun hash(f: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        f.inputStream().buffered().use {
            val buf = ByteArray(65536)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun extract(archive: File, target: File, build: SoloistBuild, beforeCommit: () -> Unit = {}) {
        require(SoloistBuild.latest(newest(target), build).revision == build.revision)
        require(archive.length() == build.size && hash(archive) == build.archiveHash)
        val temp = File.createTempFile("soloist", ".part", target.parentFile)
        try {
            DataInputStream(GZIPInputStream(archive.inputStream().buffered())).use { stream ->
                val header = ByteArray(512)
                while (true) {
                    stream.readFully(header)
                    val size = String(header, 124, 12).trim { it.code <= 32 }.toLong(8)
                    require(size in 0..50000000)
                    if (String(header, 0, 100).trimEnd(0.toChar()) == "soloist") {
                        require(size == build.executableSize)
                        temp.outputStream().use { output ->
                            val buf = ByteArray(65536)
                            var remaining = size
                            while (remaining > 0) {
                                val n = minOf(buf.size.toLong(), remaining).toInt()
                                stream.readFully(buf, 0, n)
                                output.write(buf, 0, n)
                                remaining -= n
                            }
                            output.fd.sync()
                        }
                        break
                    }
                    val padded = ((size + 511) / 512 * 512).toInt()
                    check(stream.skipBytes(padded) == padded)
                }
            }
            require(temp.length() == build.executableSize && hash(temp) == build.executableHash)
            beforeCommit()
            remember(target, build)
            java.nio.file.Files.move(temp.toPath(), target.toPath(), *replace)
        } finally { temp.delete() }
    }
}
