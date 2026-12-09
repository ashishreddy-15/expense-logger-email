package dev.expenselogger.email.data.reminders

import dev.expenselogger.email.core.insights.CategoryReport
import dev.expenselogger.email.core.insights.Report
import dev.expenselogger.email.core.insights.Streaks
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.ui.money
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max

/** What a reminder notification says. [openTab] is a ui.Tab name ("TODAY", "REVIEW", "INSIGHTS", "MORE"). */
data class ReminderMessage(val title: String, val lines: List<String>, val openTab: String) {
    val body: String get() = lines.joinToString("\n")
}

/** Reminder wording. Pure Kotlin so it can be unit-tested; null means "don't notify". */
object ReminderText {

    fun compose(
        kind: ReminderKind,
        report: Report,
        categories: CategoryReport,
        streaks: Streaks,
        payments: List<Payment>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ReminderMessage? = when (kind) {
        ReminderKind.DAILY_REVIEW -> evening(report, categories, streaks, payments, zone)
        ReminderKind.MORNING_BRIEF -> morning(report, payments)
        ReminderKind.WEEKLY_RECAP -> weekly(report, categories, streaks, payments)
    }

    // ---- Evening check-in

    fun evening(
        report: Report,
        categories: CategoryReport,
        streaks: Streaks,
        payments: List<Payment>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ReminderMessage? {
        // The review asks "Any regret?" for today's payments (necessities are never asked about).
        val toRate = payments.count {
            it.toRate && Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() == report.today
        }
        if (streaks.reviewedToday && toRate == 0) return null

        val spendsToday = payments.count {
            !it.isRefund && Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() == report.today
        }
        val streakLine = if (streaks.reviewDays >= 2) "Keep your ${streaks.reviewDays}-day streak going" else null

        if (spendsToday == 0) {
            return ReminderMessage(
                "Evening check-in",
                listOfNotNull("No spending recorded today 🎉", "Any cash spends to add?", streakLine),
                "TODAY",
            )
        }

        val first = buildString {
            append("Today ").append(money(max(0.0, report.spentToday)))
            append(" across ").append(plural(spendsToday, "payment"))
            report.leftToday?.let { left ->
                append(" · ")
                append(
                    when {
                        left >= 0.5 -> "${money(left)} left for today"
                        left <= -0.5 -> "${money(-left)} over today's limit"
                        else -> "right at today's limit"
                    },
                )
            }
        }
        val second = if (toRate > 0) "$toRate to rate: any regrets?" else "All rated. Tap to close the day"
        return ReminderMessage("Evening check-in", listOfNotNull(first, second, streakLine), "REVIEW")
    }

    // ---- Morning brief

    fun morning(report: Report, payments: List<Payment>): ReminderMessage? {
        if (payments.isEmpty()) return null
        val yesterday = report.today.minusDays(1)
        val spentYesterday = report.daily[yesterday] ?: 0.0
        val allowance = report.dailyAllowance

        val lines = if (allowance != null) {
            val first = if (allowance >= 0.5) "Today's limit ${money(allowance)}" else "This month's budget is used up"
            val limitYesterday = yesterdayAllowance(report)
            val second = when {
                spentYesterday < 0.5 -> "Nothing spent yesterday 🎉"
                limitYesterday == null -> "Yesterday ${money(spentYesterday)}"
                spentYesterday - limitYesterday >= 0.5 ->
                    "Yesterday ${money(spentYesterday)}, ${money(spentYesterday - limitYesterday)} over"
                limitYesterday - spentYesterday >= 0.5 ->
                    "Yesterday ${money(spentYesterday)}, ${money(limitYesterday - spentYesterday)} under"
                else -> "Yesterday ${money(spentYesterday)}, right on the limit"
            }
            listOf(first, second)
        } else {
            val first = if (spentYesterday < 0.5) "Nothing spent yesterday 🎉" else "Yesterday ${money(spentYesterday)}"
            val second = if (report.today == report.period.start) "A new month starts today"
            else "This month so far ${money(max(0.0, report.spentPeriod))}"
            listOf(first, second)
        }
        return ReminderMessage("Morning brief", lines, "TODAY")
    }

    /** Yesterday's daily limit, worked out the same way the app works out today's. Null without a budget. */
    fun yesterdayAllowance(report: Report): Double? = report.yesterdayAllowance

    // ---- Weekly recap

    fun weekly(
        report: Report,
        categories: CategoryReport,
        streaks: Streaks,
        payments: List<Payment>,
    ): ReminderMessage? {
        if (payments.isEmpty()) return null
        val lines = mutableListOf<String>()

        val week = report.weekToDate
        val usual = report.usualWeekToDate
        lines += if (week < 0.5) {
            "No spending recorded this week 🎉"
        } else if (usual != null && usual > 0) {
            val diff = week - usual
            val compare = when {
                abs(diff) < max(0.05 * usual, 1.0) -> "about the same as a usual week"
                diff > 0 -> "${money(diff)} more than a usual week"
                else -> "${money(-diff)} less than a usual week"
            }
            "This week ${money(week)}, $compare"
        } else {
            "This week ${money(week)}"
        }

        categories.stats.firstOrNull { it.category != null && it.total >= 0.5 }?.let { s ->
            val c = s.category!!
            lines += "Top category this month: ${c.emoji} ${c.name} ${money(s.total)}".replace("  ", " ")
        }
        if (categories.regretted >= 0.5) {
            lines += "${money(categories.regretted)} regretted (${plural(categories.regrettedCount, "payment")})"
        }
        if (categories.needs >= 0.5 || categories.wants >= 0.5) {
            lines += "Needs ${money(max(0.0, categories.needs))} · wants ${money(max(0.0, categories.wants))} this month"
        }
        if (streaks.reviewDays >= 2) lines += "${streaks.reviewDays}-day review streak, nice work"

        return ReminderMessage("Weekly recap", lines, "INSIGHTS")
    }

    private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"
}

/** Wording of the "SIP hasn't gone out" alert. Pure so it can be unit-tested. */
object MissedSavingText {
    fun title(name: String) = "Your ${name.trim()} SIP hasn't gone out"

    fun body(expected: Double, usualDay: Int) =
        "${money(expected)} usually leaves on the ${ordinal(usualDay)}. Check the mandate or your balance."

    fun ordinal(d: Int): String {
        val suffix = if (d % 100 in 11..13) "th" else when (d % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$d$suffix"
    }
}
