package app.qsmusic.core.recommend

import app.qsmusic.core.model.UiText

import app.qsmusic.core.model.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class StatsRange(private val titleKey: UiText, val days: Int?) {
    All(UiText.All, null),
    Month(UiText.Last30Days, 30),
    Week(UiText.Last7Days, 7),
    Today(UiText.Today, 1);

    val label: String get() = titleKey()
}

data class PlatformStat(
    val source: Source,
    val listenMs: Long,
    val playCount: Int,
    val fraction: Float,
)

data class ArtistStat(
    val artistKey: String,
    val name: String,
    val coverUrl: String?,
    val listenMs: Long,
    val playCount: Int,
)

data class AlbumStat(
    val albumKey: String,
    val name: String,
    val artistName: String,
    val coverUrl: String?,
    val listenMs: Long,
    val playCount: Int,
)

data class TrackStat(
    val canonicalKey: String,
    val title: String,
    val artistName: String,
    val coverUrl: String?,
    val source: Source,
    val listenMs: Long,
    val playCount: Int,
)

data class ListeningStats(
    val totalListenMs: Long = 0L,
    val totalPlays: Int = 0,
    val completedPlays: Int = 0,
    val activeDays: Int = 0,
    val platforms: List<PlatformStat> = emptyList(),
    val topArtists: List<ArtistStat> = emptyList(),
    val topAlbums: List<AlbumStat> = emptyList(),
    val topTracks: List<TrackStat> = emptyList(),

    val timeBuckets: List<Long> = listOf(0L, 0L, 0L, 0L),
)

@Singleton
class ListeningStatsRepository @Inject constructor(
    private val dbHelper: RecommendDatabase,
    engine: RecommendationEngine,
) {
    val version: StateFlow<Int> = engine.statsVersion

    suspend fun query(range: StatsRange): ListeningStats = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val sinceMs = when (range) {
            StatsRange.All -> 0L
            StatsRange.Today -> LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
            else -> System.currentTimeMillis() - (range.days ?: 30) * 86_400_000L
        }
        val where = if (sinceMs > 0L) "WHERE played_at >= ?" else ""
        val args = if (sinceMs > 0L) arrayOf(sinceMs.toString()) else emptyArray()

        val db = dbHelper.readableDatabase

        var totalMs = 0L
        var totalPlays = 0
        var completedPlays = 0
        db.rawQuery("SELECT COALESCE(SUM(listened_ms),0), COUNT(*), COALESCE(SUM(completed),0) FROM listen_events $where", args).use { c ->
            if (c.moveToFirst()) {
                totalMs = c.getLong(0)
                totalPlays = c.getInt(1)
                completedPlays = c.getInt(2)
            }
        }
        if (totalMs == 0L && totalPlays == 0) return@withContext ListeningStats()

        val days = HashSet<LocalDate>()
        db.rawQuery("SELECT played_at FROM listen_events $where", args).use { c ->
            while (c.moveToNext()) {
                days += Instant.ofEpochMilli(c.getLong(0)).atZone(zone).toLocalDate()
            }
        }

        val platforms = ArrayList<PlatformStat>()
        db.rawQuery(
            "SELECT source, SUM(listened_ms) AS ms, COUNT(*) FROM listen_events $where GROUP BY source ORDER BY ms DESC",
            args,
        ).use { c ->
            while (c.moveToNext()) {
                val src = runCatching { Source.valueOf(c.getString(0)) }.getOrNull() ?: continue
                val ms = c.getLong(1)
                val cnt = c.getInt(2)
                val frac = if (totalMs > 0L) (ms.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f
                platforms += PlatformStat(src, ms, cnt, frac)
            }
        }

        val topArtists = ArrayList<ArtistStat>()
        db.rawQuery(
            """
            SELECT artist_key, MAX(artist_name), MAX(cover_url), SUM(listened_ms) AS ms, COUNT(*)
            FROM listen_events $where
            GROUP BY artist_key
            HAVING artist_key != '' AND artist_key != 'unknown'
            ORDER BY ms DESC
            LIMIT 15
            """.trimIndent(),
            args,
        ).use { c ->
            while (c.moveToNext()) {
                topArtists += ArtistStat(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getInt(4))
            }
        }

        val topAlbums = ArrayList<AlbumStat>()
        db.rawQuery(
            """
            SELECT album_key, MAX(album_name), MAX(artist_name), MAX(cover_url), SUM(listened_ms) AS ms, COUNT(*)
            FROM listen_events $where
            GROUP BY album_key
            HAVING album_key != '' AND MAX(album_name) != ''
            ORDER BY ms DESC
            LIMIT 15
            """.trimIndent(),
            args,
        ).use { c ->
            while (c.moveToNext()) {
                topAlbums += AlbumStat(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4), c.getInt(5))
            }
        }

        val topTracks = ArrayList<TrackStat>()
        db.rawQuery(
            """
            SELECT canonical_key, MAX(title), MAX(artist_name), MAX(cover_url), MAX(source), SUM(listened_ms) AS ms, COUNT(*)
            FROM listen_events $where
            GROUP BY canonical_key
            ORDER BY ms DESC
            LIMIT 12
            """.trimIndent(),
            args,
        ).use { c ->
            while (c.moveToNext()) {
                val src = runCatching { Source.valueOf(c.getString(4)) }.getOrNull() ?: Source.Netease
                topTracks += TrackStat(c.getString(0), c.getString(1), c.getString(2), c.getString(3), src, c.getLong(5), c.getInt(6))
            }
        }

        val buckets = LongArray(4)
        db.rawQuery("SELECT time_bucket, SUM(listened_ms) FROM listen_events $where GROUP BY time_bucket", args).use { c ->
            while (c.moveToNext()) {
                val idx = c.getInt(0)
                if (idx in 0..3) buckets[idx] = c.getLong(1)
            }
        }

        ListeningStats(
            totalListenMs = totalMs,
            totalPlays = totalPlays,
            completedPlays = completedPlays,
            activeDays = days.size,
            platforms = platforms,
            topArtists = topArtists,
            topAlbums = topAlbums,
            topTracks = topTracks,
            timeBuckets = buckets.toList(),
        )
    }
}
