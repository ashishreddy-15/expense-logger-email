package dev.expenselogger.email.core.insights

import dev.expenselogger.email.core.ledger.Category
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.ledger.SpendKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max

data class CategoryStat(
    /** Null = not categorised yet. */
    val category: Category?,
    val total: Double,
    val count: Int,
    val lastPeriodTotal: Double,
)

data class CategoryReport(
    /** This period, net of refunds, largest first; uncategorised included as category = null. */
    val stats: List<CategoryStat>,
    val needs: Double,
    val wants: Double,
    val uncategorized: Double,
    /** Sum and count of payments you regretted this period. */
    val regretted: Double,
    val regrettedCount: Int,
    val worthIt: Double,
    /** Spends still without a category: today / this period. */
    val toSortToday: Int,
    val toSortPeriod: Int,
)

data class Streaks(
    /** Consecutive days reviewed, ending today (or yesterday if today isn't reviewed yet). */
    val reviewDays: Int,
    /** Consecutive full days (ending yesterday) with spending at or under the even daily share. 0 without a budget. */
    val underLimitDays: Int,
    val reviewedToday: Boolean,
)

object CategoryInsights {

    fun report(
        payments: List<Payment>,
        categories: List<Category>,
        period: Period,
        lastPeriod: Period,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): CategoryReport {
        fun date(p: Payment) = Instant.ofEpochMilli(p.timeMillis).atZone(zone).toLocalDate()
        val byId = categories.associateBy { it.id }
        val now = payments.filter { date(it) in period && !date(it).isAfter(today) }
        val before = payments.filter { date(it) in lastPeriod }

        val lastTotals = before.groupBy { it.categoryId }.mapValues { (_, l) -> l.sumOf { it.amount } }
        val stats = now.groupBy { it.categoryId }
            .map { (id, list) ->
                CategoryStat(id?.let { byId[it] }, list.sumOf { it.amount }, list.count { !it.isRefund }, lastTotals[id] ?: 0.0)
            }
            .filter { it.total > 0 || it.count > 0 }
            .sortedByDescending { it.total }

        var needs = 0.0
        var wants = 0.0
        var uncategorized = 0.0
        for (p in now) {
            when (p.categoryId?.let { byId[it] }?.kind) {
                SpendKind.NEED -> needs += p.amount
                SpendKind.WANT -> wants += p.amount
                null -> uncategorized += p.amount
            }
        }
        val regrets = now.filter { it.worth == false && !it.isRefund }
        return CategoryReport(
            stats = stats,
            needs = needs,
            wants = wants,
            uncategorized = uncategorized,
            regretted = regrets.sumOf { it.amount },
            regrettedCount = regrets.size,
            worthIt = now.filter { it.worth == true && !it.isRefund }.sumOf { it.amount },
            toSortToday = now.count { it.needsCategory && date(it) == today },
            toSortPeriod = now.count { it.needsCategory },
        )
    }

    fun streaks(
        reviewedDates: Set<LocalDate>,
        payments: List<Payment>,
        settings: BudgetSettings,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        /** Bill payments (payee match) don't count towards a day's spend; their expected amounts shrink the even share. */
        commitments: List<Commitment> = emptyList(),
    ): Streaks {
        val reviewedToday = today in reviewedDates
        var d = if (reviewedToday) today else today.minusDays(1)
        var review = 0
        while (d in reviewedDates) { review++; d = d.minusDays(1) }

        var under = 0
        val budget = settings.monthlyBudget
        if (budget != null && budget > 0) {
            val bills = commitments.filter { it.kind == CommitmentKind.BILL }
            val billKeys = bills.map { it.payeeKey }.toSet()
            val billsExpected = bills.sumOf { it.expected }
            val daily = payments.filter { Insights.normalizePayee(it.payee) !in billKeys }
                .groupBy { Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() }
                .mapValues { (_, l) -> l.sumOf { it.amount } }
            val earliest = daily.keys.minOrNull()
            var day = today.minusDays(1)
            while (earliest != null && !day.isBefore(earliest)) {
                val period = Insights.periodContaining(day, settings.periodStartDay)
                val even = max(0.0, budget - billsExpected) / period.days
                if ((daily[day] ?: 0.0) > even) break
                under++
                day = day.minusDays(1)
            }
        }
        return Streaks(review, under, reviewedToday)
    }
}
