package dev.expenselogger.email.ui.more

import dev.expenselogger.email.ui.statusColor
import dev.expenselogger.email.ui.GhostButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.ui.AppCard
import dev.expenselogger.email.ui.BtnContent
import dev.expenselogger.email.ui.BtnSize
import dev.expenselogger.email.ui.btnPadding
import dev.expenselogger.email.ui.C
import dev.expenselogger.email.ui.Choice
import dev.expenselogger.email.ui.ConnectedChoice
import dev.expenselogger.email.ui.Dimens
import dev.expenselogger.email.ui.Hairline
import dev.expenselogger.email.ui.PrimaryButton
import dev.expenselogger.email.ui.SectionTitle
import dev.expenselogger.email.ui.PageHeader
import dev.expenselogger.email.ui.StatusLevel
import dev.expenselogger.email.ui.StatusMark
import dev.expenselogger.email.ui.Tnum
import dev.expenselogger.email.ui.statusSoft

// =====================================================================================
// Settings building blocks: grouped bordered cards of rows, leading
// icons on top-level rows, chevrons on navigation rows, switches / checkboxes for
// choices, real buttons for every action. Group headers use SectionTitle.
// =====================================================================================

/** List padding: the caller's insets plus 16dp gutters. */
@Composable
fun pagePadding(pad: PaddingValues, bottom: Dp = 32.dp): PaddingValues {
    val dir = LocalLayoutDirection.current
    return PaddingValues(
        start = pad.calculateStartPadding(dir) + Dimens.Gutter,
        end = pad.calculateEndPadding(dir) + Dimens.Gutter,
        top = pad.calculateTopPadding() + 16.dp,
        bottom = pad.calculateBottomPadding() + bottom,
    )
}

/**
 * A full page: fixed [PageHeader] (back + title), then a scrolling list with an optional
 * one-line [intro] and the [content].
 */
@Composable
fun SettingsPage(
    title: String,
    pad: PaddingValues,
    onBack: (() -> Unit)?,
    intro: String? = null,
    trailing: @Composable () -> Unit = {},
    bottomPadding: Dp = 32.dp,
    bottomBar: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(C.background)) {
        PageHeader(title, onBack, trailing)
        val listPad = pagePadding(pad, if (bottomBar != null) 16.dp else bottomPadding)
        val listPadding = if (bottomBar != null) PaddingValues(
            start = listPad.calculateStartPadding(LocalLayoutDirection.current), end = listPad.calculateEndPadding(LocalLayoutDirection.current),
            top = listPad.calculateTopPadding(), bottom = 16.dp,
        ) else listPad
        LazyColumn(
            if (bottomBar != null) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxSize().imePadding(),
            contentPadding = listPadding,
        ) {
            if (intro != null) item {
                Text(
                    intro, style = MaterialTheme.typography.bodyMedium, color = C.ink2,
                    modifier = Modifier.padding(start = TextInset, end = TextInset, top = 4.dp, bottom = 12.dp),
                )
            }
            content()
        }
        if (bottomBar != null) {
            Box(
                Modifier.fillMaxWidth().imePadding().padding(
                    start = pad.calculateStartPadding(LocalLayoutDirection.current) + Dimens.Gutter,
                    end = pad.calculateEndPadding(LocalLayoutDirection.current) + Dimens.Gutter,
                    top = 8.dp, bottom = pad.calculateBottomPadding() + 8.dp,
                ),
            ) { bottomBar() }
        }
    }
}

/** Text inside a card starts at gutter + 16dp card padding; intro, group labels and hints line up with it. */
private val TextInset = 16.dp

/**
 * The one save pattern: a full-width Save button pinned at the bottom of the page (see
 * [SettingsPage] `bottomBar`). Enabled only with unsaved changes; reads "Saved" when none.
 */
@Composable
fun SaveBar(changed: Boolean, enabled: Boolean = true, label: String = "Save", onSave: () -> Unit) {
    PrimaryButton(
        if (changed) label else "Saved", Modifier.fillMaxWidth(), enabled = changed && enabled, icon = Icons.Filled.Check, onClick = onSave,
    )
}

/** Navigation chevron (mirrors in right-to-left layouts). */
@Composable
fun Chevron() {
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = C.ink2)
}

/** Group header: the shared [SectionTitle] (small uppercase label). */
@Composable
fun GroupLabel(text: String) {
    SectionTitle(text, Modifier.padding(start = TextInset, top = 24.dp, bottom = 8.dp))
}

/** A rounded card of rows: no inner padding, rows bring their own, dividers between. */
@Composable
fun RowsCard(content: @Composable ColumnScope.() -> Unit) {
    AppCard(padding = 0.dp) { Column(content = content) }
}

@Composable
fun RowDivider() = Hairline(Modifier.padding(horizontal = 16.dp))


/**
 * List row (about 64dp with two lines; Settings home still fits without scrolling): leading,
 * headline (bodyLarge), optional supporting text (bodyMedium, ink2), trailing. A [ListItem] look-alike.
 */
@Composable
fun RowItem(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leadingContent != null) {
            CompositionLocalProvider(LocalContentColor provides C.ink2) { leadingContent() }
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            ProvideTextStyle(MaterialTheme.typography.bodyLarge) { headlineContent() }
            if (supportingContent != null) {
                CompositionLocalProvider(LocalContentColor provides C.ink2) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) { supportingContent() }
                }
            }
        }
        if (trailingContent != null) {
            Spacer(Modifier.width(12.dp))
            CompositionLocalProvider(LocalContentColor provides C.ink2) { trailingContent() }
        }
    }
}

/**
 * Navigation row (a [RowItem]): optional leading [icon], title, summary or a [status] mark,
 * chevron. The whole row is the touch target.
 */
@Composable
fun SettingsRow(
    title: String,
    value: String?,
    onClick: (() -> Unit)?,
    status: Pair<StatusLevel, String>? = null,
    dimmed: Boolean = false,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    RowItem(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        leadingContent = icon?.let { { Icon(it, null) } },
        headlineContent = {
            Text(title, color = if (dimmed) C.ink2 else C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = when {
            status != null -> ({ StatusMark(status.first, status.second) })
            value != null -> ({ Text(value, style = MaterialTheme.typography.bodyMedium.merge(Tnum), maxLines = 2, overflow = TextOverflow.Ellipsis) })
            else -> null
        },
        trailingContent = trailing ?: if (onClick != null) ({ Chevron() }) else null,
    )
}

/** Title (+ optional one-line body) and a switch. The whole row toggles. */
@Composable
fun SwitchRow(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, icon: ImageVector? = null) {
    RowItem(
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        leadingContent = icon?.let { { Icon(it, null) } },
        headlineContent = { Text(title, color = C.ink) },
        supportingContent = body?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/** Row with a checkbox on the left; the whole row toggles. */
@Composable
fun CheckRow(title: String, body: String?, checked: Boolean, onToggle: () -> Unit) {
    RowItem(
        modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() }),
        leadingContent = { Checkbox(checked = checked, onCheckedChange = null) },
        headlineContent = { Text(title, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = body?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
    )
}

/** Needs-attention banner: tonal container, status icon, text and a real button. */
@Composable
fun Callout(
    title: String,
    body: String?,
    level: StatusLevel = StatusLevel.WARNING,
    action: String? = null,
    onAction: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val icon = when (level) {
        StatusLevel.GOOD -> Icons.Outlined.CheckCircle
        StatusLevel.WARNING -> Icons.Outlined.WarningAmber
        StatusLevel.CRITICAL -> Icons.Outlined.ErrorOutline
    }
    val tint = when (level) {
        StatusLevel.GOOD -> C.goodText
        StatusLevel.WARNING -> C.warningText
        StatusLevel.CRITICAL -> C.criticalText
    }
    val shape = MaterialTheme.shapes.large
    Surface(modifier.fillMaxWidth(), shape = shape, color = statusSoft(level), contentColor = C.ink, border = BorderStroke(1.dp, statusColor(level).copy(alpha = 0.35f))) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, null, Modifier.padding(top = 2.dp), tint = tint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium)
                if (action != null) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                        AccentButton(action, onAction)
                    }
                }
            }
        }
    }
}

/** Compact indigo button for the one main inline action. */
@Composable
fun AccentButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Button(
        onClick = onClick, shape = MaterialTheme.shapes.medium, contentPadding = btnPadding(BtnSize.SMALL, icon != null),
        colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.onAccent),
        modifier = modifier.heightIn(min = BtnSize.SMALL.height),
    ) { BtnContent(text, icon, BtnSize.SMALL) }
}

/** Compact grey button for inline secondary actions; [destructive] makes it red. */
@Composable
fun TonalAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    GhostButton(text, modifier, icon = icon, size = BtnSize.SMALL, enabled = enabled, destructive = destructive, onClick = onClick)
}

/** One line of help under a card (not interactive). */
@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = C.ink2, modifier = modifier.padding(start = TextInset, end = TextInset, top = 8.dp))
}

/**
 * M3 outlined text field with a floating label and optional supporting text.
 * [numeric] filters to digits and '.', [prefix] shows e.g. "₹".
 */
@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    hint: String? = null,
    placeholder: String? = null,
    prefix: String? = null,
    numeric: Boolean = false,
    isError: Boolean = false,
    singleLine: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(if (numeric) v.filter { it.isDigit() || it == '.' } else v) },
        label = { Text(label) },
        prefix = prefix?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = hint?.let { { Text(it) } },
        isError = isError,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        textStyle = MaterialTheme.typography.bodyLarge.merge(Tnum),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Single choice: a segmented control. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    ConnectedChoice(options.map { (v, l) -> Choice(v, l) }, selected, onSelect)
}

/** 1 -> "1st", 22 -> "22nd". */
fun ordinal(n: Int): String {
    val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
    return "$n$suffix"
}

/** Minutes after midnight -> "9:00 PM". */
fun clock(minutes: Int): String =
    java.time.LocalTime.of((minutes / 60) % 24, minutes % 60)
        .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.getDefault()))
