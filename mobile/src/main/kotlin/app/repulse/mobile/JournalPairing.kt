package app.repulse.mobile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores a 32-byte secret as AES-GCM ciphertext in private no-backup storage, under a key in the
 * Android Keystore. Used for NutriJournal pairing and the phone-to-phone sync key.
 */
internal class JournalPairing(
    context: Context,
    fileName: String = "nj-pairing.bin",
    private val alias: String = ALIAS,
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, fileName))
    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        val existing = keystore().getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    fun exists(): Boolean = file.baseFile.exists()

    fun load(): ByteArray? {
        if (!exists()) return null
        val bytes = file.readFully()
        require(bytes.size == 60)
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            doFinal(bytes, 12, bytes.size - 12)
        }
    }

    fun save(secret: ByteArray) {
        val bytes = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, key(true))
            check(iv.size == 12)
            iv + doFinal(secret)
        }
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
    }

    fun disconnect() {
        file.delete()
        keystore().deleteEntry(alias)
    }

    private companion object { const val ALIAS = "repulse-nutrijournal-pairing-v1" }
}
