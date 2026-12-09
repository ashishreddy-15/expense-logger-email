package dev.expenselogger.email.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import com.github.takahirom.roborazzi.captureRoboImage
import dev.expenselogger.email.ui.more.shortName
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class MonthInteractionTest {
    @get:Rule val rule = createComposeRule()

    @Test fun accountToggleAndDrilldownDoNotReadEmailBodies() {
        val sample = SampleData.state()
        var reads = 0
        val rows = object : AbstractList<dev.expenselogger.email.data.EmailRow>() {
            override val size get() = sample.rows.size
            override fun get(index: Int) = sample.rows[index].also { reads++ }
        }
        val state = sample.copy(rows = rows)
        rule.setContent { AppTheme { MonthContent(state, PaddingValues(), MonthActions()) } }
        rule.waitForIdle()
        val before = reads
        rule.onNodeWithText("Account").performScrollTo().performClick()
        rule.onNodeWithText(state.accountReport.accounts.first().shortName()).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("Changing grouping or opening a group must use the prepared ledger", before, reads)
    }

    @Test fun largeCategoryComposesVisiblePaymentsAndCanReachTheLastOne() {
        val sample = SampleData.state()
        val payments = (0 until 2_000).map { i -> sample.payments.first().copy(
            id = "gmail:synthetic:$i", payee = "Test Merchant $i", categoryId = "food",
            timeMillis = SampleData.nowMillis - i * 1_000L,
        ) }
        val state = sample.copy(payments = payments)
        rule.setContent { AppTheme { MonthContent(state, PaddingValues(), MonthActions()) } }
        rule.onNodeWithText("Food & dining").performScrollTo().performClick()
        rule.onNodeWithText("Test Merchant 0").assertIsDisplayed()
        rule.onRoot().captureRoboImage("build/screenshots/month-large-category.png")
        rule.onNodeWithText("Test Merchant 1999").assertDoesNotExist()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(1999)
        rule.onNodeWithText("Test Merchant 1999").assertIsDisplayed()
    }
}
