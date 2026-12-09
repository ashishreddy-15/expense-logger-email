package dev.expenselogger.email.data.notif

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

data class LoggedNotification(val id: Long, val timeMillis: Long, val pkg: String, val title: String, val text: String)

/** Local UPI transaction alerts only; disabling the fallback deletes this cache. */
class NotificationStore(context: Context, dbName: String? = "upi_notifications.db") :
    SQLiteOpenHelper(context.applicationContext, dbName, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE log(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL,
            pkg TEXT NOT NULL, title TEXT NOT NULL, text TEXT NOT NULL, dedupe TEXT NOT NULL UNIQUE)""")
        db.execSQL("CREATE INDEX log_time ON log(time)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Defense in depth: callers cannot persist unrelated packages, promos or unfinished payments. */
    @Synchronized
    fun insert(n: LoggedNotification, notificationKey: String): Boolean {
        if (n.pkg !in NotificationPipeline.PACKAGES) return false
        val title = bounded(n.title, 1024)
        val text = bounded(n.text, 15 * 1024)
        if (NotificationPipeline.parse(title, text) !is dev.expenselogger.email.core.parser.ParseResult.Transaction) return false
        val hash = MessageDigest.getInstance("SHA-256").digest("${n.pkg}|$notificationKey|$title|$text".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val values = ContentValues().apply {
            put("time", n.timeMillis); put("pkg", n.pkg); put("title", title); put("text", text); put("dedupe", hash)
        }
        val added = writableDatabase.insertWithOnConflict("log", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
        if (added) changes.tryEmit(Unit)
        return added
    }

    @Synchronized
    fun all(sinceMillis: Long = 0): List<LoggedNotification> = readableDatabase.rawQuery(
        "SELECT id,time,pkg,title,text FROM log WHERE time>=? ORDER BY time DESC,id DESC", arrayOf(sinceMillis.toString()),
    ).use { c -> buildList {
        while (c.moveToNext()) add(LoggedNotification(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4)))
    } }

    @Synchronized fun clear() { writableDatabase.delete("log", null, null); changes.tryEmit(Unit) }
    @Synchronized fun prune(sinceMillis: Long) { writableDatabase.delete("log", "time<?", arrayOf(sinceMillis.toString())) }

    companion object {
        internal val changes = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        @Volatile private var instance: NotificationStore? = null
        fun get(context: Context): NotificationStore = instance ?: synchronized(this) {
            instance ?: NotificationStore(context).also { instance = it }
        }
        private fun bounded(value: String, bytes: Int): String {
            val shortened = value.take(bytes).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
            var length = 0
            return shortened.codePoints().toArray().takeWhile {
                val size = String(Character.toChars(it)).toByteArray(Charsets.UTF_8).size
                (length + size <= bytes).also { fits -> if (fits) length += size }
            }.let { String(it.toIntArray(), 0, it.size) }
        }
    }
}
