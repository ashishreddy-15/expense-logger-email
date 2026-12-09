package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.ui.more.Field
import dev.expenselogger.email.ui.money

object TipId {
    const val SUGGESTIONS = "suggestions"
    const val OVER_LIMIT = "over_limit"
    const val REVIEW = "review"
    const val PAYMENT_SHEET = "payment_sheet"
    val ALL = setOf(SUGGESTIONS, OVER_LIMIT, REVIEW, PAYMENT_SHEET)
}

enum class TipAction { OPEN_BILLS, OPEN_REVIEW }

data class Tip(
    val id: String,
    val title: String,
    val body: String,
    val actionLabel: String? = null,
    val action: TipAction? = null,
)

/** Picks at most one contextual tip for Today, in priority order. */
fun pickTodayTip(s: UiState, pending: Int): Tip? {
    if (s.suggestions.isNotEmpty() && TipId.SUGGESTIONS !in s.dismissedTips) {
        val preview = s.suggestions.take(2).joinToString(", ") { "${payeeTitle(it.name)} (${money(it.amount)})" }
        val plural = if (s.suggestions.size == 1) "" else "s"
        return Tip(
            id = TipId.SUGGESTIONS,
            title = "Found ${s.suggestions.size} recurring payment$plural",
            body = "$preview — review them so fixed bills and savings don't throw off your daily limit.",
            actionLabel = "Review bills & savings",
            action = TipAction.OPEN_BILLS,
        )
    }
    val left = s.report?.leftToday
    if (left != null && left < -0.5 && s.commitments.isEmpty() && TipId.OVER_LIMIT !in s.dismissedTips) {
        return Tip(
            id = TipId.OVER_LIMIT,
            title = "Over today's limit?",
            body = "If a big payment like rent or an EMI pushed you over, tap it and turn on Monthly bill so it's kept aside.",
        )
    }
    if (pending > 0 && TipId.REVIEW !in s.dismissedTips) {
        return Tip(
            id = TipId.REVIEW,
            title = "Quick daily check",
            body = "Tap Review today to mark impulse spends as Regret and skip the rest. Takes 10 seconds.",
            actionLabel = "Review now",
            action = TipAction.OPEN_REVIEW,
        )
    }
    return null
}

@Composable
fun InlineTip(
    tip: Tip,
    onDismiss: () -> Unit,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = C.accentSoft,
        border = BorderStroke(1.dp, C.accent.copy(alpha = 0.3f)),
    ) {
        Column(
            Modifier.padding(start = 14.dp, top = 10.dp, end = 6.dp, bottom = if (tip.actionLabel != null && onAction != null) 4.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lightbulb, null, Modifier.size(16.dp), tint = C.accentText)
                Spacer(Modifier.width(8.dp))
                Text(tip.title, style = MaterialTheme.typography.titleSmall, color = C.ink, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, "Dismiss tip", Modifier.size(16.dp), tint = C.ink3)
                }
            }
            Text(tip.body, style = MaterialTheme.typography.bodySmall, color = C.ink2, modifier = Modifier.padding(end = 8.dp))
            if (tip.actionLabel != null && onAction != null) {
                LinkButton(tip.actionLabel, onClick = onAction)
            }
        }
    }
}

/**
 * Three-card first run: value & privacy -> optional monthly budget -> allow email access.
 * Once finished (or skipped), it does not show again.
 */
@Composable
fun OnboardingScreen(
    onSetBudget: (Double) -> Unit,
    onConnectEmail: () -> Unit,
    onFinish: () -> Unit,
    initialStep: Int = 0,
    onConnect: (String, String, String) -> Unit = { _, _, _ -> onConnectEmail() },
    onImport: () -> Unit = {},
    busy: Boolean = false,
    message: String? = null,
) {
    var step by rememberSaveable { mutableIntStateOf(initialStep.coerceIn(0, 2)) }
    androidx.activity.compose.BackHandler(step > 0 && !busy) { step-- }
    var budgetText by rememberSaveable { mutableStateOf("") }
    val parsed = budgetText.toDoubleOrNull()?.takeIf { it > 0 }

    Box(Modifier.fillMaxSize().background(C.background), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = MAX_CONTENT_WIDTH).fillMaxSize()
                .statusBarsPadding().navigationBarsPadding().imePadding()
                .padding(horizontal = Dimens.Gutter, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(3) { i ->
                        Box(
                            Modifier.weight(1f).height(4.dp).clip(CircleShape)
                                .background(if (i <= step) C.accent else C.surface2),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text("Step ${step + 1} of 3", style = MaterialTheme.typography.labelSmall, color = C.ink3)
                if (step < 2) {
                    Spacer(Modifier.width(4.dp))
                    LinkButton("Skip", onClick = onFinish)
                }
            }

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (step) {
                    0 -> {
                        BadgeIcon(Icons.Outlined.AccountBalanceWallet)
                        Text("See what's left to spend today", style = MaterialTheme.typography.headlineMedium, color = C.ink)
                        Text(
                            "Reads your chosen bank emails and turns your monthly budget into a simple daily limit.",
                            style = MaterialTheme.typography.bodyLarge, color = C.ink2,
                        )
                        AppCard {
                            Point("Stays on this phone", "Your ledger stays local. Gmail connects directly over an encrypted connection.")
                            Hairline()
                            Point("Read-only", "Never sends, edits, deletes or marks emails as read.")
                            Hairline()
                            Point("Fixes are one tap", "Mark monthly bills, own transfers, or savings anytime.")
                        }
                    }
                    1 -> {
                        Text("Set a monthly budget", style = MaterialTheme.typography.headlineMedium, color = C.ink)
                        Text(
                            "How much do you want to spend in a month, apart from savings?",
                            style = MaterialTheme.typography.bodyLarge, color = C.ink2,
                        )
                        Field("Monthly budget", budgetText, { budgetText = it }, prefix = "₹", numeric = true, placeholder = "e.g. 30000")
                        if (parsed != null) {
                            AppCard(padding = 14.dp) {
                                Text("That's about ${money(parsed / 30.0)} a day.", style = MaterialTheme.typography.titleSmall, color = C.ink)
                                Text(
                                    "You can keep fixed bills like rent aside separately once your emails are read.",
                                    style = MaterialTheme.typography.bodySmall, color = C.ink2,
                                )
                            }
                        }
                    }
                    else -> {
                        BadgeIcon(Icons.Outlined.Email)
                        Text("Connect your bank emails", style = MaterialTheme.typography.headlineMedium, color = C.ink)
                        Text("Choose a Gmail label, or import email files to stay offline.", style = MaterialTheme.typography.bodyLarge, color = C.ink2)
                        GmailForm(busy, onConnect, onImport)
                        message?.let { Text(it, color = C.ink2) }

                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when (step) {
                    0 -> PrimaryButton("Get started") { step = 1 }
                    1 -> {
                        PrimaryButton("Continue", enabled = parsed != null) {
                            onSetBudget(parsed!!)
                            step = 2
                        }
                        LinkButton("Not sure? Skip for now", Modifier.fillMaxWidth()) { step = 2 }
                    }
                    else -> {
                        LinkButton("Not now", Modifier.fillMaxWidth(), onClick = onFinish)

                    }
                }
            }
        }
    }
}

@Composable
private fun BadgeIcon(icon: ImageVector) {
    Box(
        Modifier.size(48.dp).clip(MaterialTheme.shapes.large).background(C.accentSoft),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = C.accentText)
    }
}

@Composable
private fun Point(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = C.ink)
        Text(body, style = MaterialTheme.typography.bodySmall, color = C.ink2)
    }
}
