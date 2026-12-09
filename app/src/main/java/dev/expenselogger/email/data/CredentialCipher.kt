package dev.expenselogger.email.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Symmetric authenticated encryption contract for local email credentials.
 * Implementations MUST never log plaintext, ciphertext, or key material.
 */
interface SecretCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(payload: String): String
}

/**
 * Pure AES-256-GCM framing shared by [AndroidKeystoreCipher] and JVM unit tests.
 * Wire format: `v1:<base64(12-byte-iv)>:<base64(ciphertext+16-byte-tag)>`.
 */
internal object AesGcmWireFormat {
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val TAG_BITS = 128
    const val IV_BYTES = 12
    private const val VERSION = "v1"

    fun encode(iv: ByteArray, ciphertext: ByteArray): String {
        require(iv.size == IV_BYTES) { "Unexpected GCM IV length" }
        val encoder = Base64.getEncoder()
        return "$VERSION:${encoder.encodeToString(iv)}:${encoder.encodeToString(ciphertext)}"
    }

    fun decode(payload: String): Pair<ByteArray, ByteArray> {
        val parts = payload.split(':')
        if (parts.size != 3 || parts[0] != VERSION) {
            throw GeneralSecurityException("Unsupported encrypted credential format")
        }
        val decoder = Base64.getDecoder()
        val iv = try {
            decoder.decode(parts[1])
        } catch (_: IllegalArgumentException) {
            throw GeneralSecurityException("Malformed credential IV")
        }
        val ciphertext = try {
            decoder.decode(parts[2])
        } catch (_: IllegalArgumentException) {
            throw GeneralSecurityException("Malformed credential payload")
        }
        if (iv.size != IV_BYTES || ciphertext.size < TAG_BITS / 8) {
            throw GeneralSecurityException("Invalid credential envelope length")
        }
        return iv to ciphertext
    }
}

/**
 * Android Keystore-backed AES-256-GCM cipher (no deprecated `androidx.security:security-crypto`).
 * Uses Keystore-generated random IVs (`setRandomizedEncryptionRequired(true)`) so every encryption
 * produces a unique nonce.
 */
class AndroidKeystoreCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretCipher {

    override fun encrypt(plaintext: String): String {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(AesGcmWireFormat.TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return AesGcmWireFormat.encode(cipher.iv, ciphertext)
    }

    override fun decrypt(payload: String): String {
        val (iv, ciphertext) = AesGcmWireFormat.decode(payload)
        val key = getExistingKey() ?: throw GeneralSecurityException("Credential key unavailable")
        val cipher = Cipher.getInstance(AesGcmWireFormat.TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(AesGcmWireFormat.TAG_BITS, iv))
        val plaintextBytes = cipher.doFinal(ciphertext)
        return String(plaintextBytes, StandardCharsets.UTF_8)
    }

    private fun getExistingKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return (ks.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "dev.expenselogger.email.imap_cred_key"
    }
}

/**
 * Pure-JVM AES-256-GCM cipher using the exact same wire format as [AndroidKeystoreCipher].
 * Used in Robolectric/JVM unit tests where the platform AndroidKeyStore provider is absent.
 */
internal class InMemoryAesGcmCipher(
    private val key: SecretKey = generateKey(),
    private val random: SecureRandom = SecureRandom(),
) : SecretCipher {

    override fun encrypt(plaintext: String): String {
        val iv = ByteArray(AesGcmWireFormat.IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance(AesGcmWireFormat.TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(AesGcmWireFormat.TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return AesGcmWireFormat.encode(iv, ciphertext)
    }

    override fun decrypt(payload: String): String {
        val (iv, ciphertext) = AesGcmWireFormat.decode(payload)
        val cipher = Cipher.getInstance(AesGcmWireFormat.TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(AesGcmWireFormat.TAG_BITS, iv))
        val plaintextBytes = cipher.doFinal(ciphertext)
        return String(plaintextBytes, StandardCharsets.UTF_8)
    }

    companion object {
        fun generateKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }
}

/**
 * Encrypted on-device storage for IMAP App Passwords, isolated in its own SharedPreferences file.
 * Relies on `android:allowBackup="false"` in `AndroidManifest.xml` so encrypted blobs never leave
 * the device via cloud backup.
 */
class CredentialStore(
    context: Context,
    private val cipher: SecretCipher = AndroidKeystoreCipher(),
) {
    private val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun putPassword(accountId: String, password: String) {
        require(accountId.isNotBlank()) { "accountId must not be blank" }
        val encrypted = cipher.encrypt(password)
        sp.edit(commit = true) { putString(keyFor(accountId), encrypted) }
    }

    /**
     * Returns the decrypted password, or null if absent or undecryptable (e.g. after key rotation
     * or corrupted prefs). Never throws raw crypto details containing sensitive material.
     */
    fun getPassword(accountId: String): String? {
        if (accountId.isBlank()) return null
        val payload = sp.getString(keyFor(accountId), null) ?: return null
        return runCatching { cipher.decrypt(payload) }.getOrNull()
    }

    fun hasPassword(accountId: String): Boolean =
        accountId.isNotBlank() && sp.contains(keyFor(accountId))

    fun removePassword(accountId: String) {
        if (accountId.isBlank()) return
        sp.edit(commit = true) { remove(keyFor(accountId)) }
    }

    fun clearAll() {
        sp.edit(commit = true) { clear() }
    }

    private fun keyFor(accountId: String): String = "cred_$accountId"

    companion object {
        const val PREFS_NAME = "email_credentials"
    }
}
