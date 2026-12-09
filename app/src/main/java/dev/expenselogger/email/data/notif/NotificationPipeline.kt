package dev.expenselogger.email.data.notif

import dev.expenselogger.email.core.contracts.EmailSenderInfo
import dev.expenselogger.email.core.contracts.EmailSenderTier
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.ledger.PaymentSource
import dev.expenselogger.email.core.parser.IgnoreReason
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.core.parser.ParserConfig
import dev.expenselogger.email.core.parser.TransactionParser
import dev.expenselogger.email.data.EmailRow

/** Package identity is supplied by Android, never inferred from notification title/text. */
object NotificationPipeline {
    val PACKAGES = mapOf(
        "com.google.android.apps.nbu.paisa.user" to "Google Pay",
        "com.phonepe.app" to "PhonePe",
        "net.one97.paytm" to "Paytm",
        "in.org.npci.upiapp" to "BHIM",
        "com.dreamplug.androidapp" to "CRED",
    )
    private val unfinished = Regex("(?i)\\b(?:pending|processing|initiated|scheduled|requested|awaiting|failed|declined|unsuccessful|not paid|not debited)\\b")
    private val completed = Regex("(?i)\\b(?:paid|sent|received|debited|credited|spent|refunded|reversed)\\b")
    private val reference = Regex("(?i)\\b(?:rrn|utr|upi ref(?:erence)?(?: no\\.?)?|reference(?: number| no\\.?)?)\\s*[:#.-]?\\s*([A-Z0-9/-]{6,64})\\b")

    fun parse(title: String, text: String, config: ParserConfig = ParserConfig()): ParseResult {
        val body = "$title\n$text"
        if (unfinished.containsMatchIn(body)) return ParseResult.Ignored(IgnoreReason.REMINDER_OR_REQUEST)
        if (!completed.containsMatchIn(body)) return ParseResult.Ignored(IgnoreReason.NO_DIRECTION)
        // UPI alerts can omit an account. Reject explicit foreign accounts, but accept an absent one.
        val result = TransactionParser.parseContent(body, config.copy(myAccounts = emptySet()))
        val account = (result as? ParseResult.Transaction)?.account
        if (account != null && config.myAccounts.isNotEmpty() &&
            config.myAccounts.none { TransactionParser.matchesAccount(it, account) }) {
            return ParseResult.Ignored(IgnoreReason.NOT_MY_ACCOUNT)
        }
        return if (result is ParseResult.Transaction) result.copy(
            reference = reference.find(body)?.groupValues?.get(1) ?: result.reference) else result
    }

    fun rows(notifications: List<LoggedNotification>, config: ParserConfig): List<EmailRow> = notifications.mapNotNull { n ->
        val name = PACKAGES[n.pkg] ?: return@mapNotNull null
        val email = NormalizedEmail(
            id = "notif:${n.id}", accountId = "notification", timeMillis = n.timeMillis,
            fromRaw = name, fromAddress = n.pkg, fromDomain = n.pkg,
            subject = n.title, cleanBody = n.text, snippet = n.text.take(240),
        )
        EmailRow(email, EmailSenderInfo(name, name, n.pkg, n.pkg, n.pkg, EmailSenderTier.UPI_APP, false),
            parse(n.title, n.text, config), PaymentSource.NOTIFICATION)
    }
}
