package dev.expenselogger.email.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.expenselogger.email.core.contracts.EmailAccountConfig
import dev.expenselogger.email.core.contracts.EmailSenderTier
import dev.expenselogger.email.core.contracts.SyncCursor
import dev.expenselogger.email.data.DiscoveredSenderGroup
import dev.expenselogger.email.data.Prefs
import dev.expenselogger.email.data.StoredEmailAccount
import dev.expenselogger.email.ui.more.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class MoreScreenshotTest {
    private val pad = PaddingValues()
    private val s = SampleData.state().copy(
        emailAccounts = listOf(StoredEmailAccount(EmailAccountConfig(id = "test", label = "Personal Gmail", username = "person@example.test", folder = "Bank alerts"), SyncCursor(lastSyncMillis = SampleData.nowMillis))),
        allowedDomains = Prefs.DEFAULT_BANK_DOMAINS,
        discovered = listOf(
            DiscoveredSenderGroup("hdfcbank.bank.in", "alerts@hdfcbank.bank.in", "HDFC Bank", EmailSenderTier.BANK_OR_CARD, false, 12, SampleData.nowMillis),
            DiscoveredSenderGroup("offers.sbicard.com", "offers@offers.sbicard.com", "Offers", EmailSenderTier.BANK_OR_CARD, true, 20, SampleData.nowMillis),
            DiscoveredSenderGroup("google.com", "googlepay-noreply@google.com", "Google Pay", EmailSenderTier.UPI_APP, false, 3, SampleData.nowMillis),
        ),
    )
    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) =
        captureRoboImage("build/screenshots/$name.png") {
            AppTheme(dark) { Box(Modifier.fillMaxSize().background(C.background)) { content() } }
        }

    @Test fun homeLight() = shot("more-home-light") { MoreHome(s, pad) {} }
    @Test fun homeDark() = shot("more-home-dark", true) { MoreHome(s, pad) {} }
    @Test fun budgetLight() = shot("more-budget-light") { BudgetPage(s.budget, pad, {}, {}, today = SampleData.now.toLocalDate()) }
    @Test fun budgetDark() = shot("more-budget-dark", true) { BudgetPage(s.budget, pad, {}, {}, today = SampleData.now.toLocalDate()) }
    @Test fun categoriesLight() = shot("more-categories-light") { CategoriesPage(s.categories, pad, {}) {} }
    @Test fun categoryEditDark() = shot("more-category-dark", true) { CategoryEditPage(s.categories.first(), pad, {}, {}) }
    @Test fun billsLight() = shot("more-bills-light") { BillsPage(s, pad, {}, { _, _ -> }, {}, {}, {}) }
    @Test fun billsDark() = shot("more-bills-dark", true) { BillsPage(s, pad, {}, { _, _ -> }, {}, {}, {}) }
    @Test fun emailAccountsLight() = shot("more-email-accounts-light") { accounts() }
    @Test fun emailAccountsDark() = shot("more-email-accounts-dark", true) { accounts() }
    @Composable private fun accounts() = EmailAccountsPage(s, pad, {}, { _, _, _ -> }, {}, {}, {}, {}, {}, {})
    @Test fun sendersLight() = shot("more-senders-light") { BankSendersPage(s, pad, {}, {}, {}, {}) }
    @Test fun sendersDark() = shot("more-senders-dark", true) { BankSendersPage(s, pad, {}, {}, {}, {}) }
    @Test fun emailLogLight() = shot("more-email-log-light") { EmailLogPage(s, pad, {}) }
    @Test fun privacyDark() = shot("more-privacy-dark", true) { AboutPage(pad, {}) }
    @Test fun remindersLight() = shot("more-reminders-light") { NotificationsPage(s, pad, {}, {}, {}, {}, {}) }
    @Test fun remindersDark() = shot("more-reminders-dark", true) { NotificationsPage(s, pad, {}, {}, {}, {}, {}) }
    @Test fun advancedLight() = shot("more-advanced-light") { AdvancedPage(s, pad, {}, {}, {}, {}, {}) }
    @Test fun advancedDark() = shot("more-advanced-dark", true) { AdvancedPage(s.copy(notificationFallback = true), pad, {}, {}, {}, {}, {}) }

    private fun vmShot(name: String, dark: Boolean, content: @Composable (EmailViewModel) -> Unit) {
        val models = androidx.lifecycle.ViewModelStore()
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = androidx.lifecycle.ViewModelProvider(models, androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory(app))[EmailViewModel::class.java]
        try { shot(name, dark) { content(vm) } } finally { models.clear() }
    }
    @Test fun accountsLight() = vmShot("more-accounts-light", false) { AccountsPage(s, it, pad, {}, {}) }
    @Test fun accountsDark() = vmShot("more-accounts-dark", true) { AccountsPage(s, it, pad, {}, {}) }
    @Test fun notCountedLight() = vmShot("more-notcounted-light", false) { NotCountedPage(s, it, pad, {}, {}) }
    @Test fun notCountedDark() = vmShot("more-notcounted-dark", true) { NotCountedPage(s, it, pad, {}, {}) }
}
