package dev.expenselogger.email.core.email.imap

import jakarta.mail.*
import jakarta.mail.internet.MimeMessage
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPStore
import org.junit.Assert.*
import org.junit.Test
import java.util.Properties

class ImapUidBatchTest {
    private val session = Session.getInstance(Properties())
    private fun messages(count: Int): Array<Message> = Array(count) { MimeMessage(session) }
    private class RecordingFolder(session: Session, messages: Array<Message>) :
        IMAPFolder("INBOX", '/', IMAPStore(session, URLName("imaps://localhost")), false) {
        val uids = messages.withIndex().associate { it.value to it.index + 1L }
        val prefetched = mutableSetOf<Message>()
        val batches = mutableListOf<Int>()
        var lookups = 0
        override fun fetch(messages: Array<Message>, profile: FetchProfile) {
            assertArrayEquals(arrayOf(UIDFolder.FetchProfileItem.UID), profile.items)
            assertTrue(profile.headerNames.isEmpty()) // no bodies, flags or other headers
            batches += messages.size
            prefetched.addAll(messages)
        }
        override fun getUID(message: Message): Long {
            assertTrue("UID lookup would require a per-message network request", message in prefetched)
            lookups++
            return uids.getValue(message)
        }
    }

    @Test fun firstSyncAndUidValidityResetAvoidIndividualUidRequests() {
        val messages = messages(600)
        val folder = RecordingFolder(session, messages)
        assertArrayEquals(messages, GmailImapConnector().newerMessages(folder, messages, 0))
        assertTrue(folder.batches.isEmpty())
        assertEquals(0, folder.lookups)
    }

    @Test fun incrementalSyncFetchesUidsInBoundedBatchesBeforeFiltering() {
        val messages = messages(601)
        val folder = RecordingFolder(session, messages)
        val fresh = GmailImapConnector().newerMessages(folder, messages, 590)
        assertEquals(listOf(250, 250, 101), folder.batches)
        assertEquals(messages.drop(590), fresh.toList())
        assertEquals(601, folder.lookups) // all served by the bulk-populated cache
    }

    @Test fun emptySearchDoesNotFetchAnything() {
        val folder = RecordingFolder(session, emptyArray())
        assertTrue(GmailImapConnector().newerMessages(folder, emptyArray(), 1).isEmpty())
        assertTrue(folder.batches.isEmpty())
    }
}
