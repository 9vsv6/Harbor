package app.harbor.android.data

import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** PC profile/profile-media.tsx -> lib/nuvio/nuvio-profiles.ts updateNuvioProfile.
 * Pull the full roster before pushing so avatar changes preserve every other slot and setting.
 */
internal suspend fun Repository.syncProfileAvatarToNuvio(avatar: String?) {
    if (accounts.shared.value.provider != "nuvio") return
    val actor = ProfileAccount(this)
    val profileId = loadedProfileId
    val userId = accounts.nuvio.value.session?.userId ?: error("Sign in to Nuvio to sync your photo.")
    val slot = accounts.nuvioSlot.value
    // Reuse the existing renewal path before issuing the profile RPCs.
    accounts.refreshNuvioProfiles()
    val session = accounts.nuvio.value.session?.takeIf { it.userId == userId } ?: error("Your Nuvio account changed. Try again.")
    fun assertCurrent() {
        actor.assertCurrent()
        check(loadedProfileId == profileId && accounts.shared.value.provider == "nuvio" &&
            accounts.nuvio.value.session?.userId == userId && accounts.nuvioSlot.value == slot) { "Your Nuvio profile changed. Try again." }
    }
    suspend fun call(path: String, body: JsonObject): String {
        assertCurrent()
        val result = Net.call(Request.Builder().url(Nuvio.API + path)
            // Nuvio's shipped public anon client key (same as data/Nuvio.kt), never an account credential.
            .header("apikey", "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiIsImlzcyI6InN1cGFiYXNlIiwiaWF0IjoxNzgxNTIxMzQ2LCJleHAiOjE5MzkyMDEzNDZ9.tmQaj682pwzehpqlgCDMnySOqiUvpgRbrE43T4VJpDI")
            .header("Authorization", "Bearer ${session.accessToken}")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build())
        assertCurrent()
        return result
    }
    val rows = Net.json.parseToJsonElement(call("/rest/v1/rpc/sync_pull_profiles", buildJsonObject {})) as? JsonArray
        ?: error("Could not load Nuvio profiles. Your Harbor photo was saved; try syncing it again.")
    check(rows.any { (it as? JsonObject)?.text("profile_index") == slot.toString() }) { "Could not find your Nuvio profile." }
    val payloads = JsonArray(rows.map { value ->
        val row = value as? JsonObject ?: error("Could not read Nuvio profiles.")
        buildJsonObject {
            listOf("profile_index", "name", "avatar_color_hex", "uses_primary_addons", "uses_primary_plugins", "avatar_id", "avatar_url",
                "profile_background_id", "profile_background_url", "pin_enabled").forEach { key -> row[key]?.let { put(key, it) } }
            if (row.text("profile_index") == slot.toString()) {
                put("avatar_id", JsonNull); put("avatar_url", avatar?.let(::JsonPrimitive) ?: JsonNull)
            }
        }
    })
    val body = buildJsonObject {
        put("p_client_max_profiles", 6); put("p_profiles", payloads); put("p_origin_client_id", accounts.shared.value.nuvioClientId)
    }
    try {
        call("/rest/v1/rpc/sync_push_profiles", body)
    } catch (e: Net.HttpError) {
        if (e.code != 400 && e.code != 404) throw e
        call("/rest/v1/rpc/sync_push_profiles", JsonObject(body - "p_origin_client_id"))
    }
    assertCurrent()
    accounts.refreshNuvioProfiles()
}
