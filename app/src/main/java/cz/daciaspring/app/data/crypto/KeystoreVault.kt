package cz.daciaspring.app.data.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class AccountSecrets(
    val loginToken: String? = null,
    val personId: String? = null,
    val gmid: String? = null,
    val ucid: String? = null,
    val cachedJwt: String? = null,
    val jwtExpiresAtEpochSec: Long = 0L
)

interface SecretVault {
    fun saveSecrets(accountLocalId: String, secrets: AccountSecrets)
    fun loadSecrets(accountLocalId: String): AccountSecrets?
    fun deleteSecrets(accountLocalId: String)
}

/**
 * Encrypts per-account credentials (Gigya login_token, device_ids gmid/ucid, JWT)
 * using an Android Keystore AES-256-GCM key. Account passwords are never stored.
 */
class AndroidKeystoreVault(context: Context) : SecretVault {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    override fun saveSecrets(accountLocalId: String, secrets: AccountSecrets) {
        val plainBytes = json.encodeToString(secrets).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainBytes)

        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)

        val encoded = Base64.getEncoder().encodeToString(combined)
        prefs.edit().putString(keyFor(accountLocalId), encoded).apply()
    }

    @Synchronized
    override fun loadSecrets(accountLocalId: String): AccountSecrets? {
        val encoded = prefs.getString(keyFor(accountLocalId), null) ?: return null
        return try {
            val combined = Base64.getDecoder().decode(encoded)
            if (combined.size < 2) return null
            val ivLen = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLen) return null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val encrypted = combined.copyOfRange(1 + ivLen, combined.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainBytes = cipher.doFinal(encrypted)
            json.decodeFromString<AccountSecrets>(String(plainBytes, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    override fun deleteSecrets(accountLocalId: String) {
        prefs.edit().remove(keyFor(accountLocalId)).apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun keyFor(accountLocalId: String): String = "acct_$accountLocalId"

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "spring_control_account_vault_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "spring_control_encrypted_vault"
    }
}
