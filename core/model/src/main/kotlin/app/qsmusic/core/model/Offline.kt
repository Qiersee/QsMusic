package app.qsmusic.core.model

enum class CacheLimit(val bytes: Long, private val gb: Int) {
    Mb512(512L shl 20, 0),
    Gb1(1L shl 30, 1),
    Gb2(2L shl 30, 2),
    Gb4(4L shl 30, 4),
    Gb8(8L shl 30, 8),
    Gb16(16L shl 30, 16);

    val label: String get() = if (gb == 0) "512 MB" else "$gb GB"
}

enum class DownloadFormat(val extension: String?, val mime: String?, private val titleKey: UiText?) {
    Mp3("mp3", "audio/mpeg", null),
    Flac("flac", "audio/flac", null),
    M4a("m4a", "audio/mp4", null),
    Original(null, null, UiText.OriginalFormat);

    val label: String get() = titleKey?.invoke() ?: when (this) {
        Mp3 -> "MP3"
        Flac -> "FLAC"
        M4a -> "M4A (AAC)"
        Original -> ""
    }
}

enum class DownloadStatus { Queued, Downloading, Converting, Done, Failed }

data class DownloadItem(
    val id: String,
    val track: Track,
    val format: DownloadFormat,
    val status: DownloadStatus,
    val progress: Float = 0f,
    val fileUri: String? = null,
    val fileName: String? = null,
    val sizeBytes: Long = 0,
    val error: String? = null,
    val createdAt: Long = 0,
)

val Source.supportsOffline: Boolean get() = this == Source.Kugou || this == Source.QQ || this == Source.YouTube || this == Source.Bilibili || this == Source.Qishui

val Source.supportsCache: Boolean get() = this == Source.Netease || this == Source.Kugou || this == Source.QQ || this == Source.Bilibili || this == Source.Qishui
