package app.qsmusic.core.data

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Callers serialize writes to the same destination. */
internal fun File.replaceTextAtomically(text: String) {
    val tmp = File.createTempFile(name, ".tmp", parentFile)
    try {
        tmp.writeText(text)
        try {
            Files.move(tmp.toPath(), toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), toPath(), REPLACE_EXISTING)
        }
    } catch (failure: Exception) {
        tmp.delete()
        throw failure
    }
}
