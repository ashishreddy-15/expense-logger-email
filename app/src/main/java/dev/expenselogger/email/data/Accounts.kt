package dev.expenselogger.email.data

import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.ledger.PaymentSource
import dev.expenselogger.email.core.parser.IgnoreReason
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.core.parser.TransactionParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** One of your accounts or cards, with this period's spending. */
data class AccountSummary(
    /** Last digits, as you listed them (or as emails print them when you listed none). */
    val digits: String,
    /** Your name for it, if you gave one. */
    val name: String?,
    /** A name guessed from the emails: "HDFC card", "SBI account". Null if no email mentions it. */
    val suggested: String?,
    /** Net spending this period (refunds subtract). */
    val spent: Double,
    val count: Int,
    /** Payment ids this period, newest first. */
    val paymentIds: List<String>,
    /** Other numbers for the same money, e.g. the debit card of this account. */
    val aliases: List<String> = emptyList(),
) {
    val isCard: Boolean get() = suggested?.endsWith("card") == true
    /** What to show: your name, else "HDFC card ··1234", else "··1234". */
    val label: String get() = name ?: listOfNotNull(suggested, "··$digits").joinToString(" ")
}

/** An account emails mention that isn't in your list, so its payments are being skipped. */
data class NewAccount(val digits: String, val suggested: String?, val messages: Int)

/** "Card ··4321 is part of account ··1234": their balances follow on from each other. */
data class LinkSuggestion(val number: String, val suggested: String?, val into: String, val matches: Int)

data class AccountsReport(
    val accounts: List<AccountSummary>,
    /** Email payments that name no account (common for UPI), this period. */
    val noAccount: AccountSummary?,
    val newAccounts: List<NewAccount>,
    val links: List<LinkSuggestion> = emptyList(),
) {
    /** Things waiting for you on the Accounts page. */
    val toReview: Int get() = newAccounts.size + links.size
}

object Accounts {

    fun report(
        rows: List<EmailRow>,
        payments: List<Payment>,
        myAccounts: Set<String>,
        names: Map<String, String>,
        dismissed: Set<String>,
        aliases: Map<String, String> = emptyMap(),
        dismissedLinks: Set<String> = emptySet(),
        inPeriod: ((LocalDate) -> Boolean)? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): AccountsReport {
        fun counts(p: Payment) = inPeriod == null ||
            inPeriod(Instant.ofEpochMilli(p.timeMillis).atZone(zone).toLocalDate())
        val emailPayments = payments.filter { it.source != PaymentSource.CASH && counts(it) }

        fun isAlias(d: String) = aliases.keys.any { TransactionParser.matchesAccount(it, d) }
        val listed = myAccounts.ifEmpty { payments.mapNotNull { it.account }.toSet() }.filterNot(::isAlias)
        val suggestions = suggestions(rows)
        fun suggestionFor(d: String) = suggestions.entries.firstOrNull { TransactionParser.matchesAccount(d, it.key) }?.value

        val accounts = listed.map { d ->
            val numbers = listOf(d) + aliases.filterValues { it == d }.keys
            val mine = emailPayments.filter { p ->
                p.account?.let { a -> numbers.any { TransactionParser.matchesAccount(it, a) } } == true
            }.sortedByDescending { it.timeMillis }
            AccountSummary(
                digits = d,
                name = names[d]?.takeIf { it.isNotBlank() },
                suggested = suggestionFor(d),
                spent = mine.sumOf { it.amount },
                count = mine.size,
                paymentIds = mine.map { it.id },
                aliases = numbers.drop(1).sorted(),
            )
        }.sortedWith(compareByDescending<AccountSummary> { it.spent }.thenBy { it.digits })

        val none = emailPayments.filter { it.account == null }.sortedByDescending { it.timeMillis }
        val noAccount = if (none.isEmpty()) null else AccountSummary(
            "", "No account in email", null, none.sumOf { it.amount }, none.size, none.map { it.id },
        )

        val newAccounts = if (myAccounts.isEmpty()) emptyList() else rows
            .filter { (it.result as? ParseResult.Ignored)?.reason == IgnoreReason.NOT_MY_ACCOUNT }
            .mapNotNull { r ->
                (TransactionParser.parseContent(EmailPipeline.fusedText(r.email)) as? ParseResult.Transaction)?.account
            }
            .filter { a -> dismissed.none { TransactionParser.matchesAccount(it, a) } }
            .filterNot(::isAlias)
            .groupingBy { it }.eachCount()
            .map { (d, n) -> NewAccount(d, suggestionFor(d), n) }
            .sortedByDescending { it.messages }

        val links = linkSuggestions(rows, accounts.filterNot { it.isCard }.map { it.digits }, aliases, dismissedLinks)
        val linked = links.map { it.number }.toSet()
        return AccountsReport(accounts, noAccount, newAccounts.filterNot { it.digits in linked }, links)
    }

    private data class Seen(val time: Long, val txn: ParseResult.Transaction, val bank: String?, val card: Boolean)

    private fun seen(rows: List<EmailRow>): List<Seen> = rows.mapNotNull { r ->
        val fused = EmailPipeline.fusedText(r.email)
        val t = when (val res = r.result) {
            is ParseResult.Transaction -> res
            is ParseResult.Ignored -> if (res.reason == IgnoreReason.NOT_MY_ACCOUNT) {
                TransactionParser.parseContent(fused) as? ParseResult.Transaction
            } else null
        } ?: return@mapNotNull null
        val d = t.account ?: return@mapNotNull null
        Seen(r.email.timeMillis, t, bankName(r.email.fromDomain), isCard(fused, d))
    }

    fun linkSuggestions(
        rows: List<EmailRow>,
        accountNumbers: List<String>,
        aliases: Map<String, String>,
        dismissedLinks: Set<String>,
        tolerance: Double = 1.0,
    ): List<LinkSuggestion> {
        val all = seen(rows).filter { it.txn.balance != null }
        val cards = all.filter { it.card }.map { it.txn.account!! }.toSet()
            .filter { c ->
                aliases.keys.none { TransactionParser.matchesAccount(it, c) } &&
                    accountNumbers.none { TransactionParser.matchesAccount(it, c) }
            }
        val suggestions = suggestions(rows)
        val out = mutableListOf<LinkSuggestion>()
        for (card in cards) {
            val cardTxns = all.filter { it.txn.account == card }
            val bank = cardTxns.firstNotNullOfOrNull { it.bank }
            val best = accountNumbers.mapNotNull { acct ->
                if ("$card>$acct" in dismissedLinks) return@mapNotNull null
                val acctTxns = all.filter { a -> a.txn.account?.let { TransactionParser.matchesAccount(acct, it) } == true }
                if (acctTxns.isEmpty() || (bank != null && acctTxns.none { it.bank == bank })) return@mapNotNull null
                var good = 0
                var bad = 0
                var prev: Seen? = null
                for (x in (cardTxns + acctTxns).sortedBy { it.time }) {
                    val p = prev
                    if (p != null && (p.txn.account == card) != (x.txn.account == card)) {
                        val expected = p.txn.balance!! + if (x.txn.outflow) -x.txn.amount else x.txn.amount
                        if (abs(expected - x.txn.balance!!) < tolerance) good++ else bad++
                    }
                    prev = x
                }
                if (good > 0 && good > bad) acct to good else null
            }.maxByOrNull { it.second } ?: continue
            out += LinkSuggestion(card, suggestions[card], best.first, best.second)
        }
        return out.sortedByDescending { it.matches }
    }

    fun suggestions(rows: List<EmailRow>): Map<String, String> {
        val votes = mutableMapOf<String, MutableMap<String, Int>>()
        for (r in rows) {
            val fused = EmailPipeline.fusedText(r.email)
            val t = TransactionParser.parseContent(fused) as? ParseResult.Transaction ?: continue
            val d = t.account ?: continue
            val bank = bankName(r.email.fromDomain) ?: continue
            val guess = "$bank ${if (isCard(fused, d)) "card" else "account"}"
            votes.getOrPut(d) { mutableMapOf() }.merge(guess, 1, Int::plus)
        }
        return votes.mapValues { (_, v) -> v.maxBy { it.value }.key }
    }

    fun isCard(body: String, digits: String): Boolean {
        val at = body.indexOf(digits).takeIf { it >= 0 } ?: return false
        val before = body.substring(maxOf(0, at - 30), at).lowercase()
        val card = before.lastIndexOf("card")
        val acct = maxOf(before.lastIndexOf("a/c"), before.lastIndexOf("acct"), before.lastIndexOf("account"))
        return card >= 0 && card > acct
    }

    private val banks = listOf(
        "hdfc" to "HDFC",
        "icici" to "ICICI",
        "sbicard" to "SBI",
        "sbi" to "SBI",
        "axis" to "Axis",
        "kotak" to "Kotak",
        "idfc" to "IDFC First",
        "yesbank" to "Yes Bank",
        "indusind" to "IndusInd",
        "pnb" to "PNB",
        "bankofindia" to "Bank of India",
        "bankofbaroda" to "Bank of Baroda",
        "canara" to "Canara",
        "unionbank" to "Union Bank",
        "federal" to "Federal",
        "aubank" to "AU",
        "rbl" to "RBL",
        "sc.com" to "Standard Chartered",
        "hsbc" to "HSBC",
        "americanexpress" to "Amex",
        "amex" to "Amex",
        "paytm" to "Paytm",
        "amazonpay" to "Amazon Pay",
        "cred.club" to "CRED",
        "phonepe" to "PhonePe",
    )

    /** "hdfcbank.bank.in" -> "HDFC". Null when the domain isn't a known bank. */
    fun bankName(domain: String): String? {
        val d = domain.lowercase()
        return banks.firstOrNull { (key, _) -> d.contains(key) }?.second
    }
}
