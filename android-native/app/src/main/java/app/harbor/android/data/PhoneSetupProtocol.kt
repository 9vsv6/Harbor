package app.harbor.android.data

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object PhoneSetupProtocol {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val random = SecureRandom()

    fun mintCode() = buildString(12) { repeat(12) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    fun normalize(code: String) = code.uppercase().filter { it in '0'..'9' || it in 'A'..'Z' }
        .replace('O', '0').replace('I', '1').replace('L', '1')

    fun validCode(code: String) = code.length == 12 && code.all { it in ALPHABET }

    /** The TV advertises an RFC 1918 IPv4 address. Reject alternate forms and URL syntax. */
    fun isPrivateAddress(host: String): Boolean {
        val parts = host.split('.', limit = 5)
        if (parts.size != 4) return false
        val (a, b) = parts.map {
            val value = it.toIntOrNull() ?: return false
            if (value !in 0..255 || value.toString() != it) return false
            value
        }
        return a == 10 || a == 172 && b in 16..31 || a == 192 && b == 168
    }

    fun seal(plain: ByteArray, code: String): JsonObject {
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val data = cipher(Cipher.ENCRYPT_MODE, code, salt, iv).doFinal(plain)
        val base64 = Base64.getEncoder()
        return buildJsonObject {
            put("v", 1)
            put("s", base64.encodeToString(salt))
            put("i", base64.encodeToString(iv))
            put("d", base64.encodeToString(data))
        }
    }

    class Envelope private constructor(private val salt: ByteArray, private val iv: ByteArray, private val data: ByteArray) {
        fun open(code: String): String = cipher(Cipher.DECRYPT_MODE, code, salt, iv).doFinal(data).decodeToString()

        companion object {
            fun parse(sealed: JsonObject): Envelope {
                require(sealed["v"] == JsonPrimitive(1))
                fun field(name: String) = (sealed[name] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("Missing field")
                val base64 = Base64.getDecoder()
                val salt = base64.decode(field("s").also { require(it.length == 24) })
                val iv = base64.decode(field("i").also { require(it.length == 16) })
                require(salt.size == 16 && iv.size == 12)
                val data = base64.decode(field("d"))
                require(data.size >= 16)
                return Envelope(salt, iv, data)
            }
        }
    }

    private fun cipher(mode: Int, code: String, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(code.toCharArray(), salt, 120_000, 256)
        val key = try {
            SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(128, iv)) }
    }
}

internal class PhoneSetupAttempts(private val deadline: Long) {
    var lockedOut = false
        private set
    private var failed = 0
    private var claimed = false

    fun isExpired(now: Long) = now >= deadline
    fun canAttempt(now: Long) = !claimed && !lockedOut && !isExpired(now)

    fun recordFailure() {
        if (++failed >= 8) lockedOut = true
    }

    fun claim(now: Long): Boolean {
        if (!canAttempt(now)) return false
        claimed = true
        return true
    }
}
