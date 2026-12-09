package dev.expenselogger.email.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import dev.expenselogger.email.ui.more.MoreHome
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
class AppPasswordHelpTest {
    @get:Rule val rule = createComposeRule()

    @Test fun gmailHelpUsesOfficialLinksAndPreservesTheForm() {
        val opened = mutableListOf<String>()
        var connected: Triple<String, String, String>? = null
        rule.setContent {
            CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                override fun openUri(uri: String) { opened += uri }
            }) { AppTheme { GmailForm(false, { u, p, f -> connected = Triple(u, p, f) }, {}) } }
        }
        rule.onNodeWithText("Gmail address").performTextInput("person@gmail.com")
        rule.onNodeWithText("App Password").performTextInput("abcdefghijklmnop")
        rule.onNodeWithText("How to create an App Password").performClick()
        rule.onNodeWithText("Create an App Password").assertIsDisplayed()
        assertTrue(opened.isEmpty())
        rule.onNodeWithText("Open 2-Step Verification").performScrollTo().performClick()
        rule.onNodeWithText("Open App Passwords").performScrollTo().performClick()
        rule.onNodeWithText("Read Google's help").performScrollTo().performClick()
        assertEquals(listOf(GoogleAccountHelp.TWO_STEP, GoogleAccountHelp.APP_PASSWORDS, GoogleAccountHelp.HELP), opened)
        rule.onNodeWithText("Done").performScrollTo().performClick()
        rule.onNodeWithText("Create an App Password").assertDoesNotExist()
        rule.onNodeWithText("Connect Gmail").performClick()
        assertEquals(Triple("person@gmail.com", "abcdefghijklmnop", "INBOX"), connected)
    }

    @Test fun helpIsAvailableFromMoreAndRendersItsSteps() {
        rule.setContent { AppTheme { MoreHome(UiState(), PaddingValues()) {} } }
        rule.onNodeWithText("Create a Google App Password").performScrollTo().performClick()
        rule.onNodeWithText("1. Choose your Google Account").assertIsDisplayed()
        rule.onRoot().captureRoboImage("build/screenshots/app-password-help-light.png")
        rule.onNodeWithText("Can't find App Passwords?").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Done").performScrollTo().performClick()
        rule.onNodeWithText("Create an App Password").assertDoesNotExist()
    }

    @Test fun missingBrowserShowsHelpWithoutCrashing() {
        rule.setContent {
            CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                override fun openUri(uri: String) { throw IllegalArgumentException("No browser") }
            }) { AppTheme(dark = true) { AppPasswordHelpSheet {} } }
        }
        rule.onRoot().captureRoboImage("build/screenshots/app-password-help-dark.png")
        rule.onNodeWithText("Open App Passwords").performScrollTo().performClick()
        rule.onNodeWithText("Couldn't open a browser. You can open myaccount.google.com/apppasswords in your browser.")
            .performScrollTo().assertIsDisplayed()
    }
}
