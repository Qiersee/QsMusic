package app.qsmusic.core.data.library

import java.io.File
import java.io.InputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A candidate is private until validated and committed. Cancellation also removes partial copies. */
internal suspend fun stageCover(directory: File, open: () -> InputStream, validate: (File) -> Unit): File {
    val candidate = File.createTempFile("cover-", ".jpg", directory)
    try {
        open().use { input ->
            candidate.outputStream().buffered().use { out ->
                val buffer = ByteArray(65536)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val size = input.read(buffer)
                    if (size < 0) break
                    out.write(buffer, 0, size)
                }
            }
        }
        currentCoroutineContext().ensureActive()
        validate(candidate)
        return candidate
    } catch (failure: Throwable) {
        candidate.delete()
        throw failure
    }
}

internal fun coverSampleSize(width: Int, height: Int, target: Int): Int {
    require(width > 0 && height > 0 && target > 0)
    val edge = maxOf(width, height)
    var sample = 1
    while (edge / sample / 2 >= target) sample *= 2
    return sample
}
