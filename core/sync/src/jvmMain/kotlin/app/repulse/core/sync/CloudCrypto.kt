package app.repulse.core.sync

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The keys a phone derives from the shared sync secret (see [CloudSync]). */
class CloudKeys(secret: ByteArray) {
    init { require(secret.size == CloudSync.SECRET_BYTES) }

    val group: String = CloudSync.groupId(hmac(secret, CloudSync.GROUP_LABEL))
    val token: String = CloudSync.hex(hmac(secret, CloudSync.AUTH_LABEL))
    private val enc = hmac(secret, CloudSync.ENC_LABEL)

    fun seal(plain: ByteArray, device: String, nonce: ByteArray = ByteArray(12).also { random.nextBytes(it) }): ByteArray {
        require(nonce.size == 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(enc, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(CloudSync.aad(group, device))
        return byteArrayOf(CloudSync.BLOB_VERSION) + nonce + cipher.doFinal(plain)
    }

    /** Null when the blob isn't ours, was changed, or was made for another device. */
    fun open(blob: ByteArray, device: String): ByteArray? {
        if (blob.size < 1 + 12 + 16 || blob[0] != CloudSync.BLOB_VERSION) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(enc, "AES"), GCMParameterSpec(128, blob, 1, 12))
            cipher.updateAAD(CloudSync.aad(group, device))
            cipher.doFinal(blob, 13, blob.size - 13)
        }.getOrNull()
    }

    companion object {
        private val random = SecureRandom()

        fun newSecret(): ByteArray = ByteArray(CloudSync.SECRET_BYTES).also { random.nextBytes(it) }

        fun newDeviceId(): String = CloudSync.hex(ByteArray(8).also { random.nextBytes(it) })

        private fun hmac(key: ByteArray, label: String): ByteArray =
            Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(label.encodeToByteArray()) }
    }
}
