package dev.expenselogger.email.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Today, Month and Review at a real phone size (411 x 891 dp). The goal is that the important
 * part of each screen fits without scrolling, so anything cut off at the bottom is a finding.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class MainScreensScreenshotTest {
    private val pad = PaddingValues()
    private val rentUnpaid = SampleData.state(nowAt = java.time.LocalDateTime.of(2026, 12, 3, 21, 30), rentPaid = false, investments = false)
    private val rentDay = SampleData.state(nowAt = java.time.LocalDateTime.of(2026, 12, 1, 21, 30), investments = false)

    private fun shot(name: String, dark: Boolean = false, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
        captureRoboImage("build/screenshots/$name.png") {
            AppTheme(dark = dark) { Column(Modifier.fillMaxSize().background(C.background)) { content() } }
        }

    @Composable
    private fun androidx.compose.foundation.layout.ColumnScope.Tabbed(tab: Tab, content: @Composable () -> Unit) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { content() }
        BottomBar(tab) {}
    }

    @Test fun todayOverLight() = shot("main-today-over-light") { Tabbed(Tab.TODAY) { TodayContent(SampleData.state(), pad, TodayActions()) } }
    @Test fun todayOverDark() = shot("main-today-over-dark", dark = true) { Tabbed(Tab.TODAY) { TodayContent(SampleData.state(), pad, TodayActions()) } }
    @Test fun todayUnderLight() = shot("main-today-under-light") { Tabbed(Tab.TODAY) { TodayContent(SampleData.state(budget = 80_000.0), pad, TodayActions()) } }
    @Test fun todayPickedDay() = shot("main-today-picked-light") {
        val st = SampleData.state()
        Tabbed(Tab.TODAY) { TodayContent(st, pad, TodayActions(), initialDay = st.report!!.today.minusDays(2)) }
    }
    @Test fun todayNoBudget() = shot("main-today-nobudget-light") { Tabbed(Tab.TODAY) { TodayContent(SampleData.state(budget = null), pad, TodayActions()) } }
    @Test fun todayNoEmail() = shot("main-today-noemail-light") { Tabbed(Tab.TODAY) { TodayContent(SampleData.state().copy(hasEmail = false), pad, TodayActions()) } }

    @Test fun monthLight() = shot("main-month-light") { Tabbed(Tab.INSIGHTS) { MonthContent(SampleData.state(), pad, MonthActions()) } }
    @Test fun monthDark() = shot("main-month-dark", dark = true) { Tabbed(Tab.INSIGHTS) { MonthContent(SampleData.state(), pad, MonthActions()) } }
    /** Day 3, rent not paid yet: its hatched share is kept aside and an amber notice says so. */
    @Test fun monthRentUnpaid() = shot("main-month-rent-unpaid-light") { Tabbed(Tab.INSIGHTS) { MonthContent(rentUnpaid, pad, MonthActions()) } }
    @Test fun monthRentUnpaidDark() = shot("main-month-rent-unpaid-dark", dark = true) { Tabbed(Tab.INSIGHTS) { MonthContent(rentUnpaid, pad, MonthActions()) } }
    @Test fun todayRentDay() = shot("main-today-rent-day-light") { Tabbed(Tab.TODAY) { TodayContent(rentDay, pad, TodayActions()) } }
    @Test fun todayRentDayDark() = shot("main-today-rent-day-dark", dark = true) { Tabbed(Tab.TODAY) { TodayContent(rentDay, pad, TodayActions()) } }
    @Test fun investedLight() = invested("main-invested-light", dark = false)
    @Test fun investedDark() = invested("main-invested-dark", dark = true)
    private fun invested(name: String, dark: Boolean) = shot(name, dark) {
        val s = SampleData.state()
        val list = dev.expenselogger.email.data.LedgerRepository.investments(s.rows)
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(C.surface)) { InvestedContent("December", list, s.budget.monthlyIncome) {} }
    }
    @Test fun monthByAccount() = shot("main-month-account-light") {
        val s = SampleData.state()
        val names = mapOf("1234" to "HDFC Salary", "9012" to "ICICI card")
        val accounts = s.accountReport.copy(accounts = s.accountReport.accounts.map { it.copy(name = names[it.digits]) })
        Tabbed(Tab.INSIGHTS) { MonthContent(s.copy(accountNames = names, accountReport = accounts), pad, MonthActions(), byAccount = true) }
    }
    @Test fun monthNoBudget() = shot("main-month-nobudget-light") { Tabbed(Tab.INSIGHTS) { MonthContent(SampleData.state(budget = null), pad, MonthActions()) } }

    @Test fun reviewLight() = shot("main-review-light") { ReviewContent(SampleData.state(), pad, ReviewActions()) }
    @Test fun reviewDark() = shot("main-review-dark", dark = true) { ReviewContent(SampleData.state(), pad, ReviewActions()) }
    @Test fun notSpendingSheet() = shot("main-not-spending-light") {
        NotSpendingContent(
            "HDFC CREDIT CARD",
            OriginalEmail(
                "alerts@hdfcbank.bank.in", SampleData.nowMillis,
                "AutoPay Alert! Your HDFC Bank Credit Card 1111 bill Total Amt: Rs.3044 will be deducted from your A/C 2222 on 05/DEC/2026. Ignore if paid",
                null,
            ),
            onPick = { _, _ -> },
        )
    }
    /** The email as Review and the payment sheet show it, with what was read in bold. */
    @Test fun emailPreviewLight() = emailPreview("main-email-preview-light", dark = false)
    @Test fun emailPreviewDark() = emailPreview("main-email-preview-dark", dark = true)
    private fun emailPreview(name: String, dark: Boolean) = shot(name, dark) {
        val s = SampleData.state()
        val p = s.payments.first { it.payee == "MYNTRA" }
        Column(Modifier.padding(16.dp)) { MessagePreview(messageFor(s, p.id)!!, maxLines = 8) }
    }
    @Test fun notSpendingOwnDark() = shot("main-not-spending-own-dark", dark = true) {
        NotSpendingContent("ASHA RAO", null, onPick = { _, _ -> }, initial = dev.expenselogger.email.core.parser.NotSpendingReason.OWN_MONEY)
    }
    @Test fun notSpendingSavingLight() = shot("main-not-spending-saving-light") {
        NotSpendingContent("GROWW", null, onPick = { _, _ -> }, initial = dev.expenselogger.email.core.parser.NotSpendingReason.SAVING)
    }
    @Test fun regretToggle() = shot("main-regret-toggle-light") {
        androidx.compose.foundation.layout.Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
            RegretToggle(false) {}
            RegretToggle(true) {}
        }
    }
    @Test fun undoBar() = shot("main-undo-light") {
        Tabbed(Tab.TODAY) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                TodayContent(SampleData.state(), pad, TodayActions())
                UndoBar("Marked not a payment", {}, {}, Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
            }
        }
    }

    @Test fun reviewDone() {
        val s = SampleData.state()
        val today = s.report!!.today
        val all = reviewQueue(s.payments, today).map { it.id }.toSet()
        shot("main-review-done-light") { ReviewContent(s, pad, ReviewActions(), initialHandled = all) }
    }

    @Test fun explainTodayDark() = shot("explain-today-dark", dark = true) {
        val ex = Explain.todayLimit(SampleData.state().report!!)!!
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(C.surface).padding(top = 16.dp)) {
            ExplainContent(ex) {}
        }
    }

    @Test fun explainMonthLight() = shot("explain-month-light") {
        val ex = Explain.monthPace(SampleData.state().report!!)!!
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(C.surface).padding(top = 16.dp)) {
            ExplainContent(ex) {}
        }
    }

    @Test fun onboardingStep1Dark() = shot("onboarding-step1-dark", dark = true) {
        OnboardingScreen(onSetBudget = {}, onConnectEmail = {}, onFinish = {}, initialStep = 0)
    }
    @Test fun onboardingStep2Light() = shot("onboarding-step2-light") {
        OnboardingScreen(onSetBudget = {}, onConnectEmail = {}, onFinish = {}, initialStep = 1)
    }
    @Test fun onboardingStep3Dark() = shot("onboarding-step3-dark", dark = true) {
        OnboardingScreen(onSetBudget = {}, onConnectEmail = {}, onFinish = {}, initialStep = 2)
    }

    @Test fun todayWithSuggestionsTipDark() = shot("today-tip-suggestions-dark", dark = true) {
        val base = SampleData.state()
        val sug = listOf(
            dev.expenselogger.email.core.insights.Suggestion("ACT FIBERNET", "ACT FIBERNET", 999.0, dev.expenselogger.email.core.insights.CommitmentKind.BILL, 3, 18),
            dev.expenselogger.email.core.insights.Suggestion("GROWW", "GROWW", 5_000.0, dev.expenselogger.email.core.insights.CommitmentKind.SAVING, 4, 5),
        )
        Tabbed(Tab.TODAY) {
            TodayContent(base.copy(suggestions = sug, dismissedTips = emptySet()), pad, TodayActions())
        }
    }
}
