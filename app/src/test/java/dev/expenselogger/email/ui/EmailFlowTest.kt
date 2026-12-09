package dev.expenselogger.email.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class EmailFlowTest {
    @get:Rule val rule = createComposeRule()

    @Test fun onboardingReachesEmailImportWithoutGrantingSmsPermissions() {
        var imported = false
        var finished = false
        rule.setContent { AppTheme {
            OnboardingScreen({}, {}, { finished = true }, onImport = { imported = true })
        } }
        rule.onNodeWithText("Get started").performClick()
        rule.onNodeWithText("Not sure? Skip for now").performClick()
        rule.onNodeWithText("Connect Gmail").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Import .eml or .mbox instead").performScrollTo().performClick()
        assertTrue(imported)
        assertFalse(finished)
    }

    @Test fun gmailFormValidatesAndHandsCredentialsOnlyToConnectAction() {
        var connected: Triple<String, String, String>? = null
        rule.setContent { AppTheme { GmailForm(false, { username, password, folder ->
            connected = Triple(username, password, folder)
        }, {}) } }
        rule.onNodeWithText("Connect Gmail").assertIsNotEnabled()
        rule.onNodeWithText("Gmail address").performTextInput("person@gmail.com")
        rule.onNodeWithText("App Password").performTextInput("abcdefghijklmnop")
        rule.onNodeWithText("Connect Gmail").assertIsEnabled().performClick()
        assertEquals(Triple("person@gmail.com", "abcdefghijklmnop", "INBOX"), connected)
        // Password was cleared after submission, so it cannot be submitted again accidentally.
        rule.onNodeWithText("Connect Gmail").assertIsNotEnabled()
    }
}
