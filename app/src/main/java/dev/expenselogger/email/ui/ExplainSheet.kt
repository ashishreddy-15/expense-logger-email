package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.core.insights.Report
import dev.expenselogger.email.ui.money
import kotlin.math.roundToInt

enum class ExplainAction { BUDGET, BILLS, REVIEW }

data class ExplainLine(val label: String, val value: String, val emphasize: Boolean = false)

data class Explanation(
    val title: String,
    val summary: String,
    val lines: List<ExplainLine>,
    val note: String? = null,
    val actionLabel: String? = null,
    val action: ExplainAction? = null,
)

/** Builds plain-English "What's this?" explanations from the user's own numbers. */
object Explain {

    fun todayLimit(r: Report): Explanation? {
        val budget = r.settings.monthlyBudget ?: return null
        val limit = r.dailyAllowance ?: return null
        val left = r.leftToday ?: return null
        val dayIdx = r.period.indexOf(r.today)
        val daysLeftInclToday = maxOf(1, r.period.days - dayIdx)
        val flexBeforeToday = maxOf(0.0, r.flexibleSpentPeriod - r.flexibleSpentToday)

        val lines = buildList {
            add(ExplainLine("Monthly budget", money(budget)))
            if (r.billsSetAside > 0) add(ExplainLine("Kept for monthly bills", "−${money(r.billsSetAside)}"))
            if (flexBeforeToday > 0.5) add(ExplainLine("Everyday spent before today", "−${money(flexBeforeToday)}"))
            add(ExplainLine("Days left (including today)", "$daysLeftInclToday"))
            add(ExplainLine("Today's limit", money(limit), emphasize = true))
        }
        val note = if (r.flexibleSpentToday > 0.5) {
            if (left < -0.5) "You've spent ${money(r.flexibleSpentToday)} today — ${money(-left)} over today's limit."
            else "You've spent ${money(r.flexibleSpentToday)} today, leaving ${money(maxOf(0.0, left))}."
        } else null

        return Explanation(
            title = "Today's limit",
            summary = "What you can spend on everyday things today without going over your monthly budget.",
            lines = lines,
            note = note,
            actionLabel = "Change budget",
            action = ExplainAction.BUDGET,
        )
    }

    fun tomorrowLimit(r: Report): Explanation? {
        if (r.settings.monthlyBudget == null) return null
        val flexBudget = r.flexibleBudget ?: return null
        val tomorrow = r.tomorrowAllowance
        val dayIdx = r.period.indexOf(r.today)
        val daysAfterToday = r.period.days - dayIdx - 1

        if (tomorrow == null || daysAfterToday <= 0) {
            return Explanation(
                title = "Tomorrow's limit",
                summary = "Your daily limit adjusts each day. Spending less today gives tomorrow a bit more; spending over reduces tomorrow's limit.",
                lines = listOf(ExplainLine("Days after today", "0")),
                note = "Today is the last day of your budget month.",
                actionLabel = "Change budget",
                action = ExplainAction.BUDGET,
            )
        }
        val leftForRest = maxOf(0.0, flexBudget - r.flexibleSpentPeriod)
        return Explanation(
            title = "Tomorrow's limit",
            summary = "Your daily limit adjusts each day. Spending less today gives tomorrow a bit more; spending over reduces tomorrow's limit.",
            lines = listOf(
                ExplainLine("Everyday budget", money(flexBudget)),
                ExplainLine("Everyday spent so far (incl. today)", "−${money(r.flexibleSpentPeriod)}"),
                ExplainLine("Left for remaining days", money(leftForRest)),
                ExplainLine("Days after today", "$daysAfterToday"),
                ExplainLine("Tomorrow's limit", money(tomorrow), emphasize = true),
            ),
            actionLabel = "Change budget",
            action = ExplainAction.BUDGET,
        )
    }

    fun reviewStreak(s: UiState, pending: Int): Explanation {
        val reviewed = s.streaks?.reviewedToday == true
        val streak = s.streaks?.reviewDays ?: 0
        val todayStatus = when {
            reviewed -> "Done"
            pending > 0 -> "$pending to review"
            else -> "Not closed yet"
        }
        val canReview = !reviewed || pending > 0
        return Explanation(
            title = "Review streak",
            summary = "How many days in a row you've done the quick daily check of your spending.",
            lines = listOf(
                ExplainLine("Current streak", if (streak == 1) "1 day" else "$streak days", emphasize = true),
                ExplainLine("Today", todayStatus),
            ),
            note = "Necessities like groceries and monthly bills are skipped automatically.",
            actionLabel = if (canReview) "Review today" else null,
            action = if (canReview) ExplainAction.REVIEW else null,
        )
    }

    fun monthPace(r: Report): Explanation? {
        val budget = r.settings.monthlyBudget ?: return null
        val flexBudget = r.flexibleBudget ?: return null
        val pace = r.pace ?: return null
        val dayNo = r.period.indexOf(r.today) + 1
        val hasBills = r.bills.isNotEmpty()

        val lines = buildList {
            add(ExplainLine("Monthly budget", money(budget)))
            if (r.billsSetAside > 0) add(ExplainLine("Kept for monthly bills", "−${money(r.billsSetAside)}"))
            add(ExplainLine("Everyday budget", money(flexBudget)))
            add(ExplainLine("Planned by day $dayNo of ${r.period.days}", money(pace.expectedByToday)))
            add(ExplainLine("Everyday spent so far", money(r.flexibleSpentPeriod), emphasize = true))
        }
        val note = if (hasBills) {
            "Fixed bills are kept aside up front so rent or EMIs don't distort your monthly tracking."
        } else null

        return Explanation(
            title = "How this month is tracking",
            summary = "Compares your everyday spending so far against spending evenly across the month (the vertical marker).",
            lines = lines,
            note = note,
            actionLabel = if (hasBills) "Manage monthly bills" else "Change budget",
            action = if (hasBills) ExplainAction.BILLS else ExplainAction.BUDGET,
        )
    }

    fun atThisRate(r: Report): Explanation? {
        val proj = r.projected ?: return null
        val dayNo = r.period.indexOf(r.today) + 1
        val avg = r.flexibleSpentPeriod / dayNo
        val budget = r.settings.monthlyBudget

        val lines = buildList {
            add(ExplainLine("Everyday average (days 1–$dayNo)", "${money(avg)} / day"))
            add(ExplainLine("Across ${r.period.days} days", money(avg * r.period.days)))
            if (r.billsSetAside > 0) add(ExplainLine("Plus fixed bills", "+${money(r.billsSetAside)}"))
            add(ExplainLine("Estimated month total", money(proj), emphasize = true))
        }
        val note = budget?.let {
            val diff = proj - it
            if (diff > 0.5) "That's ${money(diff)} over your ${money(it)} budget."
            else if (diff < -0.5) "That's ${money(-diff)} under your ${money(it)} budget."
            else "Right on your ${money(it)} budget."
        }

        return Explanation(
            title = "At this rate",
            summary = "Where your total spending will land by month end if your everyday spending continues at its current daily average.",
            lines = lines,
            note = note,
            actionLabel = "Change budget",
            action = ExplainAction.BUDGET,
        )
    }

    fun vsLastMonth(r: Report): Explanation? {
        if (r.lastPeriodBySameDay <= 0) return null
        val dayNo = r.period.indexOf(r.today) + 1
        val diff = r.spentPeriod - r.lastPeriodBySameDay
        val pct = ((r.spentPeriod / r.lastPeriodBySameDay - 1) * 100).roundToInt()
        val diffText = if (diff >= 0) "+${money(diff)} (+$pct%)" else "−${money(-diff)} ($pct%)"

        return Explanation(
            title = "Compared to last month",
            summary = "Compares your total spending up to day $dayNo of this month with the same point last month.",
            lines = listOf(
                ExplainLine("This month (days 1–$dayNo)", money(r.spentPeriod)),
                ExplainLine("Last month (days 1–$dayNo)", money(r.lastPeriodBySameDay)),
                ExplainLine("Difference", diffText, emphasize = true),
            ),
        )
    }

    fun leftInMonth(r: Report): Explanation? {
        val budget = r.settings.monthlyBudget ?: return null
        val unpaidSum = r.bills.filter { !it.isPaid }.sumOf { it.setAside }
        val leftTotal = maxOf(0.0, budget - r.spentPeriod)

        val lines = buildList {
            add(ExplainLine("Monthly budget", money(budget)))
            add(ExplainLine("Spent so far", "−${money(r.spentPeriod)}"))
            add(ExplainLine("Left", money(leftTotal), emphasize = true))
            if (unpaidSum > 0) {
                val leftEveryday = maxOf(0.0, (r.flexibleBudget ?: 0.0) - r.flexibleSpentPeriod)
                add(ExplainLine("Still kept for unpaid bills", money(unpaidSum)))
                add(ExplainLine("Left for everyday spending", money(leftEveryday)))
            }
        }
        return Explanation(
            title = "Left in your budget",
            summary = "How much of your monthly budget hasn't been spent yet.",
            lines = lines,
            actionLabel = if (unpaidSum > 0) "Manage monthly bills" else "Change budget",
            action = if (unpaidSum > 0) ExplainAction.BILLS else ExplainAction.BUDGET,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplainSheet(ex: Explanation, onDismiss: () -> Unit, onAction: (ExplainAction) -> Unit = {}) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.surface,
    ) {
        ExplainContent(
            ex,
            onAction = ex.action?.let { act ->
                {
                    onDismiss()
                    onAction(act)
                }
            },
        )
    }
}

@Composable
fun ExplainContent(ex: Explanation, onAction: (() -> Unit)? = null) {
    Column(
        Modifier.padding(horizontal = Dimens.Gutter).padding(bottom = 16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SheetTitle(ex.title)
        Text(ex.summary, style = MaterialTheme.typography.bodyMedium, color = C.ink2)
        if (ex.lines.isNotEmpty()) {
            AppCard(padding = 14.dp) {
                ex.lines.forEachIndexed { idx, line ->
                    if (line.emphasize && idx > 0) Hairline()
                    if (line.emphasize) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(line.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = C.ink, modifier = Modifier.weight(1f))
                            Text(line.value, style = MaterialTheme.typography.bodyMedium.merge(Tnum), fontWeight = FontWeight.SemiBold, color = C.ink)
                        }
                    } else {
                        KeyValue(line.label, line.value)
                    }
                }
            }
        }
        if (ex.note != null) {
            Text(ex.note, style = MaterialTheme.typography.bodySmall, color = C.ink3)
        }
        if (ex.actionLabel != null && onAction != null) {
            GhostButton(ex.actionLabel, Modifier.fillMaxWidth(), onClick = onAction)
        }
    }
}
