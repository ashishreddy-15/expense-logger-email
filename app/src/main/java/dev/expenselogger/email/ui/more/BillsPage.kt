package dev.expenselogger.email.ui.more

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.core.insights.BillStatus
import dev.expenselogger.email.core.insights.CommitmentKind
import dev.expenselogger.email.core.insights.Suggestion
import dev.expenselogger.email.data.LedgerRepository
import dev.expenselogger.email.ui.localDate
import dev.expenselogger.email.core.ledger.Ledger
import dev.expenselogger.email.ui.AppCard
import dev.expenselogger.email.ui.C
import dev.expenselogger.email.ui.CategoryTile
import dev.expenselogger.email.ui.LinkButton
import dev.expenselogger.email.ui.SectionTitle
import dev.expenselogger.email.ui.StatusPill
import dev.expenselogger.email.ui.Tnum
import dev.expenselogger.email.ui.Tone
import dev.expenselogger.email.ui.UiState
import dev.expenselogger.email.ui.payeeTitle
import dev.expenselogger.email.ui.money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the latest payments to a bill's payee say: when it was paid this month and its category. */
private class BillFacts(val paidOn: LocalDate?, val categoryId: String?)

private fun factsFor(s: UiState, b: BillStatus, zone: ZoneId): BillFacts {
    val mine = s.payments.filter { it.amount > 0 && Ledger.payeeKey(it.payee) == b.commitment.payeeKey }
    val period = s.report?.period
    val paid = if (period == null) null else mine
        .filter { Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() in period }
        .maxByOrNull { it.timeMillis }
    val latest = mine.maxByOrNull { it.timeMillis }
    return BillFacts(paid?.let { Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() }, latest?.categoryId)
}

/** Settings > Budget > Monthly bills: what is set aside, which bills are paid, change or remove one. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BillsPage(
    s: UiState,
    pad: PaddingValues,
    onBack: () -> Unit,
    onSetExpected: (payeeKey: String, amount: Double) -> Unit,
    onRemove: (payeeKey: String) -> Unit,
    onAccept: (Suggestion) -> Unit = {},
    onDismiss: (payeeKey: String) -> Unit = {},
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val bills = s.report?.bills.orEmpty()
    val savings = s.commitments.filter { it.kind == CommitmentKind.SAVING }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val dayFmt = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    SettingsPage(
        "Monthly bills", pad, onBack,
        intro = "Kept aside from your budget at the start of each month, so paying them never counts against a day.",
    ) {
        if (s.suggestions.isNotEmpty()) {
            item { SectionTitle("Suggested", Modifier.padding(start = 16.dp), extra = s.suggestions.size.toString()) }
            item {
                RowsCard {
                    s.suggestions.forEachIndexed { i, g ->
                        if (i > 0) RowDivider()
                        val isSip = g.kind == CommitmentKind.SAVING
                        RowItem(
                            modifier = Modifier.heightIn(min = 64.dp),
                            leadingContent = { CategoryTile(null, g.name, 34.dp) },
                            headlineContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(payeeTitle(g.name), color = C.ink, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                                    Spacer(Modifier.width(8.dp))
                                    StatusPill(if (isSip) "Investment" else "Bill", if (isSip) Tone.GOOD else Tone.NEUTRAL, dot = false)
                                }
                            },
                            supportingContent = {
                                Column {
                                    val day = g.usualDay?.let { " · usually the ${ordinal(it)}" }.orEmpty()
                                    Text("${money(g.amount)} every month · ${g.months} months in a row$day", style = MaterialTheme.typography.bodySmall.merge(Tnum), color = C.ink3)
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        LinkButton(if (isSip) "Not a SIP" else "Not a bill", onClick = { onDismiss(g.payeeKey) })
                                        Spacer(Modifier.weight(1f))
                                        AccentButton("Add", { onAccept(g) })
                                    }
                                }
                            },
                        )
                    }
                }
            }
            item { Hint("Add sets it up at the latest amount. You can change it any time.") }
        }
        if (bills.isEmpty()) {
            item {
                AppCard {
                    Text("No monthly bills yet. Rent, Wi-Fi or a phone plan you pay every month can live here.", style = MaterialTheme.typography.bodyMedium, color = C.ink2)
                }
            }
        } else {
            val r = s.report!!
            item { SectionTitle("This month", Modifier.padding(start = 16.dp, top = if (s.suggestions.isEmpty()) 0.dp else 12.dp)) }
            item {
                AppCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(money(r.billsSetAside), style = MaterialTheme.typography.headlineMedium.merge(Tnum), color = C.ink, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(8.dp))
                            Text("kept for bills", style = MaterialTheme.typography.bodyMedium, color = C.ink2, modifier = Modifier.padding(bottom = 3.dp))
                        }
                        s.budget.monthlyBudget?.let { Text("of ${money(it)}", style = MaterialTheme.typography.bodyMedium.merge(Tnum), color = C.ink2, modifier = Modifier.padding(bottom = 3.dp)) }
                    }
                    val paidCount = bills.count { it.isPaid }
                    val left = r.flexibleBudget?.let { "${money(it)} left for everyday spending · " }.orEmpty()
                    Text("$left$paidCount of ${bills.size} paid", style = MaterialTheme.typography.bodySmall.merge(Tnum), color = C.ink2)
                }
            }
            item { SectionTitle("Your bills", Modifier.padding(start = 16.dp, top = 12.dp), extra = bills.size.toString()) }
            item {
                RowsCard {
                    bills.forEachIndexed { i, b ->
                        if (i > 0) RowDivider()
                        val f = factsFor(s, b, zone)
                        val label = s.categories.firstOrNull { it.id == f.categoryId }?.name
                        RowItem(
                            modifier = Modifier.heightIn(min = 64.dp).clickable { editing = b.commitment.payeeKey },
                            leadingContent = { CategoryTile(f.categoryId, b.commitment.name, 34.dp) },
                            headlineContent = { Text(payeeTitle(b.commitment.name), color = C.ink, maxLines = 1) },
                            supportingContent = {
                                androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.spacedBy(2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                                    if (b.isPaid && f.paidOn != null) StatusPill("Paid ${f.paidOn.format(dayFmt)}", Tone.GOOD, dot = false)
                                    else StatusPill("Not paid yet", Tone.WARNING, dot = false)
                                    val note = if (b.isPaid) label else if (b.usualDay != null) "usually around the ${ordinal(b.usualDay!!)}" else label
                                    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = C.ink3, maxLines = 1)
                                }
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(money(b.commitment.expected), style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold, color = C.accentText)
                                    Chevron()
                                }
                            },
                        )
                    }
                }
            }
            item { Hint("Tap an amount to change it, or to remove the bill.") }
        }
        if (savings.isNotEmpty()) {
            val period = s.report?.period
            val invested = if (period == null) emptyList() else LedgerRepository.investments(s.rows).filter { it.outflow && localDate(it.timeMillis) in period }
            item { SectionTitle("Monthly savings", Modifier.padding(start = 16.dp, top = 12.dp), extra = savings.size.toString()) }
            item {
                RowsCard {
                    savings.forEachIndexed { i, c ->
                        if (i > 0) RowDivider()
                        val paid = invested.filter { Ledger.payeeKey(it.payee) == c.payeeKey }.maxByOrNull { it.timeMillis }
                        RowItem(
                            modifier = Modifier.heightIn(min = 64.dp).clickable { editing = c.payeeKey },
                            leadingContent = { CategoryTile(null, c.name, 34.dp) },
                            headlineContent = { Text(payeeTitle(c.name), color = C.ink, maxLines = 1) },
                            supportingContent = {
                                if (paid != null) StatusPill("Paid ${localDate(paid.timeMillis).format(dayFmt)}", Tone.GOOD, dot = false)
                                else StatusPill("Not paid yet", Tone.WARNING, dot = false)
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(money(c.expected), style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold, color = C.accentText)
                                    Chevron()
                                }
                            },
                        )
                    }
                }
            }
            item { Hint("Savings and investments are outside your spending budget. Tap an amount to change or remove it.") }
        }
        item { SectionTitle("Add a bill", Modifier.padding(start = 16.dp, top = 12.dp)) }
        item {
            AppCard {
                Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        append("Open any payment and turn on ")
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = C.ink, fontWeight = FontWeight.SemiBold)); append("Monthly bill"); pop()
                        append(". The amount you paid is kept aside each month.")
                    },
                    style = MaterialTheme.typography.bodyMedium, color = C.ink2,
                )
            }
        }
    }

    val bill = s.commitments.firstOrNull { it.payeeKey == editing }?.let { c -> BillStatus(c, 0.0) }
    if (bill != null) {
        val sip = bill.commitment.kind == CommitmentKind.SAVING
        var text by remember(bill.commitment.payeeKey) { mutableStateOf(bill.commitment.expected.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }) }
        val amount = text.toDoubleOrNull()?.takeIf { it > 0 }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(payeeTitle(bill.commitment.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(if (sip) "Amount saved each month" else "Amount kept aside each month", text, { text = it }, prefix = "₹", numeric = true)
                    TonalAction(if (sip) "Remove SIP" else "Remove bill", { onRemove(bill.commitment.payeeKey); editing = null }, destructive = true)
                }
            },
            confirmButton = { TextButton(enabled = amount != null, onClick = { onSetExpected(bill.commitment.payeeKey, amount!!); editing = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}
