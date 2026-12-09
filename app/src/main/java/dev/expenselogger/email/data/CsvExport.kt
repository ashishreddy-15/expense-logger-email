package dev.expenselogger.email.data

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import dev.expenselogger.email.core.ledger.Payment
import java.io.Writer
import java.time.Instant

/** Export the counted ledger to Downloads through scoped storage. No raw alert text or credentials. */
object CsvExport {
    val HEADER = listOf("id", "time", "source", "amount_inr", "payee", "account", "category", "worth", "note")

    fun rows(payments: List<Payment>, categories: Map<String, String>): List<List<String>> = payments.map {
        listOf(it.id, Instant.ofEpochMilli(it.timeMillis).toString(), it.source.name, it.amount.toString(),
            it.payee.orEmpty(), it.account.orEmpty(), categories[it.categoryId].orEmpty(),
            it.worth?.toString().orEmpty(), it.note.orEmpty())
    }

    fun write(context: Context, fileName: String, header: List<String>, rows: List<List<String>>): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) }.getOrNull()
            ?: return false
        return try {
            val stream = resolver.openOutputStream(uri) ?: error("No output stream")
            stream.bufferedWriter(Charsets.UTF_8).use { writeTo(it, header, rows) }
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) == 1)
            true
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    internal fun writeTo(writer: Writer, header: List<String>, rows: List<List<String>>) {
        (listOf(header) + rows).forEach { row ->
            writer.write(row.joinToString(",", transform = ::escape))
            writer.write("\r\n")
        }
    }

    /** Treat imported labels/notes as text even when opened by a spreadsheet. */
    internal fun escape(value: String): String {
        val startsFormula = value.trimStart().firstOrNull() in listOf('=', '+', '-', '@')
        val numeric = Regex("-?[0-9]+(?:\\.[0-9]+)?").matches(value)
        val safe = if ((startsFormula && !numeric) || value.firstOrNull() in listOf('\t', '\r', '\n')) "'$value" else value
        return "\"${safe.replace("\"", "\"\"")}\""
    }
}
