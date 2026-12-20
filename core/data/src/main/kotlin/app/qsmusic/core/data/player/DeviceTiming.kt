package app.qsmusic.core.data.player

import java.security.MessageDigest

enum class OutputKind { Speaker, Bluetooth, Wired, Usb, Other }

data class DeviceTiming(
    val key: String,
    val kind: OutputKind,
    val label: String,
    val manualMs: Int?,
) {
    val offsetMs: Long get() = manualMs?.toLong() ?: 0L
}

internal fun timingKey(kind: OutputKind, type: Int, address: String, name: String): String {
    val stableAddress = address.trim().takeUnless {
        it.isEmpty() || it == "00:00:00:00:00:00" || it == "02:00:00:00:00:00" ||
            it.contains('*') || it.startsWith("/dev/bus/usb/") || it.startsWith("card=")
    }
    val identity = when (kind) {
        OutputKind.Speaker -> "speaker"
        OutputKind.Bluetooth -> stableAddress?.uppercase() ?: name.trim().lowercase()
        else -> "$type:" + (stableAddress ?: name.trim().lowercase())
    }
    val hash = MessageDigest.getInstance("SHA-256").digest((kind.name + ":" + identity).toByteArray())
    return androidSafeHex(hash)
}

private fun androidSafeHex(bytes: ByteArray) = buildString {
    for (byte in bytes) {
        val n = byte.toInt() and 255
        append("0123456789abcdef"[n shr 4])
        append("0123456789abcdef"[n and 15])
    }
}

// Positive offsets advance lyrics. The previous Bluetooth setting delayed them.
internal fun savedTiming(kind: OutputKind, stored: Int?, legacyDelayMs: Int): Int? = when {
    stored == Int.MIN_VALUE -> null
    stored != null -> stored.coerceIn(-500, 500)
    kind == OutputKind.Bluetooth && legacyDelayMs > 0 -> -legacyDelayMs.coerceAtMost(500)
    else -> null
}
