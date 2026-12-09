package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.ledger.Ledger
import dev.expenselogger.email.core.ledger.PaymentSource
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import dev.expenselogger.email.core.parser.Highlights
import dev.expenselogger.email.core.parser.NotSpendingReason
import dev.expenselogger.email.core.parser.ParseResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/** The email a payment came from: who sent it, when, the text, and what the parser found in it. */
data class OriginalEmail(val sender: String?, val timeMillis: Long, val body: String, val txn: ParseResult.Transaction?, val subject: String = "", val notification: Boolean = false)

/**
 * Original alert behind a counted payment, if it is among the loaded rows. Cash has no alert.
 */
fun messageFor(s: UiState, paymentId: String): OriginalEmail? {
    val id = paymentId
    val row = s.rows.firstOrNull { it.email.id == id } ?: return null
    return OriginalEmail(row.email.fromRaw, row.email.timeMillis, row.email.cleanBody, row.result as? ParseResult.Transaction, row.email.subject,
        row.source == PaymentSource.NOTIFICATION)
}

/**
 * The payment sheet, plus its "Not spending…" follow-up. Shared by Today and Month.
 * Cash entries have no "Not spending" (delete them instead).
 */
@Composable
fun PaymentDetails(
    p: Payment,
    s: UiState,
    onDismiss: () -> Unit,
    onCategorize: (String?, Boolean) -> Unit,
    onWorth: (Boolean?) -> Unit,
    onNote: (String?) -> Unit,
    onDeleteCash: () -> Unit,
    onNotSpending: (NotSpendingReason, Boolean) -> Unit,
    onMonthlyBill: ((Boolean) -> Unit)? = null,
    onRememberPayee: ((Boolean) -> Unit)? = null,
    onDismissTip: (String) -> Unit = {},
    onNamePayment: ((String) -> Unit)? = null,
) {
    var asking by rememberSaveable(p.id) { mutableStateOf(false) }
    val message = messageFor(s, p.id)
    if (asking) {
        NotSpendingSheet(p.payee, message, onDismiss = { asking = false }) { reason, always ->
            onNotSpending(reason, always)
            asking = false
            onDismiss()
        }
    } else {
        PaymentSheet(
            p, s.categories, onDismiss = onDismiss, onCategorize = onCategorize, onWorth = onWorth,
            onNote = onNote, onDeleteCash = onDeleteCash,
            message = message, onMonthlyBill = onMonthlyBill,
            onNamePayment = onNamePayment,
            payeeRuleCategoryId = Ledger.payeeKey(p.payee)?.let { s.payeeRules[it] },
            onRememberPayee = onRememberPayee,
            onNotSpending = if (p.source != PaymentSource.CASH && !p.isRefund) ({ asking = true }) else null,
            showTip = TipId.PAYMENT_SHEET !in s.dismissedTips,
            onDismissTip = { onDismissTip(TipId.PAYMENT_SHEET) },
        )
    }
}

/**
 * "Why isn't this spending?" Four plain choices; the button at the bottom confirms.
 * The "always" switch means: ignore messages shaped like this one (not a payment), or
 * treat every payment to this payee as your own money (own transfer) or as saving.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotSpendingSheet(
    payee: String?,
    message: OriginalEmail?,
    onDismiss: () -> Unit,
    onPick: (NotSpendingReason, Boolean) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        NotSpendingContent(payee, message, onPick)
    }
}

/** The sheet's contents (separate so screenshot tests can render it without a popup). */
@Composable
fun NotSpendingContent(
    payee: String?,
    message: OriginalEmail?,
    onPick: (NotSpendingReason, Boolean) -> Unit,
    initial: NotSpendingReason = NotSpendingReason.NOT_PAYMENT,
) {
    var reason by rememberSaveable { mutableStateOf(initial) }
    var likeThis by rememberSaveable { mutableStateOf(true) }
    var alwaysPayee by rememberSaveable { mutableStateOf(payee != null) }
    var alwaysSaving by rememberSaveable { mutableStateOf(payee != null) }
    Column(
        Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Gutter).padding(bottom = 16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SheetTitle("Why isn't this spending?")
        Text("It won't count toward today or the month.", style = MaterialTheme.typography.bodyMedium, color = C.ink2)
        Spacer(Modifier.height(4.dp))
        Option(
            "Not a real payment", "Spam, a reminder, an autopay alert",
            reason == NotSpendingReason.NOT_PAYMENT, { reason = NotSpendingReason.NOT_PAYMENT },
        ) {
            SwitchLine("Ignore messages like this from now on", likeThis) { likeThis = it }
        }
        Option(
            "Duplicate", "This payment is already counted",
            reason == NotSpendingReason.DUPLICATE, { reason = NotSpendingReason.DUPLICATE },
        )
        Option(
            "Moving my own money", "Transfer to my own account, or a card bill",
            reason == NotSpendingReason.OWN_MONEY, { reason = NotSpendingReason.OWN_MONEY },
        ) {
            if (payee != null) SwitchLine("Always for ${payeeTitle(payee)}", alwaysPayee) { alwaysPayee = it }
        }
        Option(
            "Saving or investing", "SIP, mutual fund, stocks, FD/RD, PPF, NPS",
            reason == NotSpendingReason.SAVING, { reason = NotSpendingReason.SAVING },
        ) {
            if (payee != null) SwitchLine("Always for ${payeeTitle(payee)}", alwaysSaving) { alwaysSaving = it }
        }
        if (message != null) {
            SectionTitle(if (message.notification) "The UPI alert" else "The email")
            MessagePreview(message)
        }
        Spacer(Modifier.height(4.dp))
        PrimaryButton("Don't count it", icon = Icons.Outlined.Block) {
            val always = when (reason) {
                NotSpendingReason.NOT_PAYMENT -> likeThis
                NotSpendingReason.OWN_MONEY -> alwaysPayee
                NotSpendingReason.SAVING -> alwaysSaving
                NotSpendingReason.DUPLICATE -> false
            }
            onPick(reason, always)
        }
    }
}

/** A radio choice as a Material list row; the selected one gets a soft accent fill. */
@Composable
private fun Option(
    title: String,
    body: String,
    selected: Boolean,
    onSelect: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(if (selected) C.accentSoft else C.surface2.copy(alpha = 0.5f))
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = null, modifier = Modifier.size(48.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = C.ink)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = C.ink2)
            }
        }
        if (selected) Box(Modifier.padding(start = 48.dp)) { extra() }
    }
}

@Composable
private fun SwitchLine(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp).clickable(role = Role.Switch) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = C.ink, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

private val sentFmt = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.getDefault())

/**
 * The email itself, so you can see what was read: who sent it and when, then the text with the
 * amount, payee and account the app found in bold on a soft fill (not indigo: these aren't
 * tappable). Long-press to select and copy.
 */
fun emailPreviewText(message: OriginalEmail): String = listOf(message.subject, message.body).filter { it.isNotBlank() }.joinToString("\n\n").trim()

@Composable
fun MessagePreview(message: OriginalEmail, maxLines: Int = 6) {
    val body = emailPreviewText(message)
    val marks = message.txn?.let { Highlights.find(body, it) }.orEmpty()
    val fill = C.surface2
    val ink = C.ink
    val text = buildAnnotatedString {
        append(body)
        marks.forEach { r -> addStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = ink, background = fill), r.first, r.last + 1) }
    }
    Column(
        Modifier.fillMaxWidth().border(1.dp, C.line, MaterialTheme.shapes.medium).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val from = listOfNotNull(
            message.sender?.takeIf { it.isNotBlank() }?.let { "From $it" },
            Instant.ofEpochMilli(message.timeMillis).atZone(ZoneId.systemDefault()).format(sentFmt),
        ).joinToString(" · ")
        Text(from, style = MaterialTheme.typography.labelMedium, color = C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        SelectionContainer {
            Text(text, style = MaterialTheme.typography.bodySmall, color = C.ink2, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
        if (marks.isNotEmpty()) Text("Bold: what the app read", style = MaterialTheme.typography.labelSmall, color = C.ink3)
    }
}

/** "Marked not a payment · Undo": a Material snackbar above the bottom bar for a few seconds. */
@Composable
fun UndoBar(label: String?, onUndo: () -> Unit, onTimeout: () -> Unit, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(label) }
    if (label != null) shown = label
    LaunchedEffect(label) {
        if (label != null) {
            delay(6_000)
            onTimeout()
        }
    }
    AnimatedVisibility(
        visible = label != null, modifier = modifier,
        enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
    ) {
        Snackbar(
            modifier = Modifier.padding(12.dp),
            action = { TextButton(onClick = onUndo) { Text("Undo") } },
        ) { Text(shown.orEmpty()) }
    }
}
