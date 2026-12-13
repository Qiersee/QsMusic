package app.qsmusic.core.data.backup

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

// Only data values travel in the archive. Table and column names come from the installed app.
internal object ListeningBackup {
    private val tables = listOf(
        "song_affinity", "artist_affinity", "album_affinity", "transitions",
        "listen_events", "daily_platform_archive", "sea_shuffle_playlists",
    )
    private const val MAGIC = 0x51534d01
    private const val MAX_TEXT = 2 * 1024 * 1024

    fun write(db: SQLiteDatabase, file: File) {
        db.beginTransactionNonExclusive()
        try {
            DataOutputStream(file.outputStream().buffered()).use { out ->
                out.writeInt(MAGIC)
                for (table in tables) db.query(table, null, null, null, null, null, null).use { rows ->
                    out.writeUTF(rows.columnNames.joinToString(","))
                    out.writeInt(rows.count)
                    while (rows.moveToNext()) {
                        for (i in 0 until rows.columnCount) {
                            val type = rows.getType(i)
                            out.writeByte(type)
                            when (type) {
                                Cursor.FIELD_TYPE_NULL -> Unit
                                Cursor.FIELD_TYPE_INTEGER -> out.writeLong(rows.getLong(i))
                                Cursor.FIELD_TYPE_FLOAT -> out.writeDouble(rows.getDouble(i))
                                Cursor.FIELD_TYPE_STRING -> {
                                    val bytes = rows.getString(i).encodeToByteArray()
                                    require(bytes.size <= MAX_TEXT)
                                    out.writeInt(bytes.size)
                                    out.write(bytes)
                                }
                                else -> error("Unsupported column")
                            }
                        }
                        require(out.size().toLong() <= BackupArchive.MAX_BYTES)
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun restore(db: SQLiteDatabase, file: File, applyLocal: () -> Unit) {
        db.beginTransaction()
        try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                require(input.readInt() == MAGIC)
                for (table in tables) {
                    val schema = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                        buildList { while (c.moveToNext()) add(c.getString(1) to c.getString(2)) }
                    }
                    require(input.readUTF() == schema.joinToString(",") { it.first })
                    val count = input.readInt()
                    require(count in 0..1_500_000)
                    db.delete(table, null, null)
                    val args = schema.joinToString(",") { "?" }
                    db.compileStatement("INSERT INTO $table VALUES ($args)").use { statement ->
                        repeat(count) {
                            for ((i, col) in schema.withIndex()) {
                                val key = i + 1
                                when (input.readUnsignedByte()) {
                                    Cursor.FIELD_TYPE_NULL -> {
                                        require(col.first == "cover_url")
                                        statement.bindNull(key)
                                    }
                                    Cursor.FIELD_TYPE_INTEGER -> {
                                        require(col.second == "INTEGER" || col.second == "REAL")
                                        val value = input.readLong()
                                        if (col.first == "id") require(value in 1 until Long.MAX_VALUE)
                                        statement.bindLong(key, value)
                                    }
                                    Cursor.FIELD_TYPE_FLOAT -> {
                                        require(col.second == "REAL")
                                        statement.bindDouble(key, input.readDouble().also { require(it.isFinite()) })
                                    }
                                    Cursor.FIELD_TYPE_STRING -> {
                                        require(col.second == "TEXT")
                                        val length = input.readInt()
                                        require(length in 0..MAX_TEXT)
                                        val value = ByteArray(length).also { input.readFully(it) }.decodeToString(throwOnInvalidSequence = true)
                                        statement.bindString(key, value)
                                    }
                                    else -> error("Unsupported column")
                                }
                            }
                            statement.executeInsert()
                        }
                    }
                }
                require(input.read() == -1)
            }
            db.delete("recommendation_cache", null, null)
            applyLocal()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
