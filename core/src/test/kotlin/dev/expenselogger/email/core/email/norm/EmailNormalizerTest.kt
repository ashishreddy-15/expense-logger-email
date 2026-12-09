package dev.expenselogger.email.core.email.norm

import dev.expenselogger.email.core.contracts.EmailEnvelope
import dev.expenselogger.email.core.contracts.RawEmail
import jakarta.mail.Session
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import org.junit.Assert.*
import org.junit.Test
import java.util.Properties

class EmailNormalizerTest {
    private val envelope = EmailEnvelope("gmail:synthetic:42", "synthetic", 42, timeMillis = 1000,
        fromRaw = "Bank <alert@hdfcbank.bank.in>", subject = "Debit alert")

    @Test fun prefersPlainAlternativeAndPreservesMetadata() {
        val result = EmailNormalizer.normalize(RawEmail(envelope.copy(hasListUnsubscribe = true),
            "  INR 125.00\tdebited\r\nAt Synthetic Store  ", "<p>duplicate</p>", true))
        assertEquals("INR 125.00 debited\nAt Synthetic Store", result.cleanBody)
        assertEquals("INR 125.00 debited At Synthetic Store", result.snippet)
        assertEquals(envelope.id, result.id)
        assertEquals(envelope.accountId, result.accountId)
        assertEquals(envelope.timeMillis, result.timeMillis)
        assertEquals(envelope.fromRaw, result.fromRaw)
        assertEquals(envelope.subject, result.subject)
        assertEquals("alert@hdfcbank.bank.in", result.fromAddress)
        assertEquals("hdfcbank.bank.in", result.fromDomain)
        assertTrue(result.hasPdfAttachment)
        assertTrue(result.hasListUnsubscribe)
    }

    @Test fun flattensTablesAndRemovesNonVisibleAndPromoText() {
        val html = """<html><head><style>hidden CSS</style></head><body>
            <script>fake debit 9999</script><div hidden>hidden debit</div>
            <div style="DISPLAY: none">preheader</div><div aria-hidden="true">tracker</div>
            <div class="promo">Apply now for INR 99999</div>
            <p>Account&nbsp;XX0000 debited</p><table>
            <tr><th>Amount</th><td>INR 125.00</td></tr>
            <tr><td>Merchant</td><td>Synthetic &amp; Store</td></tr></table>
            <p>Reference<br>000000000042</p><footer>Legal footer</footer></body></html>"""
        val body = EmailNormalizer.normalize(RawEmail(envelope, htmlBody = html)).cleanBody
        assertEquals("Account XX0000 debited\nAmount : INR 125.00\nMerchant : Synthetic & Store\nReference\n000000000042", body)
    }

    @Test fun stripsSecurityFooterWithoutLosingSecurityRelatedMerchant() {
        val result = EmailNormalizer.normalize(RawEmail(envelope, plainBody =
            "INR 125 debited at Security Store\nReference 000000000042\nNever share your OTP with anyone\nPromo INR 9999"))
        assertEquals("INR 125 debited at Security Store\nReference 000000000042", result.cleanBody)
    }

    @Test fun removesStandalonePromotionsButKeepsFollowingTransaction() {
        val result = EmailNormalizer.normalize(RawEmail(envelope, plainBody = "Apply now\nINR 125 debited\nPlease do not reply to this email.\nDisclaimer"))
        assertEquals("INR 125 debited", result.cleanBody)
    }

    @Test fun transactionIntroductionIsNotMistakenForLegalFooter() {
        val result = EmailNormalizer.normalize(RawEmail(envelope, plainBody =
            "This email is to inform you of a debit\nINR 125 debited\nThis email is confidential\nLegal text"))
        assertEquals("This email is to inform you of a debit\nINR 125 debited", result.cleanBody)
    }

    @Test fun doesNotReadBinaryOrNamedAttachmentStreams() {
        val binary = object : MimeBodyPart() {
            override fun getInputStream(): java.io.InputStream = error("Attachment must not be read")
        }.apply { setHeader("Content-Type", "application/pdf") }
        val attachedText = object : MimeBodyPart() {
            override fun getInputStream(): java.io.InputStream = error("Attachment must not be read")
        }.apply { setHeader("Content-Type", "text/plain"); fileName = "synthetic.txt" }
        assertTrue(EmailNormalizer.decode(envelope, binary).hasPdfAttachment)
        assertEquals("", EmailNormalizer.normalize(envelope, attachedText).cleanBody)
    }

    @Test fun longMimeTextIsBoundedBeforeNormalization() {
        val message = MimeMessage(Session.getInstance(Properties())).apply {
            setText("x".repeat(300000), "UTF-8")
            saveChanges()
        }
        val raw = EmailNormalizer.decode(envelope, message)
        assertEquals(256 * 1024, raw.plainBody!!.length)
        assertEquals(16384, EmailNormalizer.normalize(raw).cleanBody.length)
    }

    @Test fun blankPlainFallsBackToHtmlAndEmptyMailIsValid() {
        assertEquals("INR 125 debited", EmailNormalizer.normalize(RawEmail(envelope, " \n", "<p>INR 125 debited</p>")).cleanBody)
        assertEquals("", EmailNormalizer.normalize(RawEmail(envelope)).cleanBody)
    }

    @Test fun capsUtf8BytesWithoutSplittingMultibyteCharacters() {
        val result = EmailNormalizer.normalize(RawEmail(envelope, plainBody = "₹😀".repeat(10000)))
        assertTrue(result.cleanBody.toByteArray(Charsets.UTF_8).size <= 16384)
        assertTrue(result.snippet.toByteArray(Charsets.UTF_8).size <= 240)
        assertFalse(Character.isHighSurrogate(result.cleanBody.last()))
        assertFalse(result.cleanBody.contains('\uFFFD'))
        assertEquals(result.cleanBody, String(result.cleanBody.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
    }

    @Test fun decodesNestedMimeAlternativesCharsetAndSkipsAttachments() {
        val session = Session.getInstance(Properties())
        val message = MimeMessage(session)
        val alternative = MimeMultipart("alternative")
        alternative.addBodyPart(MimeBodyPart().apply { setText("INR 125 debited at Café", "ISO-8859-1") })
        alternative.addBodyPart(MimeBodyPart().apply { setContent("<p>INR 125 debited at Café</p>", "text/html; charset=UTF-8") })
        val mixed = MimeMultipart("mixed")
        mixed.addBodyPart(MimeBodyPart().apply { setContent(alternative) })
        mixed.addBodyPart(MimeBodyPart().apply { setText("fake debit 9999"); fileName = "synthetic.txt" })
        mixed.addBodyPart(MimeBodyPart().apply { setContent("synthetic PDF", "application/pdf"); disposition = "attachment" })
        mixed.addBodyPart(MimeBodyPart().apply { setContent(MimeMessage(session).apply { setText("forwarded debit") }, "message/rfc822") })
        message.setContent(mixed)
        message.saveChanges()
        val bytes = java.io.ByteArrayOutputStream().apply { message.writeTo(this) }.toByteArray()
        val local = MimeMessage(session, bytes.inputStream())
        val result = EmailNormalizer.normalize(envelope, local)
        assertEquals("INR 125 debited at Café", result.cleanBody)
        assertTrue(result.hasPdfAttachment)
    }

    @Test fun mimeHtmlOnlyAndUnknownCharsetFallback() {
        val part = MimeMessage(Session.getInstance(Properties())).apply {
            setContent("<p>INR 125 debited</p>", "text/html; charset=UTF-8")
            saveChanges()
        }
        assertEquals("INR 125 debited", EmailNormalizer.normalize(envelope, part).cleanBody)
        val mime = "Content-Type: text/plain; charset=unknown-synthetic\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\nINR 125 =64ebited"
        val message = MimeMessage(Session.getInstance(Properties()), mime.byteInputStream())
        assertEquals("INR 125 debited", EmailNormalizer.normalize(envelope, message).cleanBody)
    }

    @Test fun boundsDeeplyNestedMime() {
        var part = MimeBodyPart().apply { setText("too deeply nested") }
        repeat(25) {
            val multi = MimeMultipart().apply { addBodyPart(part) }
            part = MimeBodyPart().apply { setContent(multi) }
        }
        val message = MimeMessage(Session.getInstance(Properties())).apply {
            setContent(MimeMultipart().apply { addBodyPart(part) })
            saveChanges()
        }
        assertEquals("", EmailNormalizer.normalize(envelope, message).cleanBody)
    }
}
