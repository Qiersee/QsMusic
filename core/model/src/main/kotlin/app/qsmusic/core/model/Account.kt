package app.qsmusic.core.model

data class NeteaseProfile(val userId: Long, val nickname: String, val avatarUrl: String?, val vipType: Int) {
    val isVip: Boolean get() = vipType > 0
}

enum class QrStatus { Waiting, Scanned, Confirmed, Expired, Unknown }

data class QrCheck(val status: QrStatus, val message: String?)
