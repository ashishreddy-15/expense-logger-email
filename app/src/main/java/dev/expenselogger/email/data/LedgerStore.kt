package dev.expenselogger.email.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.expenselogger.email.core.contracts.EmailAccountConfig
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.contracts.SyncCursor
import dev.expenselogger.email.core.insights.Commitment
import dev.expenselogger.email.core.insights.CommitmentKind
import dev.expenselogger.email.core.ledger.Assignment
import dev.expenselogger.email.core.ledger.CashExpense
import dev.expenselogger.email.core.ledger.Categories
import dev.expenselogger.email.core.ledger.Category
import dev.expenselogger.email.core.ledger.SpendKind
import dev.expenselogger.email.core.parser.MarkReason
import java.nio.charset.StandardCharsets
import java.time.LocalDate

/** Configured IMAP mailbox alongside its persisted incremental sync cursor. */
data class StoredEmailAccount(
    val config: EmailAccountConfig,
    val cursor: SyncCursor,
)

/** "Ignore messages like this": a message shape ([dev.expenselogger.email.core.parser.Fingerprint]) plus one example. */
data class IgnorePattern(
    val fingerprint: String,
    val sender: String?,
    val example: String,
    val timeMillis: Long,
)

/**
 * On-device SQLite store for Email Edition:
 * - `email_account` (IMAP config + incremental sync cursor; never stores passwords)
 * - `email_cache` (sanitized, <= 16 KB alert text for instant offline re-parsing)
 * - `message_mark` (string message IDs for "Not spending" / "Count it")
 * - Ported ledger tables: `category`, `assignment`, `payee_rule`, `cash`, `reviewed_day`,
 *   `commitment`, `ignore_pattern`.
 */
class LedgerStore internal constructor(
    context: Context,
    dbName: String? = DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE email_account(
                id TEXT PRIMARY KEY,
                label TEXT NOT NULL,
                host TEXT NOT NULL,
                port INTEGER NOT NULL,
                username TEXT NOT NULL,
                folder TEXT NOT NULL,
                use_gmail_ext INTEGER NOT NULL,
                uid_validity INTEGER NOT NULL DEFAULT 0,
                last_uid INTEGER NOT NULL DEFAULT 0,
                last_sync INTEGER NOT NULL DEFAULT 0
            )""",
        )
        db.execSQL(
            """CREATE TABLE email_cache(
                msg_id TEXT PRIMARY KEY,
                account_id TEXT NOT NULL,
                time INTEGER NOT NULL,
                from_raw TEXT NOT NULL,
                from_address TEXT NOT NULL,
                from_domain TEXT NOT NULL,
                subject TEXT NOT NULL,
                clean_body TEXT NOT NULL,
                snippet TEXT NOT NULL,
                has_list_unsubscribe INTEGER NOT NULL DEFAULT 0,
                has_pdf INTEGER NOT NULL DEFAULT 0
            )""",
        )
        db.execSQL("CREATE INDEX idx_email_cache_time ON email_cache(time DESC)")
        db.execSQL("CREATE INDEX idx_email_cache_account ON email_cache(account_id)")

        db.execSQL(
            """CREATE TABLE category(
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                emoji TEXT NOT NULL,
                kind TEXT NOT NULL,
                monthly_limit REAL,
                hidden INTEGER NOT NULL DEFAULT 0,
                built_in INTEGER NOT NULL,
                sort INTEGER NOT NULL
            )""",
        )
        db.execSQL("CREATE TABLE assignment(payment_id TEXT PRIMARY KEY, category_id TEXT, worth INTEGER, note TEXT)")
        db.execSQL("CREATE TABLE payee_rule(payee TEXT PRIMARY KEY, category_id TEXT NOT NULL)")
        db.execSQL("CREATE TABLE cash(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, amount REAL NOT NULL, payee TEXT, note TEXT)")
        db.execSQL("CREATE TABLE reviewed_day(day TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE commitment(payee TEXT PRIMARY KEY, name TEXT NOT NULL, expected REAL NOT NULL, kind TEXT NOT NULL)")
        db.execSQL("CREATE TABLE message_mark(msg_id TEXT PRIMARY KEY, reason TEXT NOT NULL, time INTEGER NOT NULL)")
        db.execSQL(
            """CREATE TABLE ignore_pattern(
                fingerprint TEXT PRIMARY KEY,
                sender TEXT,
                example TEXT NOT NULL,
                time INTEGER NOT NULL
            )""",
        )

        Categories.DEFAULTS.forEachIndexed { i, c -> db.insert("category", null, c.toValues(i)) }
        createPaymentPayees(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createPaymentPayees(db)
    }

    private fun createPaymentPayees(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS payment_payee(payment_id TEXT PRIMARY KEY, name TEXT NOT NULL)")
    }

    fun paymentPayees(): Map<String, String> = readableDatabase.rawQuery("SELECT payment_id,name FROM payment_payee", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
    }

    fun setPaymentPayee(paymentId: String, name: String) {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(100)
        require(clean.isNotEmpty())
        writableDatabase.insertWithOnConflict("payment_payee", null, ContentValues().apply {
            put("payment_id", paymentId); put("name", clean)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---- email accounts & sync cursors

    fun emailAccounts(): List<StoredEmailAccount> =
        readableDatabase.rawQuery(
            """SELECT id,label,host,port,username,folder,use_gmail_ext,uid_validity,last_uid,last_sync
               FROM email_account ORDER BY label COLLATE NOCASE, id""",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        StoredEmailAccount(
                            config = EmailAccountConfig(
                                id = c.getString(0),
                                label = c.getString(1),
                                host = c.getString(2),
                                port = c.getInt(3),
                                username = c.getString(4),
                                folder = c.getString(5),
                                useGmailExtensions = c.getInt(6) == 1,
                            ),
                            cursor = SyncCursor(
                                uidValidity = c.getLong(7),
                                lastUid = c.getLong(8),
                                lastSyncMillis = c.getLong(9),
                            ),
                        ),
                    )
                }
            }
        }

    fun emailAccount(id: String): StoredEmailAccount? =
        readableDatabase.rawQuery(
            """SELECT id,label,host,port,username,folder,use_gmail_ext,uid_validity,last_uid,last_sync
               FROM email_account WHERE id=?""",
            arrayOf(id),
        ).use { c ->
            if (!c.moveToFirst()) null
            else StoredEmailAccount(
                config = EmailAccountConfig(
                    id = c.getString(0),
                    label = c.getString(1),
                    host = c.getString(2),
                    port = c.getInt(3),
                    username = c.getString(4),
                    folder = c.getString(5),
                    useGmailExtensions = c.getInt(6) == 1,
                ),
                cursor = SyncCursor(
                    uidValidity = c.getLong(7),
                    lastUid = c.getLong(8),
                    lastSyncMillis = c.getLong(9),
                ),
            )
        }

    /**
     * Inserts or updates an email account configuration. If an account with [config.id] already
     * exists and [resetCursorOnFolderChange] is true, changing the folder or host resets its cursor
     * cleanly; otherwise the existing sync cursor is preserved.
     */
    fun saveEmailAccount(config: EmailAccountConfig, resetCursorOnFolderChange: Boolean = true) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existing = emailAccount(config.id)
            val folderChanged = existing != null &&
                (existing.config.folder != config.folder || existing.config.host != config.host)
            val cursor = when {
                existing == null -> SyncCursor()
                resetCursorOnFolderChange && folderChanged -> SyncCursor()
                else -> existing.cursor
            }
            val values = ContentValues().apply {
                put("id", config.id)
                put("label", config.label)
                put("host", config.host)
                put("port", config.port)
                put("username", config.username)
                put("folder", config.folder)
                put("use_gmail_ext", if (config.useGmailExtensions) 1 else 0)
                put("uid_validity", cursor.uidValidity)
                put("last_uid", cursor.lastUid)
                put("last_sync", cursor.lastSyncMillis)
            }
            db.insertWithOnConflict("email_account", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun updateSyncCursor(accountId: String, cursor: SyncCursor) {
        val values = ContentValues().apply {
            put("uid_validity", cursor.uidValidity)
            put("last_uid", cursor.lastUid)
            put("last_sync", cursor.lastSyncMillis)
        }
        writableDatabase.update("email_account", values, "id=?", arrayOf(accountId))
    }

    fun deleteEmailAccount(accountId: String, purgeCachedEmails: Boolean = true) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("email_account", "id=?", arrayOf(accountId))
            if (purgeCachedEmails) {
                db.delete("payment_payee", "payment_id IN (SELECT msg_id FROM email_cache WHERE account_id=?)", arrayOf(accountId))
                db.delete("email_cache", "account_id=?", arrayOf(accountId))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---- email cache (offline normalized alerts, <= 16 KB per alert)

    /**
     * Upserts normalized emails in a single transaction, enforcing the 16 KB UTF-8 cap on
     * [NormalizedEmail.cleanBody]. Returns the number of newly inserted rows (excluding existing IDs).
     */
    fun upsertCachedEmails(emails: List<NormalizedEmail>): Int {
        if (emails.isEmpty()) return 0
        val db = writableDatabase
        var insertedCount = 0
        db.beginTransaction()
        try {
            for (email in emails) {
                val existed = db.rawQuery(
                    "SELECT 1 FROM email_cache WHERE msg_id=?",
                    arrayOf(email.id),
                ).use { it.moveToFirst() }
                val values = ContentValues().apply {
                    put("msg_id", email.id)
                    put("account_id", email.accountId)
                    put("time", email.timeMillis)
                    put("from_raw", email.fromRaw.take(512))
                    put("from_address", email.fromAddress.take(256))
                    put("from_domain", email.fromDomain.take(256))
                    put("subject", email.subject.take(512))
                    put("clean_body", truncateUtf8(email.cleanBody, MAX_CACHED_BODY_BYTES))
                    put("snippet", email.snippet.take(MAX_SNIPPET_CHARS))
                    put("has_list_unsubscribe", if (email.hasListUnsubscribe) 1 else 0)
                    put("has_pdf", if (email.hasPdfAttachment) 1 else 0)
                }
                db.insertWithOnConflict("email_cache", null, values, SQLiteDatabase.CONFLICT_REPLACE)
                if (!existed) insertedCount++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return insertedCount
    }

    fun cachedEmails(
        sinceMillis: Long = 0L,
        accountIds: Set<String> = emptySet(),
    ): List<NormalizedEmail> {
        val args = mutableListOf(sinceMillis.toString())
        val where = StringBuilder("time >= ?")
        if (accountIds.isNotEmpty()) {
            val placeholders = accountIds.joinToString(",") { "?" }
            where.append(" AND account_id IN (").append(placeholders).append(")")
            args.addAll(accountIds)
        }
        return readableDatabase.rawQuery(
            """SELECT msg_id,account_id,time,from_raw,from_address,from_domain,subject,
                      clean_body,snippet,has_list_unsubscribe,has_pdf
               FROM email_cache WHERE $where ORDER BY time DESC, msg_id DESC""",
            args.toTypedArray(),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        NormalizedEmail(
                            id = c.getString(0),
                            accountId = c.getString(1),
                            timeMillis = c.getLong(2),
                            fromRaw = c.getString(3),
                            fromAddress = c.getString(4),
                            fromDomain = c.getString(5),
                            subject = c.getString(6),
                            cleanBody = c.getString(7),
                            snippet = c.getString(8),
                            hasListUnsubscribe = c.getInt(9) == 1,
                            hasPdfAttachment = c.getInt(10) == 1,
                        ),
                    )
                }
            }
        }
    }

    fun cachedEmail(msgId: String): NormalizedEmail? =
        readableDatabase.rawQuery(
            """SELECT msg_id,account_id,time,from_raw,from_address,from_domain,subject,
                      clean_body,snippet,has_list_unsubscribe,has_pdf
               FROM email_cache WHERE msg_id=?""",
            arrayOf(msgId),
        ).use { c ->
            if (!c.moveToFirst()) null
            else NormalizedEmail(
                id = c.getString(0),
                accountId = c.getString(1),
                timeMillis = c.getLong(2),
                fromRaw = c.getString(3),
                fromAddress = c.getString(4),
                fromDomain = c.getString(5),
                subject = c.getString(6),
                cleanBody = c.getString(7),
                snippet = c.getString(8),
                hasListUnsubscribe = c.getInt(9) == 1,
                hasPdfAttachment = c.getInt(10) == 1,
            )
        }

    fun pruneEmailCache(olderThanMillis: Long): Int =
        writableDatabase.delete("email_cache", "time < ?", arrayOf(olderThanMillis.toString()))

    fun emailCacheCount(accountId: String? = null): Int {
        val (sql, args) = if (accountId == null) {
            "SELECT COUNT(*) FROM email_cache" to null
        } else {
            "SELECT COUNT(*) FROM email_cache WHERE account_id=?" to arrayOf(accountId)
        }
        return readableDatabase.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    // ---- commitments

    fun commitments(): List<Commitment> =
        readableDatabase.rawQuery("SELECT payee,name,expected,kind FROM commitment ORDER BY name", null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Commitment(
                        payeeKey = c.getString(0),
                        name = c.getString(1),
                        expected = c.getDouble(2),
                        kind = runCatching { CommitmentKind.valueOf(c.getString(3)) }.getOrDefault(CommitmentKind.BILL),
                    ),
                )
            }
        }

    fun upsertCommitment(c: Commitment) {
        val v = ContentValues().apply {
            put("payee", c.payeeKey)
            put("name", c.name)
            put("expected", c.expected)
            put("kind", c.kind.name)
        }
        writableDatabase.insertWithOnConflict("commitment", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeCommitment(payeeKey: String) {
        writableDatabase.delete("commitment", "payee=?", arrayOf(payeeKey))
    }

    // ---- categories

    private fun Category.toValues(sort: Int) = ContentValues().apply {
        put("id", id)
        put("name", name)
        put("emoji", emoji)
        put("kind", kind.name)
        if (monthlyLimit != null) put("monthly_limit", monthlyLimit) else putNull("monthly_limit")
        put("hidden", if (hidden) 1 else 0)
        put("built_in", if (builtIn) 1 else 0)
        put("sort", sort)
    }

    fun categories(): List<Category> =
        readableDatabase.rawQuery("SELECT id,name,emoji,kind,monthly_limit,hidden,built_in FROM category ORDER BY sort", null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Category(
                        id = c.getString(0),
                        name = c.getString(1),
                        emoji = c.getString(2),
                        kind = runCatching { SpendKind.valueOf(c.getString(3)) }.getOrDefault(SpendKind.WANT),
                        monthlyLimit = if (c.isNull(4)) null else c.getDouble(4),
                        hidden = c.getInt(5) == 1,
                        builtIn = c.getInt(6) == 1,
                    ),
                )
            }
        }

    /** Insert or update. New custom categories go to the end. */
    fun upsertCategory(cat: Category) {
        val db = writableDatabase
        val sort = db.rawQuery("SELECT sort FROM category WHERE id=?", arrayOf(cat.id)).use {
            if (it.moveToFirst()) it.getInt(0) else null
        } ?: db.rawQuery("SELECT COALESCE(MAX(sort),0)+1 FROM category", null).use {
            it.moveToFirst(); it.getInt(0)
        }
        db.insertWithOnConflict("category", null, cat.toValues(sort), SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---- per-payment assignments

    fun assignments(): Map<String, Assignment> =
        readableDatabase.rawQuery("SELECT payment_id,category_id,worth,note FROM assignment", null).use { c ->
            buildMap {
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    put(
                        id,
                        Assignment(
                            paymentId = id,
                            categoryId = c.getString(1),
                            worth = if (c.isNull(2)) null else c.getInt(2) == 1,
                            note = c.getString(3),
                        ),
                    )
                }
            }
        }

    private fun updateAssignment(paymentId: String, change: (Assignment) -> Assignment) {
        val db = writableDatabase
        val cur = db.rawQuery(
            "SELECT category_id,worth,note FROM assignment WHERE payment_id=?",
            arrayOf(paymentId),
        ).use { c ->
            if (c.moveToFirst()) {
                Assignment(
                    paymentId = paymentId,
                    categoryId = c.getString(0),
                    worth = if (c.isNull(1)) null else c.getInt(1) == 1,
                    note = c.getString(2),
                )
            } else {
                Assignment(paymentId, null, null, null)
            }
        }
        val n = change(cur)
        db.insertWithOnConflict(
            "assignment",
            null,
            ContentValues().apply {
                put("payment_id", paymentId)
                if (n.categoryId != null) put("category_id", n.categoryId) else putNull("category_id")
                if (n.worth != null) put("worth", if (n.worth!!) 1 else 0) else putNull("worth")
                if (n.note != null) put("note", n.note) else putNull("note")
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun setCategory(paymentId: String, categoryId: String?) = updateAssignment(paymentId) { it.copy(categoryId = categoryId) }
    fun setWorth(paymentId: String, worth: Boolean?) = updateAssignment(paymentId) { it.copy(worth = worth) }
    fun setNote(paymentId: String, note: String?) = updateAssignment(paymentId) { it.copy(note = note?.takeIf(String::isNotBlank)) }

    // ---- remembered payees

    fun payeeRules(): Map<String, String> =
        readableDatabase.rawQuery("SELECT payee,category_id FROM payee_rule", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }

    fun setPayeeRule(payeeKey: String, categoryId: String?) {
        if (categoryId == null) writableDatabase.delete("payee_rule", "payee=?", arrayOf(payeeKey))
        else writableDatabase.insertWithOnConflict(
            "payee_rule",
            null,
            ContentValues().apply { put("payee", payeeKey); put("category_id", categoryId) },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    // ---- cash

    fun cash(): List<CashExpense> =
        readableDatabase.rawQuery("SELECT id,time,amount,payee,note FROM cash", null).use { c ->
            buildList {
                while (c.moveToNext()) add(CashExpense(c.getLong(0), c.getLong(1), c.getDouble(2), c.getString(3), c.getString(4)))
            }
        }

    /** Returns the new payment id ("cash:<id>"). */
    fun addCash(timeMillis: Long, amount: Double, payee: String?, note: String?): String {
        val id = writableDatabase.insert(
            "cash",
            null,
            ContentValues().apply { put("time", timeMillis); put("amount", amount); put("payee", payee); put("note", note) },
        )
        return "cash:$id"
    }

    fun deleteCash(paymentId: String) {
        val id = paymentId.removePrefix("cash:").toLongOrNull() ?: return
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("cash", "id=?", arrayOf(id.toString()))
            db.delete("assignment", "payment_id=?", arrayOf(paymentId))
            db.delete("payment_payee", "payment_id=?", arrayOf(paymentId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---- reviewed days (for the review streak)

    fun reviewedDays(): Set<LocalDate> =
        readableDatabase.rawQuery("SELECT day FROM reviewed_day", null).use { c ->
            buildSet { while (c.moveToNext()) runCatching { add(LocalDate.parse(c.getString(0))) } }
        }

    fun markReviewed(day: LocalDate) {
        writableDatabase.insertWithOnConflict(
            "reviewed_day",
            null,
            ContentValues().apply { put("day", day.toString()) },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
    }

    // ---- "Not spending": marks on single messages (String msg_id), and ignored message shapes

    fun marks(): Map<String, MarkReason> =
        readableDatabase.rawQuery("SELECT msg_id,reason FROM message_mark", null).use { c ->
            buildMap {
                while (c.moveToNext()) {
                    runCatching { MarkReason.valueOf(c.getString(1)) }.getOrNull()?.let { put(c.getString(0), it) }
                }
            }
        }

    /** Set or clear (null) the mark on one message. */
    fun setMark(msgId: String, reason: MarkReason?) {
        if (reason == null) writableDatabase.delete("message_mark", "msg_id=?", arrayOf(msgId))
        else writableDatabase.insertWithOnConflict(
            "message_mark",
            null,
            ContentValues().apply {
                put("msg_id", msgId)
                put("reason", reason.name)
                put("time", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun ignorePatterns(): List<IgnorePattern> =
        readableDatabase.rawQuery("SELECT fingerprint,sender,example,time FROM ignore_pattern ORDER BY time DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) add(IgnorePattern(c.getString(0), c.getString(1), c.getString(2), c.getLong(3)))
            }
        }

    /** Returns false if it was already there. */
    fun addIgnorePattern(p: IgnorePattern): Boolean = writableDatabase.insertWithOnConflict(
        "ignore_pattern",
        null,
        ContentValues().apply {
            put("fingerprint", p.fingerprint)
            put("sender", p.sender)
            put("example", p.example)
            put("time", p.timeMillis)
        },
        SQLiteDatabase.CONFLICT_IGNORE,
    ) != -1L

    fun removeIgnorePattern(fingerprint: String) {
        writableDatabase.delete("ignore_pattern", "fingerprint=?", arrayOf(fingerprint))
    }

    companion object {
        const val DB_NAME = "ledger_email.db"
        const val DB_VERSION = 2
        /** Privacy & storage invariant: cap locally cached email text at 16 KB UTF-8. */
        const val MAX_CACHED_BODY_BYTES = 16 * 1024
        const val MAX_SNIPPET_CHARS = 512

        @Volatile
        private var instance: LedgerStore? = null

        fun get(context: Context): LedgerStore =
            instance ?: synchronized(this) {
                instance ?: LedgerStore(context.applicationContext, DB_NAME).also { instance = it }
            }

        /** Truncates [text] so its UTF-8 byte representation never exceeds [maxBytes] without splitting surrogates. */
        internal fun truncateUtf8(text: String, maxBytes: Int): String {
            if (text.toByteArray(StandardCharsets.UTF_8).size <= maxBytes) return text
            val sb = StringBuilder(minOf(text.length, maxBytes))
            var used = 0
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                val charCount = Character.charCount(cp)
                val byteCount = when {
                    cp <= 0x7F -> 1
                    cp <= 0x7FF -> 2
                    cp <= 0xFFFF -> 3
                    else -> 4
                }
                if (used + byteCount > maxBytes) break
                sb.appendCodePoint(cp)
                used += byteCount
                i += charCount
            }
            return sb.toString()
        }
    }
}
