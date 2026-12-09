package dev.expenselogger.email.core.email.imap

import jakarta.mail.AuthenticationFailedException
import jakarta.mail.FolderNotFoundException
import jakarta.mail.NoSuchProviderException
import java.io.IOException
import java.util.ServiceConfigurationError
import javax.net.ssl.SSLException

/** Safe failure categories; raw server responses may contain addresses and must not cross into UI/logs. */
enum class MailboxFailure(val safeMessage: String) {
    AUTHENTICATION("Email sign-in was rejected."),
    FOLDER_NOT_FOUND("The email folder could not be found."),
    NETWORK("The email server could not be reached."),
    TLS("A secure email connection could not be established."),
    PROVIDER_UNAVAILABLE("Email connection support is unavailable in this build."),
    UNKNOWN("The read-only mailbox could not be opened."),
}

class MailboxConnectionException private constructor(val reason: MailboxFailure) : IllegalStateException(reason.safeMessage) {
    companion object {
        internal fun sanitized(error: Throwable): MailboxConnectionException {
            val chain = generateSequence(error) { it.cause }.take(8).toList()
            val reason = when {
                chain.any { it is AuthenticationFailedException } -> MailboxFailure.AUTHENTICATION
                chain.any { it is FolderNotFoundException } -> MailboxFailure.FOLDER_NOT_FOUND
                chain.any { it is NoSuchProviderException || it is ReflectiveOperationException ||
                    it is LinkageError || it is ServiceConfigurationError } -> MailboxFailure.PROVIDER_UNAVAILABLE
                chain.any { it is SSLException } -> MailboxFailure.TLS
                chain.any { it is IOException } -> MailboxFailure.NETWORK
                else -> MailboxFailure.UNKNOWN
            }
            // Deliberately do not attach the original exception, including as a cause/suppressed error.
            return MailboxConnectionException(reason)
        }
    }
}
