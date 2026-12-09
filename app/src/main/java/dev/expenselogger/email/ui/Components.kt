package dev.expenselogger.email.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.expenselogger.email.core.ledger.Category
import dev.expenselogger.email.core.ledger.CategorySource
import dev.expenselogger.email.core.ledger.Ledger
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.ledger.PaymentSource
import dev.expenselogger.email.ui.money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// =====================================================================================
// Shared building blocks. Visual grammar, so every screen reads at first glance:
//  - Every block has a name (SectionTitle: small uppercase label) and sits in a bordered AppCard.
//  - Indigo = tappable: PrimaryButton (filled), LinkButton (indigo text), the selected option.
//    Secondary actions are filled grey (GhostButton). Grey text is never an action.
//  - Status is a coloured StatusPill (green / amber / red) with words, never colour alone.
//  - Side numbers are labelled StatTiles; rows you can open end in a chevron.
// =====================================================================================

/**
 * Layout tokens: one value per job, used by every screen so nothing shifts between tabs.
 *  - [Gutter]: left/right margin of every screen, sheet and Settings page.
 *  - Corners come from MaterialTheme.shapes: cards large (12dp), buttons medium (10dp).
 */
object Dimens {
    val Gutter = 16.dp
    /** Space between two sections of a screen. */
    val SectionGap = 20.dp
}

/** Masked account / card number, the same everywhere: "··1234". */
fun maskAcct(last4: String) = "··$last4"

/** First letter or digit of a payee, for avatars ("*lity@ptybl" -> "L"); null if there is none. */
fun payeeInitial(p: String?): String? =
    payeeTitle(p).firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString()

/** "SWIGGY LIMITED" -> "Swiggy Limited"; short all-caps brands stay ("PVR"). Null -> "Unknown payee". */
fun payeeTitle(p: String?): String {
    val s = p?.trim().orEmpty()
    if (s.isEmpty()) return "Unknown payee"
    if ('@' in s) return s.lowercase()
    val common = setOf("PAY", "AND", "THE", "FOR", "LTD", "PVT", "BAR")
    return s.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w ->
        if (w.length <= 3 && w.all { it.isUpperCase() || it.isDigit() } && w.uppercase() !in common) w
        else w.lowercase().replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }
}

fun localDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
private val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())

/** "9:41 PM" for today, "Yesterday, 9:41 PM", else "Mon, 7 Dec". */
fun whenLabel(millis: Long, today: LocalDate = LocalDate.now()): String {
    val z = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    return when (z.toLocalDate()) {
        today -> z.format(timeFmt)
        today.minusDays(1) -> "Yesterday, " + z.format(timeFmt)
        else -> z.format(dayFmt)
    }
}


/** The basic container: a surface card with a hairline border. Pass [onClick] only for cards that act as a button. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    val inner: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(padding), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
    val border = BorderStroke(1.dp, C.line)
    if (onClick != null) Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = C.surface, border = border, content = inner)
    else Surface(modifier.fillMaxWidth(), shape = shape, color = C.surface, border = border, content = inner)
}

/**
 * THE section label, on every screen and Settings page: small uppercase letters in grey, with
 * an optional [extra] detail ("LIMIT ₹3,789") and a [trailing] status or action on the right.
 * The row is always 28dp tall: a trailing link or switch keeps its 48dp touch area but
 * overflows the row instead of pushing the layout apart. Adds no padding: the caller spaces sections.
 */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    extra: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp, color = C.ink2, maxLines = 1,
        )
        if (extra != null) {
            Text(
                "  " + extra.uppercase(), style = MaterialTheme.typography.labelSmall, letterSpacing = 0.4.sp, color = C.ink3,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
        } else Spacer(Modifier.weight(1f))
        if (trailing != null) {
            Box(Modifier.wrapContentHeight(unbounded = true), contentAlignment = Alignment.CenterEnd) { trailing() }
        }
    }
}

/** Title at the top of a bottom sheet. */
@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, color = C.ink, modifier = modifier)
}

/** Secondary figure (tabular): totals inside cards and sheets. The screen's main number is [HeroNumber]. */
@Composable
fun Figure(text: String, color: Color = C.ink, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.headlineSmall.merge(Tnum), color = color, modifier = modifier, maxLines = 1)
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, color = C.line)
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = C.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = C.ink2, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(16.dp)); action() }
    }
}

@Composable
fun Dot(color: Color, size: Dp = 6.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

/** Payee tile: a rounded square with the payee's initial, tinted by category (neutral when uncategorised). */
@Composable
fun CategoryTile(categoryId: String?, payee: String?, size: Dp = 36.dp) {
    val tint = if (categoryId == null) C.surface2 else categoryColor(categoryId).copy(alpha = if (LocalDark.current) 0.28f else 0.18f)
    Box(Modifier.size(size).clip(MaterialTheme.shapes.small).background(tint), contentAlignment = Alignment.Center) {
        val initial = payeeInitial(payee)
        if (initial != null) Text(initial, style = MaterialTheme.typography.titleSmall, color = C.ink)
        else Icon(Icons.Outlined.Person, null, Modifier.size(size * 0.5f), tint = C.ink2)
    }
}

/** Status of a pill. ACCENT is for counts of things waiting for you ("3 to review"). */
enum class Tone { GOOD, WARNING, CRITICAL, NEUTRAL, ACCENT }

fun StatusLevel.tone() = when (this) {
    StatusLevel.GOOD -> Tone.GOOD
    StatusLevel.WARNING -> Tone.WARNING
    StatusLevel.CRITICAL -> Tone.CRITICAL
}

/**
 * Small status label: tinted fill, thin border in the same hue, optional dot, and words, so
 * the state reads by colour at a glance and by text up close. Information, never a button.
 */
@Composable
fun StatusPill(text: String, tone: Tone, modifier: Modifier = Modifier, dot: Boolean = true) {
    val (ink, fill, mark) = when (tone) {
        Tone.GOOD -> Triple(C.goodText, C.goodSoft, C.good)
        Tone.WARNING -> Triple(C.warningText, C.warningSoft, C.warning)
        Tone.CRITICAL -> Triple(C.criticalText, C.criticalSoft, C.critical)
        Tone.NEUTRAL -> Triple(C.ink2, C.surface2, C.ink3)
        Tone.ACCENT -> Triple(C.accentText, C.accentSoft, C.accent)
    }
    val shape = MaterialTheme.shapes.extraSmall
    Row(
        modifier.clip(shape).background(fill).border(1.dp, mark.copy(alpha = 0.35f), shape).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) { Dot(mark, 6.dp); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1)
    }
}

/** One labelled number in a [StatTiles] row. */
data class Stat(val value: String, val label: String, val color: Color? = null, val onClick: (() -> Unit)? = null)

/** A row of labelled numbers ("₹3,833 / TOMORROW"), split by thin dividers. */
@Composable
fun StatTiles(stats: List<Stat>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Hairline()
        Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            stats.forEachIndexed { i, s ->
                if (i > 0) Box(Modifier.width(1.dp).height(36.dp).background(C.line))
                Column(
                    Modifier.weight(1f)
                        .then(if (s.onClick != null) Modifier.clickable(onClick = s.onClick) else Modifier)
                        .padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Shrink to fit instead of cutting digits off (narrow phones, large font settings).
                    val valueStyle = (if (stats.size > 3) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium).merge(Tnum)
                    BasicText(
                        s.value, style = valueStyle.copy(color = s.color ?: C.ink), maxLines = 1, softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = valueStyle.fontSize, stepSize = 0.5.sp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (s.onClick != null) "${s.label} ›" else s.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = C.ink3,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** One payment: payee tile, payee / category · time, amount right-aligned; Uncategorised, Refund and Regret as pills. */
@Composable
fun PaymentRow(payment: Payment, categories: List<Category>, onClick: () -> Unit, today: LocalDate = LocalDate.now()) {
    val cat = categories.firstOrNull { it.id == payment.categoryId }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryTile(if (payment.isRefund) null else payment.categoryId, payment.payee)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(payeeTitle(payment.payee), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (payment.isBill && !payment.isRefund) { StatusPill("Bill", Tone.NEUTRAL, dot = false); Spacer(Modifier.width(6.dp)) }
                when {
                    payment.isRefund -> {}
                    cat == null -> { StatusPill("No category", Tone.WARNING, dot = false); Spacer(Modifier.width(6.dp)) }
                    else -> { Dot(categoryColor(cat.id), 7.dp); Spacer(Modifier.width(5.dp)) }
                }
                val meta = listOfNotNull(
                    cat?.name?.takeIf { !payment.isRefund },
                    whenLabel(payment.timeMillis, today),
                    "cash".takeIf { payment.source == PaymentSource.CASH },
                    "UPI alert".takeIf { payment.source == PaymentSource.NOTIFICATION },
                ).joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                if (payment.isRefund) "+" + money(-payment.amount) else money(payment.amount),
                style = MaterialTheme.typography.bodyLarge.merge(Tnum), fontWeight = FontWeight.SemiBold,
                color = if (payment.isRefund) C.goodText else C.ink,
            )
            when {
                payment.isRefund -> StatusPill("Refund", Tone.GOOD, dot = false)
                payment.worth == false -> StatusPill("Regret", Tone.CRITICAL, dot = false)
            }
        }
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = C.ink3)
    }
}

/** Category chips (wrap). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryGrid(categories: List<Category>, selectedId: String?, onPick: (Category) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        categories.filterNot { it.hidden }.forEach { c -> Chip(c.name, c.id == selectedId, dot = categoryColor(c.id)) { onPick(c) } }
    }
}

/** Filter chip; [dot] shows a category colour, the selected chip is indigo with a check. */
@Composable
fun Chip(label: String, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = when {
            selected -> ({ Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) })
            dot != null -> ({ Dot(dot, 8.dp) })
            else -> null
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = C.accentSoft, selectedLabelColor = C.ink, selectedLeadingIconColor = C.accentText,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, borderColor = C.line, selectedBorderColor = C.accent,
        ),
    )
}

/**
 * The one verdict on a payment: Regret, on or off. Off is a grey button; on is red with a
 * cross. Turning it off records "no regret", so the payment isn't asked about again.
 */
@Composable
fun RegretToggle(regret: Boolean, onChange: (Boolean) -> Unit) {
    Button(
        onClick = { onChange(!regret) },
        shape = MaterialTheme.shapes.medium,
        contentPadding = btnPadding(BtnSize.SMALL, icon = true),
        modifier = Modifier.heightIn(min = BtnSize.SMALL.height),
        border = BorderStroke(1.dp, if (regret) C.critical.copy(alpha = 0.5f) else C.line),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (regret) C.criticalSoft else C.surface2,
            contentColor = if (regret) C.criticalText else C.ink,
        ),
    ) {
        BtnContent(if (regret) "Regretted" else "Mark as regret", if (regret) Icons.Filled.Close else Icons.Outlined.ThumbDown, BtnSize.SMALL)
    }
}

/** One option of a [ConnectedChoice]. */
data class Choice<T>(val value: T, val label: String)

/**
 * Single choice as a segmented control: a bordered track, the chosen segment filled indigo.
 * [height] is the visible height (32dp for a compact switch in a section label); the touch
 * target stays at least 48dp.
 */
@Composable
fun <T> ConnectedChoice(
    options: List<Choice<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
) {
    val outer = MaterialTheme.shapes.medium
    Row(
        modifier.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.fillMaxWidth().height(height).clip(outer).background(C.surface).border(1.dp, C.line, outer).padding(3.dp),
        ) {
            options.forEach { o ->
                val checked = o.value == selected
                Box(
                    Modifier.weight(1f).height(height - 6.dp).clip(MaterialTheme.shapes.small)
                        .background(if (checked) C.accent else Color.Transparent)
                        .selectable(selected = checked, role = Role.RadioButton) { onSelect(o.value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        o.label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (checked) C.onAccent else C.ink2,
                    )
                }
            }
        }
    }
}

/**
 * Button sizes. Every button in the app uses one of these, so height, label and icon always match:
 *  - MEDIUM (52dp): the main actions of a screen (dock, answers, Save, sheet actions).
 *  - SMALL (40dp, 48dp touch target): inline actions inside rows, cards and banners.
 */
enum class BtnSize(val height: Dp) { SMALL(40.dp), MEDIUM(52.dp) }

fun btnPadding(size: BtnSize, icon: Boolean) = when (size) {
    BtnSize.SMALL -> PaddingValues(start = if (icon) 12.dp else 16.dp, end = 16.dp)
    BtnSize.MEDIUM -> PaddingValues(start = if (icon) 18.dp else 24.dp, end = 24.dp)
}

/** Icon + label sized for [size]. Shared by every button. */
@Composable
fun RowScope.BtnContent(text: String, icon: ImageVector?, size: BtnSize, trailingIcon: ImageVector? = null) {
    val iconSize = if (size == BtnSize.MEDIUM) 20.dp else 18.dp
    if (icon != null) {
        Icon(icon, null, Modifier.size(iconSize))
        Spacer(Modifier.width(8.dp))
    }
    Text(
        text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = if (size == BtnSize.MEDIUM) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
    )
    if (trailingIcon != null) {
        Spacer(Modifier.width(8.dp))
        Icon(trailingIcon, null, Modifier.size(iconSize))
    }
}

/** Main action: indigo filled button (full width by default). */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    size: BtnSize = BtnSize.MEDIUM,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick, shape = MaterialTheme.shapes.medium, enabled = enabled,
        contentPadding = btnPadding(size, icon != null),
        colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.onAccent),
        modifier = modifier.fillMaxWidth().heightIn(min = size.height),
    ) { BtnContent(text, icon, size) }
}

/** Secondary action: grey filled button with a hairline border (a solid shape, so it reads as a button). */
@Composable
fun GhostButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    size: BtnSize = BtnSize.MEDIUM,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick, shape = MaterialTheme.shapes.medium, enabled = enabled,
        contentPadding = btnPadding(size, icon != null),
        border = BorderStroke(1.dp, C.line),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (destructive) C.criticalSoft else C.surface2,
            contentColor = if (destructive) C.criticalText else C.ink,
        ),
        modifier = modifier.heightIn(min = size.height),
    ) { BtnContent(text, icon, size) }
}

/** Low-emphasis action: indigo text (+ optional icons). Never grey: grey text is not tappable. */
@Composable
fun LinkButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    color: Color = C.accentText,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick, shape = MaterialTheme.shapes.medium, modifier = modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = color),
    ) { BtnContent(text, icon, BtnSize.SMALL, trailingIcon) }
}

/**
 * Progress bar. [fraction] fills in [color]; [tick] (0..1) marks a reference such as
 * "where even spending would be today".
 */
@Composable
fun ThinProgress(fraction: Float, color: Color, modifier: Modifier = Modifier, tick: Float? = null, height: Dp = 6.dp) {
    val track = C.surface2
    val ink = C.ink
    val bg = C.surface
    Canvas(modifier.fillMaxWidth().height(height + 8.dp)) {
        val h = height.toPx()
        val top = (size.height - h) / 2
        val r = CornerRadius(h / 2)
        drawRoundRect(track, Offset(0f, top), Size(size.width, h), r)
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, Offset(0f, top), Size(maxOf(w, h), h), r)
        tick?.let {
            val x = size.width * it.coerceIn(0f, 1f)
            drawRect(bg, Offset(x - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height))
            drawRect(ink, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        }
    }
}

/** Budget meter as [count] blocks: how much of a limit is used up, readable at a glance. */
@Composable
fun SegmentedMeter(fraction: Float, color: Color, modifier: Modifier = Modifier, count: Int = 20) {
    val track = C.surface2
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val gap = 3.dp.toPx()
        val w = (size.width - gap * (count - 1)) / count
        val filled = (fraction.coerceIn(0f, 1f) * count).let { if (it > 0f && it < 1f) 1 else kotlin.math.round(it).toInt() }
        repeat(count) { i ->
            drawRoundRect(if (i < filled) color else track, Offset(i * (w + gap), 0f), Size(w, size.height), CornerRadius(2.dp.toPx()))
        }
    }
}

/**
 * Bottom sheet to edit one payment: regret, category (with "remember for this payee"),
 * note, and delete for cash entries.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentSheet(
    payment: Payment,
    categories: List<Category>,
    onDismiss: () -> Unit,
    onCategorize: (categoryId: String?, rememberPayee: Boolean) -> Unit,
    onWorth: (Boolean?) -> Unit,
    onNote: (String?) -> Unit,
    onDeleteCash: () -> Unit,
    /** The email this payment came from, shown on request. */
    message: OriginalEmail? = null,
    /** Opens "Why isn't this spending?"; null hides the action (cash, refunds). */
    onNotSpending: (() -> Unit)? = null,
    /** Turns "Monthly bill" on or off for this payee; null hides the row. */
    onMonthlyBill: ((Boolean) -> Unit)? = null,
    /** Saved rule category id for this payee, if "Use for all <payee> payments" is active. */
    payeeRuleCategoryId: String? = null,
    /** Turns "Use for all <payee> payments" on or off once a category is selected. */
    onRememberPayee: ((Boolean) -> Unit)? = null,
    /** One-time inline tip for first-time visitors. */
    showTip: Boolean = false,
    onDismissTip: () -> Unit = {},
    onNamePayment: ((String) -> Unit)? = null,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showMessage by remember { mutableStateOf(false) }
    val payeeKey = Ledger.payeeKey(payment.payee)
    val hasPayeeRule = payment.categoryId != null && payeeRuleCategoryId == payment.categoryId
    var rememberForNew by remember(payment.id) {
        mutableStateOf(if (payment.categoryId != null) hasPayeeRule else payeeKey != null)
    }
    val rememberPayee = if (payment.categoryId != null) hasPayeeRule else rememberForNew
    var editingNote by remember { mutableStateOf(false) }
    var naming by remember(payment.id) { mutableStateOf(false) }
    var name by remember(payment.id) { mutableStateOf("") }
    if (editingNote) NoteDialog(payment.note.orEmpty(), onDismiss = { editingNote = false }) { onNote(it.trim().ifEmpty { null }); editingNote = false }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
    ) {
        // Scrolls on small screens. No text field here: see NoteDialog.
        Column(
            Modifier.verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.Gutter).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (payment.isRefund) "+" + money(-payment.amount) else money(payment.amount),
                    style = MaterialTheme.typography.headlineLarge.merge(Tnum), color = C.ink,
                )
                Text("${payeeTitle(payment.payee)} · ${whenLabel(payment.timeMillis)}", style = MaterialTheme.typography.bodyMedium, color = C.ink2)
            }
            if (onMonthlyBill != null && !payment.isRefund) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Monthly bill", style = MaterialTheme.typography.bodyMedium, color = C.ink)
                        Text(
                            if (payeeKey == null) "Monthly bills are grouped by payee. This payment has no payee name."
                            else "Kept aside from your budget each month; doesn't count against your daily limit",
                            style = MaterialTheme.typography.bodySmall, color = C.ink3,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = payment.isBill, onCheckedChange = onMonthlyBill,
                        enabled = payeeKey != null,
                        modifier = Modifier.semantics { contentDescription = "Monthly bill" },
                    )
                }
                if (payeeKey == null && onNamePayment != null) LinkButton("Name this payment") { naming = true }
            }
            if (showTip) {
                InlineTip(
                    Tip(
                        id = TipId.PAYMENT_SHEET,
                        title = "Fix or organise this payment",
                        body = "Pick a category, turn on Monthly bill for rent or EMIs, or tap Not a spend? at the bottom if this isn't real spending.",
                    ),
                    onDismiss = onDismissTip,
                )
            }
            if (!payment.isRefund) {
                RegretToggle(payment.worth == false) { regret -> onWorth(if (regret) false else true) }
            }
            Label("Category")
            CategoryGrid(categories, payment.categoryId) { c -> onCategorize(if (c.id == payment.categoryId) null else c.id, rememberPayee) }
            if (payment.payee != null && payment.categorySource == CategorySource.PAYEE_RULE) {
                Text("Set automatically from ${payeeTitle(payment.payee)}", style = MaterialTheme.typography.bodySmall, color = C.ink3)
            }
            if (payeeKey != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Use for all ${payeeTitle(payment.payee)} payments", style = MaterialTheme.typography.bodyMedium, color = C.ink, modifier = Modifier.weight(1f))
                    Switch(
                        checked = rememberPayee,
                        onCheckedChange = { on ->
                            rememberForNew = on
                            if (payment.categoryId != null) onRememberPayee?.invoke(on)
                        },
                    )
                }
            }
            // The note opens its own small dialog, so the keyboard never squeezes this sheet.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium)
                    .border(1.dp, C.line, MaterialTheme.shapes.medium).clickable { editingNote = true }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    payment.note?.takeIf { it.isNotBlank() } ?: "Add a note",
                    style = MaterialTheme.typography.bodyMedium, color = if (payment.note.isNullOrBlank()) C.ink3 else C.ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Text("Edit", style = MaterialTheme.typography.labelLarge, color = C.accentText)
            }
            if (message != null) {
                LinkButton(if (message.notification) { if (showMessage) "Hide the alert" else "Show the alert" }
                    else { if (showMessage) "Hide the email" else "Show the email" }, icon = Icons.AutoMirrored.Outlined.Message) { showMessage = !showMessage }
                if (showMessage) MessagePreview(message, maxLines = Int.MAX_VALUE)
            }
            // Thumb zone: the "this is wrong" actions sit last.
            if (onNotSpending != null) {
                GhostButton("Not a spend?", Modifier.fillMaxWidth(), icon = Icons.Outlined.Block, onClick = onNotSpending)
            }
            if (payment.source == PaymentSource.CASH) {
                LinkButton("Delete cash entry", icon = Icons.Outlined.Delete, color = C.criticalText) { onDeleteCash(); onDismiss() }
            }
        }
    }
    if (naming) AlertDialog(onDismissRequest = { naming = false }, title = { Text("Name this payment") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it.take(100) }, label = { Text("Payee or bill name") }, singleLine = true)
            Text("Use the same name for future unnamed payments to count them as this bill.")
        } },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
            onNamePayment?.invoke(name.trim()); naming = false
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } })
}

/** The big number. Shrinks to fit the width (narrow screens, large font settings) instead of wrapping. */
@Composable
fun HeroNumber(text: String, color: Color, modifier: Modifier = Modifier, maxSize: TextUnit = 56.sp, minSize: TextUnit = 28.sp) {
    val base = MaterialTheme.typography.displayLarge.merge(Tnum)
    BasicText(
        text,
        modifier = modifier,
        style = base.copy(color = color, fontSize = maxSize, lineHeight = maxSize * 1.08f, letterSpacing = (-0.03).em),
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = minSize, maxFontSize = maxSize, stepSize = 2.sp),
    )
}


@Composable
fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = C.ink2)
}

@Composable
fun KeyValue(label: String, value: String, valueColor: Color = C.ink) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = C.ink2, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(Tnum), fontWeight = FontWeight.Medium, color = valueColor)
    }
}

enum class StatusLevel { GOOD, WARNING, CRITICAL }

/** Inline status line: a coloured dot plus a text label in ink. */
@Composable
fun StatusMark(level: StatusLevel, label: String, modifier: Modifier = Modifier, strong: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Dot(statusColor(level), 7.dp)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (strong) FontWeight.Medium else null, color = C.ink)
    }
}

/** One-field dialog for a payment note. Dialogs move up with the keyboard on their own, smoothly. */
@Composable
fun NoteDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Note") },
        text = {
            OutlinedTextField(
                text, { text = it }, singleLine = true, placeholder = { Text("e.g. Uber bike to office") },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(text) }),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** Soft fill for a status (callouts). */
@Composable
fun statusSoft(level: StatusLevel): Color = when (level) {
    StatusLevel.GOOD -> C.goodSoft
    StatusLevel.WARNING -> C.warningSoft
    StatusLevel.CRITICAL -> C.criticalSoft
}

@Composable
fun statusColor(level: StatusLevel): Color = when (level) {
    StatusLevel.GOOD -> C.good
    StatusLevel.WARNING -> C.warning
    StatusLevel.CRITICAL -> C.critical
}
