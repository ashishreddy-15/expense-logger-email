package dev.expenselogger.email.core.email.imap

import jakarta.mail.AuthenticationFailedException
import jakarta.mail.FolderNotFoundException
import jakarta.mail.MessagingException
import jakarta.mail.NoSuchProviderException
import jakarta.mail.Session
import jakarta.mail.Multipart
import jakarta.mail.internet.MimeMessage
import java.io.ByteArrayInputStream
import java.io.StringWriter
import java.io.PrintWriter
import java.net.SocketTimeoutException
import java.util.Properties
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.*
import org.junit.Test

class MailboxConnectionExceptionTest {
    @Test fun classifiesFailuresWithoutRetainingPrivateServerDetails() {
        val privateDetail = "person@example.test synthetic-password label-private"
        val cases = listOf(
            AuthenticationFailedException(privateDetail) to MailboxFailure.AUTHENTICATION,
            FolderNotFoundException(privateDetail, null) to MailboxFailure.FOLDER_NOT_FOUND,
            MessagingException(privateDetail, SocketTimeoutException(privateDetail)) to MailboxFailure.NETWORK,
            SSLHandshakeException(privateDetail) to MailboxFailure.TLS,
            NoSuchProviderException(privateDetail) to MailboxFailure.PROVIDER_UNAVAILABLE,
            NoSuchMethodException(privateDetail) to MailboxFailure.PROVIDER_UNAVAILABLE,
            NoClassDefFoundError(privateDetail) to MailboxFailure.PROVIDER_UNAVAILABLE,
            IllegalArgumentException(privateDetail) to MailboxFailure.UNKNOWN,
        )
        cases.forEach { (error, expected) ->
            val safe = MailboxConnectionException.sanitized(error)
            assertEquals(expected, safe.reason)
            assertNull(safe.cause)
            assertTrue(safe.suppressed.isEmpty())
            val output = StringWriter()
            safe.printStackTrace(PrintWriter(output))
            assertFalse(output.toString().contains(privateDetail))
        }
    }

    @Test fun bothTlsProvidersLoadWithoutCredentialsOrNetwork() {
        val session = Session.getInstance(Properties())
        assertEquals("org.eclipse.angus.mail.gimap.GmailSSLStore", session.getStore("gimaps").javaClass.name)
        assertEquals("org.eclipse.angus.mail.imap.IMAPSSLStore", session.getStore("imaps").javaClass.name)
    }

    @Test fun multipartAlertHandlersDecodePlainAndHtmlAlternatives() {
        val raw = "MIME-Version: 1.0\r\nContent-Type: multipart/alternative; boundary=synthetic\r\n\r\n" +
            "--synthetic\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\nSynthetic bank alert\r\n" +
            "--synthetic\r\nContent-Type: text/html; charset=UTF-8\r\n\r\n<p>Synthetic bank alert</p>\r\n--synthetic--\r\n"
        val message = MimeMessage(Session.getInstance(Properties()), ByteArrayInputStream(raw.toByteArray()))
        val parts = message.content as Multipart
        assertEquals(2, parts.count)
        assertEquals("Synthetic bank alert", parts.getBodyPart(0).content)
        assertEquals("<p>Synthetic bank alert</p>", parts.getBodyPart(1).content)
    }
}
