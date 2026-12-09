package dev.expenselogger.email.ui.more

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import dev.expenselogger.email.R
import dev.expenselogger.email.core.contracts.EmailSenderTier
import dev.expenselogger.email.ui.*

// Navigation is confined to UI; no permission to read SMS or contacts is needed.
enum class MorePage { HOME, BUDGET, BILLS, CATEGORIES, CATEGORY_EDIT, ACCOUNTS, NOT_COUNTED, EMAIL, SENDERS, EMAIL_LOG, NOTIFICATIONS, ADVANCED, HOW_IT_WORKS, ABOUT }

@Composable
fun MoreHome(s: UiState, pad: PaddingValues, onOpen: (MorePage) -> Unit) {
    var appPasswordHelp by rememberSaveable { mutableStateOf(false) }
    SettingsPage("More", pad, null) {
        item { RowsCard {
            SettingsRow("Budget", s.budget.monthlyBudget?.let { "${money(it)} a month" } ?: "Not set", { onOpen(MorePage.BUDGET) })
            RowDivider(); SettingsRow("Monthly bills", "Kept aside before everyday spending", { onOpen(MorePage.BILLS) })
            RowDivider(); SettingsRow("Categories", "Needs, wants and your own labels", { onOpen(MorePage.CATEGORIES) })
            RowDivider(); SettingsRow("Accounts & cards", "Choose which bank accounts count", { onOpen(MorePage.ACCOUNTS) })
            RowDivider(); SettingsRow("Not counted as spending", "Own transfers, savings and skipped emails", { onOpen(MorePage.NOT_COUNTED) })
        } }
        item { GroupLabel("Email") }
        item { RowsCard {
            SettingsRow("Email Accounts & Sync", "${s.emailAccounts.size} connected · ${s.cachedCount} cached emails", { onOpen(MorePage.EMAIL) })
            RowDivider(); SettingsRow("Bank Email Senders", "Choose banks; UPI apps are optional", { onOpen(MorePage.SENDERS) })
            RowDivider(); SettingsRow("Email log", "What was read and why it was skipped", { onOpen(MorePage.EMAIL_LOG) })
        } }
        item { GroupLabel("Preferences") }
        item { RowsCard {
            SettingsRow("Notifications", "Check-ins, briefings and spending nudges", { onOpen(MorePage.NOTIFICATIONS) })
            RowDivider(); SettingsRow("Advanced", "UPI notification fallback and CSV export", { onOpen(MorePage.ADVANCED) })
        } }
        item { GroupLabel("Help") }
        item { RowsCard {
            SettingsRow("Create a Google App Password", "Step-by-step Gmail setup", { appPasswordHelp = true })
            RowDivider(); SettingsRow("How it works", null, { onOpen(MorePage.HOW_IT_WORKS) })
            RowDivider(); SettingsRow("About & privacy", null, { onOpen(MorePage.ABOUT) })
        } }
    }
    if (appPasswordHelp) AppPasswordHelpSheet { appPasswordHelp = false }
}

@Composable
fun EmailAccountsPage(s: UiState, pad: PaddingValues, back: () -> Unit, connect: (String, String, String) -> Unit,
    importEmail: () -> Unit, sync: () -> Unit, disconnect: (String) -> Unit,
    setDays: (Int) -> Unit, setHours: (Int) -> Unit, setWifi: (Boolean) -> Unit) {
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    SettingsPage("Email Accounts & Sync", pad, back, intro = "Read-only Gmail access. Unread emails stay unread.") {
        items(s.emailAccounts, key = { it.config.id }) { account ->
            AppCard {
                Text(account.config.label, color = C.ink, style = MaterialTheme.typography.titleSmall)
                Text("Label: ${account.config.folder}", color = C.ink2)
                Text(if (account.cursor.lastSyncMillis == 0L) "Not synced yet" else "Last synced ${whenLabel(account.cursor.lastSyncMillis)}", color = C.ink3)
                GhostButton("Remove from this phone", enabled = !s.syncing) { removing = account.config.id }
            }
        }
        item {
            PrimaryButton(if (s.syncing) "Working…" else "Sync now", enabled = s.emailAccounts.isNotEmpty() && !s.syncing, onClick = sync)
            if (s.syncing) s.syncProgress?.let { Text(it, color = C.ink2) }
            s.message?.let { Text(it, color = C.ink2) }
        }
        item { GroupLabel("How far back to look") }
        item { Segmented(listOf(30 to "1 mo", 90 to "3 mo", 180 to "6 mo", 365 to "1 yr"), s.lookbackDays, setDays) }
        item { GroupLabel("Sync every") }
        item { Segmented(listOf(1 to "1 hr", 6 to "6 hr", 12 to "12 hr", 24 to "24 hr"), s.syncHours, setHours) }
        item { RowsCard { SwitchRow("Wi-Fi only", "For background sync", s.wifiOnly, setWifi) } }
        item { GroupLabel("Connect or import") }
        item { GmailForm(s.syncing, connect, importEmail) }
    }
    removing?.let { id ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remove email account?") },
            text = { Text("Removes its password and cached emails from this phone. Your Gmail emails stay where they are.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { disconnect(id); removing = null }) { Text("Remove") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { removing = null }) { Text("Cancel") } })
    }
}

@Composable
fun BankSendersPage(s: UiState, pad: PaddingValues, back: () -> Unit, discover: () -> Unit, toggle: (String) -> Unit, upi: (Boolean) -> Unit) {
    SettingsPage("Bank Email Senders", pad, back, intro = "Finds senders using email headers only. Bodies are downloaded only when you sync chosen financial senders.") {
        item { PrimaryButton(if (s.syncing) "Finding senders…" else "Find senders", enabled = !s.syncing && s.emailAccounts.isNotEmpty(), onClick = discover) }
        item { s.message?.let { Text(it, color = C.ink2) } }
        item { RowsCard { SwitchRow("Include UPI app emails", "Fill gaps; matching bank alerts count once. Google Pay is limited to its payment addresses.", s.includeUpiApps, upi) } }
        if (s.discovered.isEmpty()) item { EmptyState("No discovered senders yet", "Connect Gmail, then find senders. Known banks are selected by default.") }
        items(s.discovered, key = { it.domain }) { group ->
            if (!group.isBulkOrPromo && group.tier == EmailSenderTier.BANK_OR_CARD) {
                RowsCard { CheckRow(group.domain, "${group.messageCount} emails · Bank or card", group.domain in s.allowedDomains) { toggle(group.domain) } }
            } else {
                AppCard {
                    Text(group.domain, color = C.ink)
                    Text(when { group.isBulkOrPromo -> "Ads or mailing list · always skipped"
                        group.tier == EmailSenderTier.UPI_APP -> if (s.includeUpiApps) "UPI app · included" else "UPI app · optional"
                        else -> "Not a bank alert sender · skipped" }, color = C.ink2)
                }
            }
        }
        item { GroupLabel("Known bank domains") }
        item { RowsCard { (dev.expenselogger.email.data.Prefs.DEFAULT_BANK_DOMAINS + s.allowedDomains).sorted().forEach { domain ->
            CheckRow(domain, null, domain in s.allowedDomains) { toggle(domain) }
        } } }
    }
}

@Composable
fun EmailLogPage(s: UiState, pad: PaddingValues, back: () -> Unit) {
    SettingsPage("Email log", pad, back, intro = "Cached alert text only. Attachments are never saved.") {
        val emails = s.rows.filter { it.source == dev.expenselogger.email.core.ledger.PaymentSource.EMAIL }
        if (emails.isEmpty()) item { EmptyState("No cached emails", "Import a file or sync your chosen bank senders.") }
        items(emails, key = { it.email.id }) { row ->
            var open by rememberSaveable(row.email.id) { mutableStateOf(false) }
            AppCard(onClick = { open = !open }) {
                Text(row.email.subject.ifBlank { "Bank email" }, color = C.ink)
                Text(when (val result = row.result) {
                    is dev.expenselogger.email.core.parser.ParseResult.Ignored -> "Skipped: ${result.reason.label}"
                    is dev.expenselogger.email.core.parser.ParseResult.Transaction -> "${money(result.amount)} · ${transactionLabel(result.kind)}"
                }, color = C.ink2)
                LinkButton(if (open) "Hide the email" else "Show the email") { open = !open }
                if (open) MessagePreview(OriginalEmail(row.email.fromRaw, row.email.timeMillis, row.email.cleanBody,
                    row.result as? dev.expenselogger.email.core.parser.ParseResult.Transaction, row.email.subject), Int.MAX_VALUE)
            }
        }
    }
}

@Composable
fun AboutPage(pad: PaddingValues, back: () -> Unit) {
    SettingsPage("About & privacy", pad, back, intro = stringResource(R.string.app_name)) {
        item { AppCard {
            Text("Your ledger stays on this phone", color = C.ink)
            Text("Connects directly to Gmail over an encrypted connection. No third-party server receives your emails or password.", color = C.ink2)
            Hairline()
            Text("Read-only, including unread status", color = C.ink)
            Text("Never sends, deletes, moves, archives or changes email flags. Your App Password is encrypted using Android Keystore. Revoke it in Google Account settings anytime.", color = C.ink2)
            Hairline()
            Text("Only chosen financial alerts", color = C.ink)
            Text("Sender discovery reads headers only. Cached text is limited to 16 KB per alert. Binary and PDF attachments are never cached. Import .eml or .mbox files for offline use.", color = C.ink2)
        } }
    }
}

private fun transactionLabel(kind: dev.expenselogger.email.core.parser.TxnKind) = when(kind) {
    dev.expenselogger.email.core.parser.TxnKind.DEBIT -> "Spent"
    dev.expenselogger.email.core.parser.TxnKind.CREDIT -> "Received"
    dev.expenselogger.email.core.parser.TxnKind.REFUND -> "Refund"
    dev.expenselogger.email.core.parser.TxnKind.CARD_BILL_PAYMENT -> "Card bill · not counted"
    dev.expenselogger.email.core.parser.TxnKind.SELF_TRANSFER -> "Own transfer · not counted"
    dev.expenselogger.email.core.parser.TxnKind.INVESTMENT -> "Saved & invested · not counted"
}
