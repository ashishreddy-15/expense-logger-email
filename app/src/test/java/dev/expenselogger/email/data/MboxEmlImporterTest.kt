package dev.expenselogger.email.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MboxEmlImporterTest {

    @Test
    fun parseMultipartEmlSkipsPdfAttachmentAndDecodesQuotedPrintable() {
        val eml = """
            From: HDFC Bank <alerts@hdfcbank.bank.in>
            Subject: =?UTF-8?Q?UPI_Alert:_Rs._450?=
            Date: Wed, 09 Dec 2026 10:15:00 +0530
            Message-ID: <alert-001@hdfcbank.bank.in>
            MIME-Version: 1.0
            Content-Type: multipart/mixed; boundary="BOUNDARY"

            --BOUNDARY
            Content-Type: text/plain; charset=UTF-8
            Content-Transfer-Encoding: quoted-printable

            Rs. 450.00 debited from A/c XX1234 at Swiggy=20
            Ref 123456789012.

            --BOUNDARY
            Content-Type: application/pdf; name="receipt.pdf"
            Content-Disposition: attachment; filename="receipt.pdf"
            Content-Transfer-Encoding: base64

            JVBERi0xLjQKJSBiaW5hcnkgcGRmIGRhdGE=
            --BOUNDARY--
        """.trimIndent()

        val parsed = MboxEmlImporter.parseEml(ByteArrayInputStream(eml.toByteArray(StandardCharsets.UTF_8)))
        assertNotNull(parsed)
        assertEquals("alerts@hdfcbank.bank.in", parsed!!.fromAddress)
        assertEquals("hdfcbank.bank.in", parsed.fromDomain)
        assertEquals("UPI Alert: Rs. 450", parsed.subject)
        assertTrue(parsed.cleanBody.contains("Rs. 450.00 debited from A/c XX1234 at Swiggy"))
        assertFalse(parsed.cleanBody.contains("JVBERi"))
        assertTrue(parsed.hasPdfAttachment)
        assertTrue(parsed.id.startsWith("import:"))
    }

    @Test
    fun importMboxStreamsMultipleMessagesAndIsIdempotent() {
        val mbox = """
            From alerts@hdfcbank.bank.in Wed Dec 09 10:00:00 2026
            From: HDFC Bank <alerts@hdfcbank.bank.in>
            Subject: Alert 1
            Date: Wed, 09 Dec 2026 10:00:00 +0530
            Message-ID: <m-1@hdfcbank.bank.in>

            Rs. 150.00 debited from A/c XX1234 at Chai Point.
            >From your friendly bank.

            From alerts@icici.bank.in Wed Dec 09 11:00:00 2026
            From: ICICI Bank <alerts@icici.bank.in>
            Subject: Alert 2
            Date: Wed, 09 Dec 2026 11:00:00 +0530
            Message-ID: <m-2@icici.bank.in>

            INR 899.00 spent on ICICI Card XX5678 at BigBasket.
        """.trimIndent()

        val store = LedgerStore(RuntimeEnvironment.getApplication(), dbName = null)
        try {
            val first = MboxEmlImporter.importMbox(ByteArrayInputStream(mbox.toByteArray()), store)
            assertEquals(2, first.parsedCount)
            assertEquals(2, first.newlyCachedCount)

            // Re-importing the exact same archive must not duplicate rows
            val second = MboxEmlImporter.importMbox(ByteArrayInputStream(mbox.toByteArray()), store)
            assertEquals(2, second.parsedCount)
            assertEquals(0, second.newlyCachedCount)
            assertEquals(2, store.emailCacheCount())

            // Verify >From unescaping worked
            val hdfc = store.cachedEmails().first { it.fromDomain == "hdfcbank.bank.in" }
            assertTrue(hdfc.cleanBody.contains("From your friendly bank."))
        } finally {
            store.close()
        }
    }
}
