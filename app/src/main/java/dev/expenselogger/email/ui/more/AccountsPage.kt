package dev.expenselogger.email.ui.more

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.expenselogger.email.ui.Tone
import dev.expenselogger.email.ui.StatusPill
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.data.AccountSummary
import dev.expenselogger.email.data.Accounts
import dev.expenselogger.email.data.AccountsReport
import dev.expenselogger.email.data.LinkSuggestion
import dev.expenselogger.email.data.NewAccount
import dev.expenselogger.email.core.parser.TransactionParser
import dev.expenselogger.email.ui.C
import dev.expenselogger.email.ui.Dimens
import dev.expenselogger.email.ui.EmailViewModel
import dev.expenselogger.email.ui.SheetTitle
import dev.expenselogger.email.ui.UiState
import dev.expenselogger.email.ui.maskAcct

/** Accounts you listed, as a set of digits ("1234, 5678" in [UiState.myAccounts]). */
fun myAccountSet(s: UiState): Set<String> = s.myAccounts.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

/** Spending per account this budget month, accounts found in email, link suggestions. Recomputed only when inputs change. */
@Composable
fun rememberAccounts(s: UiState): AccountsReport =
    remember(s.rows, s.payments, s.myAccounts, s.accountNames, s.dismissedAccounts, s.accountAliases, s.dismissedLinks, s.report?.period) {
        val period = s.report?.period
        Accounts.report(
            s.rows, s.payments, myAccountSet(s), s.accountNames, s.dismissedAccounts,
            inPeriod = period?.let { p -> { d -> d in p } },
            aliases = s.accountAliases, dismissedLinks = s.dismissedLinks,
        )
    }

/** Your name for an account (or for the account a linked card belongs to), else "··1234". */
fun accountLabel(s: UiState, digits: String): String {
    val account = s.accountAliases.entries.firstOrNull { TransactionParser.matchesAccount(it.key, digits) }?.value ?: digits
    return s.accountNames.entries.firstOrNull { TransactionParser.matchesAccount(it.key, account) }?.value ?: maskAcct(digits)
}

/** Name to show for an account in lists: yours, else the suggestion, else "··1234". */
fun AccountSummary.shortName(): String = name ?: suggested ?: maskAcct(digits)

/** Settings home subtitle: "3 accounts · 1 to review". */
fun accountsSummary(r: AccountsReport): String {
    val n = r.accounts.size
    return if (n == 0) "Add your accounts and cards" else "$n account${if (n == 1) "" else "s"}"
}

/**
 * Settings -> Accounts & cards: set-up only. Names, numbers that belong together (a debit card and
 * its account), accounts found in email, and SIMs. Spending per account is on Month.
 */
@Composable
fun AccountsPage(s: UiState, vm: EmailViewModel, pad: PaddingValues, onBack: () -> Unit, onAllowPhone: () -> Unit) {
    val r = rememberAccounts(s)
    val listed = myAccountSet(s)
    var open by rememberSaveable { mutableStateOf<String?>(null) }    // account digits
    var adding by rememberSaveable { mutableStateOf<String?>(null) }  // digits being added ("" = typed by you)

    SettingsPage(
        "Accounts & cards", pad, onBack,
        intro = if (listed.isEmpty()) "Every account in your email counts. Add yours to count only those."
        else "Only these accounts count. A debit card and its account can be one.",
    ) {
        if (r.toReview > 0) {
            item { GroupLabel("To review") }
            item {
                RowsCard {
                    r.links.forEachIndexed { i, l ->
                        if (i > 0) RowDivider()
                        val into = r.accounts.firstOrNull { it.digits == l.into }
                        LinkRow(l, into?.shortName() ?: maskAcct(l.into), onLink = { vm.linkNumber(l.number, l.into) }, onNotSame = { vm.dismissLink(l.number, l.into) })
                    }
                    r.newAccounts.forEachIndexed { i, a ->
                        if (i > 0 || r.links.isNotEmpty()) RowDivider()
                        NewAccountRow(a, onAdd = { adding = a.digits }, onNotMine = { vm.dismissAccount(a.digits) })
                    }
                }
                Hint("Payments on numbers not in your list are skipped until you add them.")
            }
        }
        item { GroupLabel("Your accounts") }
        item {
            RowsCard {
                r.accounts.forEachIndexed { i, a ->
                    if (i > 0) RowDivider()
                    AccountRow(a) { open = a.digits }
                }
                if (r.accounts.isNotEmpty()) RowDivider()
                SettingsRow("Add an account or card", null, onClick = { adding = "" }, icon = Icons.Filled.Add)
            }
            Hint("Spending per account is on Month: Where it went → Account.")
        }

    }

    open?.let { d ->
        val a = r.accounts.firstOrNull { it.digits == d }
        if (a == null) open = null
        else AccountSheet(
            a, vm,
            onDismiss = { open = null },
            onStopCounting = {
                vm.stopCounting(d, listed.ifEmpty { r.accounts.map { it.digits }.toSet() })
                open = null
            },
        )
    }
    adding?.let { d ->
        AddAccountDialog(
            digits = d, suggested = r.newAccounts.firstOrNull { it.digits == d }?.suggested,
            accounts = r.accounts.filterNot { it.isCard },
            onDismiss = { adding = null },
            onAdd = { digits, name, partOf ->
                if (partOf != null) vm.linkNumber(digits, partOf) else vm.addAccount(digits, name)
                adding = null
            },
        )
    }
}

@Composable
private fun AccountRow(a: AccountSummary, onClick: () -> Unit) {
    RowItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(if (a.isCard) Icons.Outlined.CreditCard else Icons.Outlined.AccountBalance, null) },
        headlineContent = { Text(a.shortName(), color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                (listOf(maskAcct(a.digits)) + a.aliases.map { "card ${maskAcct(it)}" }).joinToString(" · "),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = { Chevron() },
    )
}

@Composable
private fun LinkRow(l: LinkSuggestion, intoName: String, onLink: () -> Unit, onNotSame: () -> Unit) {
    // Two lines of text need the full width, so the buttons go underneath.
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Link, null, tint = C.ink2)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Card ${maskAcct(l.number)} is part of $intoName?", style = MaterialTheme.typography.bodyLarge, color = C.ink)
                Text(
                    "Its balance follows on from the account's in ${l.matches} payment${if (l.matches == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodyMedium, color = C.ink2,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TonalAction("Not same", onNotSame)
            AccentButton("Link", onLink)
        }
    }
}

@Composable
private fun NewAccountRow(a: NewAccount, onAdd: () -> Unit, onNotMine: () -> Unit) {
    RowItem(
        headlineContent = {
            Text(listOfNotNull(a.suggested, maskAcct(a.digits)).joinToString(" "), color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = { Text("${a.messages} payment${if (a.messages == 1) "" else "s"} skipped", maxLines = 1) },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TonalAction("Not mine", onNotMine)
                AccentButton("Add", onAdd)
            }
        },
    )
}

/** One account: its name, the other numbers it appears as, and stop counting. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountSheet(a: AccountSummary, vm: EmailViewModel, onDismiss: () -> Unit, onStopCounting: () -> Unit) {
    var name by rememberSaveable(a.digits, a.name) { mutableStateOf(a.name.orEmpty()) }
    var addingNumber by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.surface,
    ) {
        Column(
            Modifier.padding(horizontal = Dimens.Gutter).padding(bottom = 16.dp).navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SheetTitle(a.shortName())
            Text(maskAcct(a.digits), style = MaterialTheme.typography.bodyMedium, color = C.ink2)
            Spacer(Modifier.height(4.dp))
            Field("Name", name, { name = it }, placeholder = a.suggested ?: "e.g. HDFC Salary")
            if (name.trim() != a.name.orEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    AccentButton("Save", { vm.setAccountName(a.digits, name) }, icon = Icons.Filled.Check)
                }
            }
            if (!a.isCard) {
                Spacer(Modifier.height(8.dp))
                dev.expenselogger.email.ui.SectionTitle("Also appears as")
                Text(
                    "A debit card spends from this account, but email print the card number. Add it so both count here.",
                    style = MaterialTheme.typography.bodyMedium, color = C.ink2,
                )
                a.aliases.forEach { n ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.CreditCard, null, tint = C.ink2)
                        Spacer(Modifier.width(12.dp))
                        Text("Card ${maskAcct(n)}", style = MaterialTheme.typography.bodyLarge, color = C.ink, modifier = Modifier.weight(1f))
                        TonalAction("Unlink", { vm.unlinkNumber(n) })
                    }
                }
                TonalAction("Add a card number", { addingNumber = true }, icon = Icons.Filled.Add)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TonalAction("Stop counting", onStopCounting, destructive = true)
            }
        }
    }
    if (addingNumber) {
        var typed by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addingNumber = false },
            title = { Text("Card for ${a.shortName()}") },
            text = { Field("Card's last digits", typed, { v -> typed = v.filter(Char::isDigit).take(6) }, hint = "As the email print them", numeric = true) },
            confirmButton = {
                TextButton(onClick = { vm.linkNumber(typed, a.digits); addingNumber = false }, enabled = typed.length in 3..6) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { addingNumber = false }) { Text("Cancel") } },
        )
    }
}

/**
 * Add a number: from email ([digits] known) or typed in ([digits] empty). It's either its own
 * account (with an optional name) or part of one of [accounts] (a debit card).
 */
@Composable
private fun AddAccountDialog(
    digits: String,
    suggested: String?,
    accounts: List<AccountSummary>,
    onDismiss: () -> Unit,
    onAdd: (digits: String, name: String?, partOf: String?) -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf(digits) }
    var name by rememberSaveable { mutableStateOf(suggested.orEmpty()) }
    var partOf by rememberSaveable { mutableStateOf<String?>(null) }
    val ok = typed.length in 3..6
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (digits.isEmpty()) "Add an account or card" else "Add ${maskAcct(digits)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (digits.isEmpty()) {
                    Field("Last digits", typed, { v -> typed = v.filter(Char::isDigit).take(6) }, hint = "As your bank's email print them, e.g. 1234", numeric = true)
                }
                Choice("Its own account or card", partOf == null) { partOf = null }
                if (partOf == null) Field("Name (optional)", name, { name = it }, placeholder = "e.g. HDFC Salary")
                accounts.forEach { a ->
                    Choice("Debit card of ${a.shortName()}", partOf == a.digits) { partOf = a.digits }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(typed, name.ifBlank { null }, partOf) }, enabled = ok) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Choice(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = C.ink)
    }
}

/**
 * Settings home: the Accounts & cards card. Tinted (with a badge) only while something needs
 * you, e.g. an account found in email or a card that looks like part of an account.
 */
@Composable
fun AccountsCard(r: AccountsReport, onClick: () -> Unit) {
    val attention = r.toReview > 0
    // Same bordered card as the rest; when something needs you, an indigo border and a "N to review" pill.
    androidx.compose.material3.Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = C.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (attention) C.accent else C.line),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CreditCard, null, tint = if (attention) C.accentText else C.ink2)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Accounts & cards", style = MaterialTheme.typography.bodyLarge, color = C.ink)
                Text(
                    accountsSummary(r), style = MaterialTheme.typography.bodyMedium, color = C.ink2,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (attention) {
                Spacer(Modifier.width(8.dp))
                StatusPill("${r.toReview} to review", Tone.ACCENT)
            }
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = C.ink2)
        }
    }
}
