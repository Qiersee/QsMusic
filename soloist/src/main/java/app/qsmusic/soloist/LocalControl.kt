package app.qsmusic.soloist

import java.io.File

internal object LocalControl {
    fun port(data: File): Int? = runCatching {
        val file = File(data, "ws.port")
        if (file.length() !in 1..16L) return null
        file.readText().trim().toIntOrNull()?.takeIf { it in 1..65535 }
    }.getOrNull()

    fun clear(data: File) {
        for (name in listOf("ws.addr", "ws.port")) {
            java.nio.file.Files.deleteIfExists(File(data, name).toPath())
        }
    }
}
