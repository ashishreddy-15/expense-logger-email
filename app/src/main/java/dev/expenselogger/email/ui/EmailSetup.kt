package dev.expenselogger.email.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.expenselogger.email.ui.more.Field
import dev.expenselogger.email.core.email.imap.MailboxFailure

object EmailSetup {
    fun connectionFailure(reason: MailboxFailure?): String = when (reason) {
        MailboxFailure.AUTHENTICATION ->
            "Gmail rejected sign-in. Check the Gmail address and its 16-letter App Password."
        MailboxFailure.FOLDER_NOT_FOUND ->
            "Signed in, but that Gmail label wasn't found. Try INBOX or check the label name."
        MailboxFailure.NETWORK ->
            "Couldn't reach Gmail. Check the internet connection and try again."
        MailboxFailure.TLS ->
            "Couldn't make a secure connection to Gmail. Check the phone's date, time and network."
        MailboxFailure.PROVIDER_UNAVAILABLE ->
            "This app build couldn't load Gmail connection support. Install the latest fixed version."
        else -> "Couldn't open Gmail. Try again or use INBOX as the label."
    }

    fun canChooseDomain(domain: String, group: dev.expenselogger.email.data.DiscoveredSenderGroup?): Boolean =
        group?.isBulkOrPromo != true && (domain in dev.expenselogger.email.data.Prefs.DEFAULT_BANK_DOMAINS ||
            group?.tier == dev.expenselogger.email.core.contracts.EmailSenderTier.BANK_OR_CARD)

    fun valid(username: String, password: String, folder: String): Boolean =
        Regex("^[^@\\s]+@(gmail\\.com|googlemail\\.com)$", RegexOption.IGNORE_CASE).matches(username.trim()) &&
            Regex("^[a-zA-Z]{16}$").matches(password.replace(" ", "")) &&
            folder.trim().isNotEmpty() && folder.none { it == '\r' || it == '\n' }
}

@Composable
fun GmailForm(busy: Boolean, onConnect: (String, String, String) -> Unit, onImport: () -> Unit) {
    var username by rememberSaveable { mutableStateOf("") }
    // Secrets deliberately stay out of saved instance state and ViewModel state.
    var password by remember { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("INBOX") }
    var help by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("In your Google Account, turn on 2-Step Verification, then create an App Password. Use that 16-letter password here.", style = MaterialTheme.typography.bodyMedium, color = C.ink2)
        LinkButton("How to create an App Password") { help = true }
        OutlinedTextField(username, { username = it }, label = { Text("Gmail address") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(), enabled = !busy)
        OutlinedTextField(password, { password = it }, label = { Text("App Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(), enabled = !busy)
        Field("Gmail label or folder", folder, { folder = it }, hint = "INBOX, or a label containing your bank alerts")
        PrimaryButton(if (busy) "Connecting…" else "Connect Gmail", enabled = !busy && EmailSetup.valid(username, password, folder)) {
            onConnect(username, password, folder)
            password = ""
        }
        GhostButton("Import .eml or .mbox instead", enabled = !busy, onClick = onImport)
        Text("Your App Password is encrypted on this phone. You can revoke it in your Google Account anytime.", style = MaterialTheme.typography.bodySmall, color = C.ink3)
    }
    if (help) AppPasswordHelpSheet { help = false }
}
