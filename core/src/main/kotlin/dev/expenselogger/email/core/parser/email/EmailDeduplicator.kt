package dev.expenselogger.email.core.parser.email

import dev.expenselogger.email.core.contracts.EmailSenderTier
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.email.sender.EmailSender
import dev.expenselogger.email.core.parser.IgnoreReason
import dev.expenselogger.email.core.parser.ParseResult
import java.util.Locale
import kotlin.math.abs

/** Keep the email alongside its result so callers can retain ignored rows for review. */
data class ParsedEmail(
    val email: NormalizedEmail,
    val result: ParseResult,
    /** Supply from the envelope when available; NormalizedEmail intentionally has no RFC header. */
    val messageIdHeader: String? = null,
    val duplicateOf: String? = null,
    /** Explicit tier for locally trusted adapters such as the Android UPI package allowlist. */
    val senderTier: EmailSenderTier? = null,
)

object EmailDeduplicator {
    /**
     * Returns rows in input order. Bank alerts win independent of arrival/input order.
     * Reference matches have no time limit. Time-only matches pair one bank with one app
     * alert, so repeated equal purchases do not collapse into a single transaction.
     */
    fun deduplicate(items: List<ParsedEmail>): List<ParsedEmail> {
        val rows = items.toMutableList()
        fun tier(i: Int) = rows[i].senderTier ?: EmailSender.classify(rows[i].email.fromRaw, rows[i].email.hasListUnsubscribe).tier
        fun txn(i: Int) = rows[i].result as? ParseResult.Transaction
        fun normalized(s: String) = s.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
        fun ref(t: ParseResult.Transaction) = t.reference?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        fun sameMoney(a: ParseResult.Transaction, b: ParseResult.Transaction) = a.amount == b.amount && a.outflow == b.outflow
        fun within(a: Long, b: Long, window: Long) = if (a >= b) a - b in 0..window else b - a in 0..window
        val vpa = Regex("""^[\w.*\-]+@[\w.\-]+$""")
        fun drop(loser: Int, winner: Int) {
            val bank = txn(winner)
            val app = txn(loser)
            if (tier(winner) == EmailSenderTier.BANK_OR_CARD && tier(loser) == EmailSenderTier.UPI_APP &&
                bank != null && app != null && sameMoney(bank, app) &&
                (bank.counterparty.isNullOrBlank() || vpa.matches(bank.counterparty.orEmpty()))) {
                val merchant = app.counterparty?.takeIf { it.isNotBlank() && !vpa.matches(it) }
                if (merchant != null) rows[winner] = rows[winner].copy(result = bank.copy(counterparty = merchant))
            }
            rows[loser] = rows[loser].copy(result = ParseResult.Ignored(IgnoreReason.DUPLICATE), duplicateOf = rows[winner].email.id)
        }
        val order = rows.indices.sortedWith(compareBy<Int> {
            when (tier(it)) { EmailSenderTier.BANK_OR_CARD -> 0; EmailSenderTier.UPI_APP -> 1; else -> 2 }
        }.thenBy { rows[it].email.timeMillis }.thenBy { rows[it].email.id })
        val kept = mutableListOf<Int>()
        for (i in order) {
            val t = txn(i) ?: continue
            val winner = kept.firstOrNull { j ->
                val other = txn(j)!!
                val a = rows[i]
                val b = rows[j]
                a.email.id == b.email.id ||
                    (a.messageIdHeader?.trim()?.takeIf { it.isNotEmpty() }?.let { it == b.messageIdHeader?.trim() } == true) ||
                    (sameMoney(t, other) && ref(t) != null && ref(t) == ref(other)) ||
                    (sameMoney(t, other) && within(a.email.timeMillis, b.email.timeMillis, 3 * 60_000L) &&
                        normalized(EmailTransactionParser.fusedText(a.email)) == normalized(EmailTransactionParser.fusedText(b.email)))
            }
            if (winner == null) kept += i else drop(i, winner)
        }
        val usedBanks = mutableSetOf<Int>()
        // Banks already paired by reference/text must not swallow a second app purchase by time.
        for (i in order) {
            if (tier(i) != EmailSenderTier.UPI_APP || rows[i].duplicateOf == null) continue
            kept.firstOrNull { tier(it) == EmailSenderTier.BANK_OR_CARD && rows[it].email.id == rows[i].duplicateOf }
                ?.let { usedBanks += it }
        }
        for (i in order) {
            if (tier(i) != EmailSenderTier.UPI_APP) continue
            val t = txn(i) ?: continue
            val winner = kept.filter { j ->
                val bank = txn(j)
                j !in usedBanks && tier(j) == EmailSenderTier.BANK_OR_CARD && bank != null && sameMoney(t, bank) &&
                    // Two explicit, different bank references identify different purchases.
                    (ref(t) == null || ref(bank) == null || ref(t) == ref(bank)) &&
                    within(rows[i].email.timeMillis, rows[j].email.timeMillis, 5 * 60_000L)
            }.minByOrNull { abs(rows[i].email.timeMillis - rows[it].email.timeMillis) } ?: continue
            usedBanks += winner
            drop(i, winner)
        }
        return rows
    }
}
