package dev.expenselogger.email.ui

import dev.expenselogger.email.core.email.imap.MailboxProgress
import dev.expenselogger.email.core.email.imap.MailboxStage

/** Counts and stage names only; never include mailbox addresses, subjects or bodies. */
fun syncProgressText(progress: MailboxProgress): String = when (progress.stage) {
    MailboxStage.CONNECTING -> "Connecting to Gmail…"
    MailboxStage.SEARCHING -> "Finding matching emails…"
    MailboxStage.HEADERS -> "Reading email details: ${progress.completed} of ${progress.total}"
    MailboxStage.READING -> "Downloading alert text: ${progress.completed} of ${progress.total}"
}
