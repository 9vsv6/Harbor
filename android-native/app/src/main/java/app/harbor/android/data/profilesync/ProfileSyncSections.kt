package app.harbor.android.data.profilesync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.ConcurrentHashMap

/**
 * Mirrors Harbor PC `src/lib/profile-sync/sections.ts`.
 *
 * This registry is the ALLOWLIST: nothing reaches the wire unless its section name appears in
 * `PROFILE_SECTIONS` or `ACCOUNT_SECTIONS` and an adapter has been registered for it.
 */
class ProfileSyncSections {
    private val profileSet = ProfileSyncTypes.PROFILE_SECTIONS.toSet()
    private val accountSet = ProfileSyncTypes.ACCOUNT_SECTIONS.toSet()
    private val registry = ConcurrentHashMap<String, SectionAdapter>()

    /**
     * `lists` and `collrows` must be applied before `home`; `profiles` first so syncIds exist.
     */
    private val applyOrder = listOf(
        "profiles",
        "lists",
        "mangalists",
        "collections",
        "collrows",
        "pinned",
        "catalogs",
        "services",
        "nav",
        "home",
        "anime",
        "manga",
        "detail",
        "page.movies",
        "page.shows",
        "page.kids",
        "page.discover",
        "watchedby",
    )

    fun isProfileSection(key: String): Boolean = key in profileSet

    fun isAccountSection(key: String): Boolean = key in accountSet

    fun isSectionKey(key: String): Boolean = isProfileSection(key) || isAccountSection(key)

    fun registerSection(key: String, adapter: SectionAdapter): Boolean {
        if (!isSectionKey(key)) return false
        registry[key] = adapter
        return true
    }

    fun registerSections(entries: Map<String, SectionAdapter>): List<String> {
        val rejected = mutableListOf<String>()
        for ((key, adapter) in entries) {
            if (!registerSection(key, adapter)) rejected += key
        }
        return rejected
    }

    fun unregisterSection(key: String) {
        registry.remove(key)
    }

    fun sectionAdapter(key: String): SectionAdapter? = registry[key]

    fun registeredProfileSections(): List<String> =
        ProfileSyncTypes.PROFILE_SECTIONS.filter { registry.containsKey(it) }

    fun registeredAccountSections(): List<String> =
        ProfileSyncTypes.ACCOUNT_SECTIONS.filter { registry.containsKey(it) }

    fun applyRank(key: String): Int {
        val index = applyOrder.indexOf(key)
        return if (index < 0) applyOrder.size else index
    }

    fun docKey(section: String, syncId: String): String =
        "${if (isAccountSection(section)) ProfileSyncTypes.ACCOUNT_SCOPE else syncId}:$section"

    data class ParsedDocKey(val scope: String, val section: String)

    fun parseDocKey(key: String): ParsedDocKey? {
        val cut = key.lastIndexOf(':')
        if (cut <= 0 || cut == key.length - 1) return null
        val scope = key.substring(0, cut)
        val section = key.substring(cut + 1)
        if (!isSectionKey(section)) return null
        if (isAccountSection(section) != (scope == ProfileSyncTypes.ACCOUNT_SCOPE)) return null
        return ParsedDocKey(scope, section)
    }

    /**
     * EMPTY IS NEVER A VALUE. A section whose payload is structurally empty is omitted from
     * the push entirely; clearing a section takes an explicit `{ clear: true }` write.
     */
    fun isStructurallyEmpty(value: JsonElement?): Boolean {
        if (value == null || value is JsonNull) return true
        return when (value) {
            is JsonPrimitive -> value.isString && value.content.isEmpty()
            is JsonArray -> value.isEmpty()
            is JsonObject -> value.isEmpty() || value.values.all { isStructurallyEmpty(it) }
        }
    }
}
