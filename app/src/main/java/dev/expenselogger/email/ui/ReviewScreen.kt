package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import dev.expenselogger.email.core.ledger.Category
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.ledger.CategorySource
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.ledger.PaymentSource
import dev.expenselogger.email.core.parser.NotSpendingReason
import dev.expenselogger.email.ui.money
import java.time.LocalDate

class ReviewActions(
    val nav: (Tab) -> Unit = {},
    val categorize: (String, String?, Boolean) -> Unit = { _, _, _ -> },
    val setWorth: (String, Boolean?) -> Unit = { _, _ -> },
    val markReviewed: () -> Unit = {},
    val notSpending: (String, NotSpendingReason, Boolean) -> Unit = { _, _, _ -> },
)

@Composable
fun ReviewScreen(s: UiState, vm: EmailViewModel, pad: PaddingValues, nav: (Tab) -> Unit) {
    ReviewContent(s, pad, ReviewActions(nav, vm::categorize, vm::setWorth, { vm.markReviewed() }, vm::notSpending))
}

/** Today's payments still to rate, newest first. Shared with Today's "Review" prompt. */
fun reviewQueue(payments: List<Payment>, today: LocalDate): List<Payment> =
    payments.filter { localDate(it.timeMillis) == today && it.toRate }
        .sortedByDescending { it.timeMillis }

/**
 * The evening habit, ~20 seconds: one payment per screen, "Regret" or "No regret" moves on.
 * Category is optional and pre-filled for payees you've sorted before.
 */
@Composable
fun ReviewContent(
    s: UiState,
    pad: PaddingValues,
    a: ReviewActions,
    today: LocalDate = s.report?.today ?: LocalDate.now(),
    initialHandled: Set<String> = emptySet(),
) {
    // Handled locally so the next card appears instantly; the ledger update follows.
    var handled by rememberSaveable { mutableStateOf(initialHandled.toList()) }
    // The card on screen stays until you answer or skip it, even if picking a Need category
    // (e.g. Bills) means it would no longer be asked about.
    var shownId by rememberSaveable { mutableStateOf<String?>(null) }
    val pinned = s.payments.firstOrNull { it.id == shownId && it.worth == null && it.id !in handled }
    val all = reviewQueue(s.payments, today).let { q ->
        if (pinned == null || q.any { it.id == pinned.id }) q else (q + pinned).sortedByDescending { it.timeMillis }
    }
    val queue = all.filter { it.id !in handled }
    val total = all.size + handled.count { id -> all.none { it.id == id } }
    val current = queue.firstOrNull { it.id == shownId } ?: queue.firstOrNull()
    SideEffect { shownId = current?.id }

    Column(Modifier.fillMaxSize().padding(pad)) {
        var asking by rememberSaveable(current?.id) { mutableStateOf(false) }
        PageHeader("Review today", onBack = { a.nav(Tab.TODAY) }, trailing = {
            if (current != null) {
                if (current.source != PaymentSource.CASH) LinkButton("Not a spend?") { asking = true }
            }
        })
        if (current == null) {
            Done(s, today, a)
            return@Column
        }
        if (asking) NotSpendingSheet(current.payee, messageFor(s, current.id), onDismiss = { asking = false }) { reason, always ->
            a.notSpending(current.id, reason, always)
            asking = false
            handled = handled + current.id
        }
        Column(Modifier.padding(horizontal = Dimens.Gutter).padding(top = 12.dp)) {
            val done = (total - queue.size).coerceAtLeast(0)
            Text("${done + 1} of $total", style = MaterialTheme.typography.labelMedium, color = C.ink2)
            Spacer(Modifier.height(6.dp))
            ThinProgress(if (total == 0) 0f else done.toFloat() / total, C.accent, height = 3.dp)
        }
        AnimatedContent(
            targetState = current,
            contentKey = { it.id },
            transitionSpec = { (slideInHorizontally { it / 4 } + fadeIn()) togetherWith fadeOut() },
            modifier = Modifier.weight(1f),
            label = "card",
        ) { p ->
            Card(p, s, today, a, onDone = { handled = handled + p.id })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Card(p: Payment, s: UiState, today: LocalDate, a: ReviewActions, onDone: () -> Unit) {
    val payeeKnown = p.payee != null && Insights.normalizePayee(p.payee) != Insights.UNKNOWN_PAYEE
    var moreOpen by rememberSaveable(p.id) { mutableStateOf(false) }
    val pick = { c: Category -> a.categorize(p.id, if (c.id == p.categoryId) null else c.id, payeeKnown) }
    Column(Modifier.fillMaxSize().padding(horizontal = Dimens.Gutter)) {
        // Read at the top (amount, payee); everything you tap (category, answer) sits together at
        // the bottom (thumb zone). Any spare height goes between the two. Scrolls only on small screens.
        BoxWithConstraints(Modifier.weight(1f)) {
          val minH = maxHeight
          Column(
              Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = minH),
              verticalArrangement = Arrangement.SpaceBetween,
          ) {
           Column {
            Spacer(Modifier.height(12.dp))
            HeroNumber(money(p.amount), C.ink)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryTile(p.categoryId, p.payee, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(payeeTitle(p.payee), style = MaterialTheme.typography.titleLarge, color = C.ink)
                    Text(
                        listOfNotNull(whenLabel(p.timeMillis, today), p.account?.let { dev.expenselogger.email.ui.more.accountLabel(s, it) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = C.ink2,
                    )
                }
            }
            // The email, to judge a wrong amount or payee before answering. Opens in place.
            messageFor(s, p.id)?.let { msg ->
                var showEmail by rememberSaveable(p.id) { mutableStateOf(false) }
                Spacer(Modifier.height(8.dp))
                LinkButton(if (msg.notification) { if (showEmail) "Hide the alert" else "Show the alert" }
                    else { if (showEmail) "Hide the email" else "Show the email" }, icon = Icons.AutoMirrored.Outlined.Message) { showEmail = !showEmail }
                AnimatedVisibility(showEmail, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    MessagePreview(msg, maxLines = 8)
                }
            }
            Spacer(Modifier.height(24.dp))
           }
           Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Category", Modifier.weight(1f, fill = false), extra = "Optional")
                if (p.categorySource == CategorySource.PAYEE_RULE) {
                    Text("  set from ${payeeTitle(p.payee)}", style = MaterialTheme.typography.labelMedium, color = C.ink2)
                }
            }
            Spacer(Modifier.height(10.dp))
            val visible = s.categories.filterNot { it.hidden }
            // All categories when they fit (most phones); on short screens the first 4 (+ the chosen
            // one) and "More…", so nothing is hidden without a cue.
            val roomy = minH >= 520.dp
            val shown = if (roomy) visible
                else visible.take(4).let { top -> top + listOfNotNull(visible.firstOrNull { it.id == p.categoryId && it !in top }) }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shown.forEach { c -> Chip(c.name, c.id == p.categoryId, dot = categoryColor(c.id)) { pick(c) } }
                if (visible.size > shown.size) Chip("More\u2026", false) { moreOpen = true }
            }
            Spacer(Modifier.height(24.dp))
           }
          }
        }
        // No question: Regret is the only verdict; Next means "fine, move on" (recorded as no regret,
        // so it isn't asked again).
        Text(
            "Any regret on this payment?",
            style = MaterialTheme.typography.labelMedium,
            color = C.ink2,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Regret", Modifier.weight(1f), icon = Icons.Filled.Close, destructive = true) { a.setWorth(p.id, false); onDone() }
            PrimaryButton("Next", Modifier.weight(1f), icon = Icons.AutoMirrored.Filled.ArrowForward) { a.setWorth(p.id, true); onDone() }
        }
    }
    if (moreOpen) ModalBottomSheet(onDismissRequest = { moreOpen = false }) {
        Column(Modifier.padding(horizontal = Dimens.Gutter).padding(bottom = 24.dp).navigationBarsPadding()) {
            SheetTitle("Category")
            Spacer(Modifier.height(12.dp))
            CategoryGrid(s.categories, p.categoryId) { c -> pick(c); moreOpen = false }
        }
    }
}

/** Summary once nothing is left: today's total, what was regretted, and close the day. */
@Composable
private fun Done(s: UiState, today: LocalDate, a: ReviewActions) {
    val todays = s.payments.filter { localDate(it.timeMillis) == today }
    val spent = todays.sumOf { it.amount }
    val regrets = todays.filter { it.worth == false && !it.isRefund }
    val reviewed = s.streaks?.reviewedToday == true
    val streak = s.streaks?.reviewDays ?: 0
    Column(Modifier.fillMaxSize().padding(horizontal = Dimens.Gutter)) {
        Column(Modifier.weight(1f)) {
            Spacer(Modifier.height(36.dp))
            Label("Spent today")
            HeroNumber(money(spent), C.ink)
            Text("${todays.size} payment${if (todays.size == 1) "" else "s"}", style = MaterialTheme.typography.bodyMedium, color = C.ink2)
            Spacer(Modifier.height(24.dp))
            Hairline()
            Spacer(Modifier.height(14.dp))
            if (regrets.isEmpty()) {
                StatusMark(StatusLevel.GOOD, "Nothing regretted today")
            } else {
                StatusMark(
                    StatusLevel.CRITICAL,
                    "Regretted ${money(regrets.sumOf { it.amount })} on ${regrets.size} payment${if (regrets.size == 1) "" else "s"}",
                    strong = true,
                )
            }
            s.report?.tomorrowAllowance?.let { t ->
                val dropped = s.report.dailyAllowance?.let { t < it - 0.5 } == true
                Spacer(Modifier.height(10.dp))
                StatusMark(
                    if (dropped) StatusLevel.CRITICAL else StatusLevel.GOOD,
                    if (dropped) "Tomorrow's limit drops to ${money(t)}" else "Tomorrow's limit ${money(t)}",
                )
            }
            Spacer(Modifier.height(14.dp))
            Hairline()
            Spacer(Modifier.height(14.dp))
            val next = if (reviewed) streak else streak + 1
            Text(
                if (reviewed) "Today is reviewed. $next-day streak." else "Close the day to make it a $next-day streak.",
                style = MaterialTheme.typography.bodyMedium, color = C.ink2,
            )
        }
        PrimaryButton(if (reviewed) "Back to Today" else "Done for today", Modifier.padding(bottom = 16.dp), icon = if (reviewed) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Check) {
            if (!reviewed) a.markReviewed()
            a.nav(Tab.TODAY)
        }
    }
}
