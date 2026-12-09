package dev.expenselogger.email.core.parser

import kotlin.math.abs

/** A parsed transaction together with where and when it was seen. */
data class SeenTxn(
    val id: String,
    val timeMillis: Long,
    val source: String,
    val txn: ParseResult.Transaction,
)

/**
 * Money that moved between two alerts without any alert explaining it.
 * Negative [unexplained] = money left the account with no message: a likely missed spend.
 */
data class BalanceGap(
    val account: String,
    val series: String,
    val fromTime: Long,
    val toTime: Long,
    val unexplained: Double,
)

object Analysis {

    /**
     * Walk each account's alerts in time order. Whenever an alert states a balance (or card
     * available limit), compare it with the previous stated value plus every transaction in
     * between. A mismatch means a transaction we never saw a message for.
     */
    fun balanceGaps(
        items: List<SeenTxn>,
        tolerance: Double = 1.0,
        /** Maps a number to its account (a debit card to its bank account), so both are one series. */
        accountOf: (String) -> String = { it },
    ): List<BalanceGap> {
        val gaps = mutableListOf<BalanceGap>()
        val byAccount = items.filter { it.txn.account != null }.groupBy { accountOf(it.txn.account!!) }
        for ((account, txns) in byAccount) {
            val sorted = txns.sortedBy { it.timeMillis }
            gaps += walk(account, "balance", sorted, tolerance) { it.balance }
            // A card spend lowers the available limit, a bill payment raises it: same sign rule.
            gaps += walk(account, "card limit", sorted, tolerance) { it.availableLimit }
        }
        return gaps.sortedByDescending { it.toTime }
    }

    private fun walk(
        account: String,
        series: String,
        sorted: List<SeenTxn>,
        tolerance: Double,
        value: (ParseResult.Transaction) -> Double?,
    ): List<BalanceGap> {
        val out = mutableListOf<BalanceGap>()
        var last: Double? = null
        var lastTime = 0L
        var movedSince = 0.0
        for (item in sorted) {
            val t = item.txn
            movedSince += if (t.outflow) -t.amount else t.amount
            val stated = value(t) ?: continue
            val prev = last
            if (prev != null) {
                val unexplained = stated - (prev + movedSince)
                if (abs(unexplained) >= tolerance) {
                    out += BalanceGap(account, series, lastTime, item.timeMillis, unexplained)
                }
            }
            last = stated
            lastTime = item.timeMillis
            movedSince = 0.0
        }
        return out
    }

    /**
     * Find transfers between your own accounts that no single message reveals: a debit from
     * one account and a credit of the same amount into a DIFFERENT account within
     * [windowMillis]. Returns the ids of both sides. Both accounts must be in [myAccounts];
     * without that list a spend could be paired with an unrelated credit of the same amount,
     * so nothing is paired.
     */
    fun pairedSelfTransfers(
        items: List<SeenTxn>,
        myAccounts: Set<String>,
        windowMillis: Long = 30 * 60 * 1000L,
    ): Set<String> {
        if (myAccounts.isEmpty()) return emptySet()
        fun mine(a: String?) = a != null && myAccounts.any { TransactionParser.matchesAccount(it, a) }
        fun same(a: String?, b: String?) = a != null && b != null && TransactionParser.matchesAccount(a, b)
        val debits = items.filter { it.txn.kind == TxnKind.DEBIT && mine(it.txn.account) }.sortedBy { it.timeMillis }
        val credits = items.filter { it.txn.kind == TxnKind.CREDIT && mine(it.txn.account) }
        val used = mutableSetOf<String>()
        val out = mutableSetOf<String>()
        for (d in debits) {
            val c = credits.filter {
                it.id !in used &&
                    !same(it.txn.account, d.txn.account) &&
                    abs(it.txn.amount - d.txn.amount) < 0.01 &&
                    abs(it.timeMillis - d.timeMillis) <= windowMillis
            }.minByOrNull { abs(it.timeMillis - d.timeMillis) } ?: continue
            used += c.id
            out += d.id
            out += c.id
        }
        return out
    }

    /**
     * Pair notification-derived transactions with email-derived ones: same amount and
     * direction within [windowMillis], or the same reference number.
     * Returns the ids of notification transactions that have NO email counterpart:
     * these are what optional UPI notifications add on top of email alerts.
     */
    fun notificationOnly(
        notifications: List<SeenTxn>,
        emails: List<SeenTxn>,
        windowMillis: Long = 15 * 60 * 1000L,
    ): Set<String> {
        val unmatched = mutableSetOf<String>()
        val used = mutableSetOf<String>()
        for (n in notifications.sortedBy { it.timeMillis }) {
            val match = emails.firstOrNull { e ->
                e.id !in used && (
                    (n.txn.reference != null && n.txn.reference == e.txn.reference) ||
                        (abs(e.txn.amount - n.txn.amount) < 0.01 &&
                            e.txn.outflow == n.txn.outflow &&
                            abs(e.timeMillis - n.timeMillis) <= windowMillis)
                    )
            }
            if (match == null) unmatched += n.id else used += match.id
        }
        return unmatched
    }
}
