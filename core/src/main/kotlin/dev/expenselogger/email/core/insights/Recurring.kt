package dev.expenselogger.email.core.insights

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Money put into savings or investments (positive) or taken out (negative), for recurring checks. */
data class SavingEvent(val timeMillis: Long, val amount: Double, val payee: String?)

/**
 * "Looks like a monthly bill / SIP": a payee paid a similar amount in each of the last few
 * budget months, not yet a commitment and not dismissed. [amount] is the latest payment,
 * offered as the expected amount.
 */
data class Suggestion(
    val payeeKey: String,
    /** The payee as banks print it (latest payment). */
    val name: String,
    val amount: Double,
    /** BILL for spending, SAVING for investments. */
    val kind: CommitmentKind,
    /** How many budget months in a row it was paid. */
    val months: Int,
    /** Day of month it usually goes out (latest payment's day). */
    val usualDay: Int?,
)

/** A SAVING commitment (SIP) that hasn't gone out this budget month, a few days past its usual day. */
data class MissedSaving(val commitment: Commitment, val usualDay: Int)

/** Recurring payments: suggestions and missed SIPs. Pure, so it's unit-tested. */
object Recurring {
    private const val MIN_BILL = 300.0
    private const val MIN_SAVING = 100.0
    private const val TOLERANCE = 0.15
    private const val MAX_PER_MONTH = 3
    private const val MAX_SUGGESTIONS = 5

    private class Pay(val date: LocalDate, val time: Long, val amount: Double, val payee: String?)

    private fun dateOf(t: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()

    private fun median(v: List<Double>): Double {
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /**
     * Payees paid a similar amount in each of the last 2+ complete budget months (the current month
     * may or may not have it yet). Max 5, biggest first.
     */
    fun suggestions(
        spends: List<SpendEvent>,
        savings: List<SavingEvent>,
        commitments: List<Commitment>,
        dismissed: Set<String>,
        settings: BudgetSettings,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Suggestion> {
        val skip = commitments.map { it.payeeKey }.toSet() + dismissed
        val cur = Insights.periodContaining(today, settings.periodStartDay)
        val complete = mutableListOf<Period>()
        var p = cur
        repeat(3) { p = p.previous(settings.periodStartDay); complete += p }
        val minBill = maxOf(MIN_BILL, (settings.monthlyBudget ?: 0.0) * 0.02)

        fun build(pays: List<Pay>, kind: CommitmentKind, minAmount: Double): List<Suggestion> {
            val byKey = pays.filter { it.amount > 0 && it.date < cur.endExclusive }
                .groupBy { Insights.normalizePayee(it.payee) }
            return byKey.mapNotNull { (key, list) ->
                if (key == Insights.UNKNOWN_PAYEE || key in skip) return@mapNotNull null
                val perMonth = (listOf(cur) + complete).associateWith { per -> list.filter { it.date in per } }
                if (perMonth.values.any { it.size > MAX_PER_MONTH }) return@mapNotNull null
                val run = complete.takeWhile { perMonth.getValue(it).isNotEmpty() }
                if (run.size < 2) return@mapNotNull null
                val totals = run.map { per -> perMonth.getValue(per).sumOf { it.amount } }
                val med = median(totals)
                if (med < minAmount) return@mapNotNull null
                if (totals.any { kotlin.math.abs(it - med) > TOLERANCE * med }) return@mapNotNull null
                val latest = list.maxBy { it.time }
                Suggestion(
                    payeeKey = key,
                    name = latest.payee?.trim().orEmpty().ifEmpty { key },
                    amount = latest.amount,
                    kind = kind,
                    months = run.size + if (perMonth.getValue(cur).isNotEmpty()) 1 else 0,
                    usualDay = latest.date.dayOfMonth,
                )
            }
        }

        val bills = build(spends.map { Pay(dateOf(it.timeMillis, zone), it.timeMillis, it.amount, it.payee) }, CommitmentKind.BILL, minBill)
        val sips = build(savings.map { Pay(dateOf(it.timeMillis, zone), it.timeMillis, it.amount, it.payee) }, CommitmentKind.SAVING, MIN_SAVING)
        return (bills + sips).sortedByDescending { it.amount }.take(MAX_SUGGESTIONS)
    }

    /**
     * SAVING commitments with no payment this budget month although today is more than [graceDays]
     * past the day they usually go out (the day of the latest payment before this month).
     */
    fun missedSavings(
        savings: List<SavingEvent>,
        commitments: List<Commitment>,
        settings: BudgetSettings,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        graceDays: Int = 3,
    ): List<MissedSaving> {
        val cur = Insights.periodContaining(today, settings.periodStartDay)
        val puts = savings.filter { it.amount > 0 }.map { Pair(Insights.normalizePayee(it.payee), it) }
        return commitments.filter { it.kind == CommitmentKind.SAVING }.mapNotNull { c ->
            val mine = puts.filter { it.first == c.payeeKey }.map { it.second }
            val before = mine.filter { dateOf(it.timeMillis, zone) < cur.start }
            val last = before.maxByOrNull { it.timeMillis } ?: return@mapNotNull null
            val usual = dateOf(last.timeMillis, zone).dayOfMonth
            if (mine.any { dateOf(it.timeMillis, zone) in cur }) return@mapNotNull null
            val month = if (usual >= cur.start.dayOfMonth) cur.start else cur.start.plusMonths(1)
            val expected = month.withDayOfMonth(minOf(usual, month.lengthOfMonth()))
            if (today > expected.plusDays(graceDays.toLong())) MissedSaving(c, usual) else null
        }
    }
}
