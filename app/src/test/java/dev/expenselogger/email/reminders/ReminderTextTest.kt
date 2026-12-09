package dev.expenselogger.email.reminders

import dev.expenselogger.email.data.reminders.ReminderKind
import dev.expenselogger.email.data.reminders.ReminderMessage
import dev.expenselogger.email.data.reminders.ReminderText
import dev.expenselogger.email.core.insights.BudgetSettings
import dev.expenselogger.email.core.insights.CategoryInsights
import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.ledger.Categories
import dev.expenselogger.email.core.ledger.CategorySource
import dev.expenselogger.email.core.ledger.Ledger
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.ledger.PaymentSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderTextTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(m: Int, d: Int, h: Int = 12, min: Int = 0) =
        LocalDateTime.of(2026, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private var nextId = 1
    private fun pay(time: Long, amount: Double, cat: String? = "food", worth: Boolean? = null) = Payment(
        "gmail:${nextId++}", time, amount, "SHOP", "1234", PaymentSource.EMAIL,
        cat, cat?.let { CategorySource.YOU }, worth, null,
    )

    private fun message(
        kind: ReminderKind,
        payments: List<Payment>,
        now: Long,
        budget: Double? = null,
        reviewed: Set<LocalDate> = emptySet(),
    ): ReminderMessage? {
        val settings = BudgetSettings(monthlyBudget = budget)
        val report = Insights.report(Ledger.spendEvents(payments), settings, now, zone)
        val cats = CategoryInsights.report(
            payments, Categories.DEFAULTS, report.period, report.period.previous(settings.periodStartDay), report.today, zone,
        )
        val streaks = CategoryInsights.streaks(reviewed, payments, settings, report.today, zone)
        return ReminderText.compose(kind, report, cats, streaks, payments, zone)
    }

    private fun days(m: Int, range: IntRange) = range.map { LocalDate.of(2026, m, it) }.toSet()

    // =========================== Evening check-in (Thu 10 Dec 2026, 21:00)

    private val evening = at(12, 10, 21)

    /** 1..9 Dec: ₹1,000 a day, sorted. */
    private fun earlierDecember() = (1..9).map { pay(at(12, it), 1_000.0) }

    /** Today: 6 payments, ₹1,240, 4 of them not rated yet. */
    private fun today() = listOf(
        pay(at(12, 10, 9), 500.0, worth = true),
        pay(at(12, 10, 10), 300.0, worth = false),
        pay(at(12, 10, 11), 200.0, cat = null),
        pay(at(12, 10, 13), 100.0, cat = null),
        pay(at(12, 10, 15), 90.0, cat = null),
        pay(at(12, 10, 18), 50.0, cat = null),
    )

    @Test fun eveningWithBudgetShowsLeftAndToRate() {
        // Budget 44,640: (44,640 - 9,000) / 22 days = 1,620 a day; 1,620 - 1,240 = 380 left.
        val m = message(ReminderKind.DAILY_REVIEW, earlierDecember() + today(), evening, budget = 44_640.0)!!
        assertEquals("Evening check-in", m.title)
        assertEquals(
            listOf("Today ₹1,240 across 6 payments · ₹380 left for today", "4 to rate: any regrets?"),
            m.lines,
        )
        assertEquals("REVIEW", m.openTab)
        assertEquals(m.lines.joinToString("\n"), m.body)
    }

    @Test fun eveningOverTodaysLimit() {
        // Budget 31,000: (31,000 - 9,000) / 22 = 1,000 a day; spent 1,240.
        val m = message(ReminderKind.DAILY_REVIEW, earlierDecember() + today(), evening, budget = 31_000.0)!!
        assertEquals("Today ₹1,240 across 6 payments · ₹240 over today's limit", m.lines[0])
    }

    @Test fun eveningWithoutBudgetHasNoLimitPart() {
        val m = message(ReminderKind.DAILY_REVIEW, earlierDecember() + today(), evening)!!
        assertEquals("Today ₹1,240 across 6 payments", m.lines[0])
    }

    @Test fun eveningSingularPaymentAndOneToRate() {
        val m = message(ReminderKind.DAILY_REVIEW, listOf(pay(at(12, 10, 9), 250.0, cat = null)), evening)!!
        assertEquals(listOf("Today ₹250 across 1 payment", "1 to rate: any regrets?"), m.lines)
    }

    @Test fun eveningRefundsDontCountAsPayments() {
        val ps = listOf(pay(at(12, 10, 9), 800.0, cat = null), pay(at(12, 10, 10), -300.0, cat = null))
        val m = message(ReminderKind.DAILY_REVIEW, ps, evening)!!
        assertEquals("Today ₹500 across 1 payment", m.lines[0])
    }

    @Test fun eveningAllRatedButNotReviewed() {
        val m = message(ReminderKind.DAILY_REVIEW, listOf(pay(at(12, 10, 9), 250.0, worth = true)), evening)!!
        assertEquals("All rated. Tap to close the day", m.lines[1])
        assertEquals("REVIEW", m.openTab)
    }

    @Test fun eveningNoSpendingToday() {
        val m = message(ReminderKind.DAILY_REVIEW, earlierDecember(), evening)!!
        assertEquals(listOf("No spending recorded today 🎉", "Any cash spends to add?"), m.lines)
        assertEquals("TODAY", m.openTab)
    }

    @Test fun eveningSkippedWhenReviewedAndNothingToRate() {
        val sorted = earlierDecember() + pay(at(12, 10, 9), 250.0, worth = true)
        assertNull(message(ReminderKind.DAILY_REVIEW, sorted, evening, reviewed = setOf(LocalDate.of(2026, 12, 10))))
        // Also with no payments today.
        assertNull(message(ReminderKind.DAILY_REVIEW, earlierDecember(), evening, reviewed = setOf(LocalDate.of(2026, 12, 10))))
    }

    @Test fun eveningStillShownWhenReviewedButNewPaymentsToRate() {
        val m = message(ReminderKind.DAILY_REVIEW, earlierDecember() + today(), evening, reviewed = days(12, 8..10))
        assertNotNull(m)
        assertEquals("4 to rate: any regrets?", m!!.lines[1])
        assertEquals("Keep your 3-day streak going", m.lines[2])
    }

    @Test fun eveningMentionsStreakOfTwoOrMore() {
        val m = message(ReminderKind.DAILY_REVIEW, earlierDecember() + today(), evening, reviewed = days(12, 5..9))!!
        assertEquals("Keep your 5-day streak going", m.lines.last())
        val none = message(ReminderKind.DAILY_REVIEW, earlierDecember(), evening, reviewed = days(12, 5..9))!!
        assertEquals("Keep your 5-day streak going", none.lines.last())
    }

    @Test fun eveningNoStreakLineForOneDay() {
        val m = message(ReminderKind.DAILY_REVIEW, earlierDecember() + today(), evening, reviewed = days(12, 9..9))!!
        assertEquals(2, m.lines.size)
        assertFalse(m.body.contains("streak"))
    }

    @Test fun eveningIgnoresPaymentsOnOtherDays() {
        // A late payment yesterday at 23:30 is not "today".
        val m = message(ReminderKind.DAILY_REVIEW, listOf(pay(at(12, 9, 23, 30), 400.0, cat = null)), evening)!!
        assertEquals("No spending recorded today 🎉", m.lines[0])
    }

    // =========================== Morning brief (Thu 10 Dec 2026, 09:00)

    private val morning = at(12, 10, 9)

    @Test fun morningWithBudgetYesterdayOver() {
        // 1..8 Dec: 1,000 a day; yesterday 1,480. Budget 31,000.
        // Yesterday's limit: (31,000 - 8,000) / 23 = 1,000 -> 480 over.
        // Today's limit: (31,000 - 9,480) / 22 = 978.18.
        val ps = (1..8).map { pay(at(12, it), 1_000.0) } + pay(at(12, 9, 19), 1_480.0)
        val m = message(ReminderKind.MORNING_BRIEF, ps, morning, budget = 31_000.0)!!
        assertEquals("Morning brief", m.title)
        assertEquals(listOf("Today's limit ₹978", "Yesterday ₹1,480, ₹480 over"), m.lines)
        assertEquals("TODAY", m.openTab)
    }

    @Test fun morningWithBudgetYesterdayUnder() {
        val ps = (1..8).map { pay(at(12, it), 1_000.0) } + pay(at(12, 9, 19), 670.0)
        val m = message(ReminderKind.MORNING_BRIEF, ps, morning, budget = 31_000.0)!!
        assertEquals("Yesterday ₹670, ₹330 under", m.lines[1])
    }

    @Test fun morningNothingSpentYesterday() {
        val ps = (1..8).map { pay(at(12, it), 1_000.0) }
        val m = message(ReminderKind.MORNING_BRIEF, ps, morning, budget = 31_000.0)!!
        assertEquals("Nothing spent yesterday 🎉", m.lines[1])
    }

    @Test fun morningBudgetUsedUp() {
        val ps = listOf(pay(at(12, 2), 40_000.0), pay(at(12, 9), 500.0))
        val m = message(ReminderKind.MORNING_BRIEF, ps, morning, budget = 31_000.0)!!
        assertEquals("This month's budget is used up", m.lines[0])
        assertEquals("Yesterday ₹500, ₹500 over", m.lines[1])
    }

    @Test fun morningWithoutBudget() {
        val ps = (1..8).map { pay(at(12, it), 1_000.0) } + pay(at(12, 9, 19), 1_480.0)
        val m = message(ReminderKind.MORNING_BRIEF, ps, morning)!!
        assertEquals(listOf("Yesterday ₹1,480", "This month so far ₹9,480"), m.lines)
    }

    @Test fun morningOnFirstDayOfMonthUsesLastMonthForYesterday() {
        // November (30 days): 1..29 at 1,000, then 1,500 on the 30th. Budget 30,000.
        // Limit on 30 Nov = 30,000 - 29,000 = 1,000 -> 500 over. Today's limit = 30,000 / 31 = 967.74.
        val ps = (1..29).map { pay(at(11, it), 1_000.0) } + pay(at(11, 30), 1_500.0)
        val now = at(12, 1, 9)
        val m = message(ReminderKind.MORNING_BRIEF, ps, now, budget = 30_000.0)!!
        assertEquals(listOf("Today's limit ₹968", "Yesterday ₹1,500, ₹500 over"), m.lines)

        val noBudget = message(ReminderKind.MORNING_BRIEF, ps, now)!!
        assertEquals(listOf("Yesterday ₹1,500", "A new month starts today"), noBudget.lines)
    }

    @Test fun morningSkippedWithNoData() {
        assertNull(message(ReminderKind.MORNING_BRIEF, emptyList(), morning, budget = 31_000.0))
    }

    // =========================== Weekly recap (Sun 13 Dec 2026, 21:05)

    private val sunday = at(12, 13, 21, 5)

    /** Three earlier weeks at ₹1,000 each (spent on Mondays), so a usual week is ₹1,000. */
    private fun history() = listOf(16, 23, 30).map { pay(at(11, it), 1_000.0, cat = "transport") }

    @Test fun weeklyFullRecap() {
        val ps = history() + listOf(
            pay(at(12, 7), 1_500.0, cat = "food", worth = false),
            pay(at(12, 8), 800.0, cat = "groceries"),
        )
        val m = message(ReminderKind.WEEKLY_RECAP, ps, sunday, reviewed = days(12, 11..13))!!
        assertEquals("Weekly recap", m.title)
        assertEquals(
            listOf(
                "This week ₹2,300, ₹1,300 more than a usual week",
                "Top category this month: 🍽️ Food & dining ₹1,500",
                "₹1,500 regretted (1 payment)",
                "Needs ₹800 · wants ₹1,500 this month",
                "3-day review streak, nice work",
            ),
            m.lines,
        )
        assertEquals("INSIGHTS", m.openTab)
    }

    @Test fun weeklyLessThanUsual() {
        val ps = history() + pay(at(12, 9), 600.0, cat = "groceries")
        val m = message(ReminderKind.WEEKLY_RECAP, ps, sunday)!!
        assertEquals("This week ₹600, ₹400 less than a usual week", m.lines[0])
        assertFalse(m.body.contains("regretted"))
        assertFalse(m.body.contains("streak"))
        assertEquals("Needs ₹600 · wants ₹0 this month", m.lines.last())
    }

    @Test fun weeklyAboutTheSame() {
        val ps = history() + pay(at(12, 9), 1_020.0, cat = "groceries")
        val m = message(ReminderKind.WEEKLY_RECAP, ps, sunday)!!
        assertEquals("This week ₹1,020, about the same as a usual week", m.lines[0])
    }

    @Test fun weeklyWithoutHistory() {
        val ps = listOf(pay(at(12, 9), 700.0, cat = "food"))
        val m = message(ReminderKind.WEEKLY_RECAP, ps, sunday)!!
        assertEquals("This week ₹700", m.lines[0])
    }

    @Test fun weeklyTopCategorySkipsUnsorted() {
        val ps = history() + listOf(pay(at(12, 7), 2_000.0, cat = null), pay(at(12, 8), 300.0, cat = "fun"))
        val m = message(ReminderKind.WEEKLY_RECAP, ps, sunday)!!
        assertTrue(m.lines.contains("Top category this month: 🎬 Entertainment ₹300"))
        assertEquals("Needs ₹0 · wants ₹300 this month", m.lines.last())
    }

    @Test fun weeklyNoSpendingThisWeek() {
        val ps = history() + pay(at(12, 2), 400.0, cat = "food")
        val m = message(ReminderKind.WEEKLY_RECAP, ps, sunday)!!
        assertEquals("No spending recorded this week 🎉", m.lines[0])
        assertEquals("Top category this month: 🍽️ Food & dining ₹400", m.lines[1])
    }

    @Test fun weeklyRegretsPlural() {
        val ps = listOf(
            pay(at(12, 7), 300.0, cat = "food", worth = false),
            pay(at(12, 8), 200.0, cat = "shopping", worth = false),
        )
        val m = message(ReminderKind.WEEKLY_RECAP, ps, sunday)!!
        assertTrue(m.lines.contains("₹500 regretted (2 payments)"))
    }

    @Test fun weeklySkippedWithNoData() {
        assertNull(message(ReminderKind.WEEKLY_RECAP, emptyList(), sunday))
    }
}
