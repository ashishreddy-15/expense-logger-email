package dev.expenselogger.email.core.parser.email

import dev.expenselogger.email.core.contracts.EmailSenderTier
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.email.sender.EmailSender
import dev.expenselogger.email.core.parser.IgnoreReason
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.core.parser.ParserConfig
import dev.expenselogger.email.core.parser.TransactionParser
import java.util.Locale

/** Email entry point. Accepts T03's flattened tables; never reads attachments or remote content. */
object EmailTransactionParser {
    private val statement = Regex("(?i)total amount due|minimum amount due|statement for the period|e[- ]?statement|(?:monthly|bank|card) statement")
    private val completed = Regex("(?i)\\b(?:debited|credited|spent|withdrawn|deducted|paid|sent|received|refunded|reversed|purchased|charged)\\b")
    private val notCompleted = Regex("(?i)\\b(?:not |never |will be |to be |would be |shall be |may be )(?:debited|credited|spent|withdrawn|deducted|paid|sent|received|charged)\\b")
    private val pending = Regex("(?i)\\b(?:pending|processing|initiated|scheduled|requested|awaiting|will be|to be|not debited|not paid)\\b")

    fun fusedText(email: NormalizedEmail): String =
        listOf(email.subject, email.cleanBody).filter { it.isNotBlank() }.joinToString("\n")

    /** Known senders only; UPI apps are opt-in. Domain/address allowlists further restrict senders. */
    fun parse(
        email: NormalizedEmail,
        config: ParserConfig = ParserConfig(),
        includeUpiApps: Boolean = false,
        allowedAddresses: Set<String> = emptySet(),
    ): ParseResult {
        val sender = EmailSender.classify(email.fromRaw, email.hasListUnsubscribe)
        fun ignored(reason: IgnoreReason) = ParseResult.Ignored(reason)
        if (sender.isBulkOrPromo) return ignored(IgnoreReason.BULK_OR_PROMO)
        if (sender.tier == EmailSenderTier.UNKNOWN ||
            ((config.allowedDomains.isNotEmpty() || allowedAddresses.isNotEmpty()) &&
                config.allowedDomains.none { it.equals(sender.domain, true) } &&
                allowedAddresses.none { it.equals(sender.address, true) }) ||
            (sender.tier == EmailSenderTier.UPI_APP && !includeUpiApps)) return ignored(IgnoreReason.NOT_BANK_SENDER)
        if (sender.tier == EmailSenderTier.INVESTMENT) return ignored(IgnoreReason.INVESTMENT_CONFIRMATION)

        val fused = fusedText(email)
        val pastText = notCompleted.replace(fused, "")
        if (statement.containsMatchIn(fused) && !completed.containsMatchIn(pastText)) return ignored(IgnoreReason.STATEMENT)
        val fields = TableFields(email.cleanBody)
        val status = fields.value("transaction status", "payment status", "status")
        if (status != null && Regex("(?i)failed|declined|unsuccessful|rejected").containsMatchIn(status)) return ignored(IgnoreReason.FAILED)
        if (pending.containsMatchIn(status.orEmpty()) || pending.containsMatchIn(fused)) return ignored(IgnoreReason.REMINDER_OR_REQUEST)

        val amount = fields.money("transaction amount", "txn amount", "amount paid", "amount sent", "amount received", "amount")
        val type = fields.value("transaction type", "txn type", "type").orEmpty().lowercase(Locale.ROOT)
        // A bare Debit/Credit table cell is not evidence of completion without a success status.
        val verb = if (status != null && Regex("(?i)^(?:success(?:ful)?|completed|paid)$").matches(status.trim())) {
            when (type) { "debit", "dr", "purchase" -> "debited"; "credit", "cr" -> "credited"; else -> null }
        } else null
        val party = fields.value("merchant name", "merchant", "paid to", "payee name", "payee", "beneficiary name", "beneficiary", "recipient", "received from", "payer name")
        val account = fields.value("account number", "account no", "a/c no", "a/c", "account", "card number", "card no", "card")
        // Put the labelled transaction amount before balance/limit figures, retaining the original
        // text for the shared parser's refund, card-payment, self-transfer and investment rules.
        val prefix = buildList {
            amount?.let { add("INR $it") }
            verb?.let { add(it) }
            account?.let { add("account $it.") }
            party?.let { add("${if (type in setOf("credit", "cr") || Regex("(?i)credited|received|refunded").containsMatchIn(fused)) "from" else "at"} $it.") }
        }.joinToString(" ")
        val parsed = TransactionParser.parseContent("$prefix\n$fused", config)
        if (parsed !is ParseResult.Transaction) return parsed
        val reference = fields.value("upi reference number", "upi reference no", "upi ref no", "upi transaction id", "bank reference number", "bank reference id", "rrn", "utr", "reference number", "reference no", "transaction id", "txn id")
            ?.replace(Regex("\\s+"), "")?.takeIf { it.matches(Regex("[A-Za-z0-9/-]{6,64}")) }
        return parsed.copy(
            counterparty = party ?: parsed.counterparty,
            reference = reference ?: parsed.reference,
            balance = fields.money("available balance", "avl balance", "avl bal", "balance") ?: parsed.balance,
            availableLimit = fields.money("available credit limit", "available limit", "avl limit") ?: parsed.availableLimit,
        )
    }
}

/** Exact row labels avoid confusing balances, totals, dates and reference digits with amounts. */
internal class TableFields(body: String) {
    private val rows = body.lineSequence().mapNotNull { line ->
        val parts = line.split(Regex("\\s*[:|]\\s*"), limit = 2)
        if (parts.size != 2) null else parts[0].trim().trimEnd('.').lowercase(Locale.ROOT) to parts[1].trim().trimEnd(':').trim()
    }.toList()

    fun value(vararg labels: String): String? = labels.firstNotNullOfOrNull { label ->
        rows.firstOrNull { it.first == label && it.second.isNotBlank() }?.second
    }

    fun money(vararg labels: String): Double? = value(*labels)?.let {
        Regex("(?i)^(?:INR|Rs\\.?|₹)?\\s*(-?[0-9]+(?:,[0-9]+)*(?:\\.[0-9]{1,2})?)\\s*(?:INR|/-)?$")
            .matchEntire(it)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()
    }
}
