package dev.expenselogger.email.core.parser

import kotlin.math.abs

/**
 * Where the parsed amount, payee and account appear in the original message, so the app can
 * show what was read. Searches the text for the values the parser found (the parser itself
 * is unchanged). Each value is marked once, at its first match; ranges never overlap.
 */
object Highlights {
    private val I = setOf(RegexOption.IGNORE_CASE)
    private const val NUM = """([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    private val currencyAmount = Regex("""(?:rs\.?|inr|₹)\s*:?\s*$NUM""", I)
    private val verbAmount = Regex(
        """\b(?:debited|credited|deducted|withdrawn|spent|paid|sent|received|reversed|refunded)\s+(?:by|for|with|of)?\s*$NUM""",
        I,
    )

    fun find(body: String, txn: ParseResult.Transaction): List<IntRange> {
        val found = listOfNotNull(amount(body, txn.amount), party(body, txn.counterparty), account(body, txn.account))
        val out = mutableListOf<IntRange>()
        for (r in found.sortedBy { it.first }) {
            if (out.none { it.first <= r.last && r.first <= it.last }) out += r
        }
        return out
    }

    /**
     * The first figure equal to the parsed amount: with its currency mark ("Rs.349.00"), or just
     * the number after a verb ("debited by 349").
     */
    private fun amount(body: String, value: Double): IntRange? {
        fun matches(m: MatchResult) = m.groupValues[1].replace(",", "").toDoubleOrNull()?.let { abs(it - value) < 0.005 } == true
        val withMark = currencyAmount.findAll(body).filter(::matches).map { it.range }
        val afterVerb = verbAmount.findAll(body).filter(::matches).map { it.groups[1]!!.range }
        return (withMark + afterVerb).minByOrNull { it.first }
    }

    /** The payee as written, case and spacing aside (the parser collapses whitespace). */
    private fun party(body: String, party: String?): IntRange? {
        val words = party?.trim()?.split(Regex("""\s+"""))?.filter { it.isNotEmpty() } ?: return null
        if (words.isEmpty()) return null
        return Regex(words.joinToString("""\s+""") { Regex.escape(it) }, I).find(body)?.range
    }

    /** The account digits with any mask in front ("XX1234", "**1234"), not inside a longer number. */
    private fun account(body: String, digits: String?): IntRange? {
        if (digits.isNullOrEmpty()) return null
        return Regex("""[xX*]*(?<![0-9])${Regex.escape(digits)}(?![0-9])""").find(body)?.range
    }
}
