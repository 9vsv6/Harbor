package app.harbor.android.data.together

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The room this device was in, to come back to after Harbor closed. */
data class SavedRoom(val relayUrl: String, val room: String, val at: Long)

/** Watch Together's choices as the pages show them. The Cloudflare token itself is never in here. */
data class TogetherSettings(
    /** Where new rooms open; empty until a relay is chosen. */
    val relayUrl: String = "",
    /** The relay Harbor put on the user's own Cloudflare account. */
    val deployedUrl: String = "",
    val name: String = "",
    val options: RoomOptions = RoomOptions(),
)

/**
 * Watch Together on this device. Kept in a file of its own, not in the app's settings: those are
 * exported in backups and synced between devices, and a Cloudflare token must never leave this one.
 */
internal class TogetherStore(context: Context) {
    private val prefs = context.getSharedPreferences("harbor-relay", Context.MODE_PRIVATE)

    val clientId: String = prefs.getString("clientId", null)
        ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString("clientId", it).apply() }

    /** "Guest 4821", the same one each time, until a name is typed. */
    val guestName: String = "Guest ${1000 + (clientId.hashCode() and 0x7fffffff) % 9000}"

    fun read() = TogetherSettings(
        relayUrl = Relay.migrated(prefs.getString("relayUrl", null).orEmpty()),
        deployedUrl = prefs.getString("deployedUrl", null).orEmpty(),
        name = prefs.getString("name", null).orEmpty(),
        options = RoomOptions(
            guestsPick = prefs.getBoolean("guestsPick", false),
            autoStart = prefs.getBoolean("autoStart", false),
            hostOnly = prefs.getBoolean("hostOnly", false),
            dropPolicy = DropPolicy.of(prefs.getString("dropPolicy", null)),
        ),
    )

    fun write(s: TogetherSettings) = prefs.edit()
        .putString("relayUrl", s.relayUrl).putString("deployedUrl", s.deployedUrl).putString("name", s.name)
        .putBoolean("guestsPick", s.options.guestsPick).putBoolean("autoStart", s.options.autoStart)
        .putBoolean("hostOnly", s.options.hostOnly).putString("dropPolicy", s.options.dropPolicy.wire).apply()

    var room: SavedRoom?
        get() = prefs.getString("room", null)?.let { SavedRoom(prefs.getString("roomRelay", null).orEmpty(), it, prefs.getLong("roomAt", 0)) }
        set(value) = prefs.edit().apply {
            if (value == null) remove("room").remove("roomRelay").remove("roomAt")
            else putString("room", value.room).putString("roomRelay", value.relayUrl).putLong("roomAt", value.at)
        }.apply()

    /** The Cloudflare account a relay was put on, with the token that did it (to redeploy or stop it). */
    val account: String? get() = prefs.getString("cfAccount", null)

    /** Locked with a key that stays in the phone's keystore. Null when there is none, or its key is gone. */
    fun token(): String? = prefs.getString("cfToken", null)?.let { saved ->
        runCatching {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        }.getOrNull()
    }

    /** Where the keystore doesn't work the token isn't kept at all: Redeploy and Stop then ask for it again. */
    fun saveAccount(accountId: String, token: String) {
        val locked = runCatching {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            Base64.encodeToString(cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }.getOrNull()
        prefs.edit().putString("cfAccount", accountId).putString("cfToken", locked).apply()
    }

    fun forgetAccount() = prefs.edit().remove("cfAccount").remove("cfToken").apply()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }

    private companion object {
        const val ALIAS = "harbor-relay-token"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
