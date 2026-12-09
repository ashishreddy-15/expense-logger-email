package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import dev.expenselogger.email.core.ledger.PaymentSource
import dev.expenselogger.email.ui.more.shortName
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import dev.expenselogger.email.data.LedgerRepository
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.layout.size
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.expenselogger.email.core.insights.CategoryReport
import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.insights.PaceStatus
import dev.expenselogger.email.core.insights.Report
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.parser.NotSpendingReason
import dev.expenselogger.email.ui.money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

class MonthActions(
    val nav: (Tab) -> Unit = {},
    val categorize: (String, String?, Boolean) -> Unit = { _, _, _ -> },
    val setWorth: (String, Boolean?) -> Unit = { _, _ -> },
    val setNote: (String, String?) -> Unit = { _, _ -> },
    val deleteCash: (String) -> Unit = {},
    val notSpending: (String, NotSpendingReason, Boolean) -> Unit = { _, _, _ -> },
    val setMonthlyBill: (String, Boolean) -> Unit = { _, _ -> },
    val setPayeeRule: (String, Boolean) -> Unit = { _, _ -> },
    /** "Count as spending" on an investment message (by email id). */
    val countInvestmentAsSpending: (String) -> Unit = {},
    val editBudget: () -> Unit = {},
    val openBills: () -> Unit = {},
    val dismissTip: (String) -> Unit = {},
    val namePayment: (String, String) -> Unit = { _, _ -> },
)

@Composable
fun MonthScreen(
    s: UiState,
    vm: EmailViewModel,
    pad: PaddingValues,
    nav: (Tab) -> Unit,
    onEditBudget: () -> Unit = {},
    onOpenBills: () -> Unit = {},
) {
    MonthContent(
        s, pad,
        MonthActions(
            nav, vm::categorize, vm::setWorth, vm::setNote, vm::deleteCash, vm::notSpending, vm::setMonthlyBill, vm::setPayeeRule,
            countInvestmentAsSpending = { id -> s.rows.firstOrNull { it.email.id == id }?.let(vm::countAsSpending) },
            editBudget = onEditBudget,
            openBills = onOpenBills,
            dismissTip = vm::dismissTip,
            namePayment = vm::namePayment,
        ),
    )
}

/** Sentinel for the full Regrets list in the category sheet. */
private const val REGRETS = "__regrets__"

/** Sentinel for the "Uncategorised" group in the category sheet. */
private const val UNSORTED = "__unsorted__"

/** The month at a glance: are you on pace (colour), where it went, what you regretted. */
@Composable
fun MonthContent(s: UiState, pad: PaddingValues, a: MonthActions, byAccount: Boolean = false) {
    val r = s.report
    val cr = s.categoryReport
    var sheet by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var invested by remember { mutableStateOf(false) }
    var explanation by remember { mutableStateOf<Explanation?>(null) }
    val inPeriod = remember(s.payments, r?.period) {
        r?.let { report -> s.payments.filter { localDate(it.timeMillis) in report.period } }.orEmpty()
    }
    Column(Modifier.fillMaxSize().padding(pad)) {
      ScreenHeader("Month") { r?.let(::paceLevel)?.let { StatusPill(if (it == StatusLevel.GOOD) "On track" else "Spending too fast", it.tone()) } }
      Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Gutter)) {
        Spacer(Modifier.height(12.dp))
        if (r == null) {
            EmptyState("No payments yet", "Your month appears here once bank email are read.")
            return@Column
        }
        PaceCard(r, s, onInvested = { invested = true }, onExplain = { explanation = it })
        Spacer(Modifier.height(Dimens.SectionGap))
        if (cr != null && cr.stats.any { it.total > 0 }) {
            WhereItWent(cr, s, inPeriod, byAccount) { sheet = it }
            Spacer(Modifier.height(Dimens.SectionGap))
        }
        Regrets(inPeriod, r, onSeeAll = { sheet = REGRETS }) { open = it }
        Spacer(Modifier.height(12.dp))

        sheet?.let { id ->
            val accounts = s.accountReport
            val account = if (id.startsWith(ACCOUNT)) id.removePrefix(ACCOUNT) else null
            val title = when {
                id == UNSORTED -> "No category"
                id == REGRETS -> "Regrets"
                id == CASH -> "Cash"
                account == "" -> "No account in email"
                account != null -> accounts.accounts.firstOrNull { it.digits == account }?.let { it.shortName() } ?: ""
                else -> s.categories.firstOrNull { it.id == id }?.name ?: ""
            }
            val ids = when (account) {
                null -> null
                "" -> accounts.noAccount?.paymentIds.orEmpty().toSet()
                else -> accounts.accounts.firstOrNull { it.digits == account }?.paymentIds.orEmpty().toSet()
            }
            val list = remember(id, inPeriod, ids) { inPeriod.filter {
                when {
                    ids != null -> it.id in ids
                    id == UNSORTED -> it.categoryId == null && !it.isRefund
                    id == REGRETS -> it.worth == false && !it.isRefund
                    id == CASH -> it.source == PaymentSource.CASH
                    else -> it.categoryId == id
                }
            }.sortedByDescending { it.timeMillis } }
            if (open == null) CategorySheet(title, list, s, r.today, onDismiss = { sheet = null }, onOpen = { open = it })
        }
      }
    }
    if (invested && r != null) InvestedSheet(s, periodName(r), a.countInvestmentAsSpending, onDismiss = { invested = false })
    explanation?.let { ex ->
        ExplainSheet(ex, onDismiss = { explanation = null }) { act ->
            when (act) {
                ExplainAction.BUDGET -> a.editBudget()
                ExplainAction.BILLS -> a.openBills()
                ExplainAction.REVIEW -> a.nav(Tab.REVIEW)
            }
        }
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
}

private val endFmt = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
private val monthFmt = DateTimeFormatter.ofPattern("MMMM", Locale.getDefault())

private fun paceLevel(r: Report): StatusLevel? {
    val pace = r.pace ?: return null
    if (r.settings.monthlyBudget == null) return null
    return if (pace.status == PaceStatus.ON_TRACK) StatusLevel.GOOD else StatusLevel.CRITICAL
}

private fun periodName(r: Report): String {
    val p = r.period
    return if (p.start.dayOfMonth == 1) p.start.format(monthFmt) else "${p.start.format(endFmt)} – ${p.endExclusive.minusDays(1).format(endFmt)}"
}

/**
 * The month in one card: spent of budget, a bar split into bills (grey, hatched until paid) and
 * day-to-day spending (coloured by pace) with a tick at even pace, and four labelled numbers:
 * where this pace ends, the change on last month, what's left, and what you invested.
 */
@Composable
private fun PaceCard(r: Report, s: UiState, onInvested: () -> Unit, onExplain: (Explanation) -> Unit) {
    val p = r.period
    val dayNo = p.indexOf(r.today) + 1
    val budget = r.settings.monthlyBudget
    val lastDay: LocalDate = p.endExclusive.minusDays(1)
    val pace = r.pace
    val level = paceLevel(r)
    val hasBills = budget != null && r.bills.isNotEmpty()
    val unpaid = r.bills.filter { !it.isPaid }
    AppCard {
        SectionTitle(periodName(r), extra = "Day $dayNo of ${p.days}")
        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                .then(if (budget != null && pace != null) Modifier.clickable { Explain.monthPace(r)?.let(onExplain) } else Modifier),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                // The number shrinks before "spent" or "of ₹X" are squeezed (they never wrap mid-word).
                Row(Modifier.weight(1f).alignByBaseline(), verticalAlignment = Alignment.Bottom) {
                    HeroNumber(money(r.spentPeriod), C.ink, Modifier.alignByBaseline().weight(1f, fill = false), maxSize = 38.sp, minSize = 22.sp)
                    Text("  spent", style = MaterialTheme.typography.bodyMedium, color = C.ink2, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
                }
                Spacer(Modifier.width(8.dp))
                if (budget != null) Text("of ${money(budget)}", style = MaterialTheme.typography.bodyMedium.merge(Tnum), color = C.ink2, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
            }
            if (budget != null && level != null && pace != null) {
                Column {
                    if (hasBills) {
                        SplitBar(
                            (r.billsSetAside / budget).toFloat(), unpaid.isNotEmpty(),
                            (r.flexibleSpentPeriod / budget).toFloat(), statusColor(level),
                            tick = ((r.billsSetAside + (r.evenShare ?: 0.0) * dayNo) / budget).toFloat(),
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            LegendItem(C.ink3, unpaid.isNotEmpty(), "Bills ${money(r.billsSetAside)} (${if (unpaid.isEmpty()) "paid" else "kept aside"})", Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(12.dp))
                            LegendItem(statusColor(level), false, "Everyday ${money(r.flexibleSpentPeriod)}", end = true)
                        }
                    } else {
                        ThinProgress((r.spentPeriod / budget).toFloat(), statusColor(level), tick = dayNo.toFloat() / p.days, height = 8.dp)
                    }
                    val past = pace.status != PaceStatus.ON_TRACK
                    val amount = if (past) money(pace.aheadBy) else money(-pace.aheadBy)
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (hasBills) "Everyday spending is " else "") + amount + (if (past) " more" else " less") + " than planned by today (vertical marker)",
                            style = MaterialTheme.typography.bodySmall, color = if (past && hasBills) C.criticalText else C.ink2,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Outlined.Info, "Explain monthly tracking", Modifier.size(14.dp), tint = C.ink3)
                    }
                }
            }
        }
        if (budget != null && level != null && pace != null && unpaid.isNotEmpty()) {
            val what = if (unpaid.size == 1) payeeTitle(unpaid[0].commitment.name) else "${unpaid.size} bills"
            val shape = MaterialTheme.shapes.small
            Row(
                Modifier.fillMaxWidth().clip(shape).background(C.warningSoft).border(1.dp, C.warning.copy(alpha = 0.35f), shape).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Dot(C.warning, 6.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    "$what ${money(unpaid.sumOf { it.setAside })} not paid yet: kept aside, not in your daily limit",
                    style = MaterialTheme.typography.bodySmall, color = C.warningText,
                )
            }
        }
        val invested = remember(s.rows, p) {
            LedgerRepository.investments(s.rows).filter { it.outflow && localDate(it.timeMillis) in p }.sumOf { it.amount }
        }
        val stats = buildList {
            r.projected?.let { proj ->
                add(Stat(money(proj), "At this rate", C.criticalText.takeIf { budget != null && proj > budget }, onClick = { Explain.atThisRate(r)?.let(onExplain) }))
            }
            if (r.lastPeriodBySameDay > 0) {
                val pct = ((r.spentPeriod / r.lastPeriodBySameDay - 1) * 100).roundToInt()
                add(Stat(if (pct > 0) "+$pct%" else "$pct%", "Vs last month", if (pct > 0) C.criticalText else C.goodText, onClick = { Explain.vsLastMonth(r)?.let(onExplain) }))
            }
            budget?.let { add(Stat(money(maxOf(0.0, it - r.spentPeriod)), "Left", onClick = { Explain.leftInMonth(r)?.let(onExplain) })) }
            add(Stat(money(invested), "Saved", C.accentText, onClick = onInvested))
        }
        StatTiles(stats)
    }
}

@Composable
private fun LegendItem(color: Color, striped: Boolean, text: String, modifier: Modifier = Modifier, end: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (end) Arrangement.End else Arrangement.Start) {
        val track = C.surface2
        Canvas(Modifier.size(10.dp)) { drawBillsSegment(color, track, striped, Offset.Zero, size, CornerRadius(3.dp.toPx())) }
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall.merge(Tnum), color = C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A solid block, or the same block hatched (money set aside but not paid yet). */
private fun DrawScope.drawBillsSegment(color: Color, track: Color, striped: Boolean, topLeft: Offset, size: Size, radius: CornerRadius) {
    if (!striped) { drawRoundRect(color, topLeft, size, radius); return }
    val path = Path().apply { addRoundRect(RoundRect(Rect(topLeft, size), radius)) }
    clipPath(path) {
        drawRect(track, topLeft, size)
        val step = 6.dp.toPx()
        var x = topLeft.x - size.height
        while (x < topLeft.x + size.width) {
            drawLine(color, Offset(x, topLeft.y + size.height), Offset(x + size.height, topLeft.y), strokeWidth = 3.dp.toPx())
            x += step
        }
    }
}

/** One budget bar in two parts: bills (grey, hatched if unpaid) then day-to-day spending, with a tick at even pace. */
@Composable
private fun SplitBar(billsFrac: Float, billsUnpaid: Boolean, flexFrac: Float, flexColor: Color, tick: Float, height: androidx.compose.ui.unit.Dp = 8.dp) {
    val track = C.surface2
    val ink = C.ink
    val bg = C.surface
    val grey = C.ink3
    Canvas(Modifier.fillMaxWidth().height(height + 8.dp)) {
        val h = height.toPx()
        val top = (size.height - h) / 2
        val r = CornerRadius(h / 2)
        val gap = 2.dp.toPx()
        drawRoundRect(track, Offset(0f, top), Size(size.width, h), r)
        val bw = (size.width * billsFrac.coerceIn(0f, 1f)).let { if (billsFrac > 0f) maxOf(it, h) else 0f }
        if (bw > 0f) drawBillsSegment(grey, track, billsUnpaid, Offset(0f, top), Size(bw, h), r)
        val fw = (size.width * flexFrac.coerceIn(0f, 1f)).coerceAtMost(size.width - bw - gap)
        if (fw > 0f) drawRoundRect(flexColor, Offset(bw + gap, top), Size(maxOf(fw, 2.dp.toPx()), h), r)
        val x = size.width * tick.coerceIn(0f, 1f)
        drawRect(bg, Offset(x - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height))
        drawRect(ink, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    }
}

/** One part of "Where it went": a category or an account. */
private data class Slice(
    val key: String,
    val label: String,
    val color: Color,
    val total: Double,
    /** Grey, after the others: Uncategorised, No account in email, Cash. */
    val muted: Boolean = false,
    val count: Int = 0,
    val limit: Double? = null,
    /** Payments still to categorise: shown as an amber "N to sort" pill. */
    val toSort: Boolean = false,
    /** Every payment here is a monthly bill: shown as a neutral "Bill" pill. */
    val bill: Boolean = false,
)

private enum class SplitBy { CATEGORY, ACCOUNT }

/** Sheet keys for account slices. */
private const val ACCOUNT = "acct:"
private const val CASH = "__cash__"

@Composable
private fun categorySlices(cr: CategoryReport, inPeriod: List<Payment>): List<Slice> {
    val stats = cr.stats.filter { it.total > 0 }
    return stats.filter { it.category != null }.sortedByDescending { it.total }.map {
        Slice(
            it.category!!.id, it.category!!.name, categoryColor(it.category!!.id), it.total, limit = it.category!!.monthlyLimit,
            bill = inPeriod.filter { p -> p.categoryId == it.category!!.id && !p.isRefund }.let { ps -> ps.isNotEmpty() && ps.all { p -> p.isBill } },
        )
    } + listOfNotNull(stats.firstOrNull { it.category == null }?.let { Slice(UNSORTED, "No category", C.warning, it.total, muted = true, count = it.count, toSort = true) })
}

@Composable
private fun accountSlices(s: UiState, inPeriod: List<Payment>): List<Slice> {
    val r = s.accountReport
    // Accounts are not status or categories: indigo, then violet, teal and grey.
    val palette = listOf(C.accent, Color(0xFF9B6BDF), Color(0xFF2BA5B5), C.ink2)
    val named = r.accounts.filter { it.spent > 0 }.mapIndexed { i, a ->
        Slice(ACCOUNT + a.digits, a.shortName(), palette[i % palette.size], a.spent)
    }
    val cash = inPeriod.filter { it.source == PaymentSource.CASH }
    return named +
        listOfNotNull(r.noAccount?.takeIf { it.spent > 0 }?.let { Slice(ACCOUNT, "No account in email", C.ink3, it.spent, muted = true, count = it.count) }) +
        listOfNotNull(cash.sumOf { it.amount }.takeIf { it > 0 }?.let { Slice(CASH, "Cash", C.ink2, it, muted = true, count = cash.size) })
}

/** Where the money went, split by category (default) or by account. Tap a row to see its payments. */
@Composable
private fun WhereItWent(cr: CategoryReport, s: UiState, inPeriod: List<Payment>, byAccount: Boolean, onOpen: (String) -> Unit) {
    var by by rememberSaveable { mutableStateOf(if (byAccount) SplitBy.ACCOUNT else SplitBy.CATEGORY) }
    val slices = if (by == SplitBy.CATEGORY) categorySlices(cr, inPeriod) else accountSlices(s, inPeriod)
    val total = slices.sumOf { it.total }

    SectionTitle("Where it went", trailing = {
        ConnectedChoice(
            listOf(Choice(SplitBy.CATEGORY, "Category"), Choice(SplitBy.ACCOUNT, "Account")),
            by, { by = it }, Modifier.width(180.dp), height = 32.dp,
        )
    })
    if (total <= 0) return
    Spacer(Modifier.height(8.dp))
    AppCard(padding = 0.dp) {
        Column {
            Canvas(Modifier.fillMaxWidth().padding(16.dp).height(10.dp)) {
                var x = 0f
                val gap = 2.dp.toPx()
                slices.forEach { sl ->
                    val w = (sl.total / total * size.width).toFloat()
                    if (w > gap + 0.5f) drawRoundRect(sl.color, Offset(x, 0f), Size(w - gap, size.height), CornerRadius(2.dp.toPx()))
                    x += w
                }
            }
            // The top 3, then the grey groups (Uncategorised / No account / Cash).
            val shown = slices.filterNot { it.muted }.take(3) + slices.filter { it.muted }.take(if (by == SplitBy.CATEGORY) 1 else 2)
            shown.forEach { sl ->
                Hairline()
                SliceRow(sl, total) { onOpen(sl.key) }
            }
        }
    }
}

@Composable
private fun SliceRow(sl: Slice, total: Double, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(sl.color, 8.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            sl.label + if (sl.muted && !sl.toSort && sl.count > 0) " · ${sl.count}" else "",
            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
            color = if (sl.muted) C.ink2 else C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        val limit = sl.limit
        val pill = when {
            sl.toSort -> "${sl.count} to pick" to Tone.WARNING
            sl.bill -> "Bill" to Tone.NEUTRAL
            limit != null && sl.total > limit -> "Over limit" to Tone.CRITICAL
            limit != null && sl.total > limit * 0.8 -> "Near limit" to Tone.WARNING
            else -> null
        }
        if (pill != null) { StatusPill(pill.first, pill.second, dot = false); Spacer(Modifier.width(8.dp)) }
        Text(money(sl.total), style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold, color = C.ink)
        limit?.let { Text(" / ${money(it)}", style = MaterialTheme.typography.bodySmall.merge(Tnum), color = C.ink3) }
        Text(
            "${(sl.total / total * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall.merge(Tnum), color = C.ink3,
            textAlign = TextAlign.End, modifier = Modifier.width(40.dp),
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = C.ink3)
    }
}

/** What you regretted: the most direct list of things to cut. */
@Composable
private fun Regrets(inPeriod: List<Payment>, r: Report, onSeeAll: () -> Unit, onOpen: (String) -> Unit) {
    val regrets = remember(inPeriod) { inPeriod.filter { it.worth == false && !it.isRefund } }
    val groups = remember(regrets) { regrets.groupBy { Insights.normalizePayee(it.payee) } }
    // Only the top payee fits; "See all" opens every regret, so none is hidden without a cue.
    SectionTitle("Regrets", extra = "This month", trailing = if (groups.size > 1) ({
        LinkButton("See all ${regrets.size}", trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight, onClick = onSeeAll)
    }) else null)
    Spacer(Modifier.height(8.dp))
    AppCard(padding = 0.dp) {
        if (regrets.isEmpty()) {
            Text(
                if (inPeriod.any { it.worth != null }) "Nothing marked as regret this month." else "Rate payments in the evening review to see what you regret.",
                style = MaterialTheme.typography.bodyMedium, color = C.ink2, modifier = Modifier.padding(16.dp),
            )
            return@AppCard
        }
        val total = regrets.sumOf { it.amount }
        Column {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Bottom) {
                Figure(money(total), C.criticalText, Modifier.alignByBaseline())
                Text(
                    "  on ${regrets.size} payment${if (regrets.size == 1) "" else "s"}" +
                        (r.hourlyRate?.let { " · about ${(total / it).roundToInt()} hrs of pay" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium, color = C.ink2, modifier = Modifier.alignByBaseline(),
                )
            }
            groups
                .map { (_, ps) -> ps.first() to ps }
                .sortedByDescending { (_, ps) -> ps.sumOf { it.amount } }
                .take(1)
                .forEach { (first, ps) ->
                    Hairline()
                    val latest = ps.maxBy { it.timeMillis }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onOpen(latest.id) }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryTile(first.categoryId, first.payee, size = 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(payeeTitle(first.payee), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (ps.size > 1) Text("${ps.size}×  ", style = MaterialTheme.typography.bodySmall, color = C.ink3)
                        Text(money(ps.sumOf { it.amount }), style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold, color = C.ink)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = C.ink3)
                    }
                }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategorySheet(title: String, list: List<Payment>, s: UiState, today: LocalDate, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.surface,
    ) {
        Column(Modifier.padding(horizontal = Dimens.Gutter).padding(bottom = 16.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.Bottom) {
                SheetTitle(title, Modifier.weight(1f))
                Text(money(list.sumOf { it.amount }), style = MaterialTheme.typography.titleMedium.merge(Tnum), color = C.ink)
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                itemsIndexed(list, key = { _, p -> p.id }) { i, p ->
                    if (i > 0) Hairline()
                    PaymentRow(p, s.categories, onClick = { onOpen(p.id) }, today = today)
                }
            }
        }
    }
}
