package app.qsmusic.core.data.alignment

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

data class AlignmentNetwork(val wifi: Boolean = true, val metered: Boolean = false) {
    internal fun allows(isWifi: Boolean, billed: Boolean): Boolean =
        if (billed) metered else isWifi && wifi

    internal fun allowedNow(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            allows(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                cm.isActiveNetworkMetered || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
    }
}

internal class AlignmentNetworkDenied : IOException()
internal class AudioDecodeFailed : IOException()

internal object TemporaryAudio {
    const val LIMIT = 96L * 1024 * 1024

    // Android keeps the open descriptor valid after unlink. No visible file, even on process death.
    suspend fun <T> use(directory: File, action: suspend (RandomAccessFile) -> T): T {
        val temp = File.createTempFile("word-sync-", ".tmp", directory)
        try {
            return RandomAccessFile(temp, "rw").use { file ->
                // Some desktop filesystems require the handle to close before deletion.
                if (!temp.delete() && File.separatorChar == '/') throw IOException("Unable to unlink audio")
                action(file)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    fun copy(
        output: RandomAccessFile, expected: Long, permitted: () -> Boolean,
        progress: (Int) -> Unit, read: (ByteArray) -> Int,
    ) {
        if (expected == 0L || expected > LIMIT) throw IOException("Invalid audio size")
        val block = ByteArray(64 * 1024)
        var count = 0L
        while (true) {
            if (!permitted()) throw AlignmentNetworkDenied()
            val n = read(block)
            if (n < 0) break
            if (n == 0 || count + n > LIMIT || count + n > expected && expected > 0) throw IOException("Invalid audio length")
            output.write(block, 0, n)
            count += n
            if (expected > 0) progress((100 * count / expected).toInt().coerceAtMost(99))
        }
        if (count == 0L || expected > 0 && count != expected) throw IOException("Incomplete audio")
        output.seek(0L)
    }

    fun matchesDuration(expectedMs: Long, decodedMs: Long) =
        expectedMs <= 0 || kotlin.math.abs(expectedMs - decodedMs) <= 3000L
}
