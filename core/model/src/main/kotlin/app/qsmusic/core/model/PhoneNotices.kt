package app.qsmusic.core.model

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicLong

/** Foreground UI events. Never replay a previous session's message on a new activity. */
object PhoneNotices {
    enum class Kind {
        Info, Done, Error, Download, Favorite, Playlist, Lyrics, Music, Skip, Search, Share,
        Settings, Log, Offline, Account, Release, Feedback, PlaybackError;

        val actionable get() = this == Release || this == Feedback || this == PlaybackError
    }

    data class Message(val id: Long, val text: String, val kind: Kind = Kind.Info)
    private val ids = AtomicLong()
    private val events = MutableSharedFlow<Message>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages = events.asSharedFlow()

    fun show(text: CharSequence, kind: Kind = Kind.Info) {
        if (text.isNotBlank()) events.tryEmit(Message(ids.incrementAndGet(), text.toString().trim(), kind))
    }

    private const val SPEED_DP_PER_SECOND = 50.0

    /** The second copy follows at a fixed distance. Expiry still depends only on the first pass. */
    fun marqueeOffset(elapsedMs: Long, startDp: Float, cycleDp: Float): Float =
        if (cycleDp <= 0f) startDp
        else startDp - (elapsedMs.coerceAtLeast(0L) * SPEED_DP_PER_SECOND / 1000.0 % cycleDp).toFloat()

    fun travelMs(distanceDp: Float): Long =
        kotlin.math.ceil(distanceDp.coerceAtLeast(0f) * 1000.0 / SPEED_DP_PER_SECOND).toLong()

    fun readingMs(text: String, travelMs: Long): Long =
        maxOf(durationMs(text), travelMs + 2000L)

    fun durationMs(text: String): Long {
        val extra = (text.length - 32).coerceAtLeast(0) * 65L + text.count { it == '\n' } * 550L
        return 3000L + extra.coerceAtMost(12000L)
    }
}
