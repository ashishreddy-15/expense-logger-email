package dev.expenselogger.email.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import dev.expenselogger.email.ui.more.*

@Composable
fun MoreScreen(s: UiState, vm: EmailViewModel, pad: PaddingValues, perms: PermissionActions,
    onClose: () -> Unit = {}, initialPage: MorePage = MorePage.HOME) {
    var page by rememberSaveable(initialPage) { mutableStateOf(initialPage) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val back = { if (initialPage != MorePage.HOME) onClose() else page = MorePage.HOME }
    BackHandler(page != MorePage.HOME, back)
    when (page) {
        MorePage.HOME -> MoreHome(s, pad, { page = it })
        MorePage.BUDGET -> BudgetPage(s.budget, pad, back, { vm.setBudget(it); back() }, billsSetAside = s.report?.billsSetAside ?: 0.0, onOpenBills = { page = MorePage.BILLS }, suggestedCount = s.suggestions.size)
        MorePage.BILLS -> BillsPage(s, pad, back, vm::setBillExpected, vm::removeBill, vm::acceptSuggestion, vm::dismissSuggestion)
        MorePage.ACCOUNTS -> AccountsPage(s, vm, pad, back, {})
        MorePage.NOT_COUNTED -> NotCountedPage(s, vm, pad, back, { page = MorePage.EMAIL_LOG })
        MorePage.CATEGORIES -> CategoriesPage(s.categories, pad, back) { editing = it?.id; page = MorePage.CATEGORY_EDIT }
        MorePage.CATEGORY_EDIT -> CategoryEditPage(s.categories.firstOrNull { it.id == editing }, pad, { page = MorePage.CATEGORIES }, { vm.upsertCategory(it); page = MorePage.CATEGORIES })
        MorePage.EMAIL -> EmailAccountsPage(s, pad, back, vm::connect, perms.importEmail, vm::sync, vm::disconnect, vm::setDays, { vm.setSchedule(hours = it) }, { vm.setSchedule(wifi = it) })
        MorePage.SENDERS -> BankSendersPage(s, pad, back, vm::discover, vm::toggleDomain, vm::setUpi)
        MorePage.EMAIL_LOG -> EmailLogPage(s, pad, back)
        MorePage.NOTIFICATIONS -> NotificationsPage(s, pad, back, vm::setReminders, vm::setNudges, vm::setMissedSaving, perms.requestPostNotifications)
        MorePage.ADVANCED -> AdvancedPage(s, pad, back, vm::setNotificationFallback, perms.openListenerSettings, vm::clearNotifications, vm::export)
        MorePage.HOW_IT_WORKS -> HowItWorksPage(pad, back)
        MorePage.ABOUT -> AboutPage(pad, back)
    }
}
