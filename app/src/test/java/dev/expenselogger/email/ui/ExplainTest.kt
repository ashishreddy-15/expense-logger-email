package dev.expenselogger.email.ui

import dev.expenselogger.email.core.insights.BudgetSettings
import dev.expenselogger.email.core.insights.Commitment
import dev.expenselogger.email.core.insights.CommitmentKind
import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.insights.SpendEvent
import dev.expenselogger.email.core.insights.Streaks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ExplainTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(d: Int, h: Int = 12) = LocalDateTime.of(2026, 12, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun todayAndTomorrowExplainMath() {
        val rent = Commitment("LANDLORD", "Rent", 15_000.0, CommitmentKind.BILL)
        val events = listOf(
            SpendEvent(at(1), 15_000.0, "LANDLORD"),
            SpendEvent(at(2), 3_000.0, "SWIGGY"),
            SpendEvent(at(10, 14), 500.0, "ZARA"),
        )
        // Budget 45,000, bills 15,000 -> everyday budget 30,000.
        // Days 1..9 everyday = 3,000. Days left incl today (10..31) = 22 -> limit = 27,000 / 22 = 1,227.27
        // Days after today (11..31) = 21 -> tomorrow = (27,000 - 500) / 21 = 1,261.90
        val r = Insights.report(events, BudgetSettings(monthlyBudget = 45_000.0), at(10, 20), zone, listOf(rent))

        val todayEx = Explain.todayLimit(r)!!
        assertEquals("Today's limit", todayEx.title)
        assertEquals(ExplainAction.BUDGET, todayEx.action)
        assertTrue(todayEx.lines.any { it.label == "Kept for monthly bills" && it.value == "−₹15,000" })
        assertTrue(todayEx.lines.any { it.label == "Everyday spent before today" && it.value == "−₹3,000" })
        assertTrue(todayEx.lines.any { it.label == "Days left (including today)" && it.value == "22" })
        assertTrue(todayEx.lines.any { it.label == "Today's limit" && it.emphasize })
        assertNotNull(todayEx.note)

        val tomorrowEx = Explain.tomorrowLimit(r)!!
        assertEquals("Tomorrow's limit", tomorrowEx.title)
        assertTrue(tomorrowEx.lines.any { it.label == "Everyday budget" && it.value == "₹30,000" })
        assertTrue(tomorrowEx.lines.any { it.label == "Days after today" && it.value == "21" })
        assertTrue(tomorrowEx.lines.any { it.label == "Tomorrow's limit" && it.emphasize })
    }

    @Test fun tomorrowOnLastDayOfMonthShowsZeroDaysAfterToday() {
        val r = Insights.report(
            listOf(SpendEvent(at(31), 500.0, "SWIGGY")),
            BudgetSettings(monthlyBudget = 31_000.0),
            at(31, 20),
            zone,
        )
        val ex = Explain.tomorrowLimit(r)!!
        assertTrue(ex.lines.any { it.label == "Days after today" && it.value == "0" })
        assertEquals("Today is the last day of your budget month.", ex.note)
    }

    @Test fun reviewStreakActionFollowsPendingState() {
        val done = Explain.reviewStreak(UiState(streaks = Streaks(reviewDays = 4, reviewedToday = true, underLimitDays = 3)), pending = 0)
        assertNull(done.action)
        assertTrue(done.lines.any { it.label == "Current streak" && it.value == "4 days" })
        assertTrue(done.lines.any { it.label == "Today" && it.value == "Done" })

        val todo = Explain.reviewStreak(UiState(streaks = Streaks(reviewDays = 1, reviewedToday = false, underLimitDays = 0)), pending = 3)
        assertEquals(ExplainAction.REVIEW, todo.action)
        assertEquals("Review today", todo.actionLabel)
        assertTrue(todo.lines.any { it.label == "Current streak" && it.value == "1 day" })
        assertTrue(todo.lines.any { it.label == "Today" && it.value == "3 to review" })
    }

    @Test fun monthPaceAtThisRateVsLastMonthAndLeftInMonth() {
        val prev = LocalDateTime.of(2026, 11, 5, 12, 0).atZone(zone).toInstant().toEpochMilli()
        val unpaidRent = Commitment("LANDLORD", "Rent", 15_000.0, CommitmentKind.BILL)
        val events = listOf(
            SpendEvent(prev, 4_000.0, "SWIGGY"),
            SpendEvent(at(2), 2_000.0, "SWIGGY"),
            SpendEvent(at(5), 3_000.0, "BIGBASKET"),
        )
        val r = Insights.report(events, BudgetSettings(monthlyBudget = 45_000.0), at(10, 20), zone, listOf(unpaidRent))

        val paceEx = Explain.monthPace(r)!!
        assertEquals(ExplainAction.BILLS, paceEx.action)
        assertTrue(paceEx.lines.any { it.label == "Everyday budget" && it.value == "₹30,000" })
        assertTrue(paceEx.lines.any { it.label == "Everyday spent so far" && it.value == "₹5,000" })

        val rateEx = Explain.atThisRate(r)!!
        assertEquals(ExplainAction.BUDGET, rateEx.action)
        assertTrue(rateEx.lines.any { it.label == "Plus fixed bills" && it.value == "+₹15,000" })
        assertNotNull(rateEx.note)

        val vsEx = Explain.vsLastMonth(r)!!
        assertNull(vsEx.action)
        assertTrue(vsEx.lines.any { it.label == "Difference" && it.value.contains("+25%") })

        val leftEx = Explain.leftInMonth(r)!!
        assertEquals(ExplainAction.BILLS, leftEx.action)
        assertTrue(leftEx.lines.any { it.label == "Still kept for unpaid bills" && it.value == "₹15,000" })
        assertTrue(leftEx.lines.any { it.label == "Left for everyday spending" && it.value == "₹25,000" })
    }

    @Test fun returnsNullWithoutBudgetOrHistory() {
        val r = Insights.report(listOf(SpendEvent(at(1), 200.0, "TEA")), BudgetSettings(monthlyBudget = null), at(1, 20), zone)
        assertNull(Explain.todayLimit(r))
        assertNull(Explain.tomorrowLimit(r))
        assertNull(Explain.monthPace(r))
        assertNull(Explain.atThisRate(r))
        assertNull(Explain.vsLastMonth(r))
        assertNull(Explain.leftInMonth(r))
    }
}
