package app.qsmusic.core.data.library

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryCache @Inject constructor(@ApplicationContext context: Context) :
    SQLiteOpenHelper(context, "library-cache.db", null, 1) {
    private val json = Json { ignoreUnknownKeys = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE snapshots(bucket TEXT PRIMARY KEY, updated INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE entries(bucket TEXT, seq INTEGER, item TEXT, payload TEXT, PRIMARY KEY(bucket,seq))")
        db.execSQL("CREATE INDEX by_item ON entries(bucket,item)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private suspend fun <T> io(block: () -> T): T? = withContext(Dispatchers.IO) {
        try { block() } catch (e: Exception) {
            android.util.Log.w("LibraryCache", "Cache unavailable", e)
            null
        }
    }

    private inline fun <T> write(
        bucket: String, rows: Iterable<T>, key: (T) -> String, encode: (T) -> String,
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("entries", "bucket=?", arrayOf(bucket))
            db.compileStatement("INSERT INTO entries VALUES(?,?,?,?)").use { stmt ->
                stmt.bindString(1, bucket)
                rows.forEachIndexed { index, row ->
                    stmt.bindLong(2, index.toLong())
                    stmt.bindString(3, key(row))
                    stmt.bindString(4, encode(row))
                    stmt.executeInsert()
                }
            }
            db.execSQL("INSERT OR REPLACE INTO snapshots VALUES(?,?)", arrayOf<Any>(bucket, System.currentTimeMillis()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    // Keep account lists, likes and local playlists. Only discard rebuildable remote
    // track snapshots and recommendations; report payload bytes, not SQLite file length.
    internal fun snapshotBytes(cutoff: Long?): Long {
        val db = writableDatabase
        val eligible = "(bucket GLOB 'recommend:*' OR (bucket GLOB 'tracks:*' AND bucket NOT GLOB 'tracks:Local:*'))"
        var removed = 0
        if (cutoff != null && cutoff > 0L) {
            db.beginTransaction()
            try {
                val where = "$eligible AND updated < ?"
                val args = arrayOf(cutoff.toString())
                db.delete("entries", "bucket IN (SELECT bucket FROM snapshots WHERE $where)", args)
                removed = db.delete("snapshots", where, args)
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        if (removed > 0) {
            // Reuse free pages when space is tight: VACUUM itself needs a working copy.
            val file = java.io.File(db.path ?: error("Missing library path"))
            if (file.length() >= 1_048_576L && file.usableSpace > file.length() * 2 + 64L * 1024 * 1024) {
                runCatching { db.execSQL("VACUUM") }
            }
        }
        return android.database.DatabaseUtils.longForQuery(db,
            "SELECT coalesce(sum(length(CAST(payload AS BLOB))),0) FROM entries WHERE $eligible", null)
    }

    private fun <T> read(bucket: String, decode: (String) -> T): List<T>? {
        val db = readableDatabase
        if (app.qsmusic.core.data.offline.isRebuildableBucket(bucket) && !db.isReadOnly) {
            val now = System.currentTimeMillis()
            db.execSQL("UPDATE snapshots SET updated=? WHERE bucket=? AND updated<?",
                arrayOf<Any>(now, bucket, now - 3_600_000L))
        }
        db.rawQuery("SELECT e.payload FROM snapshots s LEFT JOIN entries e ON s.bucket=e.bucket WHERE s.bucket=? ORDER BY e.seq", arrayOf(bucket)).use {
            if (!it.moveToFirst()) return null
            val rows = mutableListOf<T>()
            do { if (!it.isNull(0)) rows.add(decode(it.getString(0))) } while (it.moveToNext())
            return rows
        }
    }

    suspend fun saveLists(bucket: String, lists: List<Playlist>) = io {
        write(bucket, lists, { it.id }) { json.encodeToString(Playlist.serializer(), it) }
    }
    suspend fun lists(bucket: String) = io { read(bucket) { json.decodeFromString(Playlist.serializer(), it) } }
    suspend fun saveTracks(bucket: String, tracks: List<Track>) = io {
        write(bucket, tracks, { it.key }) { json.encodeToString(Track.serializer(), it) }
    }
    suspend fun tracks(bucket: String) = io { read(bucket) { json.decodeFromString(Track.serializer(), it) } }

    suspend fun updateTrack(bucket: String, track: Track) = io {
        writableDatabase.execSQL("UPDATE entries SET payload=? WHERE bucket=? AND item=?",
            arrayOf(json.encodeToString(Track.serializer(), track), bucket, track.key))
    }

    suspend fun liked(account: String) = io {
        readableDatabase.rawQuery("SELECT item FROM entries WHERE bucket=?", arrayOf("likes:$account")).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
    }.orEmpty()

    suspend fun replaceLikes(account: String, keys: Set<String>) = io {
        write("likes:$account", keys, { it }) { "" }
    }

    suspend fun changeLikes(account: String, changes: Map<String, Boolean>) = io {
        val db = writableDatabase
        val bucket = "likes:$account"
        db.beginTransaction()
        try {
            changes.forEach { (id, liked) ->
                db.delete("entries", "bucket=? AND item=?", arrayOf(bucket, id))
                if (liked) db.execSQL("INSERT INTO entries SELECT ?,coalesce(max(seq),-1)+1,?,'' FROM entries WHERE bucket=?",
                    arrayOf(bucket, id, bucket))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    suspend fun invalidate(bucket: String) = io {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("snapshots", "bucket=?", arrayOf(bucket))
            db.delete("entries", "bucket=?", arrayOf(bucket))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
