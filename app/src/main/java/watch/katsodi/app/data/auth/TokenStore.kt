package watch.katsodi.app.data.auth

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where the refresh token lives between app runs. */
interface TokenStore {
    /** false when secure storage cannot be used: the session then stays in memory only. */
    val available: Boolean
    fun read(): String?
    fun write(token: String)
    fun clear()
}

/**
 * The refresh token, encrypted with an Android Keystore AES-GCM key, in an
 * app-private file excluded from backups (res/xml/data_extraction_rules.xml).
 * The access token is never stored.
 */
class KeystoreTokenStore(context: Context) : TokenStore {
    private val file = File(context.filesDir, "session/refresh.bin")

    override val available: Boolean = try {
        key()
        true
    } catch (_: Exception) {
        false
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false)
            .apply { if (Build.VERSION.SDK_INT >= 28) setUnlockedDeviceRequired(true) }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    override fun read(): String? {
        if (!available || !file.isFile || file.length() > 4096) return null
        return try {
            val data = file.readBytes()
            val ivLength = data[0].toInt()
            if (ivLength !in 12..16 || data.size <= 1 + ivLength) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 1, ivLength))
            String(cipher.doFinal(data, 1 + ivLength, data.size - 1 - ivLength), Charsets.UTF_8)
                .takeIf { it.isNotEmpty() && it.length <= 1024 }
        } catch (_: Exception) {
            // Unreadable (key reset, tampered file): the stored session is over.
            clear()
            null
        }
    }

    override fun write(token: String) {
        if (!available) return
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv
            file.parentFile?.mkdirs()
            val temporary = File(file.parentFile, "refresh.tmp")
            temporary.writeBytes(byteArrayOf(iv.size.toByte()) + iv + encrypted)
            if (!temporary.renameTo(file)) {
                file.delete()
                temporary.renameTo(file)
            }
        } catch (_: Exception) {
            clear()
        }
    }

    override fun clear() {
        file.delete()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "katsodi.session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/** Memory only (tests, or when the keystore is unavailable). */
class MemoryTokenStore(override val available: Boolean = true) : TokenStore {
    private var token: String? = null
    override fun read(): String? = token
    override fun write(token: String) {
        this.token = token
    }

    override fun clear() {
        token = null
    }
}
