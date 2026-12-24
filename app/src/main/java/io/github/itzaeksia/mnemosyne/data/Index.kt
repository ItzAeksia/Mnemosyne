package io.github.itzaeksia.mnemosyne.data

import android.content.Context
import android.database.Cursor
import io.github.itzaeksia.mnemosyne.core.NearWords
import io.github.itzaeksia.mnemosyne.core.Snippet
import io.github.itzaeksia.mnemosyne.security.DatabaseKeyStore
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A picture as the phone's gallery describes it. */
data class Found(
    val id: Long,
    /** The storage it's on. Empty before Android 10, which doesn't say. */
    val volume: String,
    val name: String,
    val albumId: String,
    val album: String,
    val app: String?,
    val screenshot: Boolean,
    val taken: Long,
    val modified: Long,
    val size: Long,
    val width: Int,
    val height: Int,
)

/** A picture as the app shows it. */
data class Pic(val id: Long, val taken: Long, val screenshot: Boolean, val album: String, val app: String?, val width: Int, val height: Int)

data class Album(val id: String, val name: String, val count: Int, val cover: Long)

/** How far the scan has got: pictures read, still to read, and those that couldn't be. */
data class Count(val read: Int = 0, val left: Int = 0, val failed: Int = 0) { val all get() = read + left + failed }

/** Everything known about the pictures, encrypted. The pictures themselves are never copied. */
class Index(private val db: SQLiteDatabase) {
    private fun <T> rows(sql: String, args: List<Any> = emptyList(), read: (Cursor) -> T): List<T> =
        db.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    private inline fun <T> together(work: () -> T): T {
        db.beginTransaction()
        try {
            return work().also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    fun close() = db.close()

    private class Known(val volume: String, val modified: Long, val size: Long, val there: Boolean, val album: String, val name: String, val albumId: String)

    /**
     * Matches the index to the gallery. A picture that's gone is forgotten at once, unless [mayComeBack] says its
     * storage can't be seen just now, such as a memory card that's been taken out. Those are only put aside.
     */
    fun match(gallery: List<Found>, mayComeBack: (volume: String) -> Boolean = { false }) = together {
        val known = HashMap<Long, Known>()
        rows("SELECT id, volume, modified, size, there, album, name, albumId FROM pics") {
            known[it.getLong(0)] = Known(it.getString(1), it.getLong(2), it.getLong(3), it.getInt(4) == 1, it.getString(5), it.getString(6), it.getString(7))
        }
        for (pic in gallery) {
            val old = known.remove(pic.id)
            when {
                old == null -> add(pic)
                old.modified != pic.modified || old.size != pic.size -> { forget(pic.id); add(pic) }
                !old.there || old.album != pic.album || old.name != pic.name || old.albumId != pic.albumId -> db.execSQL(
                    "UPDATE pics SET there = 1, name = ?, albumId = ?, album = ?, app = ?, shot = ? WHERE id = ?",
                    arrayOf<Any?>(pic.name, pic.albumId, pic.album, pic.app, if (pic.screenshot) 1 else 0, pic.id),
                )
            }
        }
        for ((id, old) in known) {
            if (!mayComeBack(old.volume)) forget(id) else if (old.there) db.execSQL("UPDATE pics SET there = 0 WHERE id = ?", arrayOf<Any?>(id))
        }
    }

    private fun add(pic: Found) = db.execSQL(
        "INSERT INTO pics(id, volume, name, albumId, album, app, shot, taken, modified, size, width, height) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        arrayOf<Any?>(pic.id, pic.volume, pic.name, pic.albumId, pic.album, pic.app, if (pic.screenshot) 1 else 0, pic.taken, pic.modified, pic.size, pic.width, pic.height),
    )

    private fun forget(id: Long) {
        db.execSQL("DELETE FROM said WHERE rowid = ?", arrayOf<Any?>(id))
        db.execSQL("DELETE FROM pics WHERE id = ?", arrayOf<Any?>(id))
    }

    /** Only what the person has chosen to include. */
    private fun chosen(settings: Settings): Pair<String, List<Any>> {
        val hidden = settings.hiddenAlbums.toList()
        val where = "there = 1" + (if (settings.photos) "" else " AND shot = 1") + (if (hidden.isEmpty()) "" else " AND albumId NOT IN (${hidden.joinToString { "?" }})")
        return where to hidden
    }

    fun pics(settings: Settings): List<Pic> {
        val (where, args) = chosen(settings)
        return rows("SELECT $PIC FROM pics WHERE $where ORDER BY taken DESC, id DESC", args, ::pic)
    }

    fun albums(): List<Album> = rows("SELECT albumId, album, COUNT(*), id, MAX(taken) FROM pics WHERE there = 1 GROUP BY albumId ORDER BY COUNT(*) DESC, album") { Album(it.getString(0), it.getString(1), it.getInt(2), it.getLong(3)) }

    fun count(settings: Settings): Count {
        val (where, args) = chosen(settings)
        return rows("SELECT TOTAL(done = 1), TOTAL(done = 0 AND tries < $TRIES), TOTAL(done = 0 AND tries >= $TRIES) FROM pics WHERE $where", args) { Count(it.getInt(0), it.getInt(1), it.getInt(2)) }.first()
    }

    /** What to read next: screenshots first, then photos, newest first. */
    fun next(settings: Settings, limit: Int): List<Pic> {
        val (where, args) = chosen(settings)
        return rows("SELECT $PIC FROM pics WHERE $where AND done = 0 AND tries < $TRIES ORDER BY tries, shot DESC, taken DESC LIMIT $limit", args, ::pic)
    }

    /** Noted before reading, so a picture that crashes the app is only ever tried a few times. */
    fun trying(id: Long) = db.execSQL("UPDATE pics SET tries = tries + 1 WHERE id = ?", arrayOf<Any?>(id))

    /** Takes back a try that was only stopped, not failed. */
    fun notTried(id: Long) = db.execSQL("UPDATE pics SET tries = MAX(0, tries - 1) WHERE id = ?", arrayOf<Any?>(id))

    fun read(id: Long, lines: List<Snippet>, pictureWidth: Int) = together {
        db.execSQL("DELETE FROM said WHERE rowid = ?", arrayOf<Any?>(id))
        if (lines.isNotEmpty()) db.execSQL("INSERT INTO said(rowid, t) VALUES(?, ?)", arrayOf<Any?>(id, lines.joinToString("\n") { it.text.replace('\n', ' ') }))
        // Where each line is, as shares of the picture's width, so its words can be marked on it later.
        val places = ByteBuffer.allocate(lines.size * 16).order(ByteOrder.LITTLE_ENDIAN)
        for (line in lines) for (value in listOf(line.centreX, line.centreY, line.width, line.height)) places.putFloat(value / pictureWidth)
        db.execSQL("UPDATE pics SET done = 1, tries = 0, places = ? WHERE id = ?", arrayOf<Any?>(places.array(), id))
    }

    /** Reads everything again from the start. */
    fun startAgain() = together {
        db.execSQL("DELETE FROM said")
        db.execSQL("UPDATE pics SET done = 0, tries = 0, places = NULL")
    }

    fun tryFailedAgain() = db.execSQL("UPDATE pics SET tries = 0 WHERE done = 0")

    fun knownWords(): List<String> = rows("SELECT term FROM known") { it.getString(0) }

    /**
     * Pictures with every word typed, best first, then those where a word is one slip away. If there are none,
     * those with any of the words.
     */
    fun search(typed: String, near: NearWords, settings: Settings): List<Pic> {
        val (where, args) = chosen(settings)
        fun run(query: String) = if (query.isEmpty()) emptyList() else
            rows("SELECT $PIC FROM said JOIN pics ON pics.id = said.rowid WHERE said MATCH ? AND $where ORDER BY said.rank, taken DESC LIMIT 500", listOf<Any>(query) + args, ::pic)
        val exact = run(NearWords.query(typed, NearWords(emptyList())))
        val seen = exact.mapTo(HashSet()) { it.id }
        val all = exact + run(NearWords.query(typed, near)).filter { it.id !in seen }
        return all.take(500).ifEmpty { if (NearWords.split(typed).size > 1) run(NearWords.query(typed, near, all = false)) else emptyList() }
    }

    fun words(id: Long): String = rows("SELECT t FROM said WHERE rowid = ?", listOf(id)) { it.getString(0) }.firstOrNull().orEmpty()

    fun places(id: Long): FloatArray {
        val bytes = rows("SELECT places FROM pics WHERE id = ?", listOf(id)) { if (it.isNull(0)) null else it.getBlob(0) }.firstOrNull() ?: return FloatArray(0)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buffer.float }
    }

    companion object {
        private const val TRIES = 3
        private const val PIC = "pics.id, taken, shot, album, app, width, height"
        private fun pic(c: Cursor) = Pic(c.getLong(0), c.getLong(1), c.getInt(2) == 1, c.getString(3), if (c.isNull(4)) null else c.getString(4), c.getInt(5), c.getInt(6))

        /** Each step takes the index from one version to the next. Never change one that's been released: add another. */
        private val STEPS: List<List<String>> = listOf(
            listOf(
                """CREATE TABLE pics(id INTEGER PRIMARY KEY, volume TEXT NOT NULL, name TEXT NOT NULL, albumId TEXT NOT NULL, album TEXT NOT NULL, app TEXT,
                   shot INTEGER NOT NULL, taken INTEGER NOT NULL, modified INTEGER NOT NULL, size INTEGER NOT NULL, width INTEGER NOT NULL, height INTEGER NOT NULL,
                   there INTEGER NOT NULL DEFAULT 1, done INTEGER NOT NULL DEFAULT 0, tries INTEGER NOT NULL DEFAULT 0, places BLOB)""",
                "CREATE INDEX pics_taken ON pics(taken)",
                "CREATE INDEX pics_waiting ON pics(done, shot, taken)",
                "CREATE VIRTUAL TABLE said USING fts5(t, tokenize='unicode61 remove_diacritics 2')",
                "CREATE VIRTUAL TABLE known USING fts5vocab(said, 'row')",
            ),
        )

        fun open(context: Context, name: String, key: ByteArray): Index {
            System.loadLibrary("sqlcipher")
            val file = context.getDatabasePath(name)
            file.parentFile?.mkdirs()
            val db = SQLiteDatabase.openOrCreateDatabase(file.path, key, null, null, null)
            try {
                db.enableWriteAheadLogging()
                check(db.version <= STEPS.size) { "This index was made by a newer version" }
                while (db.version < STEPS.size) {
                    val from = db.version
                    db.beginTransaction()
                    try {
                        STEPS[from].forEach { db.execSQL(it) }
                        db.version = from + 1
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                }
                return Index(db)
            } catch (e: Exception) {
                db.close()
                throw e
            }
        }
    }
}

/**
 * Opens the index once, off the main thread. If it can't be read, such as when its key has gone, the app says
 * so instead of crashing or quietly starting again.
 */
class IndexHolder(private val context: Context, private val keyStore: DatabaseKeyStore, private val name: String = "index.db") {
    private var index: Index? = null

    @Synchronized
    fun open(): Index? {
        index?.let { return it }
        if (context.getDatabasePath(name).exists() && !keyStore.exists()) return null
        return try {
            Index.open(context, name, keyStore.getOrCreate()).also { index = it }
        } catch (e: Exception) {
            null
        }
    }

    /** Deletes the index and its key for good. The pictures aren't touched. */
    @Synchronized
    fun wipe() {
        index?.close()
        index = null
        context.deleteDatabase(name)
        keyStore.destroy()
    }
}
