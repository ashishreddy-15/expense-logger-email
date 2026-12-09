package dev.expenselogger.email.core.insights

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.max

/** One spend (positive) or refund (negative amount). Card-bill payments and own transfers never get here. */
data class SpendEvent(
    val timeMillis: Long,
    val amount: Double,
    val payee: String?,
)

data class BudgetSettings(
    /** Monthly spending budget. Null = not set (the app still shows patterns, just no limits). */
    val monthlyBudget: Double? = null,
    /** Day the budget month starts (e.g. salary day). 1..28. */
    val periodStartDay: Int = 1,
    /** Monthly take-home pay, for "hours of work" translation. Optional. */
    val monthlyIncome: Double? = null,
    val hoursPerMonth: Double = 176.0,
    /** Payments at or below this are "small". */
    val smallThreshold: Double = 300.0,
)

/** A budget month: [start, endExclusive). */
data class Period(val start: LocalDate, val endExclusive: LocalDate) {
    val days: Int get() = ChronoUnit.DAYS.between(start, endExclusive).toInt()
    fun indexOf(d: LocalDate): Int = ChronoUnit.DAYS.between(start, d).toInt()
    operator fun contains(d: LocalDate) = !d.isBefore(start) && d.isBefore(endExclusive)
    fun previous(startDay: Int) = Insights.periodContaining(start.minusDays(1), startDay)
}

enum class PaceStatus { ON_TRACK, WATCH, OVER }

/** Bill: set aside from the budget up front. Saving: outside the budget. */
enum class CommitmentKind { BILL, SAVING }

/**
 * A monthly commitment: a payee you pay every month (rent, Wi-Fi, a SIP) and how much you
 * expect. [payeeKey] is [Insights.normalizePayee] of the payee as banks print it.
 */
data class Commitment(
    val payeeKey: String,
    val name: String,
    val expected: Double,
    val kind: CommitmentKind = CommitmentKind.BILL,
)

/** A bill this budget month: what was paid to it so far (0 = not paid yet); [usualDay] = day of month of its latest payment before this period. */
data class BillStatus(val commitment: Commitment, val paid: Double, val usualDay: Int? = null) {
    val isPaid: Boolean get() = paid > 0
    /** What the budget keeps for it: the amount paid, or the expected amount until it's paid. */
    val setAside: Double get() = if (isPaid) paid else commitment.expected
}

data class Pace(
    /** What you'd have spent by end of today if spending evenly. */
    val expectedByToday: Double,
    /** Positive = ahead of pace (overspending). */
    val aheadBy: Double,
    val status: PaceStatus,
)

data class PayeeStat(val name: String, val total: Double, val count: Int)

data class SmallSpends(val count: Int, val total: Double, val shareOfSpend: Double, val perYear: Double)

data class TimePattern(
    /** [weekday 0=Mon..6][block 0..7], 3-hour blocks starting at midnight. Net spend. */
    val grid: Array<DoubleArray>,
    val lateNightShare: Double,
    val weekendShare: Double,
    val peakDay: DayOfWeek?,
    val peakBlock: Int?,
    val daysCovered: Int,
)

data class Report(
    val today: LocalDate,
    val period: Period,
    val settings: BudgetSettings,
    val spentToday: Double,
    val spentPeriod: Double,
    /** Daily amount that keeps you within budget for the rest of the period (null without budget). */
    val dailyAllowance: Double?,
    /** dailyAllowance - spentToday. Negative = over today's limit. */
    val leftToday: Double?,
    /** Tomorrow's daily limit given what's been spent so far, today included. Null without budget or on the last day. */
    val tomorrowAllowance: Double?,
    val pace: Pace?,
    /** Straight-line projection to period end; null in the first 2 days (too noisy). */
    val projected: Double?,
    /** Cumulative spend per day of this period, up to today (index 0 = period start). */
    val cumulativeThis: List<Double>,
    /** Cumulative spend per day of the previous period, full length. */
    val cumulativeLast: List<Double>,
    /** Previous period's spend by the same day-of-period as today. */
    val lastPeriodBySameDay: Double,
    val weekToDate: Double,
    /** Median of the previous 8 weeks' spend over the same weekdays (Mon..today). Null if no history. */
    val usualWeekToDate: Double?,
    val paymentsThisPeriod: Int,
    val paymentsLastBySameDay: Int,
    val small: SmallSpends,
    val topPayees: List<PayeeStat>,
    val newPayees: Int,
    val time: TimePattern,
    /** Net spend per day for the last 6 full weeks + this week (Mon-aligned). */
    val calendarStart: LocalDate,
    val daily: Map<LocalDate, Double>,
    val noSpendDaysThisPeriod: Int,
    val daysOverAllowance: Int,
    val biggest: List<SpendEvent>,
    /** Hours of work this period's spending equals (null without income). */
    val hoursOfWork: Double?,
    val hourlyRate: Double?,
    // ---- Monthly bills. spentToday/spentPeriod/daily stay TOTALS (bills included).
    // dailyAllowance, leftToday, tomorrowAllowance, pace, projected (= bills + flexible
    // projection) and daysOverAllowance are worked out on the FLEXIBLE part only.
    /** Every BILL commitment for this period, paid or not. */
    val bills: List<BillStatus> = emptyList(),
    /** Sum of [BillStatus.setAside]. */
    val billsSetAside: Double = 0.0,
    /** Budget minus [billsSetAside], at least 0. Null without budget. */
    val flexibleBudget: Double? = null,
    /** Spending today / this period that isn't a bill payment. */
    val flexibleSpentToday: Double = 0.0,
    val flexibleSpentPeriod: Double = 0.0,
    /** Flexible net spend per day (same range as [daily]). */
    val dailyFlexible: Map<LocalDate, Double> = emptyMap(),
    /** Even daily share of the flexible budget (the dashed line, streaks). Null without budget. */
    val evenShare: Double? = null,
    /** Yesterday's daily limit, worked out the same way as today's. Null without budget. */
    val yesterdayAllowance: Double? = null,
)

object Insights {

    fun periodContaining(date: LocalDate, startDay: Int): Period {
        val sd = startDay.coerceIn(1, 28)
        val start = if (date.dayOfMonth >= sd) date.withDayOfMonth(sd) else date.minusMonths(1).withDayOfMonth(sd)
        return Period(start, start.plusMonths(1))
    }

    fun report(
        events: List<SpendEvent>,
        settings: BudgetSettings,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        /** Monthly commitments; only BILL ones affect the budget. A spend is a bill payment when its payee matches. */
        commitments: List<Commitment> = emptyList(),
    ): Report {
        fun dateOf(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()

        val today = dateOf(nowMillis)
        val period = periodContaining(today, settings.periodStartDay)
        val last = period.previous(settings.periodStartDay)
        val dayIdx = period.indexOf(today)

        // ---- bills: a spend is a bill payment when its payee matches a BILL commitment
        val billList = commitments.filter { it.kind == CommitmentKind.BILL }
        val billIndex = HashMap<String, Int>()
        billList.forEachIndexed { i, c -> billIndex.putIfAbsent(c.payeeKey, i) }
        fun billOf(e: SpendEvent): Int? = billIndex[normalizePayee(e.payee)]

        val daily = HashMap<LocalDate, Double>()
        val flexDaily = HashMap<LocalDate, Double>()
        val dailyCount = HashMap<LocalDate, Int>()
        for (e in events) {
            val d = dateOf(e.timeMillis)
            daily[d] = (daily[d] ?: 0.0) + e.amount
            if (billOf(e) == null) flexDaily[d] = (flexDaily[d] ?: 0.0) + e.amount
            if (e.amount > 0) dailyCount[d] = (dailyCount[d] ?: 0) + 1
        }
        fun spendOn(d: LocalDate) = daily[d] ?: 0.0
        fun sumOver(m: Map<LocalDate, Double>, from: LocalDate, toExclusive: LocalDate): Double {
            var s = 0.0
            var d = from
            while (d.isBefore(toExclusive)) { s += m[d] ?: 0.0; d = d.plusDays(1) }
            return s
        }
        fun sumDays(from: LocalDate, toExclusive: LocalDate) = sumOver(daily, from, toExclusive)
        fun billStatuses(p: Period, toExclusive: LocalDate): List<BillStatus> {
            val paid = DoubleArray(billList.size)
            val usual = arrayOfNulls<Pair<LocalDate, Int>>(billList.size)
            for (e in events) {
                val i = billOf(e) ?: continue
                val d = dateOf(e.timeMillis)
                if (d in p && d.isBefore(toExclusive)) paid[i] += e.amount
                else if (d.isBefore(p.start) && e.amount > 0 && (usual[i]?.first?.isBefore(d) != false)) usual[i] = d to d.dayOfMonth
            }
            return billList.mapIndexed { i, c -> BillStatus(c, paid[i], usual[i]?.second) }
        }
        fun cumulative(p: Period, upToIndexInclusive: Int): List<Double> {
            var run = 0.0
            return (0..upToIndexInclusive).map { i -> run += spendOn(p.start.plusDays(i.toLong())); run }
        }

        val spentToday = spendOn(today)
        val spentPeriod = sumDays(period.start, today.plusDays(1))

        // ---- flexible part: spending that isn't a bill payment, against budget minus bills set aside
        val bills = billStatuses(period, today.plusDays(1))
        val billsSetAside = bills.sumOf { it.setAside }
        val flexToday = flexDaily[today] ?: 0.0
        val flexPeriod = sumOver(flexDaily, period.start, today.plusDays(1))
        val flexBeforeToday = flexPeriod - flexToday

        // ---- budget, allowance, pace
        val budget = settings.monthlyBudget?.takeIf { it > 0 }
        val daysLeftInclToday = period.days - dayIdx
        val flexBudget = budget?.let { max(0.0, it - billsSetAside) }
        val allowance = flexBudget?.let { max(0.0, it - flexBeforeToday) / daysLeftInclToday }
        val pace = flexBudget?.let {
            val expected = it * (dayIdx + 1) / period.days
            val ahead = flexPeriod - expected
            val status = when {
                ahead <= 0 -> PaceStatus.ON_TRACK
                ahead <= 0.10 * it -> PaceStatus.WATCH
                else -> PaceStatus.OVER
            }
            Pace(expected, ahead, status)
        }
        val projected = if (dayIdx >= 2) billsSetAside + flexPeriod / (dayIdx + 1) * period.days else null

        // ---- yesterday's limit, worked out the way today's is (flexible numbers)
        val yesterdayAllowance = flexBudget?.let { fb ->
            if (dayIdx >= 1) {
                val y = dayIdx - 1
                val before = sumOver(flexDaily, period.start, period.start.plusDays(y.toLong()))
                max(0.0, fb - before) / (period.days - y)
            } else {
                // Yesterday was the last day of the previous budget month, with that month's bills.
                val lastBills = billStatuses(last, last.endExclusive).sumOf { it.setAside }
                val lastFlex = max(0.0, budget - lastBills)
                val before = sumOver(flexDaily, last.start, last.endExclusive.minusDays(1))
                max(0.0, lastFlex - before)
            }
        }

        val cumThis = cumulative(period, dayIdx)
        val cumLast = cumulative(last, last.days - 1)
        val lastSame = cumLast.getOrElse(minOf(dayIdx, cumLast.size - 1)) { 0.0 }

        // ---- week vs usual week
        val monday = today.with(DayOfWeek.MONDAY)
        val weekToDate = sumDays(monday, today.plusDays(1))
        val earliest = events.minOfOrNull { dateOf(it.timeMillis) }
        val pastWeeks = (1..8).mapNotNull { w ->
            val m = monday.minusWeeks(w.toLong())
            if (earliest == null || m.isBefore(earliest)) null
            else sumDays(m, m.plusDays(ChronoUnit.DAYS.between(monday, today) + 1))
        }
        val usualWeek = pastWeeks.takeIf { it.size >= 2 }?.sorted()?.let { s ->
            if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
        }

        // ---- payment counts
        fun countDays(from: LocalDate, toExclusive: LocalDate): Int {
            var c = 0
            var d = from
            while (d.isBefore(toExclusive)) { c += dailyCount[d] ?: 0; d = d.plusDays(1) }
            return c
        }
        val payments = countDays(period.start, today.plusDays(1))
        val paymentsLastSame = countDays(last.start, last.start.plusDays(minOf(dayIdx, last.days - 1).toLong() + 1))

        // ---- this period's spends
        val periodEvents = events.filter { dateOf(it.timeMillis) in period && !dateOf(it.timeMillis).isAfter(today) }
        val spends = periodEvents.filter { it.amount > 0 }
        val smallList = spends.filter { it.amount <= settings.smallThreshold }
        val smallTotal = smallList.sumOf { it.amount }
        val small = SmallSpends(
            count = smallList.size,
            total = smallTotal,
            shareOfSpend = if (spentPeriod > 0) smallTotal / spentPeriod else 0.0,
            perYear = smallTotal / (dayIdx + 1) * 365,
        )

        fun key(p: String?) = normalizePayee(p)
        val topPayees = spends.groupBy { key(it.payee) }
            .map { (k, list) -> PayeeStat(k, list.sumOf { it.amount }, list.size) }
            .sortedByDescending { it.total }
            .take(6)
        val seenBefore = events.filter { dateOf(it.timeMillis).isBefore(period.start) && it.amount > 0 }
            .map { key(it.payee) }.toSet()
        val newPayees = if (earliest != null && earliest.isBefore(period.start.minusDays(28))) {
            spends.map { key(it.payee) }.filter { it != UNKNOWN_PAYEE && it !in seenBefore }.toSet().size
        } else 0

        // ---- when you spend (last 90 days)
        val from90 = today.minusDays(89)
        val grid = Array(7) { DoubleArray(8) }
        var total90 = 0.0
        var late = 0.0
        var weekend = 0.0
        for (e in events) {
            if (e.amount <= 0) continue
            val z = Instant.ofEpochMilli(e.timeMillis).atZone(zone)
            if (z.toLocalDate().isBefore(from90) || z.toLocalDate().isAfter(today)) continue
            val wd = z.dayOfWeek.value - 1
            val block = z.hour / 3
            grid[wd][block] += e.amount
            total90 += e.amount
            if (z.hour >= 22 || z.hour < 4) late += e.amount
            if (z.dayOfWeek == DayOfWeek.SATURDAY || z.dayOfWeek == DayOfWeek.SUNDAY) weekend += e.amount
        }
        var peak: Pair<Int, Int>? = null
        var peakV = 0.0
        for (d in 0 until 7) for (b in 0 until 8) if (grid[d][b] > peakV) { peakV = grid[d][b]; peak = d to b }
        val covered = earliest?.let { ChronoUnit.DAYS.between(maxOf(it, from90), today).toInt() + 1 } ?: 0
        val time = TimePattern(
            grid = grid,
            lateNightShare = if (total90 > 0) late / total90 else 0.0,
            weekendShare = if (total90 > 0) weekend / total90 else 0.0,
            peakDay = peak?.let { DayOfWeek.of(it.first + 1) },
            peakBlock = peak?.second,
            daysCovered = covered,
        )

        // ---- calendar & days
        val calendarStart = monday.minusWeeks(6)
        val noSpend = (0..dayIdx).count { i -> (dailyCount[period.start.plusDays(i.toLong())] ?: 0) == 0 }
        val overDays = if (budget != null) {
            // A day is "over" if it spent more than an even share of the budget.
            val evenDay = flexBudget!! / period.days
            (0..dayIdx).count { i -> (flexDaily[period.start.plusDays(i.toLong())] ?: 0.0) > evenDay }
        } else 0

        val hourly = settings.monthlyIncome?.takeIf { it > 0 }?.let { it / settings.hoursPerMonth }

        return Report(
            today = today,
            period = period,
            settings = settings,
            spentToday = spentToday,
            spentPeriod = spentPeriod,
            dailyAllowance = allowance,
            leftToday = allowance?.let { it - flexToday },
            tomorrowAllowance = flexBudget?.takeIf { daysLeftInclToday > 1 }?.let { max(0.0, it - flexBeforeToday - flexToday) / (daysLeftInclToday - 1) },
            pace = pace,
            projected = projected,
            cumulativeThis = cumThis,
            cumulativeLast = cumLast,
            lastPeriodBySameDay = lastSame,
            weekToDate = weekToDate,
            usualWeekToDate = usualWeek,
            paymentsThisPeriod = payments,
            paymentsLastBySameDay = paymentsLastSame,
            small = small,
            topPayees = topPayees,
            newPayees = newPayees,
            time = time,
            calendarStart = calendarStart,
            daily = daily.filterKeys { !it.isBefore(calendarStart) },
            noSpendDaysThisPeriod = noSpend,
            daysOverAllowance = overDays,
            biggest = spends.sortedByDescending { it.amount }.take(5),
            hoursOfWork = hourly?.let { spentPeriod / it },
            hourlyRate = hourly,
            bills = bills,
            billsSetAside = billsSetAside,
            flexibleBudget = flexBudget,
            flexibleSpentToday = flexToday,
            flexibleSpentPeriod = flexPeriod,
            dailyFlexible = flexDaily.filterKeys { !it.isBefore(calendarStart) },
            evenShare = flexBudget?.let { it / period.days },
            yesterdayAllowance = yesterdayAllowance,
        )
    }

    const val UNKNOWN_PAYEE = "Unknown payee"

    fun normalizePayee(p: String?): String {
        val s = p?.trim()?.removePrefix("VPA ")?.removePrefix("vpa ")?.replace(Regex("""\s+"""), " ")
        return if (s.isNullOrEmpty()) UNKNOWN_PAYEE else s.uppercase()
    }
}
