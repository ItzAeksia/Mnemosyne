package io.github.itzaeksia.mnemosyne.test

import android.content.Context
import io.github.itzaeksia.mnemosyne.core.NearWords
import io.github.itzaeksia.mnemosyne.security.AndroidKeystoreKeyWrapper
import io.github.itzaeksia.mnemosyne.security.DatabaseKeyStore
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Row(val id: Long, val screenshot: Boolean, val tall: Boolean)

/** One go at finding a known picture. [ranks] is where it came for each way of searching, or 0 if it didn't. */
class Go(val shows: Boolean, val ranks: Map<String, Int>)

/** Everything the test keeps, in an encrypted database like the real app's. */
class Store(context: Context, name: String = "test.db") {
    private val file: File = context.getDatabasePath(name)
    val db: SQLiteDatabase
    val openMs: Long

    init {
        System.loadLibrary("sqlcipher")
        file.parentFile?.mkdirs()
        val key = DatabaseKeyStore(context.noBackupFilesDir, AndroidKeystoreKeyWrapper("mnemosyne-test")).getOrCreate()
        val started = System.nanoTime()
        db = SQLiteDatabase.openOrCreateDatabase(file.path, key, null, null, null)
        db.enableWriteAheadLogging()
        listOf(
            "CREATE TABLE IF NOT EXISTS pics(id INTEGER PRIMARY KEY, shot INTEGER, tall INTEGER, dark INTEGER, readMs INTEGER, lines INTEGER, words INTEGER, trust REAL, failed TEXT)",
            "CREATE VIRTUAL TABLE IF NOT EXISTS said USING fts5(t, tokenize='unicode61 remove_diacritics 2')",
            "CREATE VIRTUAL TABLE IF NOT EXISTS known USING fts5vocab(said, 'row')",
            "CREATE TABLE IF NOT EXISTS seen(model TEXT, pic INTEGER, v BLOB, ms INTEGER, failed TEXT, PRIMARY KEY(model, pic))",
            "CREATE TABLE IF NOT EXISTS goes(n INTEGER PRIMARY KEY, pic INTEGER, shows INTEGER, way TEXT, place INTEGER)",
            "CREATE TABLE IF NOT EXISTS facts(k TEXT PRIMARY KEY, v TEXT)",
        ).forEach { db.execSQL(it) }
        openMs = (System.nanoTime() - started) / 1_000_000
    }

    fun close() = db.close()

    fun <T> rows(sql: String, vararg args: Any, read: (android.database.Cursor) -> T): List<T> = db.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { c ->
        buildList { while (c.moveToNext()) add(read(c)) }
    }

    fun number(sql: String, vararg args: Any): Double = rows(sql, *args) { if (it.isNull(0)) 0.0 else it.getDouble(0) }.firstOrNull() ?: 0.0

    fun clear() = listOf("pics", "said", "seen", "goes", "facts").forEach { db.execSQL("DELETE FROM $it") }

    fun choose(found: List<Found>) {
        clear()
        together { found.forEach { db.execSQL("INSERT OR IGNORE INTO pics(id, shot, tall) VALUES(?, ?, ?)", arrayOf<Any>(it.id, if (it.screenshot) 1 else 0, if (it.tall) 1 else 0)) } }
    }

    private fun together(work: () -> Unit) {
        db.beginTransaction()
        try { work(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    fun pics(where: String = "1") = rows("SELECT id, shot, tall FROM pics WHERE $where ORDER BY id") { Row(it.getLong(0), it.getInt(1) == 1, it.getInt(2) == 1) }

    fun read(id: Long, text: String, dark: Boolean, ms: Long, lines: Int, trust: Double) = together {
        db.execSQL("DELETE FROM said WHERE rowid = ?", arrayOf<Any>(id))
        db.execSQL("INSERT INTO said(rowid, t) VALUES(?, ?)", arrayOf<Any>(id, text))
        db.execSQL("UPDATE pics SET dark = ?, readMs = ?, lines = ?, words = ?, trust = ?, failed = NULL WHERE id = ?", arrayOf<Any>(if (dark) 1 else 0, ms, lines, NearWords.split(text).size, trust, id))
    }

    /** Only the kind of error is kept, never the picture's name. */
    fun couldNotRead(id: Long, error: Throwable) = db.execSQL("UPDATE pics SET failed = ? WHERE id = ?", arrayOf<Any>(error.javaClass.simpleName, id))

    fun saw(model: String, id: Long, vector: FloatArray?, ms: Long, error: Throwable? = null) {
        val bytes = ByteBuffer.allocate((vector?.size ?: 0) * 4).order(ByteOrder.LITTLE_ENDIAN).also { b -> vector?.forEach { b.putFloat(it) } }.array()
        db.execSQL("INSERT OR REPLACE INTO seen VALUES(?, ?, ?, ?, ?)", arrayOf<Any?>(model, id, bytes, ms, error?.javaClass?.simpleName))
    }

    fun vectors(model: String): List<Pair<Long, FloatArray>> = rows("SELECT pic, v FROM seen WHERE model = ? AND failed IS NULL", model) { row ->
        val b = ByteBuffer.wrap(row.getBlob(1)).order(ByteOrder.LITTLE_ENDIAN)
        row.getLong(0) to FloatArray(b.remaining() / 4) { b.float }
    }

    fun knownWords(): List<String> = rows("SELECT term FROM known") { it.getString(0) }

    fun matching(query: String): List<Long> = if (query.isEmpty()) emptyList() else rows("SELECT rowid FROM said WHERE said MATCH ? ORDER BY rank", query) { it.getLong(0) }

    fun went(pic: Long, shows: Boolean, ranks: Map<String, Int>) = together {
        var n = number("SELECT MAX(n) FROM goes").toLong()
        ranks.forEach { (way, place) -> db.execSQL("INSERT INTO goes VALUES(?, ?, ?, ?, ?)", arrayOf<Any>(++n, pic, if (shows) 1 else 0, way, place)) }
    }

    operator fun get(fact: String): String? = rows("SELECT v FROM facts WHERE k = ?", fact) { it.getString(0) }.firstOrNull()

    operator fun set(fact: String, value: Any) = db.execSQL("INSERT OR REPLACE INTO facts VALUES(?, ?)", arrayOf(fact, value.toString()))
}
