package app.repulse.core.sync

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class SyncProtocolException(message: String) : IOException(message)

object Crypto {
    private val random = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    fun newKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    fun decodePublicKey(encoded: ByteArray): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(encoded))

    fun ecdh(private: PrivateKey, public: PublicKey): ByteArray =
        KeyAgreement.getInstance("ECDH").run {
            init(private)
            doPhase(public, true)
            generateSecret()
        }

    fun sha256(vararg parts: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").run {
            parts.forEach { update(it) }
            digest()
        }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }

    /** HKDF-SHA256 (RFC 5869) producing 32 bytes. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String): ByteArray {
        // RFC 5869: an absent salt is a string of HashLen zeros.
        val prk = hmac(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        return hmac(prk, info.toByteArray() + byteArrayOf(1))
    }

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    fun unb64(text: String): ByteArray = Base64.getDecoder().decode(text)
}

/** Length-prefixed frames over a stream. */
class FramedStream(input: InputStream, output: OutputStream) {
    private val input = DataInputStream(input)
    private val output = DataOutputStream(output)

    fun write(bytes: ByteArray) = synchronized(output) {
        output.writeInt(bytes.size)
        output.write(bytes)
        output.flush()
    }

    fun read(): ByteArray {
        val length = input.readInt()
        if (length < 0 || length > MAX_FRAME_BYTES) throw SyncProtocolException("Frame too large")
        return ByteArray(length).also { input.readFully(it) }
    }

    fun writeText(text: String) = write(text.toByteArray(Charsets.UTF_8))
    fun readText(): String = read().toString(Charsets.UTF_8)
}

/**
 * AES-256-GCM over a [FramedStream]. Each direction uses its own key and a strictly increasing
 * counter as the nonce, so frames can't be replayed, reordered or reflected within a session; a
 * fresh session key per connection stops replay across connections.
 */
/** A two-way stream of sync messages, over either link. */
interface SyncChannel {
    fun send(message: SyncMessage)
    fun receive(): SyncMessage
}

/**
 * Messages as plain JSON frames. Only for the Wear OS Data Layer, which already limits the link
 * to the same app (package and signing key) on the user's paired phone and watch and encrypts it.
 */
class PlainChannel(private val io: FramedStream) : SyncChannel {
    override fun send(message: SyncMessage) = synchronized(this) {
        io.writeText(SyncJson.encodeToString(SyncMessage.serializer(), message))
    }

    override fun receive(): SyncMessage = SyncJson.decodeFromString(SyncMessage.serializer(), io.readText())
}

class SecureChannel(private val io: FramedStream, sessionKey: ByteArray, isClient: Boolean) : SyncChannel {
    private val sendKey = SecretKeySpec(Crypto.hkdf(sessionKey, ByteArray(0), if (isClient) "c2s" else "s2c"), "AES")
    private val receiveKey = SecretKeySpec(Crypto.hkdf(sessionKey, ByteArray(0), if (isClient) "s2c" else "c2s"), "AES")
    private var sendCounter = 0L
    private var receiveCounter = 0L

    private fun nonce(counter: Long) = ByteBuffer.allocate(12).putInt(0).putLong(counter).array()

    override fun send(message: SyncMessage) = synchronized(this) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, sendKey, GCMParameterSpec(128, nonce(sendCounter++)))
        io.write(cipher.doFinal(SyncJson.encodeToString(SyncMessage.serializer(), message).toByteArray(Charsets.UTF_8)))
    }

    override fun receive(): SyncMessage {
        val frame = io.read()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, receiveKey, GCMParameterSpec(128, nonce(receiveCounter++)))
        val plain = try {
            cipher.doFinal(frame)
        } catch (e: Exception) {
            throw SyncProtocolException("Message failed authentication")
        }
        return SyncJson.decodeFromString(SyncMessage.serializer(), plain.toString(Charsets.UTF_8))
    }
}

data class PeerInfo(val installationId: String, val deviceName: String)

/** A pairing in progress: both screens show [code]; the key is saved only after both confirm. */
class PendingPairing(val code: String, val pairKey: ByteArray, val peer: PeerInfo, val channel: SecureChannel)

object Handshake {
    private const val NONCE_BYTES = 16

    /** Six digits both devices display; equal only if no one is in the middle. */
    fun comparisonCode(serverPublic: ByteArray, clientPublic: ByteArray, serverNonce: ByteArray, clientNonce: ByteArray): String {
        val digest = Crypto.sha256("repulse-pair-v1".toByteArray(), serverPublic, clientPublic, serverNonce, clientNonce)
        val value = (ByteBuffer.wrap(digest).int.toLong() and 0x7fffffff) % 1_000_000
        return value.toString().padStart(6, '0')
    }

    private fun pairKey(shared: ByteArray, serverPublic: ByteArray, clientPublic: ByteArray, serverNonce: ByteArray, clientNonce: ByteArray) =
        Crypto.hkdf(shared, Crypto.sha256(serverPublic, clientPublic, serverNonce, clientNonce), "repulse-pair-key-v1")

    private fun sessionKey(pairKey: ByteArray, clientNonce: ByteArray, serverNonce: ByteArray) =
        Crypto.hkdf(pairKey, clientNonce + serverNonce, "repulse-session-v1")

    fun readClientHello(io: FramedStream): ClientHello = SyncJson.decodeFromString(ClientHello.serializer(), io.readText())

    private fun reject(io: FramedStream, me: PeerInfo, reason: String): Nothing {
        io.writeText(SyncJson.encodeToString(ServerHello.serializer(), ServerHello(false, reason, me.installationId, me.deviceName, PROTOCOL_VERSION, "")))
        throw SyncProtocolException(reason)
    }

    private fun checkProtocol(version: Int) {
        if (version != PROTOCOL_VERSION) throw SyncProtocolException("Update REPULSE on both devices (sync version $version vs $PROTOCOL_VERSION)")
    }

    // ---- Watch side ----

    fun clientPair(io: FramedStream, me: PeerInfo): PendingPairing {
        val keys = Crypto.newKeyPair()
        val myPublic = keys.public.encoded
        val myNonce = Crypto.randomBytes(NONCE_BYTES)
        io.writeText(SyncJson.encodeToString(ClientHello.serializer(), ClientHello(Modes.PAIR, me.installationId, me.deviceName, PROTOCOL_VERSION, Crypto.b64(myNonce), Crypto.b64(myPublic))))
        val reply = SyncJson.decodeFromString(ServerHello.serializer(), io.readText())
        if (!reply.accepted) throw SyncProtocolException(reply.reason ?: "The phone declined pairing")
        checkProtocol(reply.protocol)
        val serverPublic = Crypto.unb64(reply.publicKey ?: throw SyncProtocolException("Missing key"))
        val serverNonce = Crypto.unb64(reply.nonce)
        val shared = Crypto.ecdh(keys.private, Crypto.decodePublicKey(serverPublic))
        val key = pairKey(shared, serverPublic, myPublic, serverNonce, myNonce)
        val code = comparisonCode(serverPublic, myPublic, serverNonce, myNonce)
        return PendingPairing(code, key, PeerInfo(reply.installationId, reply.deviceName), SecureChannel(io, sessionKey(key, myNonce, serverNonce), isClient = true))
    }

    fun clientSync(io: FramedStream, me: PeerInfo, pairKey: ByteArray, expectedPeerId: String): SecureChannel {
        val myNonce = Crypto.randomBytes(NONCE_BYTES)
        io.writeText(SyncJson.encodeToString(ClientHello.serializer(), ClientHello(Modes.SYNC, me.installationId, me.deviceName, PROTOCOL_VERSION, Crypto.b64(myNonce))))
        val reply = SyncJson.decodeFromString(ServerHello.serializer(), io.readText())
        if (!reply.accepted) throw SyncProtocolException(reply.reason ?: "The phone declined sync")
        checkProtocol(reply.protocol)
        if (reply.installationId != expectedPeerId) throw SyncProtocolException("Found a different phone")
        val channel = SecureChannel(io, sessionKey(pairKey, myNonce, Crypto.unb64(reply.nonce)), isClient = true)
        // Proves we hold the key; the phone drops the connection if this fails to decrypt.
        channel.send(Ping)
        return channel
    }

    // ---- Phone side ----

    fun serverPair(io: FramedStream, hello: ClientHello, me: PeerInfo, accepting: Boolean): PendingPairing {
        if (!accepting) reject(io, me, "Open Watch sync on the phone and tap Pair a watch")
        if (hello.protocol != PROTOCOL_VERSION) reject(io, me, "Update REPULSE on both devices")
        val clientPublic = Crypto.unb64(hello.publicKey ?: reject(io, me, "Missing key"))
        val clientNonce = Crypto.unb64(hello.nonce)
        val keys = Crypto.newKeyPair()
        val myPublic = keys.public.encoded
        val myNonce = Crypto.randomBytes(NONCE_BYTES)
        io.writeText(SyncJson.encodeToString(ServerHello.serializer(), ServerHello(true, null, me.installationId, me.deviceName, PROTOCOL_VERSION, Crypto.b64(myNonce), Crypto.b64(myPublic))))
        val shared = Crypto.ecdh(keys.private, Crypto.decodePublicKey(clientPublic))
        val key = pairKey(shared, myPublic, clientPublic, myNonce, clientNonce)
        val code = comparisonCode(myPublic, clientPublic, myNonce, clientNonce)
        return PendingPairing(code, key, PeerInfo(hello.installationId, hello.deviceName), SecureChannel(io, sessionKey(key, clientNonce, myNonce), isClient = false))
    }

    fun serverSync(io: FramedStream, hello: ClientHello, me: PeerInfo, pairKey: ByteArray?, pairedPeerId: String?): SecureChannel {
        if (pairKey == null || pairedPeerId == null) reject(io, me, "This phone isn't paired with a watch")
        if (hello.installationId != pairedPeerId) reject(io, me, "This phone is paired with a different watch")
        if (hello.protocol != PROTOCOL_VERSION) reject(io, me, "Update REPULSE on both devices")
        val myNonce = Crypto.randomBytes(NONCE_BYTES)
        io.writeText(SyncJson.encodeToString(ServerHello.serializer(), ServerHello(true, null, me.installationId, me.deviceName, PROTOCOL_VERSION, Crypto.b64(myNonce))))
        val channel = SecureChannel(io, sessionKey(pairKey, Crypto.unb64(hello.nonce), myNonce), isClient = false)
        if (channel.receive() != Ping) throw SyncProtocolException("Unexpected first message")
        return channel
    }
}
