package dev.expenselogger.email.data

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.security.GeneralSecurityException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredentialCipherTest {

    @Test
    fun aesGcmRoundTripAndUniqueNoncePerEncryption() {
        val cipher = InMemoryAesGcmCipher()
        val secret = "abcd-efgh-ijkl-mnop"

        val c1 = cipher.encrypt(secret)
        val c2 = cipher.encrypt(secret)

        assertTrue(c1.startsWith("v1:"))
        assertNotEquals("Each encryption must use a fresh random IV", c1, c2)
        assertFalse(c1.contains(secret))
        assertEquals(secret, cipher.decrypt(c1))
        assertEquals(secret, cipher.decrypt(c2))
    }

    @Test
    fun aesGcmRejectsTamperedCiphertextAndMalformedPayloads() {
        val cipher = InMemoryAesGcmCipher()
        val encrypted = cipher.encrypt("top-secret-app-password")
        val parts = encrypted.split(':')
        val tampered = "${parts[0]}:${parts[1]}:${parts[2].reversed()}"

        try {
            cipher.decrypt(tampered)
            fail("Expected GeneralSecurityException on tampered ciphertext")
        } catch (_: GeneralSecurityException) {
            // expected
        }

        for (bad in listOf("", "v2:aaa:bbb", "v1:not-base64:!!!", "v1:AAAA:BBBB")) {
            try {
                cipher.decrypt(bad)
                fail("Expected GeneralSecurityException for malformed payload: $bad")
            } catch (_: GeneralSecurityException) {
                // expected
            }
        }
    }

    @Test
    fun credentialStoreEncryptsInIsolatedPrefsAndHandlesCorruptionGracefully() {
        val ctx = RuntimeEnvironment.getApplication()
        val cipher = InMemoryAesGcmCipher()
        val store = CredentialStore(ctx, cipher)

        assertFalse(store.hasPassword("acct-1"))
        assertNull(store.getPassword("acct-1"))

        store.putPassword("acct-1", "my-gmail-app-password")
        assertTrue(store.hasPassword("acct-1"))
        assertEquals("my-gmail-app-password", store.getPassword("acct-1"))

        // Raw SharedPreferences value must be encrypted, never plaintext.
        val rawPrefs = ctx.getSharedPreferences(CredentialStore.PREFS_NAME, Context.MODE_PRIVATE)
        val storedBlob = rawPrefs.getString("cred_acct-1", null)!!
        assertNotEquals("my-gmail-app-password", storedBlob)
        assertFalse(storedBlob.contains("my-gmail-app-password"))

        // Corrupted payload returns null rather than crashing with crypto internals.
        rawPrefs.edit().putString("cred_acct-1", "v1:corrupt:payload").commit()
        assertNull(store.getPassword("acct-1"))

        store.removePassword("acct-1")
        assertFalse(store.hasPassword("acct-1"))
    }
}
