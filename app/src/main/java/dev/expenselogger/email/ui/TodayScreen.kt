package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.sp
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.core.insights.Report
import dev.expenselogger.email.core.ledger.Category
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.parser.NotSpendingReason
import dev.expenselogger.email.ui.more.Field
import dev.expenselogger.email.ui.money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFmt = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())

/** What Today can ask for. Defaults do nothing, so screenshots need no ViewModel. */
class TodayActions(
    val nav: (Tab) -> Unit = {},
    val connectEmail: () -> Unit = {},
    val categorize: (String, String?, Boolean) -> Unit = { _, _, _ -> },
    val setWorth: (String, Boolean?) -> Unit = { _, _ -> },
    val setNote: (String, String?) -> Unit = { _, _ -> },
    val addCash: (Double, String?, String?) -> Unit = { _, _, _ -> },
    val deleteCash: (String) -> Unit = {},
    val notSpending: (String, NotSpendingReason, Boolean) -> Unit = { _, _, _ -> },
    val setMonthlyBill: (String, Boolean) -> Unit = { _, _ -> },
    val setPayeeRule: (String, Boolean) -> Unit = { _, _ -> },
    /** Hero tapped: open Settings -> Budget. */
    val editBudget: () -> Unit = {},
    val openBills: () -> Unit = {},
    val dismissTip: (String) -> Unit = {},
    val namePayment: (String, String) -> Unit = { _, _ -> },
)

@Composable
fun TodayScreen(
    s: UiState,
    vm: EmailViewModel,
    pad: PaddingValues,
    nav: (Tab) -> Unit,
    perms: PermissionActions,
    onEditBudget: () -> Unit = {},
    onOpenBills: () -> Unit = {},
) {
    TodayContent(
        s, pad,
        TodayActions(
            nav = nav, connectEmail = perms.connectEmail,
            categorize = vm::categorize, setWorth = vm::setWorth, setNote = vm::setNote,
            addCash = { a, p, c -> vm.addCash(a, p, c) }, deleteCash = vm::deleteCash,
            notSpending = vm::notSpending, setMonthlyBill = vm::setMonthlyBill, setPayeeRule = vm::setPayeeRule,
            namePayment = vm::namePayment,
            editBudget = onEditBudget, openBills = onOpenBills, dismissTip = vm::dismissTip,
        ),
    )
}

/**
 * One screen, no scrolling needed on a normal phone: the number for today, what it does to
 * tomorrow, the one action (review), and today's payments.
 */
@Composable
fun TodayContent(
    s: UiState,
    pad: PaddingValues,
    a: TodayActions,
    today: LocalDate = s.report?.today ?: LocalDate.now(),
    initialDay: LocalDate = today,
) {
    var open by remember { mutableStateOf<String?>(null) }
    var addingCash by rememberSaveable { mutableStateOf(false) }
    var explanation by remember { mutableStateOf<Explanation?>(null) }
    // Day shown in the list; tapping a bar in the 7-day strip changes it. The hero stays on today.
    var selectedEpoch by rememberSaveable { mutableStateOf(initialDay.toEpochDay()) }
    val selected = LocalDate.ofEpochDay(selectedEpoch).takeIf { !it.isAfter(today) && !it.isBefore(today.minusDays(6)) } ?: today
    var showAll by rememberSaveable(selectedEpoch) { mutableStateOf(false) }
    val r = s.report
    val todays = s.payments.filter { localDate(it.timeMillis) == today }.sortedByDescending { it.timeMillis }
    val dayList = if (selected == today) todays else s.payments.filter { localDate(it.timeMillis) == selected }.sortedByDescending { it.timeMillis }

    val pending = reviewQueue(todays, today).size
    Column(Modifier.fillMaxSize().padding(pad)) {
        ScreenHeader("Today") { r?.let(::todayLevel)?.let { StatusPill(todayStatus(it), it.tone()) } }
        // Reading area (top). Everything you tap regularly is in the dock below.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Gutter)) {
            Spacer(Modifier.height(12.dp))
            when {
                !s.hasEmail -> EmptyState("Connect your email", "Connect Gmail with read-only access, or import an email file.") {
                    PrimaryButton("Connect Gmail or import", onClick = a.connectEmail)
                }
                r == null -> EmptyState(
                    if (s.syncing) "Reading your bank email…" else "No payments yet",
                    if (s.syncing) "This takes a few seconds." else "Open More → Email Accounts & Sync to import or sync.",
                )
                else -> {
                    val tip = pickTodayTip(s, pending)
                    if (tip != null) {
                        InlineTip(
                            tip,
                            onDismiss = { a.dismissTip(tip.id) },
                            onAction = tip.action?.let { act ->
                                {
                                    a.dismissTip(tip.id)
                                    when (act) {
                                        TipAction.OPEN_BILLS -> a.openBills()
                                        TipAction.OPEN_REVIEW -> a.nav(Tab.REVIEW)
                                    }
                                }
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    Hero(
                        r, s, pending, todays.filter { it.isBill && !it.isRefund },
                        onEdit = a.editBudget,
                        onExplain = { explanation = it },
                        onReview = { a.nav(Tab.REVIEW) },
                    )
                    Spacer(Modifier.height(Dimens.SectionGap))
                    WeekStrip(r, selected) { d -> selectedEpoch = (if (d == selected) today else d).toEpochDay() }
                    Spacer(Modifier.height(Dimens.SectionGap))
                    DayHeader(selected, today, dayList, onBackToToday = { selectedEpoch = today.toEpochDay() })
                    Spacer(Modifier.height(8.dp))
                    AppCard(padding = 0.dp) {
                        Column {
                            if (dayList.isEmpty()) {
                                Text(
                                    if (selected == today) "Nothing spent today." else "Nothing spent that day.",
                                    style = MaterialTheme.typography.bodyMedium, color = C.ink2, modifier = Modifier.padding(16.dp),
                                )
                            }
                            val shown = if (showAll) dayList else dayList.take(3)
                            shown.forEachIndexed { i, p ->
                                if (i > 0) Hairline()
                                // The header names the day, so rows show just the time.
                                PaymentRow(p, s.categories, onClick = { open = p.id }, today = selected)
                            }
                            if (dayList.size > shown.size) {
                                Hairline()
                                LinkButton(
                                    "Show ${dayList.size - shown.size} more", Modifier.fillMaxWidth(),
                                    trailingIcon = Icons.Filled.KeyboardArrowDown, onClick = { showAll = true },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        if (s.hasEmail && r != null) Dock(s, pending, onReview = { a.nav(Tab.REVIEW) }, onCash = { addingCash = true })
    }

    s.payments.firstOrNull { it.id == open }?.let { p ->
        PaymentDetails(
            p, s, onDismiss = { open = null },
            onCategorize = { c, rem -> a.categorize(p.id, c, rem) },
            onWorth = { a.setWorth(p.id, it) }, onNote = { a.setNote(p.id, it) }, onDeleteCash = { a.deleteCash(p.id) },
            onNotSpending = { reason, always -> a.notSpending(p.id, reason, always) },
            onMonthlyBill = { a.setMonthlyBill(p.id, it) },
            onRememberPayee = { a.setPayeeRule(p.id, it) },
            onDismissTip = a.dismissTip,
            onNamePayment = { a.namePayment(p.id, it) },
        )
    }
    if (addingCash) CashSheet(s.categories, onDismiss = { addingCash = false }) { amt, who, cat -> a.addCash(amt, who, cat); addingCash = false }
    explanation?.let { ex ->
        ExplainSheet(ex, onDismiss = { explanation = null }) { act ->
            when (act) {
                ExplainAction.BUDGET -> a.editBudget()
                ExplainAction.REVIEW -> a.nav(Tab.REVIEW)
                ExplainAction.BILLS -> Unit
            }
        }
    }
}

private fun todayLevel(r: Report): StatusLevel? {
    val limit = r.dailyAllowance ?: return null
    return when {
        // Against the daily limit: bill payments are set aside, so they never count here.
        r.flexibleSpentToday > limit -> StatusLevel.CRITICAL
        r.flexibleSpentToday > limit * 0.8 -> StatusLevel.WARNING
        else -> StatusLevel.GOOD
    }
}

private fun todayStatus(level: StatusLevel) = when (level) {
    StatusLevel.GOOD -> "On track"
    StatusLevel.WARNING -> "Close to limit"
    StatusLevel.CRITICAL -> "Over today"
}

/**
 * The one-glance card: what's left today (or how far over), a meter coloured by status, and
 * three labelled numbers: tomorrow's limit, the review streak, and what's waiting for review.
 */
@Composable
private fun Hero(
    r: Report,
    s: UiState,
    pending: Int,
    billsToday: List<Payment>,
    onEdit: () -> Unit,
    onExplain: (Explanation) -> Unit,
    onReview: () -> Unit,
) {
    val limit = r.dailyAllowance
    val left = r.leftToday
    val level = todayLevel(r)
    AppCard {
        if (limit == null || left == null || level == null) {
            SectionTitle("Today", trailing = { LinkButton("Set budget", onClick = onEdit) })
            Row(verticalAlignment = Alignment.Bottom) {
                HeroNumber(money(r.spentToday), C.ink, Modifier.alignByBaseline(), maxSize = 38.sp, minSize = 22.sp)
                Text("  spent", style = MaterialTheme.typography.bodyMedium, color = C.ink2, modifier = Modifier.alignByBaseline())
            }
            Text("Set a monthly budget to get a daily limit.", style = MaterialTheme.typography.bodySmall, color = C.ink2)
            return@AppCard
        }
        val over = left < 0
        SectionTitle("Today", trailing = { LinkButton("Change budget", onClick = onEdit) })
        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { Explain.todayLimit(r)?.let(onExplain) },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Row(Modifier.weight(1f).alignByBaseline(), verticalAlignment = Alignment.Bottom) {
                    HeroNumber(
                        money(r.flexibleSpentToday),
                        if (over) C.criticalText else C.ink,
                        Modifier.alignByBaseline().weight(1f, fill = false),
                        maxSize = 38.sp,
                        minSize = 22.sp,
                    )
                    Text(
                        "  spent", style = MaterialTheme.typography.bodyMedium, color = C.ink2,
                        maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline(),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "of ${money(limit)} limit", style = MaterialTheme.typography.bodyMedium.merge(Tnum), color = C.ink2,
                    maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline(),
                )
            }
            SegmentedMeter(if (limit <= 0) 1f else (r.flexibleSpentToday / limit).toFloat(), statusColor(level))
            val summary = when {
                left <= -0.5 -> "${money(-left)} over today's limit"
                left >= 0.5 -> "${money(left)} left to spend today"
                else -> "Right at today's limit"
            }
            val summaryColor = when {
                left <= -0.5 -> C.criticalText
                level == StatusLevel.WARNING -> C.warningText
                else -> C.ink2
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = summaryColor, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Outlined.Info, "Explain today's limit", Modifier.size(14.dp), tint = C.ink3)
            }
        }
        if (billsToday.isNotEmpty()) {
            val what = if (billsToday.size == 1) {
                val key = Insights.normalizePayee(billsToday[0].payee)
                payeeTitle(r.bills.firstOrNull { it.commitment.payeeKey == key }?.commitment?.name ?: billsToday[0].payee)
            } else "${billsToday.size} bills"
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusPill("Bill", Tone.NEUTRAL, dot = false)
                Spacer(Modifier.width(8.dp))
                Text(
                    "$what ${money(billsToday.sumOf { it.amount })} paid today · already kept for bills, today's limit is unchanged",
                    style = MaterialTheme.typography.bodySmall, color = C.ink2,
                )
            }
        }
        val reviewed = s.streaks?.reviewedToday == true
        val streak = s.streaks?.reviewDays ?: 0
        val tomorrow = r.tomorrowAllowance
        StatTiles(
            listOf(
                Stat(
                    tomorrow?.let(::money) ?: "–",
                    "Tomorrow's limit",
                    C.criticalText.takeIf { tomorrow != null && tomorrow < limit - 0.5 },
                    onClick = { Explain.tomorrowLimit(r)?.let(onExplain) },
                ),
                Stat(
                    if (streak > 0) "${streak}d" else "–",
                    "Review streak",
                    onClick = { onExplain(Explain.reviewStreak(s, pending)) },
                ),
                when {
                    pending > 0 -> Stat("$pending", "To review", C.accentText, onClick = onReview)
                    reviewed -> Stat("Done", "Reviewed", C.goodText, onClick = onReview)
                    else -> Stat("0", "To review", onClick = onReview)
                },
            ),
        )
    }
}

/**
 * Last 7 days as bars against the even daily share (dashed line). Over-share days are red
 * and counted in the label, so the pattern reads at a glance.
 */
@Composable
private fun WeekStrip(r: Report, selected: LocalDate, onSelect: (LocalDate) -> Unit) {
    val budget = r.settings.monthlyBudget
    // Bills are set aside, so the bars and the line are flexible spending only.
    val share = r.evenShare.takeIf { budget != null }
    val days = (6 downTo 0).map { r.today.minusDays(it.toLong()) }
    val values = days.map { r.dailyFlexible[it] ?: 0.0 }
    val over = if (share == null) 0 else values.count { it > share }
    val top = maxOf(values.maxOrNull() ?: 0.0, share ?: 0.0).takeIf { it > 0 } ?: 1.0
    val critical = C.critical
    val normal = C.ink3
    val todayInk = C.ink
    val lineInk = C.ink2
    val selIdx = days.indexOf(selected)
    val dimOthers = selected != r.today
    SectionTitle("Last 7 days", trailing = share?.let {
        { if (over == 0) StatusPill("All within daily limit", Tone.GOOD) else StatusPill("$over ${if (over == 1) "day" else "days"} over limit", Tone.CRITICAL) }
    })
    Spacer(Modifier.height(8.dp))
    AppCard(padding = 12.dp) {
      Column(Modifier.fillMaxWidth()) {
       Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
         Canvas(Modifier.fillMaxWidth().height(44.dp)) {
             val n = days.size
             val gap = 8.dp.toPx()
             val w = (size.width - gap * (n - 1)) / n
             values.forEachIndexed { i, v ->
                 val h = (v / top * size.height).toFloat().coerceAtLeast(if (v > 0) 3.dp.toPx() else 1.dp.toPx())
                 val color = when {
                     share != null && v > share -> critical
                     i == n - 1 -> todayInk
                     else -> normal
                 }
                 // When another day is picked, fade the rest so the picked bar stands out.
                 val a = if (dimOthers && i != selIdx) 0.3f else 1f
                 drawRoundRect(color.copy(alpha = color.alpha * a), Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(3.dp.toPx()))
             }
             share?.let {
                 val y = size.height - (it / top * size.height).toFloat()
                 drawLine(lineInk, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
             }
         }
         Spacer(Modifier.height(4.dp))
         Row(Modifier.fillMaxWidth()) {
             days.forEachIndexed { i, d ->
                 val isSel = i == selIdx
                 Text(
                     if (i == days.size - 1) "Today" else d.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()),
                     style = MaterialTheme.typography.labelSmall,
                     maxLines = 1,
                     softWrap = false,
                     autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelSmall.fontSize, stepSize = 0.5.sp),
                     fontWeight = if (isSel) FontWeight.Bold else null,
                     color = if (isSel) C.accentText else C.ink3,
                     textAlign = TextAlign.Center,
                     modifier = Modifier.weight(1f).padding(horizontal = 2.dp)
                         .then(if (isSel) Modifier.background(C.accentSoft, MaterialTheme.shapes.extraSmall) else Modifier)
                         .padding(vertical = 5.dp),
                 )
             }
         }
        }
         // Tap targets: the whole column of each day (bar + label), not just the thin bar.
         Row(Modifier.matchParentSize()) {
             days.forEach { d ->
                 Box(
                     Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.small).clickable { onSelect(d) }
                         .semantics { contentDescription = "Show payments for ${d.format(dayHeaderFmt)}" },
                 )
             }
         }
       }
       Row(
           Modifier.fillMaxWidth().padding(top = 6.dp),
           horizontalArrangement = Arrangement.SpaceBetween,
           verticalAlignment = Alignment.CenterVertically,
       ) {
           if (share != null) Text("Dashed line = daily limit", style = MaterialTheme.typography.labelSmall, color = C.ink3)
           else Spacer(Modifier.width(1.dp))
           Text("Tap a day", style = MaterialTheme.typography.labelSmall, color = C.ink3)
       }
      }
    }
}

private val dayHeaderFmt = DateTimeFormatter.ofPattern("EEEE, d MMM", Locale.getDefault())

/** "TODAY'S PAYMENTS · 9 · ₹3,042", or another day's, with a way back to today. */
@Composable
private fun DayHeader(day: LocalDate, today: LocalDate, list: List<Payment>, onBackToToday: () -> Unit) {
    val title = when (day) {
        today -> "Today's payments"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(dayHeaderFmt)
    }
    SectionTitle(
        title,
        extra = if (list.isEmpty()) null else "${list.size} · ${money(list.sumOf { it.amount })}",
        trailing = if (day != today) ({ LinkButton("Back to today", onClick = onBackToToday) }) else null,
    )
}

/**
 * Thumb-zone dock: the day's one action (review, with how many are waiting) and adding cash.
 * Sits above the bottom bar, so both are reachable one-handed without scrolling.
 */
@Composable
private fun Dock(s: UiState, pending: Int, onReview: () -> Unit, onCash: () -> Unit) {
    val reviewed = s.streaks?.reviewedToday == true
    Row(
        Modifier.fillMaxWidth().background(C.background).padding(horizontal = Dimens.Gutter, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!reviewed || pending > 0) {
            PrimaryButton(if (pending > 0) "Review today · $pending" else "Done for today", Modifier.weight(1f), icon = Icons.Outlined.RateReview, onClick = onReview)
            GhostButton("Cash", Modifier.width(112.dp).height(52.dp), icon = Icons.Filled.Add, size = BtnSize.SMALL, onClick = onCash)
        } else {
            GhostButton("Add cash spend", Modifier.weight(1f), icon = Icons.Filled.Add, onClick = onCash)
        }
    }
}

/** Add a spend that never sends an email. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashSheet(categories: List<Category>, onDismiss: () -> Unit, onAdd: (Double, String?, String?) -> Unit) {
    var amount by rememberSaveable { mutableStateOf("") }
    var who by rememberSaveable { mutableStateOf("") }
    var cat by rememberSaveable { mutableStateOf<String?>(null) }
    val value = amount.toDoubleOrNull()?.takeIf { it > 0 }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.surface,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.Gutter).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SheetTitle("Add cash spend")
            Field("Amount", amount, { amount = it }, prefix = "₹", numeric = true)
            OutlinedTextField(
                who, { who = it }, label = { Text("What or who (optional)") }, singleLine = true,
                shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(),
            )
            Label("Category (optional)")
            CategoryGrid(categories, cat) { c -> cat = if (cat == c.id) null else c.id }
            PrimaryButton(value?.let { "Add ${money(it)}" } ?: "Add", enabled = value != null) {
                onAdd(value!!, who.trim().ifEmpty { null }, cat)
            }
        }
    }
}
