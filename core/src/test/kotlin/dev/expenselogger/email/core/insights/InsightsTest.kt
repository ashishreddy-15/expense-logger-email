package dev.expenselogger.email.core.insights

import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.ledger.PaymentSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class InsightsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    // "Now" = Thursday 10 Dec 2026, 20:00.
    private val now = at(2026, 12, 10, 20)

    @Test fun periodRespectsStartDay() {
        val p = Insights.periodContaining(LocalDate.of(2026, 12, 3), 5)
        assertEquals(LocalDate.of(2026, 11, 5), p.start)
        assertEquals(LocalDate.of(2026, 12, 5), p.endExclusive)
        assertEquals(LocalDate.of(2026, 12, 1), Insights.periodContaining(LocalDate.of(2026, 12, 31), 1).start)
    }

    @Test fun dailyAllowanceAndLeftToday() {
        // Budget 31,000 for December (31 days). Spent 9,000 on days 1..9 and 500 today (day 10).
        val events = (1..9).map { SpendEvent(at(2026, 12, it), 1000.0, "SHOP") } +
            SpendEvent(at(2026, 12, 10, 13), 500.0, "CAFE")
        val r = Insights.report(events, BudgetSettings(monthlyBudget = 31_000.0), now, zone)
        assertEquals(9_500.0, r.spentPeriod, 0.01)
        // (31,000 - 9,000) / 22 days left including today = 1,000
        assertEquals(1_000.0, r.dailyAllowance!!, 0.01)
        assertEquals(500.0, r.leftToday!!, 0.01)
        // (31,000 - 9,500) / 21 days after today
        assertEquals(21_500.0 / 21, r.tomorrowAllowance!!, 0.01)
        // Even pace by end of day 10 = 10,000; spent 9,500 -> on track.
        assertEquals(PaceStatus.ON_TRACK, r.pace!!.status)
        assertEquals(9_500.0 / 10 * 31, r.projected!!, 0.01)
    }

    @Test fun overPace() {
        val events = listOf(SpendEvent(at(2026, 12, 2), 20_000.0, "PHONE STORE"))
        val r = Insights.report(events, BudgetSettings(monthlyBudget = 31_000.0), now, zone)
        assertEquals(PaceStatus.OVER, r.pace!!.status)
        assertEquals(10_000.0, r.pace.aheadBy, 0.01)
    }

    @Test fun refundsReduceSpend() {
        val events = listOf(
            SpendEvent(at(2026, 12, 3), 1_000.0, "ZOMATO"),
            SpendEvent(at(2026, 12, 4), -400.0, "ZOMATO"),
        )
        val r = Insights.report(events, BudgetSettings(), now, zone)
        assertEquals(600.0, r.spentPeriod, 0.01)
        assertNull(r.dailyAllowance)
    }

    @Test fun smallSpendsAndPayees() {
        val events = List(10) { SpendEvent(at(2026, 12, 1 + it % 9, 9), 50.0, "chai point") } +
            SpendEvent(at(2026, 12, 5), 2_000.0, "AMAZON")
        val r = Insights.report(events, BudgetSettings(), now, zone)
        assertEquals(10, r.small.count)
        assertEquals(500.0, r.small.total, 0.01)
        assertEquals(500.0 / 10 * 365, r.small.perYear, 0.01)
        assertEquals("AMAZON", r.topPayees[0].name)
        assertEquals(PayeeStat("CHAI POINT", 500.0, 10), r.topPayees[1])
    }

    @Test fun timePattern() {
        val events = listOf(
            SpendEvent(at(2026, 12, 5, 23), 300.0, "SWIGGY"), // Saturday, late night
            SpendEvent(at(2026, 12, 8, 10), 100.0, "TEA"), // Tuesday morning
        )
        val r = Insights.report(events, BudgetSettings(), now, zone)
        assertEquals(0.75, r.time.lateNightShare, 0.001)
        assertEquals(0.75, r.time.weekendShare, 0.001)
        assertEquals(DayOfWeek.SATURDAY, r.time.peakDay)
        assertEquals(7, r.time.peakBlock) // 21:00-24:00
    }

    @Test fun usualWeekIsMedianOfPastWeeks() {
        // Mon-Thu of each of the previous 4 weeks: 100, 200, 300, 1000 -> median 250.
        val mondays = (1..4).map { LocalDate.of(2026, 12, 7).minusWeeks(it.toLong()) }
        val amounts = listOf(100.0, 200.0, 300.0, 1000.0)
        val events = mondays.zip(amounts).map { (m, a) -> SpendEvent(at(m.year, m.monthValue, m.dayOfMonth), a, "X") } +
            SpendEvent(at(2026, 12, 9), 600.0, "X")
        val r = Insights.report(events, BudgetSettings(), now, zone)
        assertEquals(600.0, r.weekToDate, 0.01)
        assertEquals(250.0, r.usualWeekToDate!!, 0.01)
    }

    @Test fun hoursOfWork() {
        val r = Insights.report(
            listOf(SpendEvent(at(2026, 12, 3), 8_800.0, "X")),
            BudgetSettings(monthlyIncome = 88_000.0, hoursPerMonth = 176.0),
            now, zone,
        )
        assertEquals(500.0, r.hourlyRate!!, 0.01)
        assertEquals(17.6, r.hoursOfWork!!, 0.01)
    }

    // ---- Monthly bills. November 2026 = 30-day period, budget 30,000, rent 18,000.
    private val nov = BudgetSettings(monthlyBudget = 30_000.0)
    private val rent = Commitment("LANDLORD", "Rent", 18_000.0, CommitmentKind.BILL)
    private fun rentOn(d: Int, amt: Double = 18_000.0) = SpendEvent(at(2026, 11, d), amt, "Landlord")
    private fun flex(upTo: Int) = (2..upTo).map { SpendEvent(at(2026, 11, it, 10), 100.0 + 10 * it, "SHOP") }
    private fun novReport(events: List<SpendEvent>, day: Int, c: List<Commitment> = listOf(rent), s: BudgetSettings = nov) =
        Insights.report(events, s, at(2026, 11, day, 20), zone, c)

    @Test fun noBillsMeansOldBehaviour() {
        val events = flex(9) + rentOn(1)
        val a = novReport(events, 10, emptyList())
        val b = Insights.report(events, nov, at(2026, 11, 10, 20), zone)
        assertEquals(b.dailyAllowance, a.dailyAllowance)
        assertEquals(b.projected, a.projected)
        assertEquals(30_000.0, a.flexibleBudget!!, 0.01)
        assertEquals(1_000.0, a.evenShare!!, 0.01)
        // SAVING commitments are ignored by the budget maths
        val sip = Commitment("LANDLORD", "SIP", 5_000.0, CommitmentKind.SAVING)
        assertEquals(b.dailyAllowance, novReport(events, 10, listOf(sip)).dailyAllowance)
    }

    @Test fun rentOnDay1AndDay30GiveSameNumbers() {
        for (day in 2..29) {
            val early = novReport(flex(day) + rentOn(1), day)
            val late = novReport(flex(day), day)
            assertEquals(late.dailyAllowance!!, early.dailyAllowance!!, 0.001)
            assertEquals(late.leftToday!!, early.leftToday!!, 0.001)
            assertEquals(late.tomorrowAllowance!!, early.tomorrowAllowance!!, 0.001)
            assertEquals(late.pace!!.status, early.pace!!.status)
            assertEquals(late.pace.aheadBy, early.pace.aheadBy, 0.001)
            assertEquals(late.projected, early.projected)
            assertEquals(18_000.0, early.billsSetAside, 0.01)
            assertEquals(18_000.0, late.billsSetAside, 0.01)
        }
    }

    @Test fun billUsualDayIsDayOfLatestEarlierPayment() {
        val events = listOf(
            SpendEvent(at(2026, 9, 5), 18_000.0, "Landlord"),
            SpendEvent(at(2026, 10, 18), 18_000.0, "Landlord"),
            SpendEvent(at(2026, 10, 25), -500.0, "Landlord"), // refund is not a payment
            SpendEvent(at(2026, 11, 3), 18_000.0, "Landlord"), // this period, not "earlier"
        )
        assertEquals(18, novReport(events, 5).bills.single().usualDay)
        assertEquals(null, novReport(flex(5), 5).bills.single().usualDay)
    }

    @Test fun unpaidBillIsSetAsideAndPaidAmountWins() {
        val unpaid = novReport(flex(5), 5)
        assertEquals(false, unpaid.bills.single().isPaid)
        assertEquals(18_000.0, unpaid.billsSetAside, 0.01)
        assertEquals(12_000.0, unpaid.flexibleBudget!!, 0.01)
        val paid = novReport(flex(5) + rentOn(3, 20_000.0), 5)
        assertEquals(20_000.0, paid.bills.single().paid, 0.01)
        assertEquals(10_000.0, paid.flexibleBudget!!, 0.01)
        // a refund to the landlord counts against the bill
        val refunded = novReport(flex(5) + rentOn(3, 20_000.0) + rentOn(4, -2_000.0), 5)
        assertEquals(18_000.0, refunded.bills.single().paid, 0.01)
        // totals still include the rent
        assertEquals(flex(5).sumOf { it.amount } + 20_000.0, paid.spentPeriod, 0.01)
    }

    @Test fun billsLargerThanBudget() {
        val big = Commitment("LANDLORD", "Rent", 40_000.0)
        val r = novReport(flex(5), 5, listOf(big))
        assertEquals(0.0, r.flexibleBudget!!, 0.0)
        assertEquals(0.0, r.dailyAllowance!!, 0.0)
        assertEquals(0.0, r.evenShare!!, 0.0)
        assertEquals(PaceStatus.OVER, r.pace!!.status)
    }

    @Test fun projectionAddsBillsOnceToFlexibleProjection() {
        val r = novReport(flex(3) + rentOn(1), 3)
        val flexSpent = flex(3).sumOf { it.amount }
        assertEquals(18_000.0 + flexSpent / 3 * 30, r.projected!!, 0.01)
        assertNull(novReport(listOf(rentOn(1)) + flex(1), 2).projected)
    }

    @Test fun rentDayLeavesLeftTodayAndOverDaysAlone() {
        val r = novReport(listOf(rentOn(1), SpendEvent(at(2026, 11, 1, 10), 200.0, "SHOP")), 1)
        assertEquals(18_200.0, r.spentToday, 0.01)
        assertEquals(200.0, r.flexibleSpentToday, 0.01)
        assertEquals(12_000.0 / 30 - 200.0, r.leftToday!!, 0.01)
        assertEquals(0, r.daysOverAllowance)
        assertEquals(400.0, r.evenShare!!, 0.01)
        // a flexible day above 400 does count
        assertEquals(1, novReport(listOf(rentOn(1), SpendEvent(at(2026, 11, 1, 10), 450.0, "SHOP")), 1).daysOverAllowance)
    }

    @Test fun yesterdayAllowance() {
        // No bills: (30,000 - 0) / 30 days on day 1, then on day 3 yesterday = day 2.
        val plain = novReport(listOf(SpendEvent(at(2026, 11, 1), 600.0, "SHOP")), 3, emptyList())
        assertEquals((30_000.0 - 600.0) / 29, plain.yesterdayAllowance!!, 0.01)
        val withRent = novReport(listOf(rentOn(1), SpendEvent(at(2026, 11, 1), 600.0, "SHOP")), 3)
        assertEquals((12_000.0 - 600.0) / 29, withRent.yesterdayAllowance!!, 0.01)
        assertNull(Insights.report(emptyList(), BudgetSettings(), now, zone).yesterdayAllowance)
        // Day 1: yesterday was the last day of October (31 days), rent paid there.
        val oct = listOf(SpendEvent(at(2026, 10, 31), 18_000.0, "LANDLORD"), SpendEvent(at(2026, 10, 30), 1_000.0, "SHOP"))
        val r = novReport(oct, 1)
        assertEquals(30_000.0 - 18_000.0 - 1_000.0, r.yesterdayAllowance!!, 0.01)
    }

    @Test fun streakNotBrokenByBillDay() {
        val d = LocalDate.of(2026, 11, 10)
        fun pay(day: Int, amt: Double, payee: String) = Payment(
            "cash:$day$payee", at(2026, 11, day), amt, payee, null,
            PaymentSource.CASH, null, null, null, null,
        )
        val ps = (1..9).map { pay(it, 100.0, "SHOP") } + pay(3, 18_000.0, "Landlord")
        val without = CategoryInsights.streaks(emptySet(), ps, nov, d, zone)
        val with = CategoryInsights.streaks(emptySet(), ps, nov, d, zone, listOf(rent))
        assertEquals(6, without.underLimitDays) // days 9..4 under, day 3 breaks it
        assertEquals(9, with.underLimitDays)
    }
}
