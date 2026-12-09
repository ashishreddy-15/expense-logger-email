package dev.expenselogger.email.ui

import dev.expenselogger.email.core.insights.BudgetSettings
import dev.expenselogger.email.core.insights.Commitment
import dev.expenselogger.email.core.insights.CommitmentKind
import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.insights.SpendEvent
import dev.expenselogger.email.core.insights.Suggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TipsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(d: Int, h: Int = 12) = LocalDateTime.of(2026, 12, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun prioritizesSuggestionsThenOverLimitThenReview() {
        // Daily limit ~1,000, spent today 1,500 -> leftToday = -500.
        val r = Insights.report(
            listOf(SpendEvent(at(10, 14), 1_500.0, "ZARA")),
            BudgetSettings(monthlyBudget = 31_000.0),
            at(10, 20),
            zone,
        )
        val suggestions = listOf(
            Suggestion("LANDLORD", "Rent", 15_000.0, CommitmentKind.BILL, 3, 1),
            Suggestion("GROWW", "Groww", 5_000.0, CommitmentKind.SAVING, 3, 5),
        )
        val base = UiState(report = r, suggestions = suggestions)

        val first = pickTodayTip(base, pending = 2)!!
        assertEquals(TipId.SUGGESTIONS, first.id)
        assertEquals("Found 2 recurring payments", first.title)
        assertEquals(TipAction.OPEN_BILLS, first.action)
        assertTrue(first.body.contains("Rent"))

        val second = pickTodayTip(base.copy(dismissedTips = setOf(TipId.SUGGESTIONS)), pending = 2)!!
        assertEquals(TipId.OVER_LIMIT, second.id)
        assertNull(second.action)

        val third = pickTodayTip(
            base.copy(dismissedTips = setOf(TipId.SUGGESTIONS, TipId.OVER_LIMIT)),
            pending = 2,
        )!!
        assertEquals(TipId.REVIEW, third.id)
        assertEquals(TipAction.OPEN_REVIEW, third.action)

        assertNull(pickTodayTip(base.copy(dismissedTips = TipId.ALL), pending = 2))
    }

    @Test fun suppressesOverLimitTipWhenCommitmentsExist() {
        val r = Insights.report(
            listOf(SpendEvent(at(10, 14), 1_500.0, "ZARA")),
            BudgetSettings(monthlyBudget = 31_000.0),
            at(10, 20),
            zone,
        )
        val state = UiState(
            report = r,
            commitments = listOf(Commitment("LANDLORD", "Rent", 15_000.0, CommitmentKind.BILL)),
        )
        val tip = pickTodayTip(state, pending = 1)!!
        assertEquals(TipId.REVIEW, tip.id)
    }

    @Test fun singularSuggestionTitle() {
        val state = UiState(
            suggestions = listOf(Suggestion("ACT FIBERNET", "Act Fibernet", 999.0, CommitmentKind.BILL, 3, 15)),
        )
        val tip = pickTodayTip(state, pending = 0)!!
        assertEquals("Found 1 recurring payment", tip.title)
    }
}
