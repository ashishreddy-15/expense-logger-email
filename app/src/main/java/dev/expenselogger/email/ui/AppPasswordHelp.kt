package dev.expenselogger.email.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.R

internal object GoogleAccountHelp {
    const val TWO_STEP = "https://myaccount.google.com/signinoptions/two-step-verification"
    const val APP_PASSWORDS = "https://myaccount.google.com/apppasswords"
    const val HELP = "https://support.google.com/accounts/answer/185833?hl=en"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPasswordHelpSheet(onDismiss: () -> Unit) {
    val browser = LocalUriHandler.current
    val appName = stringResource(R.string.app_name)
    var browserError by remember { mutableStateOf(false) }
    fun open(url: String) {
        browserError = runCatching { browser.openUri(url) }.isFailure
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.surface,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Dimens.Gutter)
                .padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetTitle("Create an App Password")
            Text("Create a separate password for $appName. Enter your usual Google password only on Google's sign-in page.", color = C.ink2)
            HelpStep("1. Choose your Google Account", "Sign in to the same personal Google Account as the Gmail address you will connect.")
            HelpStep("2. Turn on 2-Step Verification", "Complete Google's setup before creating an App Password.")
            GhostButton("Open 2-Step Verification", Modifier.fillMaxWidth()) { open(GoogleAccountHelp.TWO_STEP) }
            HelpStep("3. Create the App Password", "Open App Passwords, name it $appName, then create a password.")
            PrimaryButton("Open App Passwords", Modifier.fillMaxWidth()) { open(GoogleAccountHelp.APP_PASSWORDS) }
            HelpStep("4. Return to Gmail setup", "Copy the 16-character password and paste it into App Password. Spaces are accepted. Start with INBOX as the Gmail label.")
            HelpStep("Can't find App Passwords?", "Google may hide this option for work or school accounts, Advanced Protection, or 2-Step Verification set up only with security keys. This app connects personal Gmail accounts.")
            Text("Changing your Google password revokes App Passwords. Create a replacement if sign-in stops working. You can remove this app's password from the same Google page.", style = MaterialTheme.typography.bodySmall, color = C.ink3)
            LinkButton("Read Google's help") { open(GoogleAccountHelp.HELP) }
            if (browserError) Text("Couldn't open a browser. You can open myaccount.google.com/apppasswords in your browser.", color = C.criticalText)
            GhostButton("Done", Modifier.fillMaxWidth(), onClick = onDismiss)
        }
    }
}

@Composable
private fun HelpStep(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = C.ink)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = C.ink2)
    }
}
