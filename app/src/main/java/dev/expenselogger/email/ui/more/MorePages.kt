package dev.expenselogger.email.ui.more

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.core.insights.BudgetSettings
import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.ledger.Category
import dev.expenselogger.email.core.ledger.SpendKind
import dev.expenselogger.email.ui.AppCard
import dev.expenselogger.email.ui.C
import dev.expenselogger.email.ui.StatusPill
import dev.expenselogger.email.ui.Tone
import dev.expenselogger.email.ui.SectionTitle
import dev.expenselogger.email.ui.StatusLevel
import dev.expenselogger.email.ui.StatusMark
import dev.expenselogger.email.ui.money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------------------------------------------------------- budget

private fun num(d: Double?) = d?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }.orEmpty()

@Composable
fun BudgetPage(budget: BudgetSettings, pad: PaddingValues, onBack: () -> Unit, onSave: (BudgetSettings) -> Unit, today: LocalDate = LocalDate.now(), billsSetAside: Double = 0.0, onOpenBills: () -> Unit = {}, suggestedCount: Int = 0) {
    var monthly by rememberSaveable(budget) { mutableStateOf(num(budget.monthlyBudget)) }
    var startDay by rememberSaveable(budget) { mutableStateOf(budget.periodStartDay.toString()) }
    var income by rememberSaveable(budget) { mutableStateOf(num(budget.monthlyIncome)) }
    var hours by rememberSaveable(budget) { mutableStateOf(num(budget.hoursPerMonth)) }
    val day = startDay.toIntOrNull()
    val dayOk = day != null && day in 1..28
    val edited = BudgetSettings(
        monthlyBudget = monthly.toDoubleOrNull()?.takeIf { it > 0 },
        periodStartDay = (day ?: 1).coerceIn(1, 28),
        monthlyIncome = income.toDoubleOrNull()?.takeIf { it > 0 },
        hoursPerMonth = hours.toDoubleOrNull()?.takeIf { it > 0 } ?: 176.0,
        smallThreshold = budget.smallThreshold,
    )
    val changed = edited != budget
    SettingsPage("Budget", pad, onBack, intro = "Spread over the month, so you know what's left today.",
        bottomBar = { SaveBar(changed, dayOk) { onSave(edited) } },
    ) {
        item {
            AppCard(padding = 16.dp) {
                val days = Insights.periodContaining(today, edited.periodStartDay).days
                Field(
                    "Monthly budget", monthly, { monthly = it }, prefix = "₹", numeric = true,
                    hint = edited.monthlyBudget?.let { "About ${money(it / days)} a day" } ?: "Empty = just track spending",
                )
                Spacer(Modifier.height(6.dp))
                Field(
                    "Month starts on day", startDay, { startDay = it }, numeric = true, isError = !dayOk,
                    hint = if (!dayOk) "Pick a day from 1 to 28" else {
                        val p = Insights.periodContaining(today, day!!)
                        val f = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
                        "This month: ${p.start.format(f)} – ${p.endExclusive.minusDays(1).format(f)}"
                    },
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Spacer(Modifier.height(12.dp))
                RowsCard {
                    SettingsRow(
                        "Monthly bills", if (billsSetAside > 0) "${money(billsSetAside)} kept for bills" else "None yet", onClick = onOpenBills,
                        icon = Icons.Outlined.Receipt,
                        trailing = if (suggestedCount > 0) ({ Row(verticalAlignment = Alignment.CenterVertically) { StatusPill("$suggestedCount suggested", Tone.WARNING, dot = false); Chevron() } }) else null,
                    )
                }
                val b = edited.monthlyBudget
                if (b != null && billsSetAside > b) {
                    StatusMark(StatusLevel.WARNING, "Bills take ${money(billsSetAside)} of your ${money(b)} budget", Modifier.padding(horizontal = 4.dp))
                }
            }
        }
        item { GroupLabel("Work time (optional)") }
        item {
            AppCard(padding = 16.dp) {
                Field("Take-home pay per month", income, { income = it }, prefix = "₹", numeric = true)
                Spacer(Modifier.height(6.dp))
                Field("Hours worked per month", hours, { hours = it }, numeric = true, hint = "Shows spending as hours of work")
            }
        }
    }
}

// ---------------------------------------------------------------- categories

@Composable
fun CategoriesPage(categories: List<Category>, pad: PaddingValues, onBack: () -> Unit, onEdit: (Category?) -> Unit) {
    SettingsPage(
        "Categories", pad, onBack,
        intro = "Needs keep life running. Wants are choices.",
        trailing = {
            TonalAction("Add", { onEdit(null) }, Modifier.padding(end = 12.dp), icon = Icons.Filled.Add)
        },
    ) {
        val shown = categories.filterNot { it.hidden }
        val hidden = categories.filter { it.hidden }
        item {
            RowsCard {
                shown.forEachIndexed { i, c ->
                    if (i > 0) RowDivider()
                    CategoryListRow(c) { onEdit(c) }
                }
            }
        }
        if (hidden.isNotEmpty()) {
            item { GroupLabel("Hidden") }
            item {
                RowsCard {
                    hidden.forEachIndexed { i, c ->
                        if (i > 0) RowDivider()
                        CategoryListRow(c) { onEdit(c) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryListRow(c: Category, onClick: () -> Unit) {
    val kind = if (c.kind == SpendKind.NEED) "Need" else "Want"
    SettingsRow(
        c.name,
        kind + (c.monthlyLimit?.takeIf { it > 0 }?.let { " · ${money(it)} limit" } ?: ""),
        onClick = onClick,
        dimmed = c.hidden,
    )
}

/**
 * Edit one category, or create one when [category] is null. [newId] makes the id for a new one.
 * The emoji stays in the data (kept as-is, or a default for new ones) but isn't shown.
 */
@Composable
fun CategoryEditPage(
    category: Category?,
    pad: PaddingValues,
    onBack: () -> Unit,
    onSave: (Category) -> Unit,
    newId: () -> String = { "custom_${System.currentTimeMillis()}" },
) {
    var name by rememberSaveable { mutableStateOf(category?.name.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(category?.kind ?: SpendKind.WANT) }
    var limit by rememberSaveable { mutableStateOf(num(category?.monthlyLimit)) }
    var shown by rememberSaveable { mutableStateOf(!(category?.hidden ?: false)) }
    val edited = Category(
        id = category?.id ?: remember { newId() },
        name = name.trim(),
        emoji = category?.emoji ?: "📦",
        kind = kind,
        monthlyLimit = limit.toDoubleOrNull()?.takeIf { it > 0 },
        hidden = !shown,
        builtIn = category?.builtIn ?: false,
    )
    SettingsPage(
        if (category == null) "New category" else "Edit category", pad, onBack,
        bottomBar = {
            SaveBar(changed = category == null || edited != category, enabled = name.isNotBlank(), label = if (category == null) "Add category" else "Save") { onSave(edited) }
        },
    ) {
        item {
            AppCard(padding = 16.dp) {
                Field("Name", name, { name = it.take(28) })
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionTitle("Type")
                    Segmented(listOf(SpendKind.NEED to "Need", SpendKind.WANT to "Want"), kind) { kind = it }
                }
                Spacer(Modifier.height(6.dp))
                Field(
                    "Monthly limit (optional)", limit, { limit = it }, prefix = "₹", numeric = true,
                    hint = "You'll be warned when you get close",
                )
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
        item {
            RowsCard { SwitchRow("Show in category picker", null, shown, { shown = it }) }
        }
    }
}

// ---------------------------------------------------------------- how it works

@Composable
fun HowItWorksPage(pad: PaddingValues, onBack: () -> Unit) {
    SettingsPage("How it works", pad, onBack, intro = "Five quick ideas behind the app.") {
        item {
            RowsCard {
                GuidePoint(
                    "Daily limit",
                    "Your monthly budget (minus fixed bills) is split across the days left in the month. Spending less today raises tomorrow's limit; going over lowers it.",
                )
                RowDivider()
                GuidePoint(
                    "Fixed monthly bills",
                    "Open rent, Wi-Fi, or an EMI and turn on Monthly bill. It's kept aside up front so paying it never breaks your daily limit.",
                )
                RowDivider()
                GuidePoint(
                    "Daily review & regret",
                    "Evening review asks one quick question: Regret or Next. Necessities like groceries and fixed bills are skipped automatically.",
                )
                RowDivider()
                GuidePoint(
                    "Saved & invested",
                    "SIPs, mutual funds, PPF, and FDs are tracked separately on Month and never counted as spending.",
                )
                RowDivider()
                GuidePoint(
                    "Not a spend?",
                    "Moved money to your own account, paid a card bill, or got a duplicate alert? Tap Not a spend? on any payment to exclude it.",
                )
            }
        }
    }
}

@Composable
private fun GuidePoint(title: String, body: String) {
    RowItem(
        headlineContent = { Text(title, color = C.ink) },
        supportingContent = { Text(body) },
    )
}
