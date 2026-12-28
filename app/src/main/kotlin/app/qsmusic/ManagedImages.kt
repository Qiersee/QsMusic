package app.qsmusic

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import coil3.disk.DiskCache
import okio.ByteString.Companion.encodeUtf8

/** Only opaque handles are stored. Never persist cover URLs, signed parameters or user IDs here. */
internal class ManagedImages(context: Context, private val disk: DiskCache) : DiskCache by disk {
    private val index = object : SQLiteOpenHelper(context, "image-access.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE access_times(id TEXT PRIMARY KEY, seen INTEGER NOT NULL)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private fun handle(key: String) = "qs-img-" + key.encodeUtf8().sha256().hex()

    private val recent = android.util.LruCache<String, Long>(512)

    private fun touch(id: String) {
        // Index failure must not prevent playback or displaying covers.
        runCatching {
            val now = System.currentTimeMillis()
            if (recent.get(id)?.let { now - it in 0 until 3_600_000L } == true) return
            index.writableDatabase.execSQL(
                "INSERT OR REPLACE INTO access_times SELECT ?,? WHERE NOT EXISTS " +
                    "(SELECT 1 FROM access_times WHERE id=? AND seen>?)",
                arrayOf<Any>(id, now, id, now - 3_600_000L),
            )
            recent.put(id, now)
        }
    }

    @Synchronized
    override fun openSnapshot(key: String): DiskCache.Snapshot? {
        val id = handle(key)
        val snapshot = disk.openSnapshot(id)
        if (snapshot != null) touch(id)
        // Keep pre-upgrade entries usable offline. Legacy keys age out under Coil's own LRU.
        return snapshot ?: disk.openSnapshot(key)
    }

    @Synchronized
    override fun openEditor(key: String): DiskCache.Editor? {
        val id = handle(key)
        return disk.openEditor(id)?.also { touch(id) }
    }

    @Synchronized
    override fun remove(key: String): Boolean {
        val id = handle(key)
        recent.remove(id)
        val removed = disk.remove(id)
        runCatching { index.writableDatabase.delete("access_times", "id=?", arrayOf(id)) }
        return disk.remove(key) || removed
    }

    @Synchronized
    override fun clear() {
        recent.evictAll()
        disk.clear()
        index.writableDatabase.delete("access_times", null, null)
    }

    fun maintain(cutoff: Long?): Long {
        when {
            cutoff == Long.MAX_VALUE -> clear()
            cutoff != null -> {
                // Recheck each candidate under the same lock as a read. Do not hold the
                // loader lock for an entire directory scan, or touch unrelated LRU entries.
                val db = index.writableDatabase
                // With expiry disabled, only forget entries already evicted by the disk LRU.
                val before = if (cutoff == 0L) System.currentTimeMillis() - 90L * 86_400_000L else cutoff
                val args = arrayOf(before.toString())
                val stale = db.rawQuery("SELECT id FROM access_times WHERE seen<?", args).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
                }
                stale.forEach { id ->
                    synchronized(this) {
                        if (cutoff == 0L && disk.openSnapshot(id)?.use { true } == true) return@synchronized
                        if (db.delete("access_times", "id=? AND seen<?", arrayOf(id, args[0])) > 0) {
                            recent.remove(id)
                            if (cutoff != 0L) disk.remove(id)
                        }
                    }
                }
            }
        }
        return disk.size
    }
}
