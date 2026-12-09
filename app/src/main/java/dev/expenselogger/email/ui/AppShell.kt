package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.expenselogger.email.ui.more.MorePage
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

/**
 * Destinations. Notifications deep-link with Intent extra [EXTRA_OPEN] = enum name, so the
 * names are stable. TODAY, INSIGHTS ("Month") and MORE ("Settings") are bottom-bar tabs;
 * REVIEW is a full-screen flow that returns to Today.
 */
enum class Tab(val label: String) {
    TODAY("Today"),
    REVIEW("Review"),
    INSIGHTS("Month"),
    MORE("More"),
}

const val EXTRA_OPEN = "open_tab"

/** Content never gets wider than this: long lines and far-apart numbers are hard to read. */
val MAX_CONTENT_WIDTH = 600.dp

/** System actions the screens can trigger (permission prompts, settings pages). */
data class PermissionActions(
    val connectEmail: () -> Unit,
    val importEmail: () -> Unit,
    /** POST_NOTIFICATIONS (post-sync spending nudge). */
    val requestNudgePermissions: () -> Unit,
    /** POST_NOTIFICATIONS only (reminders). */
    val requestPostNotifications: () -> Unit,
    val openListenerSettings: () -> Unit = {},
)

/**
 * Ergonomics: read at the top, act at the bottom. Navigation and actions sit in the thumb
 * zone; Today and Month are also one swipe apart.
 */
@Composable
fun AppShell(s: UiState, vm: EmailViewModel, tab: Tab, onTab: (Tab) -> Unit, perms: PermissionActions) {
    if (!s.onboarded) {
        OnboardingScreen(
            onSetBudget = { amount -> vm.setBudget(s.budget.copy(monthlyBudget = amount)) },
            onConnectEmail = perms.connectEmail,
            onImport = perms.importEmail,
            onConnect = vm::connect,
            busy = s.syncing,
            message = s.message,
            onFinish = vm::completeOnboarding,
        )
        return
    }
    val pager = rememberPagerState(initialPage = if (tab == Tab.INSIGHTS) 1 else 0) { 2 }
    val currentTab by rememberUpdatedState(tab)
    val setTab by rememberUpdatedState(onTab)
    // Bottom bar -> pager.
    LaunchedEffect(tab) {
        val page = when (tab) { Tab.TODAY -> 0; Tab.INSIGHTS -> 1; else -> null }
        if (page != null && pager.currentPage != page) pager.animateScrollToPage(page)
    }
    // Swipe -> selected tab.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { p ->
            val t = if (p == 0) Tab.TODAY else Tab.INSIGHTS
            if ((currentTab == Tab.TODAY || currentTab == Tab.INSIGHTS) && t != currentTab) setTab(t)
        }
    }

    // Settings page to open when the Settings tab is entered (Budget when the Today hero is tapped).
    var moreStart by remember { mutableStateOf(MorePage.HOME) }
    val goTab: (Tab) -> Unit = { t -> if (t == Tab.MORE) moreStart = MorePage.HOME; onTab(t) }
    val editBudget = { moreStart = MorePage.BUDGET; onTab(Tab.MORE) }
    val openBills = { moreStart = MorePage.BILLS; onTab(Tab.MORE) }

    val slide = sharedAxisX()
    val fade = fadeThrough()
    // Review is a step deeper than the tabs: it slides in from the right and back out.
    AnimatedContent(
        targetState = tab == Tab.REVIEW,
        transitionSpec = { slide(targetState) },
        modifier = Modifier.fillMaxSize().background(C.background),
        label = "review",
    ) { inReview ->
      Box(Modifier.fillMaxSize().background(C.background)) {
        if (inReview) {
            BackHandler { onTab(Tab.TODAY) }
            Box(Modifier.align(Alignment.TopCenter).widthIn(max = MAX_CONTENT_WIDTH).statusBarsPadding().navigationBarsPadding()) {
                ReviewScreen(s, vm, PaddingValues(0.dp), onTab)
                // Under the header, so it never covers the Regret / No regret buttons.
                UndoBar(s.undoLabel, vm::undoLast, vm::dismissUndo, Modifier.align(Alignment.TopCenter).padding(top = 56.dp))
            }
        } else {
            // Phones use the full width; tablets, foldables and landscape get a readable centred column.
            Column(Modifier.align(Alignment.TopCenter).widthIn(max = MAX_CONTENT_WIDTH).fillMaxSize().statusBarsPadding()) {
                Box(Modifier.weight(1f)) {
                    // Settings vs Today/Month: a quick fade-through (Today <-> Month keeps its swipe).
                    AnimatedContent(
                        targetState = tab == Tab.MORE,
                        transitionSpec = { fade },
                        modifier = Modifier.fillMaxSize(),
                        label = "tabs",
                    ) { inSettings ->
                        if (inSettings) {
                            BackHandler { onTab(Tab.TODAY) }
                            MoreScreen(s, vm, PaddingValues(0.dp), perms, onClose = { onTab(Tab.TODAY) }, initialPage = moreStart)
                        } else {
                            if (tab == Tab.INSIGHTS) BackHandler { onTab(Tab.TODAY) }
                            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                                if (page == 0) TodayScreen(s, vm, PaddingValues(0.dp), goTab, perms.copy(connectEmail = { moreStart = MorePage.EMAIL; onTab(Tab.MORE) }), onEditBudget = editBudget, onOpenBills = openBills)
                                else MonthScreen(s, vm, PaddingValues(0.dp), onTab, onEditBudget = editBudget, onOpenBills = openBills)
                            }
                        }
                    }
                    UndoBar(s.undoLabel, vm::undoLast, vm::dismissUndo, Modifier.align(Alignment.BottomCenter))
                }
                BottomBar(tab, goTab)
            }
        }
      }
    }
}

/**
 * Today · Month · Settings, in the thumb zone: a surface bar with a hairline on top; the
 * active tab is ink with a filled icon and an indigo line above it, the others grey.
 */
@Composable
fun BottomBar(tab: Tab, onTab: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(C.surface)) {
        Hairline()
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp)) {
            listOf(Tab.TODAY, Tab.INSIGHTS, Tab.MORE).forEach { t ->
                val selected = t == tab
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .selectable(selected = selected, role = Role.Tab) { onTab(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Box(Modifier.align(Alignment.TopCenter).width(28.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(C.accent))
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            when (t) {
                                Tab.TODAY -> if (selected) Icons.Filled.Today else Icons.Outlined.Today
                                Tab.INSIGHTS -> if (selected) Icons.Filled.BarChart else Icons.Outlined.BarChart
                                else -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
                            },
                            contentDescription = null,
                            tint = if (selected) C.ink else C.ink3,
                        )
                        Text(
                            t.label, style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) C.ink else C.ink3,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Top of Today, Month and Settings: "■ Expenses / Today" says where you are, [status] (a
 * StatusPill) says how you're doing. Hairline below, like every block.
 */
@Composable
fun ScreenHeader(screen: String, status: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = Dimens.Gutter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(C.accent))
            Spacer(Modifier.width(8.dp))
            Text("Expenses", style = MaterialTheme.typography.titleSmall, color = C.ink)
            Text("  /  ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Normal, color = C.ink3)
            Text(screen, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, color = C.ink2, modifier = Modifier.weight(1f))
            status?.invoke()
        }
        Hairline()
    }
}

/** Header for Settings pages: back arrow + title (+ trailing actions); without [onBack] it is the [ScreenHeader]. */
@Composable
fun PageHeader(title: String, onBack: (() -> Unit)?, trailing: @Composable () -> Unit = {}) {
    if (onBack == null) { ScreenHeader(title) { trailing() }; return }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = C.ink) }
            Text(title, style = MaterialTheme.typography.titleMedium, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            trailing()
        }
        Hairline()
    }
}
