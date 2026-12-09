package dev.expenselogger.email.core.insights

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class RecurringTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int) = LocalDateTime.of(y, m, d, 12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun spend(m: Int, d: Int, amt: Double, payee: String) = SpendEvent(at(2026, m, d), amt, payee)
    private fun save(m: Int, d: Int, amt: Double, payee: String) = SavingEvent(at(2026, m, d), amt, payee)
    private val today = LocalDate.of(2026, 12, 7)
    private val s = BudgetSettings()

    private fun sug(
        spends: List<SpendEvent> = emptyList(), savings: List<SavingEvent> = emptyList(),
        commitments: List<Commitment> = emptyList(), dismissed: Set<String> = emptySet(), settings: BudgetSettings = s,
    ) = Recurring.suggestions(spends, savings, commitments, dismissed, settings, today, zone)

    private val rent = listOf(spend(10, 1, 15000.0, "Landlord"), spend(11, 1, 15000.0, "Landlord"))

    @Test fun rentIsBill() {
        val r = sug(rent).single()
        assertEquals(CommitmentKind.BILL, r.kind)
        assertEquals("LANDLORD", r.payeeKey)
        assertEquals(2, r.months)
        assertEquals(1, r.usualDay)
        assertEquals(15000.0, r.amount, 0.0)
    }

    @Test fun currentMonthCountsExtra() {
        assertEquals(3, sug(rent + spend(12, 2, 15000.0, "Landlord")).single().months)
    }

    @Test fun wifiVariesWithin15() {
        val r = sug(listOf(spend(10, 3, 999.0, "ACT"), spend(11, 3, 1050.0, "ACT"), spend(9, 3, 950.0, "ACT")))
        assertEquals(1, r.size)
        assertEquals(3, r.single().months)
    }

    @Test fun variesTooMuchIsNot() {
        assertTrue(sug(listOf(spend(10, 3, 999.0, "ACT"), spend(11, 3, 1500.0, "ACT"))).isEmpty())
    }

    @Test fun habitNotBill() {
        val sw = listOf(10, 11).flatMap { m -> (1..5).map { spend(m, it, 400.0, "Swiggy") } }
        assertTrue(sug(sw).isEmpty())
    }

    @Test fun oneOffNot() {
        assertTrue(sug(listOf(spend(11, 5, 60000.0, "Croma"))).isEmpty())
    }

    @Test fun singlePreviousMonthNot() {
        assertTrue(sug(listOf(spend(11, 1, 5000.0, "X"), spend(12, 1, 5000.0, "X"))).isEmpty())
    }

    @Test fun commitmentAndDismissedNot() {
        assertTrue(sug(rent, commitments = listOf(Commitment("LANDLORD", "Landlord", 15000.0))).isEmpty())
        assertTrue(sug(rent, dismissed = setOf("LANDLORD")).isEmpty())
    }

    @Test fun belowThresholdNot() {
        assertTrue(sug(listOf(spend(10, 1, 250.0, "Tea"), spend(11, 1, 250.0, "Tea"))).isEmpty())
        val big = BudgetSettings(monthlyBudget = 100_000.0) // 2% = 2000
        assertTrue(sug(listOf(spend(10, 1, 999.0, "ACT"), spend(11, 1, 999.0, "ACT")), settings = big).isEmpty())
    }

    @Test fun sipIsSaving() {
        val r = sug(savings = listOf(save(10, 5, 5000.0, "Zerodha"), save(11, 5, 5000.0, "Zerodha"))).single()
        assertEquals(CommitmentKind.SAVING, r.kind)
        assertEquals(5, r.usualDay)
    }

    private val sip = Commitment("ZERODHA", "Zerodha", 5000.0, CommitmentKind.SAVING)
    private val sipPast = listOf(save(10, 5, 5000.0, "Zerodha"), save(11, 5, 5000.0, "Zerodha"))
    private fun missed(sav: List<SavingEvent>, d: LocalDate, st: BudgetSettings = s) =
        Recurring.missedSavings(sav, listOf(sip), st, d, zone)

    @Test fun missedAfterGrace() {
        val m = missed(sipPast, LocalDate.of(2026, 12, 9)).single()
        assertEquals(5, m.usualDay)
    }

    @Test fun withinGraceNot() = assertTrue(missed(sipPast, LocalDate.of(2026, 12, 7)).isEmpty())

    @Test fun paidThisMonthNot() =
        assertTrue(missed(sipPast + save(12, 5, 5000.0, "Zerodha"), LocalDate.of(2026, 12, 9)).isEmpty())

    @Test fun noHistorySkipped() = assertTrue(missed(emptyList(), LocalDate.of(2026, 12, 9)).isEmpty())

    @Test fun periodCrossingMonths() {
        val st = BudgetSettings(periodStartDay = 25)
        // Period 25 Nov - 25 Dec; SIP usually on the 5th, i.e. 5 Dec within this period.
        val sav = listOf(save(10, 5, 5000.0, "Zerodha"), save(10, 5, 5000.0, "Zerodha").copy(timeMillis = at(2026, 11, 5)))
        assertTrue(missed(sav, LocalDate.of(2026, 12, 8), st).isEmpty())
        assertEquals(5, missed(sav, LocalDate.of(2026, 12, 9), st).single().usualDay)
        // Paid on 5 Dec: fine.
        assertTrue(missed(sav + save(12, 5, 5000.0, "Zerodha"), LocalDate.of(2026, 12, 20), st).isEmpty())
        // Usual day 28 falls in the first calendar month of the period (28 Nov): not missed on 29 Nov... missed from 1 Dec.
        val late = listOf(save(10, 28, 5000.0, "Zerodha"))
        assertTrue(missed(late, LocalDate.of(2026, 11, 30), st).isEmpty())
        assertEquals(28, missed(late, LocalDate.of(2026, 12, 2), st).single().usualDay)
    }
}
