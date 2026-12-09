package dev.expenselogger.email.ui.more

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.expenselogger.email.data.ReminderSettings
import dev.expenselogger.email.data.reminders.ReminderKind
import dev.expenselogger.email.data.reminders.ReminderSchedule
import dev.expenselogger.email.ui.*

@Composable
fun NotificationsPage(s: UiState, pad: PaddingValues, back: () -> Unit,
    change: (ReminderSettings) -> Unit, nudges: (Boolean) -> Unit, missed: (Boolean) -> Unit, allow: () -> Unit) {
    var picking by remember { mutableStateOf<ReminderKind?>(null) }
    val r = s.reminders
    SettingsPage("Notifications", pad, back, intro = "Times are approximate. All amounts stay hidden on the lock screen.") {
        if (!s.hasPostNotifications) item {
            AppCard {
                Text("Notifications are off", color = C.ink)
                Text("Allow notifications for reminders and spending nudges.", color = C.ink2)
                GhostButton("Allow notifications", onClick = allow)
            }
        }
        item { RowsCard {
            SwitchRow("Evening check-in", "Rate today's payments and add any cash", r.dailyReview, { change(r.copy(dailyReview = it)) })
            if (r.dailyReview) { RowDivider(); SettingsRow("Evening time", clock(r.dailyReviewAt), { picking = ReminderKind.DAILY_REVIEW }) }
            RowDivider()
            SwitchRow("Morning brief", "Today's limit and how yesterday went", r.morningBrief, { change(r.copy(morningBrief = it)) })
            if (r.morningBrief) { RowDivider(); SettingsRow("Morning time", clock(r.morningBriefAt), { picking = ReminderKind.MORNING_BRIEF }) }
            RowDivider()
            SwitchRow("Weekly recap", "Sundays at ${clock(ReminderSchedule.minuteOfDay(ReminderKind.WEEKLY_RECAP, r))}", r.weeklyRecap, { change(r.copy(weeklyRecap = it)) })
        } }
        item { GroupLabel("Payments & savings") }
        item { RowsCard {
            SwitchRow("Missed SIP alert", "Once a month when a saved SIP is later than usual", s.missedSavingEnabled, missed)
            RowDivider()
            SwitchRow("Spending nudge after sync", "New spending today; the first history download is quiet", s.nudges,
                { nudges(it); if (it && !s.hasPostNotifications) allow() })
        } }
        item { Hint("Savings checks run after reminders and successful email syncs. They use saved SIPs and recorded bank alerts.") }
    }
    picking?.let { kind ->
        TimeDialog(if (kind == ReminderKind.DAILY_REVIEW) "Evening check-in" else "Morning brief",
            ReminderSchedule.minuteOfDay(kind, r), { picking = null }) { minutes ->
            change(if (kind == ReminderKind.DAILY_REVIEW) r.copy(dailyReviewAt = minutes) else r.copy(morningBriefAt = minutes))
            picking = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, minutes: Int, dismiss: () -> Unit, pick: (Int) -> Unit) {
    val state = rememberTimePickerState(minutes / 60, minutes % 60,
        android.text.format.DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { TimeInput(state) },
        confirmButton = { TextButton(onClick = { pick(state.hour * 60 + state.minute) }) { Text("Set") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}

@Composable
fun AdvancedPage(s: UiState, pad: PaddingValues, back: () -> Unit, toggle: (Boolean) -> Unit,
    access: () -> Unit, clear: () -> Unit, export: () -> Unit) {
    var confirmClear by remember { mutableStateOf(false) }
    SettingsPage("Advanced", pad, back, intro = "Optional UPI fallback and a copy of your counted ledger.") {
        item { RowsCard {
            SwitchRow("Use UPI app notifications", "Google Pay, PhonePe, Paytm, BHIM and CRED only. Matching bank emails count once.", s.notificationFallback, toggle)
            RowDivider()
            SettingsRow("Notification access", if (s.listenerEnabled) "Allowed in Android settings" else "Off in Android settings", access)
        } }
        item { Hint("Only new completed payment alerts from these five apps are saved. Other apps are skipped before reading their text. Nothing is dismissed or changed. Turning this off deletes saved UPI alerts.") }
        if (s.notificationFallback && !s.listenerEnabled) item { GhostButton("Open notification access", onClick = access) }
        item { GhostButton("Delete saved UPI alerts", onClick = { confirmClear = true }) }
        item { GroupLabel("Export") }
        item { AppCard {
            Text("Save CSV to Downloads", color = C.ink)
            Text("Counted payments, refunds and cash, with amounts, payees, account endings, categories and notes.", color = C.ink2)
            GhostButton("Export CSV", enabled = !s.syncing, onClick = export)
            s.message?.let { Text(it, color = C.ink2) }
        } }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("Delete saved UPI alerts?") },
        text = { Text("Their payments leave this phone's ledger. Bank emails and cash entries stay.") },
        confirmButton = { TextButton(onClick = { clear(); confirmClear = false }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })
}
