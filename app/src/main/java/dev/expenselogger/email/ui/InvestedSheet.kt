package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.expenselogger.email.data.LedgerRepository
import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.ledger.Investment
import dev.expenselogger.email.ui.money
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val dayFmt = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

/** Savings and investments this period: money put in, per payee, never counted as spending. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvestedSheet(s: UiState, monthName: String, onCountAsSpending: (String) -> Unit, onDismiss: () -> Unit) {
    val period = s.report?.period ?: return
    val list = LedgerRepository.investments(s.rows).filter { localDate(it.timeMillis) in period }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.surface,
    ) {
        InvestedContent(monthName, list, s.budget.monthlyIncome, onCountAsSpending)
    }
}

/** The sheet's content on its own, so screenshot tests can draw it. */
@Composable
fun InvestedContent(monthName: String, list: List<Investment>, income: Double?, onCountAsSpending: (String) -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    val puts = list.filter { it.outflow }
    val takenOut = list.filter { !it.outflow }
    val total = puts.sumOf { it.amount }
    val groups = puts.groupBy { Insights.normalizePayee(it.payee) }.entries
        .map { (k, v) -> Triple(k, v.sortedByDescending { it.timeMillis }, v.sumOf { it.amount }) }
        .sortedByDescending { it.third }
    val group = groups.firstOrNull { it.first == open }

    Column(Modifier.padding(horizontal = Dimens.Gutter).padding(bottom = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (group == null) {
            SheetTitle("Saved & invested in $monthName")
            Row(verticalAlignment = Alignment.Bottom) {
                HeroNumber(money(total), C.ink, Modifier.alignByBaseline(), maxSize = 38.sp, minSize = 22.sp)
                Text("  put in", style = MaterialTheme.typography.bodyMedium, color = C.ink2, modifier = Modifier.alignByBaseline())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (income != null && income > 0 && total > 0) StatusPill("${(total / income * 100).roundToInt()}% of take-home ${money(income)}", Tone.GOOD, dot = false)
                StatusPill("Not counted as spending", Tone.NEUTRAL, dot = false)
            }
            Column {
                SectionTitle("Where it went")
                Spacer(Modifier.height(8.dp))
                AppCard(padding = 0.dp) {
                    if (groups.isEmpty()) Text("Nothing put in this month yet.", style = MaterialTheme.typography.bodyMedium, color = C.ink2, modifier = Modifier.padding(16.dp))
                    groups.forEachIndexed { i, (key, items, sum) ->
                        if (i > 0) Hairline()
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = key }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CategoryTile(null, items.first().payee, size = 32.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(payeeTitle(items.first().payee), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (if (items.size > 1) "${items.size} payments · latest " else "") + localDate(items.first().timeMillis).format(dayFmt),
                                    style = MaterialTheme.typography.bodySmall, color = C.ink3,
                                )
                            }
                            Text(money(sum), style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold, color = C.ink)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = C.ink3)
                        }
                    }
                }
            }
            if (takenOut.isNotEmpty()) {
                AppCard(padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Taken out this month", style = MaterialTheme.typography.bodyMedium, color = C.ink2, maxLines = 1, modifier = Modifier.weight(1f))
                        Text(
                            money(takenOut.sumOf { it.amount }),
                            style = MaterialTheme.typography.bodyMedium.merge(Tnum), fontWeight = FontWeight.SemiBold, color = C.ink, maxLines = 1,
                        )
                    }
                    // Who it came from, on its own line so a long fund name isn't cut short.
                    Text(
                        takenOut.map { payeeTitle(it.payee) }.distinct().joinToString(", "),
                        style = MaterialTheme.typography.bodySmall, color = C.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text("Something here isn't saving? Tap it, then Count as spending.", style = MaterialTheme.typography.bodySmall, color = C.ink3)
        } else {
            LinkButton("Saved & invested", icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft, onClick = { open = null })
            Row(verticalAlignment = Alignment.Bottom) {
                SheetTitle(payeeTitle(group.second.first().payee), Modifier.weight(1f))
                Text(money(group.third), style = MaterialTheme.typography.titleMedium.merge(Tnum), color = C.ink)
            }
            AppCard(padding = 0.dp) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    group.second.forEachIndexed { i, inv ->
                        if (i > 0) Hairline()
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(money(inv.amount), style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold, color = C.ink)
                                Text(localDate(inv.timeMillis).format(dayFmt), style = MaterialTheme.typography.bodySmall, color = C.ink3)
                            }
                            LinkButton("Count as spending", onClick = { onCountAsSpending(inv.messageId) })
                        }
                    }
                }
            }
        }
    }
}
