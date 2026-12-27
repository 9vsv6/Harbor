package app.harbor.android.data.devices

import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The key agreement and proofs of Harbor PC's lib/devices/key-agreement.ts and device-key.ts, byte for byte. */
object DeviceCrypto {
    private val random = SecureRandom()
    private val PUBLIC = Regex("^04[0-9a-f]{128}$")
    private val TOKEN = Regex("^[0-9A-Za-z._~+/=-]{8,64}$")
    private val HEX32 = Regex("^[0-9a-f]{32}$")
    private val HEX64 = Regex("^[0-9a-f]{64}$")

    /** An uncompressed P-256 point in hex, with the private key as PKCS#8. */
    class Pair(val privateKey: ByteArray, val publicKey: String)

    fun hex(bytes: ByteArray): String = bytes.toByteString().hex()

    fun unhex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    fun randomHex(bytes: Int): String = hex(ByteArray(bytes).also(random::nextBytes))

    fun isPublicKey(value: String?): Boolean = value != null && PUBLIC.matches(value)

    fun validToken(value: String?): Boolean = value != null && TOKEN.matches(value)

    fun validChallenge(value: String?): Boolean = value != null && HEX32.matches(value)

    fun validHash(value: String?): Boolean = value != null && HEX64.matches(value)

    fun sha256(text: String): String = hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

    fun sameSecret(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    fun newPair(): Pair {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()
        val point = (pair.public as ECPublicKey).w
        return Pair(pair.private.encoded, "04" + fixed(point.affineX) + fixed(point.affineY))
    }

    private fun fixed(value: BigInteger): String = value.toString(16).padStart(64, '0')

    private val curve: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
    }

    private fun onCurve(x: BigInteger, y: BigInteger): Boolean {
        val p = (curve.curve.field as ECFieldFp).p
        if (x >= p || y >= p) return false
        return y.multiply(y).mod(p) == x.pow(3).add(curve.curve.a.multiply(x)).add(curve.curve.b).mod(p)
    }

    /** The secret two keys agree on, hashed with what it is for. Null for a key that isn't one. */
    fun agree(privateKey: ByteArray, peer: String?, context: String): String? {
        if (peer == null || !isPublicKey(peer)) return null
        return runCatching {
            val x = BigInteger(peer.substring(2, 66), 16)
            val y = BigInteger(peer.substring(66), 16)
            if (!onCurve(x, y)) return null
            val keys = KeyFactory.getInstance("EC")
            val mine: PrivateKey = keys.generatePrivate(PKCS8EncodedKeySpec(privateKey))
            val secret = KeyAgreement.getInstance("ECDH").run {
                init(mine)
                doPhase(keys.generatePublic(ECPublicKeySpec(ECPoint(x, y), curve)), true)
                generateSecret()
            }
            val padded = ByteArray((32 - secret.size).coerceAtLeast(0)) + secret
            hex(MessageDigest.getInstance("SHA-256").digest(padded + context.toByteArray()))
        }.getOrNull()
    }

    /** HMAC-SHA256 as hex; the key is hex too. */
    fun sign(keyHex: String, message: String): String = hex(
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(unhex(keyHex), "HmacSHA256")) }.doFinal(message.toByteArray()),
    )

    const val PAIR_CODE = "harbor-pair-code-v1"

    /** What the device that typed the code sends instead of the code. */
    fun codeProof(secret: String, code: String): String = sign(secret, "code|$code")

    /** The pairing token both devices work out once the code was right. */
    fun codeToken(secret: String, code: String): String = sign(secret, "token|$code").take(48)

    /** The pairing token two devices of one account agree on; the account only ever holds public keys. */
    fun accountToken(privateKey: ByteArray, selfId: String, peerId: String, peerKey: String): String? =
        agree(privateKey, peerKey, "harbor-pair-v1|" + listOf(selfId, peerId).sorted().joinToString("|"))?.take(48)

    /** Shows that the sender of a "Play on" command holds the pairing token, without sending it. */
    fun playOnProof(tokenHash: String, challenge: String, id: String, command: String): String =
        sign(tokenHash, "harbor-play-on-v1|$challenge|$id|$command")

    fun seal(key: ByteArray, plain: ByteArray, aad: String): kotlin.Pair<String, String> {
        val iv = ByteArray(12).also(random::nextBytes)
        val data = cipher(Cipher.ENCRYPT_MODE, key, iv, aad).doFinal(plain)
        return iv.toByteString().base64() to data.toByteString().base64()
    }

    fun open(key: ByteArray, iv: String, data: String, aad: String): ByteArray {
        val nonce = iv.decodeBase64()?.toByteArray()?.takeIf { it.size == 12 } ?: error("frame")
        val bytes = data.decodeBase64()?.toByteArray() ?: error("frame")
        return cipher(Cipher.DECRYPT_MODE, key, nonce, aad).doFinal(bytes)
    }

    private fun cipher(mode: Int, key: ByteArray, iv: ByteArray, aad: String) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        updateAAD(aad.toByteArray())
    }

    // Digits and capitals without I, L and O, which normalizeCode folds into 1 and 0.
    private const val CODE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val CODE_LENGTH = 8

    fun newCode(): String = String(CharArray(CODE_LENGTH) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })

    fun normalizeCode(input: String): String =
        input.uppercase(java.util.Locale.ROOT).filter { it in '0'..'9' || it in 'A'..'Z' }.replace('O', '0').replace('I', '1').replace('L', '1')
}
