package app.qsmusic.core.recommend

import android.content.ContentValues
import app.qsmusic.core.model.DefaultSourcePriority
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

data class DailyArchiveSummary(
    val date: String,
    val trackCount: Int,
    val coverUrl: String?,
)

@Singleton
class RecommendationEngine @Inject constructor(
    private val dbHelper: RecommendDatabase,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val trackListSer = ListSerializer(Track.serializer())
    private val variantMapSer = MapSerializer(String.serializer(), Track.serializer())
    private val lock = Any()

    private val _statsVersion = MutableStateFlow(0)
    val statsVersion: StateFlow<Int> = _statsVersion.asStateFlow()

    private val _seaLibraryIds = MutableStateFlow(loadSeaLibraryIdsSync())
    val seaLibraryIds: StateFlow<Set<String>> = _seaLibraryIds.asStateFlow()

    private val _archivesVersion = MutableStateFlow(0)
    val archivesVersion: StateFlow<Int> = _archivesVersion.asStateFlow()

    private val recentSessionKeys = ArrayDeque<String>()

    suspend fun recordListenDurationDelta(
        track: Track,
        deltaMs: Long,
        durationMs: Long,
    ) = withContext(Dispatchers.IO) {
        if (deltaMs < 3_000L) return@withContext
        val now = System.currentTimeMillis()
        val cKey = TrackIdentity.canonicalKey(track)
        val aKey = TrackIdentity.primaryArtistKey(track.artists)
        val aName = TrackIdentity.primaryArtistDisplay(track.artists)
        val albKey = TrackIdentity.albumKey(track)
        val bucket = BehaviorClassifier.timeBucketFor(now)

        synchronized(lock) {
            val db = dbHelper.writableDatabase
            val ev = ContentValues().apply {
                put("canonical_key", cKey)
                put("source", track.source.name)
                put("track_id", track.id)
                put("title", track.title)
                put("artist_key", aKey)
                put("artist_name", aName)
                put("album_key", albKey)
                put("album_name", track.album)
                put("cover_url", track.coverUrl)
                put("duration_ms", durationMs.coerceAtLeast(track.durationMs))
                put("listened_ms", deltaMs)
                put("completed", 0)
                put("skipped_early", 0)
                put("time_bucket", bucket)
                put("played_at", now)
            }
            db.insert("listen_events", null, ev)
        }
        _statsVersion.value++
    }

    suspend fun recordListeningSession(
        track: Track,
        listenedMs: Long,
        durationMs: Long,
        userSkipped: Boolean,
        prevTrack: Track? = null,
        unflushedListenMs: Long = listenedMs,
    ) = withContext(Dispatchers.IO) {
        if (listenedMs < 3_000L && !userSkipped) return@withContext
        val now = System.currentTimeMillis()
        val cKey = TrackIdentity.canonicalKey(track)
        val aKey = TrackIdentity.primaryArtistKey(track.artists)
        val aName = TrackIdentity.primaryArtistDisplay(track.artists)
        val albKey = TrackIdentity.albumKey(track)
        val bucket = BehaviorClassifier.timeBucketFor(now)

        synchronized(lock) {
            val db = dbHelper.writableDatabase
            db.beginTransaction()
            try {

                var lastPlayedAt = 0L
                db.rawQuery("SELECT last_played_at FROM song_affinity WHERE canonical_key = ?", arrayOf(cKey)).use { c ->
                    if (c.moveToFirst()) lastPlayedAt = c.getLong(0)
                }
                val playedRecently = lastPlayedAt > 0L && (now - lastPlayedAt) in 60_000L..86_400_000L
                val behavior = BehaviorClassifier.classifyPlayback(listenedMs, durationMs, userSkipped, playedRecently)

                if (unflushedListenMs >= 3_000L || (unflushedListenMs == 0L && (behavior == BehaviorType.CompletePlay || behavior == BehaviorType.Replay))) {
                    val ev = ContentValues().apply {
                        put("canonical_key", cKey)
                        put("source", track.source.name)
                        put("track_id", track.id)
                        put("title", track.title)
                        put("artist_key", aKey)
                        put("artist_name", aName)
                        put("album_key", albKey)
                        put("album_name", track.album)
                        put("cover_url", track.coverUrl)
                        put("duration_ms", durationMs.coerceAtLeast(track.durationMs))
                        put("listened_ms", unflushedListenMs.coerceAtLeast(0L))
                        put("completed", if (behavior == BehaviorType.CompletePlay || behavior == BehaviorType.Replay) 1 else 0)
                        put("skipped_early", if (behavior == BehaviorType.EarlySkip) 1 else 0)
                        put("time_bucket", bucket)
                        put("played_at", now)
                    }
                    db.insert("listen_events", null, ev)
                }

                upsertSongIncremental(
                    db = db,
                    track = track,
                    cKey = cKey,
                    aKey = aKey,
                    albKey = albKey,
                    deltaScore = behavior.weight,
                    playDelta = if (behavior.countsAsPlay) 1 else 0,
                    completeDelta = if (behavior == BehaviorType.CompletePlay || behavior == BehaviorType.Replay) 1 else 0,
                    skipDelta = if (behavior == BehaviorType.EarlySkip) 1 else 0,
                    listenDeltaMs = listenedMs.coerceAtLeast(0L),
                    bucket = bucket,
                    now = now,
                    likedOverride = null,
                    updateLastPlayed = listenedMs >= 3_000L,
                )

                upsertArtistIncremental(
                    db = db,
                    artistKey = aKey,
                    displayName = aName,
                    coverUrl = track.coverUrl,
                    deltaScore = behavior.weight * 0.72,
                    playDelta = if (behavior.countsAsPlay) 1 else 0,
                    skipDelta = if (behavior == BehaviorType.EarlySkip) 1 else 0,
                    listenDeltaMs = listenedMs.coerceAtLeast(0L),
                    now = now,
                )

                if (albKey.isNotBlank() && track.album.isNotBlank()) {
                    upsertAlbumIncremental(
                        db = db,
                        albumKey = albKey,
                        displayName = track.album,
                        artistName = aName,
                        coverUrl = track.coverUrl,
                        deltaScore = behavior.weight * 0.55,
                        playDelta = if (behavior.countsAsPlay) 1 else 0,
                        listenDeltaMs = listenedMs.coerceAtLeast(0L),
                        now = now,
                    )
                }

                val prevKey = prevTrack?.let { TrackIdentity.canonicalKey(it) }
                if (prevKey != null && prevKey != cKey && behavior.weight > 0.0) {
                    upsertTransition(db, prevKey, cKey, behavior.weight * 0.5, now)
                }

                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            if (listenedMs >= 10_000L) {
                recentSessionKeys.remove(cKey)
                recentSessionKeys.addFirst(cKey)
                while (recentSessionKeys.size > 8) recentSessionKeys.removeLast()
            }
        }
        _statsVersion.value++
    }

    suspend fun recordExplicitFeedback(track: Track, type: BehaviorType) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cKey = TrackIdentity.canonicalKey(track)
        val aKey = TrackIdentity.primaryArtistKey(track.artists)
        val aName = TrackIdentity.primaryArtistDisplay(track.artists)
        val albKey = TrackIdentity.albumKey(track)
        val bucket = BehaviorClassifier.timeBucketFor(now)
        val likedOverride = when (type) {
            BehaviorType.ExplicitLike -> 1
            BehaviorType.ExplicitUnlike -> 0
            else -> null
        }

        synchronized(lock) {
            val db = dbHelper.writableDatabase
            db.beginTransaction()
            try {
                upsertSongIncremental(
                    db = db,
                    track = track,
                    cKey = cKey,
                    aKey = aKey,
                    albKey = albKey,
                    deltaScore = type.weight,
                    playDelta = 0,
                    completeDelta = 0,
                    skipDelta = 0,
                    listenDeltaMs = 0L,
                    bucket = bucket,
                    now = now,
                    likedOverride = likedOverride,
                    updateLastPlayed = false,
                )
                upsertArtistIncremental(
                    db = db,
                    artistKey = aKey,
                    displayName = aName,
                    coverUrl = track.coverUrl,
                    deltaScore = type.weight * 0.6,
                    playDelta = 0,
                    skipDelta = 0,
                    listenDeltaMs = 0L,
                    now = now,
                )
                if (albKey.isNotBlank() && track.album.isNotBlank()) {
                    upsertAlbumIncremental(
                        db = db,
                        albumKey = albKey,
                        displayName = track.album,
                        artistName = aName,
                        coverUrl = track.coverUrl,
                        deltaScore = type.weight * 0.45,
                        playDelta = 0,
                        listenDeltaMs = 0L,
                        now = now,
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    suspend fun ingestCandidates(
        tracks: List<Track>,
        baselineBoost: Double = 0.25,
        markLiked: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val db = dbHelper.writableDatabase
            db.beginTransaction()
            try {
                for (track in tracks) {
                    val cKey = TrackIdentity.canonicalKey(track)
                    val aKey = TrackIdentity.primaryArtistKey(track.artists)
                    val albKey = TrackIdentity.albumKey(track)
                    var exists = false
                    var curScore = 0.0
                    var curLiked = 0
                    var curVariants = "{}"
                    db.rawQuery(
                        "SELECT ewma_score, is_liked, variants_json FROM song_affinity WHERE canonical_key = ?",
                        arrayOf(cKey),
                    ).use { c ->
                        if (c.moveToFirst()) {
                            exists = true
                            curScore = c.getDouble(0)
                            curLiked = c.getInt(1)
                            curVariants = c.getString(2) ?: "{}"
                        }
                    }
                    val mergedVariants = mergeVariantJson(curVariants, track)
                    if (!exists) {
                        val cv = ContentValues().apply {
                            put("canonical_key", cKey)
                            put("ewma_score", if (markLiked) maxOf(baselineBoost, 2.2) else baselineBoost)
                            put("last_updated_at", now)
                            put("is_liked", if (markLiked) 1 else 0)
                            put("artist_key", aKey)
                            put("album_key", albKey)
                            put("track_json", json.encodeToString(Track.serializer(), track))
                            put("variants_json", mergedVariants)
                        }
                        db.insert("song_affinity", null, cv)
                    } else {
                        val nextLiked = if (markLiked) 1 else curLiked
                        val nextScore = if (markLiked && curLiked == 0) curScore + 2.0 else curScore
                        val cv = ContentValues().apply {
                            put("ewma_score", nextScore)
                            put("is_liked", nextLiked)
                            put("variants_json", mergedVariants)
                            if (track.coverUrl != null) put("track_json", json.encodeToString(Track.serializer(), track))
                        }
                        db.update("song_affinity", cv, "canonical_key = ?", arrayOf(cKey))
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    suspend fun generateRecommendations(
        limit: Int = 30,
        seedTrack: Track? = null,
        allowedSources: Set<Source> = Source.entries.toSet(),
        playbackPriority: List<Source> = DefaultSourcePriority,
        cooldownHours: Double = 3.5,
        exploreWeight: Double = 0.22,
    ): List<Track> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val bucket = BehaviorClassifier.timeBucketFor(now)

        synchronized(lock) {
            val db = dbHelper.readableDatabase

            val artistScores = HashMap<String, Double>()
            db.rawQuery("SELECT artist_key, ewma_score, last_updated_at FROM artist_affinity", null).use { c ->
                while (c.moveToNext()) {
                    artistScores[c.getString(0)] = decayed(c.getDouble(1), c.getLong(2), now)
                }
            }
            val albumScores = HashMap<String, Double>()
            db.rawQuery("SELECT album_key, ewma_score, last_updated_at FROM album_affinity", null).use { c ->
                while (c.moveToNext()) {
                    albumScores[c.getString(0)] = decayed(c.getDouble(1), c.getLong(2), now)
                }
            }

            val seedKeys = buildList {
                seedTrack?.let { add(TrackIdentity.canonicalKey(it)) }
                recentSessionKeys.take(3).forEach { if (it !in this) add(it) }
            }
            val transScores = HashMap<String, Double>()
            if (seedKeys.isNotEmpty()) {
                val placeholders = seedKeys.joinToString(",") { "?" }
                db.rawQuery(
                    "SELECT from_key, to_key, weight, last_updated_at FROM transitions WHERE from_key IN ($placeholders)",
                    seedKeys.toTypedArray(),
                ).use { c ->
                    while (c.moveToNext()) {
                        val from = c.getString(0)
                        val to = c.getString(1)
                        val w = decayed(c.getDouble(2), c.getLong(3), now)
                        val posDecay = if (from == seedKeys.firstOrNull()) 1.0 else 0.55
                        transScores[to] = (transScores[to] ?: 0.0) + w * posDecay
                    }
                }
            }

            data class Candidate(
                val cKey: String,
                val track: Track,
                val artistKey: String,
                val albumKey: String,
                val relevance: Double,

                val fresh: Boolean = false,
            )

            val rawCandidates = ArrayList<Candidate>()
            var totalImpressions = 1.0
            data class RawRow(
                val cKey: String,
                val track: Track,
                val artistKey: String,
                val albumKey: String,
                val songScore: Double,
                val impressions: Int,
                val skipCount: Int,
                val playCount: Int,
                val lastPlayedAt: Long,
                val bucketScore: Double,
                val isLiked: Boolean,
            )
            val rows = ArrayList<RawRow>()

            db.rawQuery(
                """
                SELECT canonical_key, ewma_score, play_count, skip_count, impression_count,
                       last_played_at, last_updated_at, time_b0, time_b1, time_b2, time_b3,
                       is_liked, artist_key, album_key, track_json, variants_json
                FROM song_affinity
                ORDER BY ewma_score DESC, last_updated_at DESC
                LIMIT 600
                """.trimIndent(),
                null,
            ).use { c ->
                while (c.moveToNext()) {
                    val cKey = c.getString(0)
                    val fallbackTrack = runCatching { json.decodeFromString(Track.serializer(), c.getString(14)) }.getOrNull() ?: continue
                    val chosen = pickBestVariant(c.getString(15), fallbackTrack, allowedSources, playbackPriority) ?: continue
                    val imp = c.getInt(4).coerceAtLeast(0)
                    totalImpressions += c.getInt(2).coerceAtLeast(0) + c.getInt(3).coerceAtLeast(0)
                    val bScore = when (bucket) {
                        0 -> c.getDouble(7)
                        1 -> c.getDouble(8)
                        2 -> c.getDouble(9)
                        else -> c.getDouble(10)
                    }
                    rows += RawRow(
                        cKey = cKey,
                        track = chosen,
                        artistKey = c.getString(12).orEmpty(),
                        albumKey = c.getString(13).orEmpty(),
                        songScore = decayed(c.getDouble(1), c.getLong(6), now),
                        impressions = imp,
                        skipCount = c.getInt(3),
                        playCount = c.getInt(2),
                        lastPlayedAt = c.getLong(5),
                        bucketScore = bScore,
                        isLiked = c.getInt(11) == 1,
                    )
                }
            }

            if (rows.isEmpty()) return@withContext emptyList()
            val seedKey = seedTrack?.let { TrackIdentity.canonicalKey(it) }
            val logTotal = ln(totalImpressions + 2.0)

            for (r in rows) {
                if (r.cKey == seedKey) continue
                val sSong = tanh(r.songScore / 5.5)
                val sArtist = tanh((artistScores[r.artistKey] ?: 0.0) / 8.0)
                val sAlbum = tanh((albumScores[r.albumKey] ?: 0.0) / 6.0)
                val sTrans = tanh((transScores[r.cKey] ?: 0.0) / 3.0)
                val sContext = tanh(r.bucketScore / 4.0)

                val heard = r.playCount + r.skipCount
                val ucb = sqrt(logTotal / (heard + 1.0)).coerceAtMost(2.0) / 2.0

                val hoursSincePlay = if (r.lastPlayedAt > 0L) (now - r.lastPlayedAt) / 3_600_000.0 else 999.0
                val rediscovery = if (r.isLiked && hoursSincePlay in 48.0..720.0) 0.16 else 0.0

                val recencyPenalty = if (hoursSincePlay < cooldownHours) {
                    0.85 * exp(-hoursSincePlay / (cooldownHours * 0.45))
                } else 0.0

                val skipRatio = r.skipCount.toDouble() / (r.skipCount + r.playCount + 1.0)
                val skipPenalty = 0.6 * skipRatio * skipRatio + (if (r.skipCount >= 3 && r.skipCount > 2 * r.playCount) 0.25 else 0.0)

                val jitter = Random.nextDouble(-0.04, 0.04)

                val total = 0.34 * sSong +
                    0.24 * sArtist +
                    0.12 * sAlbum +
                    0.20 * sTrans +
                    0.08 * sContext +
                    exploreWeight * ucb +
                    rediscovery -
                    recencyPenalty -
                    skipPenalty +
                    jitter

                rawCandidates += Candidate(r.cKey, r.track, r.artistKey, r.albumKey, total, fresh = r.playCount == 0)
            }

            val lambda = 0.72
            val pool = rawCandidates.sortedByDescending { it.relevance }.take(180).toMutableList()
            val selected = ArrayList<Candidate>(limit.coerceAtMost(pool.size))
            val artistCounts = HashMap<String, Int>()

            val freshAvailable = pool.count { it.fresh }
            val freshTarget = if (freshAvailable >= limit / 4) 0.4 else freshAvailable.toDouble() / limit.coerceAtLeast(1)
            var freshPicked = 0

            while (selected.size < limit && pool.isNotEmpty()) {
                var bestIdx = 0
                var bestMmr = Double.NEGATIVE_INFINITY
                val lastArtist = selected.lastOrNull()?.artistKey

                for (i in pool.indices) {
                    val cand = pool[i]
                    val maxSim = if (selected.isEmpty()) 0.0 else selected.maxOf { prev ->
                        var sim = 0.0
                        if (cand.artistKey.isNotBlank() && cand.artistKey == prev.artistKey) sim += 0.75
                        if (cand.albumKey.isNotBlank() && cand.albumKey == prev.albumKey) sim += 0.25
                        if (cand.track.source == prev.track.source) sim += 0.08
                        sim.coerceAtMost(1.0)
                    }

                    val consecutivePenalty = if (lastArtist != null && lastArtist == cand.artistKey) 0.45 else 0.0
                    val repeatArtistPenalty = (artistCounts[cand.artistKey] ?: 0) * 0.14
                    val want = freshTarget * (selected.size + 1) - freshPicked
                    val mixBias = if (cand.fresh) (want * 0.35).coerceIn(-0.25, 0.25) else (-want * 0.2).coerceIn(-0.15, 0.15)
                    val mmr = lambda * cand.relevance - (1.0 - lambda) * maxSim - consecutivePenalty - repeatArtistPenalty + mixBias
                    if (mmr > bestMmr) {
                        bestMmr = mmr
                        bestIdx = i
                    }
                }
                val chosen = pool.removeAt(bestIdx)
                selected += chosen
                if (chosen.fresh) freshPicked++
                artistCounts[chosen.artistKey] = (artistCounts[chosen.artistKey] ?: 0) + 1
            }

            selected.map { it.track }
        }
    }

    suspend fun topArtistNames(limit: Int = 4): List<String> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val db = dbHelper.readableDatabase
            val scored = ArrayList<Pair<String, Double>>()
            db.rawQuery("SELECT artist_key, ewma_score, last_updated_at FROM artist_affinity", null).use { c ->
                while (c.moveToNext()) scored += c.getString(0) to decayed(c.getDouble(1), c.getLong(2), now)
            }
            scored.filter { it.second > 0.5 && it.first.isNotBlank() }.sortedByDescending { it.second }.take(limit).mapNotNull { (key, _) ->
                db.rawQuery("SELECT track_json FROM song_affinity WHERE artist_key = ? LIMIT 1", arrayOf(key)).use { c ->
                    if (!c.moveToFirst()) null
                    else runCatching { json.decodeFromString(Track.serializer(), c.getString(0)) }.getOrNull()
                        ?.artists?.firstOrNull { TrackIdentity.primaryArtistKey(listOf(it)) == key }?.name
                }
            }
        }
    }

    fun cachedDailySmartPlaylist(date: String = LocalDate.now().toString()): List<Track>? =
        loadCachedList("daily_smart:$date")

    suspend fun dailySmartPlaylist(
        allowedSources: Set<Source>,
        playbackPriority: List<Source>,
        forceRefresh: Boolean = false,
        fallbackSeeds: List<Track> = emptyList(),
    ): List<Track> = withContext(Dispatchers.IO) {
        if (fallbackSeeds.isNotEmpty()) ingestCandidates(fallbackSeeds, baselineBoost = 0.3)
        val today = LocalDate.now().toString()
        val cacheKey = "daily_smart:$today"
        if (!forceRefresh) {
            val cached = loadCachedList(cacheKey)?.filter { it.source in allowedSources }
            if (!cached.isNullOrEmpty() && cached.size >= 8) return@withContext cached
        }
        val generated = generateRecommendations(
            limit = 30,
            seedTrack = null,
            allowedSources = allowedSources,
            playbackPriority = playbackPriority,
            cooldownHours = 6.0,
            exploreWeight = 0.24,
        )
        val result = if (generated.isNotEmpty()) generated else fallbackSeeds.filter { it.source in allowedSources }.take(30)
        if (result.isNotEmpty()) saveCachedList(cacheKey, result, fingerprint = "${result.size}")
        result
    }

    fun cachedHeartModePlaylist(): List<Track>? = loadCachedList("heart_mode")

    suspend fun heartModePlaylist(
        seedTrack: Track?,
        allowedSources: Set<Source>,
        playbackPriority: List<Source>,
        forceRefresh: Boolean = false,
    ): List<Track> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            val cached = loadCachedList("heart_mode")?.filter { it.source in allowedSources }
            if (!cached.isNullOrEmpty() && cached.size >= 10) return@withContext cached
        }
        val generated = generateRecommendations(
            limit = 40,
            seedTrack = seedTrack,
            allowedSources = allowedSources,
            playbackPriority = playbackPriority,
            cooldownHours = 2.0,
            exploreWeight = 0.28,
        )
        if (generated.isNotEmpty()) saveCachedList("heart_mode", generated, fingerprint = seedTrack?.key.orEmpty())
        generated
    }

    fun getDailyPlatformArchive(date: String): List<Track>? = synchronized(lock) {
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT tracks_json FROM daily_platform_archive WHERE date_key = ?", arrayOf(date)).use { c ->
            if (!c.moveToFirst()) return null
            runCatching { json.decodeFromString(trackListSer, c.getString(0)) }.getOrNull()
        }
    }

    suspend fun getOrUpdateDailyPlatformArchive(
        freshTracks: List<Track>,
        date: String = LocalDate.now().toString(),
    ): List<Track> = withContext(Dispatchers.IO) {
        val deduped = freshTracks.distinctBy { TrackIdentity.canonicalKey(it) }
        if (deduped.isEmpty()) return@withContext getDailyPlatformArchive(date).orEmpty()

        val freshByKey = deduped.associateBy { TrackIdentity.canonicalKey(it) }
        val newHash = freshByKey.keys.sorted().joinToString("|")

        val finalOrder = synchronized(lock) {
            val db = dbHelper.writableDatabase
            var existingHash: String? = null
            var existingJson: String? = null
            db.rawQuery("SELECT content_hash, tracks_json FROM daily_platform_archive WHERE date_key = ?", arrayOf(date)).use { c ->
                if (c.moveToFirst()) {
                    existingHash = c.getString(0)
                    existingJson = c.getString(1)
                }
            }
            val existingList = existingJson?.let { runCatching { json.decodeFromString(trackListSer, it) }.getOrNull() }
            if (existingList != null && existingHash == newHash) {
                return@synchronized existingList
            }

            val updated = if (existingList != null && existingList.isNotEmpty()) {
                val kept = existingList.mapNotNull { freshByKey[TrackIdentity.canonicalKey(it)] }.toMutableList()
                val keptKeys = kept.map { TrackIdentity.canonicalKey(it) }.toHashSet()
                val added = deduped.filter { TrackIdentity.canonicalKey(it) !in keptKeys }
                kept.addAll(added)
                kept
            } else {
                deduped
            }

            val cv = ContentValues().apply {
                put("date_key", date)
                put("tracks_json", json.encodeToString(trackListSer, updated))
                put("content_hash", newHash)
                put("updated_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict("daily_platform_archive", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            updated
        }
        _archivesVersion.value++
        finalOrder
    }

    suspend fun listDailyPlatformArchives(): List<DailyArchiveSummary> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = dbHelper.readableDatabase
            val out = ArrayList<DailyArchiveSummary>()
            db.rawQuery("SELECT date_key, tracks_json FROM daily_platform_archive ORDER BY date_key DESC", null).use { c ->
                while (c.moveToNext()) {
                    val date = c.getString(0)
                    val list = runCatching { json.decodeFromString(trackListSer, c.getString(1)) }.getOrNull().orEmpty()
                    if (list.isNotEmpty()) {
                        out += DailyArchiveSummary(date, list.size, list.firstOrNull { it.coverUrl != null }?.coverUrl)
                    }
                }
            }
            out
        }
    }

    fun reloadAfterRestore() {
        _seaLibraryIds.value = loadSeaLibraryIdsSync()
        _archivesVersion.value++
        _statsVersion.value++
    }

    fun isSeaLibraryPlaylist(playlistId: String): Boolean = playlistId in _seaLibraryIds.value

    suspend fun toggleSeaLibraryPlaylist(playlistId: String): Boolean = withContext(Dispatchers.IO) {
        val added = synchronized(lock) {
            val db = dbHelper.writableDatabase
            val exists = db.rawQuery("SELECT 1 FROM sea_shuffle_playlists WHERE playlist_id = ?", arrayOf(playlistId)).use { it.moveToFirst() }
            if (exists) {
                db.delete("sea_shuffle_playlists", "playlist_id = ?", arrayOf(playlistId))
                false
            } else {
                val cv = ContentValues().apply {
                    put("playlist_id", playlistId)
                    put("added_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict("sea_shuffle_playlists", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                true
            }
        }
        _seaLibraryIds.value = loadSeaLibraryIdsSync()
        added
    }

    private fun loadSeaLibraryIdsSync(): Set<String> = synchronized(lock) {
        runCatching {
            val db = dbHelper.readableDatabase
            val set = LinkedHashSet<String>()
            db.rawQuery("SELECT playlist_id FROM sea_shuffle_playlists", null).use { c ->
                while (c.moveToNext()) set += c.getString(0)
            }
            set
        }.getOrDefault(emptySet())
    }

    private fun upsertSongIncremental(
        db: android.database.sqlite.SQLiteDatabase,
        track: Track,
        cKey: String,
        aKey: String,
        albKey: String,
        deltaScore: Double,
        playDelta: Int,
        completeDelta: Int,
        skipDelta: Int,
        listenDeltaMs: Long,
        bucket: Int,
        now: Long,
        likedOverride: Int?,
        updateLastPlayed: Boolean,
    ) {
        var exists = false
        var score = 0.0
        var plays = 0
        var completes = 0
        var skips = 0
        var totalMs = 0L
        var lastPlayed = 0L
        var lastUpdated = now
        val b = DoubleArray(4)
        var liked = 0
        var variants = "{}"

        db.rawQuery(
            """
            SELECT ewma_score, play_count, complete_count, skip_count, total_listen_ms,
                   last_played_at, last_updated_at, time_b0, time_b1, time_b2, time_b3, is_liked, variants_json
            FROM song_affinity WHERE canonical_key = ?
            """.trimIndent(),
            arrayOf(cKey),
        ).use { c ->
            if (c.moveToFirst()) {
                exists = true
                score = c.getDouble(0)
                plays = c.getInt(1)
                completes = c.getInt(2)
                skips = c.getInt(3)
                totalMs = c.getLong(4)
                lastPlayed = c.getLong(5)
                lastUpdated = c.getLong(6)
                b[0] = c.getDouble(7)
                b[1] = c.getDouble(8)
                b[2] = c.getDouble(9)
                b[3] = c.getDouble(10)
                liked = c.getInt(11)
                variants = c.getString(12) ?: "{}"
            }
        }

        val decayedScore = if (exists) decayed(score, lastUpdated, now) else 0.0
        val nextScore = (decayedScore + deltaScore).coerceIn(-12.0, 40.0)
        for (i in 0..3) b[i] = if (exists) decayed(b[i], lastUpdated, now) else 0.0
        if (deltaScore > 0.0) b[bucket] = (b[bucket] + deltaScore * 0.5).coerceAtMost(20.0)

        val cv = ContentValues().apply {
            put("canonical_key", cKey)
            put("ewma_score", nextScore)
            put("play_count", plays + playDelta)
            put("complete_count", completes + completeDelta)
            put("skip_count", skips + skipDelta)
            put("total_listen_ms", totalMs + listenDeltaMs)
            put("last_played_at", if (updateLastPlayed) now else lastPlayed)
            put("last_updated_at", now)
            put("time_b0", b[0])
            put("time_b1", b[1])
            put("time_b2", b[2])
            put("time_b3", b[3])
            put("is_liked", likedOverride ?: liked)
            put("artist_key", aKey)
            put("album_key", albKey)
            put("track_json", json.encodeToString(Track.serializer(), track))
            put("variants_json", mergeVariantJson(variants, track))
        }
        if (exists) {
            db.update("song_affinity", cv, "canonical_key = ?", arrayOf(cKey))
        } else {
            db.insert("song_affinity", null, cv)
        }
    }

    private fun upsertArtistIncremental(
        db: android.database.sqlite.SQLiteDatabase,
        artistKey: String,
        displayName: String,
        coverUrl: String?,
        deltaScore: Double,
        playDelta: Int,
        skipDelta: Int,
        listenDeltaMs: Long,
        now: Long,
    ) {
        if (artistKey.isBlank() || artistKey == "unknown") return
        var exists = false
        var score = 0.0
        var plays = 0
        var skips = 0
        var totalMs = 0L
        var lastUpdated = now
        var existingCover: String? = null
        db.rawQuery(
            "SELECT ewma_score, play_count, skip_count, total_listen_ms, last_updated_at, cover_url FROM artist_affinity WHERE artist_key = ?",
            arrayOf(artistKey),
        ).use { c ->
            if (c.moveToFirst()) {
                exists = true
                score = c.getDouble(0)
                plays = c.getInt(1)
                skips = c.getInt(2)
                totalMs = c.getLong(3)
                lastUpdated = c.getLong(4)
                existingCover = c.getString(5)
            }
        }
        val nextScore = ((if (exists) decayed(score, lastUpdated, now) else 0.0) + deltaScore).coerceIn(-10.0, 50.0)
        val cv = ContentValues().apply {
            put("artist_key", artistKey)
            put("display_name", displayName)
            put("cover_url", coverUrl ?: existingCover)
            put("ewma_score", nextScore)
            put("play_count", plays + playDelta)
            put("skip_count", skips + skipDelta)
            put("total_listen_ms", totalMs + listenDeltaMs)
            put("last_updated_at", now)
        }
        if (exists) db.update("artist_affinity", cv, "artist_key = ?", arrayOf(artistKey))
        else db.insert("artist_affinity", null, cv)
    }

    private fun upsertAlbumIncremental(
        db: android.database.sqlite.SQLiteDatabase,
        albumKey: String,
        displayName: String,
        artistName: String,
        coverUrl: String?,
        deltaScore: Double,
        playDelta: Int,
        listenDeltaMs: Long,
        now: Long,
    ) {
        var exists = false
        var score = 0.0
        var plays = 0
        var totalMs = 0L
        var lastUpdated = now
        var existingCover: String? = null
        db.rawQuery(
            "SELECT ewma_score, play_count, total_listen_ms, last_updated_at, cover_url FROM album_affinity WHERE album_key = ?",
            arrayOf(albumKey),
        ).use { c ->
            if (c.moveToFirst()) {
                exists = true
                score = c.getDouble(0)
                plays = c.getInt(1)
                totalMs = c.getLong(2)
                lastUpdated = c.getLong(3)
                existingCover = c.getString(4)
            }
        }
        val nextScore = ((if (exists) decayed(score, lastUpdated, now) else 0.0) + deltaScore).coerceIn(-10.0, 40.0)
        val cv = ContentValues().apply {
            put("album_key", albumKey)
            put("display_name", displayName)
            put("artist_name", artistName)
            put("cover_url", coverUrl ?: existingCover)
            put("ewma_score", nextScore)
            put("play_count", plays + playDelta)
            put("total_listen_ms", totalMs + listenDeltaMs)
            put("last_updated_at", now)
        }
        if (exists) db.update("album_affinity", cv, "album_key = ?", arrayOf(albumKey))
        else db.insert("album_affinity", null, cv)
    }

    private fun upsertTransition(
        db: android.database.sqlite.SQLiteDatabase,
        fromKey: String,
        toKey: String,
        delta: Double,
        now: Long,
    ) {
        var exists = false
        var w = 0.0
        var lastUpdated = now
        db.rawQuery(
            "SELECT weight, last_updated_at FROM transitions WHERE from_key = ? AND to_key = ?",
            arrayOf(fromKey, toKey),
        ).use { c ->
            if (c.moveToFirst()) {
                exists = true
                w = c.getDouble(0)
                lastUpdated = c.getLong(1)
            }
        }
        val next = ((if (exists) decayed(w, lastUpdated, now) else 0.0) + delta).coerceAtMost(20.0)
        val cv = ContentValues().apply {
            put("from_key", fromKey)
            put("to_key", toKey)
            put("weight", next)
            put("last_updated_at", now)
        }
        if (exists) db.update("transitions", cv, "from_key = ? AND to_key = ?", arrayOf(fromKey, toKey))
        else db.insert("transitions", null, cv)
    }

    private fun mergeVariantJson(existingJson: String, track: Track): String {
        val map = runCatching { json.decodeFromString(variantMapSer, existingJson).toMutableMap() }
            .getOrDefault(LinkedHashMap())
        map[track.source.name] = track
        return json.encodeToString(variantMapSer, map)
    }

    private fun pickBestVariant(
        variantsJson: String?,
        fallback: Track,
        allowedSources: Set<Source>,
        priority: List<Source>,
    ): Track? {
        val map = variantsJson?.let { runCatching { json.decodeFromString(variantMapSer, it) }.getOrNull() }.orEmpty()
        for (src in priority) {
            if (src !in allowedSources) continue
            map[src.name]?.let { return it }
        }
        return if (fallback.source in allowedSources) fallback else map.values.firstOrNull { it.source in allowedSources }
    }

    private fun loadCachedList(key: String): List<Track>? = synchronized(lock) {
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT tracks_json FROM recommendation_cache WHERE cache_key = ?", arrayOf(key)).use { c ->
            if (!c.moveToFirst()) return null
            runCatching { json.decodeFromString(trackListSer, c.getString(0)) }.getOrNull()
        }
    }

    private fun saveCachedList(key: String, tracks: List<Track>, fingerprint: String) = synchronized(lock) {
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("cache_key", key)
            put("tracks_json", json.encodeToString(trackListSer, tracks))
            put("updated_at", System.currentTimeMillis())
            put("fingerprint", fingerprint)
        }
        db.insertWithOnConflict("recommendation_cache", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun decayed(value: Double, updatedAt: Long, now: Long): Double {
        if (updatedAt <= 0L || now <= updatedAt) return value
        val days = (now - updatedAt) / 86_400_000.0
        return value * 0.5.pow(days / HALF_LIFE_DAYS)
    }

    companion object {
        private const val HALF_LIFE_DAYS = 14.0
    }
}
