package app.harbor.android.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** PC: profile-password.ts / nuvio-profiles.ts salted PIN cache. Never retain plaintext PINs. */
object ProfilePins {
    fun hash(pin: String): String {
        require(Regex("[0-9]{4}").matches(pin)) { "Enter a 4-digit PIN." }
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val digest = derive(pin, salt)
        return java.util.Base64.getEncoder().encodeToString(salt) + ":" + java.util.Base64.getEncoder().encodeToString(digest)
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(javax.crypto.spec.PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)).encoded

    fun verify(pin: String, hash: String?): Boolean = hash == null || runCatching {
        val parts = hash.split(':')
        java.security.MessageDigest.isEqual(derive(pin, java.util.Base64.getDecoder().decode(parts[0])), java.util.Base64.getDecoder().decode(parts[1]))
    }.getOrDefault(false)
}

/** PC: nuvio-profiles.ts noteNuvioPinFailure (5 failures, exponential 30-second cooldown). */
internal object ProfilePinAttempts {
    private data class Attempts(val failures: Int, val blockedUntil: Long)
    private val attempts = mutableMapOf<String, Attempts>()
    private val mutex = Mutex()
    suspend fun verify(key: String, block: suspend () -> Unit) = mutex.withLock {
        val now = android.os.SystemClock.elapsedRealtime()
        val before = attempts[key] ?: Attempts(0, 0)
        check(now >= before.blockedUntil) { "Too many attempts. Try again in ${(before.blockedUntil - now + 999) / 1000}s." }
        try { block(); attempts.remove(key); Unit }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (e: Exception) {
            val failures = before.failures + 1
            attempts[key] = Attempts(failures, if (failures % 5 == 0) now + 30_000L * (1 shl (failures / 5 - 1).coerceAtMost(3)) else 0)
            throw e
        }
    }
}

