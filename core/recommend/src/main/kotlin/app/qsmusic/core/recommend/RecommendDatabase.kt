package app.qsmusic.core.recommend

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RecommendDatabase @Inject constructor(
    @ApplicationContext context: Context,
) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE song_affinity (
                canonical_key TEXT PRIMARY KEY,
                ewma_score REAL NOT NULL DEFAULT 0.0,
                play_count INTEGER NOT NULL DEFAULT 0,
                complete_count INTEGER NOT NULL DEFAULT 0,
                skip_count INTEGER NOT NULL DEFAULT 0,
                impression_count INTEGER NOT NULL DEFAULT 0,
                total_listen_ms INTEGER NOT NULL DEFAULT 0,
                last_played_at INTEGER NOT NULL DEFAULT 0,
                last_updated_at INTEGER NOT NULL DEFAULT 0,
                time_b0 REAL NOT NULL DEFAULT 0.0,
                time_b1 REAL NOT NULL DEFAULT 0.0,
                time_b2 REAL NOT NULL DEFAULT 0.0,
                time_b3 REAL NOT NULL DEFAULT 0.0,
                is_liked INTEGER NOT NULL DEFAULT 0,
                artist_key TEXT NOT NULL DEFAULT '',
                album_key TEXT NOT NULL DEFAULT '',
                track_json TEXT NOT NULL,
                variants_json TEXT NOT NULL DEFAULT '{}'
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_song_artist ON song_affinity(artist_key)")
        db.execSQL("CREATE INDEX idx_song_score ON song_affinity(ewma_score DESC)")

        db.execSQL(
            """
            CREATE TABLE artist_affinity (
                artist_key TEXT PRIMARY KEY,
                display_name TEXT NOT NULL,
                cover_url TEXT,
                ewma_score REAL NOT NULL DEFAULT 0.0,
                play_count INTEGER NOT NULL DEFAULT 0,
                skip_count INTEGER NOT NULL DEFAULT 0,
                total_listen_ms INTEGER NOT NULL DEFAULT 0,
                last_updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE album_affinity (
                album_key TEXT PRIMARY KEY,
                display_name TEXT NOT NULL,
                artist_name TEXT NOT NULL DEFAULT '',
                cover_url TEXT,
                ewma_score REAL NOT NULL DEFAULT 0.0,
                play_count INTEGER NOT NULL DEFAULT 0,
                total_listen_ms INTEGER NOT NULL DEFAULT 0,
                last_updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE transitions (
                from_key TEXT NOT NULL,
                to_key TEXT NOT NULL,
                weight REAL NOT NULL DEFAULT 0.0,
                last_updated_at INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (from_key, to_key)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_trans_from ON transitions(from_key)")

        db.execSQL(
            """
            CREATE TABLE listen_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                canonical_key TEXT NOT NULL,
                source TEXT NOT NULL,
                track_id TEXT NOT NULL,
                title TEXT NOT NULL,
                artist_key TEXT NOT NULL,
                artist_name TEXT NOT NULL,
                album_key TEXT NOT NULL DEFAULT '',
                album_name TEXT NOT NULL DEFAULT '',
                cover_url TEXT,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                listened_ms INTEGER NOT NULL DEFAULT 0,
                completed INTEGER NOT NULL DEFAULT 0,
                skipped_early INTEGER NOT NULL DEFAULT 0,
                time_bucket INTEGER NOT NULL DEFAULT 0,
                played_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_events_time ON listen_events(played_at DESC)")
        db.execSQL("CREATE INDEX idx_events_source ON listen_events(source)")
        db.execSQL("CREATE INDEX idx_events_artist ON listen_events(artist_key)")
        db.execSQL("CREATE INDEX idx_events_album ON listen_events(album_key)")

        db.execSQL(
            """
            CREATE TABLE recommendation_cache (
                cache_key TEXT PRIMARY KEY,
                tracks_json TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                fingerprint TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE daily_platform_archive (
                date_key TEXT PRIMARY KEY,
                tracks_json TEXT NOT NULL,
                content_hash TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE sea_shuffle_playlists (
                playlist_id TEXT PRIMARY KEY,
                added_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    companion object {
        private const val DB_NAME = "qsmusic_recommend.db"
        private const val DB_VERSION = 1
    }
}
