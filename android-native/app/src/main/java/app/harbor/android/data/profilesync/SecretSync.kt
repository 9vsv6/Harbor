package app.harbor.android.data.profilesync

import app.harbor.android.data.AniList
import app.harbor.android.data.Mal
import app.harbor.android.data.Net
import app.harbor.android.data.Simkl
import app.harbor.android.data.StremioException
import app.harbor.android.data.Trakt
import app.harbor.android.data.TrackerAuth
import app.harbor.android.data.TrackerPolicy
import app.harbor.android.data.profilesync.ProfileSyncMerge.number
import app.harbor.android.data.profilesync.ProfileSyncMerge.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.Base64

/** The account's store for sign-ins and paid keys (PC `src/lib/account/secret-api.ts`). */
interface SecretRemote {
    /** Throws [SecretError]; nothing of a reply is ever put in a message or a log. */
    suspend fun postSecret(store: String, action: String, body: JsonObject, match: Long? = null): JsonObject
}

/** [status] 0: no answer. */
class SecretError(val status: Int) : IOException("Account sync unavailable")

enum class SignInService(val wire: String) {
    Trakt("trakt"), Mal("mal"), AniList("anilist"), Simkl("simkl");

    /** Harbor PC keeps one Trakt and one Simkl for the whole home: the primary profile's. */
    val home: Boolean get() = this == Trakt || this == Simkl
}

data class StremioSignIn(val authKey: String, val email: String)
data class StremioOwner(val id: String, val email: String)

/** The profile that is open, which is the only one whose sign-ins are touched. */
data class SecretProfile(
    val id: String,
    val primary: Boolean,
    /** Uses another profile's Stremio. */
    val sharesStremio: Boolean,
    /** Its Harbor account, and the primary profile's. A profile with an account of its own keeps its sign-ins to itself. */
    val account: String,
    val primaryAccount: String,
)

/** What [SecretSync] reads and writes of the app. The installs do nothing (false) once another profile is open. */
interface SecretHost {
    /** Null while nothing is loaded, or with Nuvio as the account provider. */
    fun profile(): SecretProfile?
    fun stremio(): StremioSignIn?
    /** Asks Stremio whose session it is; [StremioException] when it refuses it. */
    suspend fun stremioOwner(authKey: String): StremioOwner
    suspend fun installStremio(profileId: String, session: StremioSignIn): Boolean
    fun tracker(service: SignInService): TrackerAuth?
    /** Replaces the sign-in while it still is [was]. */
    fun installTracker(profileId: String, service: SignInService, was: TrackerAuth?, next: TrackerAuth): Boolean
    /** Every debrid key under PC's name for it, "" where there is none. */
    fun paidKeys(): Map<String, String>
    fun writePaidKeys(patch: Map<String, String>)
}

/** What is remembered of a sign-in: whose it is and which copy of the account's it matches (secret-edits.ts). */
@Serializable
data class SignInNote(
    val account: String? = null,
    val signedOut: Boolean = false,
    val refusedRevision: Long? = null,
    val refusedUserId: String? = null,
    val edited: Boolean = false,
    val revision: Long? = null,
    val renewed: Boolean = false,
    val restored: Boolean = false,
    /** A renewed sign-in whose profile was no longer open. The old one is spent, so it must not be lost. */
    val pending: TrackerAuth? = null,
)

@Serializable
data class PaidNote(val account: String? = null, val value: String? = null, val revision: Long? = null, val edit: String? = null)

/** Whether the account syncs these; null while unknown, or when the server doesn't offer it. */
data class SecretSwitches(val signIns: Boolean? = null, val paid: Boolean? = null)

/**
 * Brings the Stremio, Trakt, MyAnimeList, AniList and Simkl sign-ins along with the Harbor account and, only
 * when switched on, the debrid keys. Port of Harbor PC `src/lib/account/{secret-sync,stremio-sessions,
 * tracker-sessions,paid-keys}.ts`. Passwords are never sent: these are the services' own session tokens.
 */
class SecretSync(
    private val storage: ProfileSyncStorage,
    private val remote: SecretRemote,
    private val enabled: () -> Boolean,
    private val boundAccount: () -> String,
    private val syncIdFor: (String) -> String?,
    private val removedProfiles: () -> Set<String>,
    private val hostProvider: () -> SecretHost?,
    private val requestRun: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val waitMs: Long = 800,
) {
    companion object {
        private const val NOTE = "harbor.account."
        private const val STREMIO = "stremio"
        private const val SESSIONS = "stremio/sessions"
        private const val PAID = "paid-keys"
        private const val TRACKERS = "trackers"
        private const val MAX_KEY = 512
        private val paidNotes = MapSerializer(String.serializer(), PaidNote.serializer())

        private fun JsonObject.flag(name: String) = (this[name] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

        private fun clientOf(service: SignInService) = when (service) {
            SignInService.Trakt -> Trakt.HARBOR_CLIENT
            SignInService.Mal -> Mal.HARBOR_CLIENT
            SignInService.AniList -> AniList.HARBOR_CLIENT
            SignInService.Simkl -> Simkl.HARBOR_CLIENT
        }

        /** A sign-in made with somebody's own app key works only with that key, so it stays here. */
        private fun portable(service: SignInService, auth: TrackerAuth) = auth.clientId == clientOf(service) && auth.clientSecret.isNullOrBlank()

        /** AniList's token names its owner and its end, which PC needs and this app doesn't keep. */
        private fun claims(token: String): JsonObject? = runCatching {
            Net.json.parseToJsonElement(Base64.getUrlDecoder().decode(token.split('.')[1]).decodeToString()) as JsonObject
        }.getOrNull()

        /** The sign-in in PC's form, or null when it lacks something PC can't do without. */
        internal fun toWire(service: SignInService, auth: TrackerAuth, now: Long): JsonObject? {
            val token = auth.accessToken?.takeIf { it.isNotBlank() } ?: return null
            if (!portable(service, auth)) return null
            val user = auth.user?.takeIf { it.isNotBlank() }
            return buildJsonObject {
                put("accessToken", token)
                when (service) {
                    SignInService.Trakt -> {
                        put("refreshToken", auth.refreshToken?.takeIf { it.isNotBlank() } ?: return null)
                        put("createdAt", now / 1000)
                        put("expiresIn", ((auth.expiresAt - now) / 1000).coerceAtLeast(0))
                        put("username", user)
                    }
                    SignInService.Mal -> {
                        put("refreshToken", auth.refreshToken?.takeIf { it.isNotBlank() } ?: return null)
                        put("createdAt", now)
                        put("expiresAt", auth.expiresAt)
                        put("userName", user ?: return null)
                    }
                    SignInService.AniList -> {
                        val claims = claims(token)
                        val expires = auth.expiresAt.takeIf { it > 0 } ?: claims?.number("exp")?.times(1000) ?: return null
                        put("createdAt", auth.createdAt.takeIf { it > 0 } ?: now)
                        put("expiresAt", expires)
                        put("userName", user ?: return null)
                        put("userId", claims?.let { c -> c.text("sub")?.toLongOrNull() ?: c.number("sub") } ?: return null)
                        put("avatar", JsonNull)
                    }
                    SignInService.Simkl -> put("username", user)
                }
            }
        }

        internal fun fromWire(service: SignInService, session: JsonObject, now: Long): TrackerAuth? {
            val token = session.text("accessToken")?.takeIf { it.isNotBlank() } ?: return null
            val created = session.number("createdAt") ?: 0L
            val trakt = service == SignInService.Trakt
            return TrackerAuth(
                clientId = clientOf(service),
                accessToken = token,
                refreshToken = session.text("refreshToken"),
                expiresAt = if (trakt) (created + (session.number("expiresIn") ?: 0L)) * 1000 else session.number("expiresAt") ?: 0L,
                user = session.text(if (trakt || service == SignInService.Simkl) "username" else "userName"),
                createdAt = if (trakt) created * 1000 else created.takeIf { it > 0 } ?: now,
            )
        }
    }

    private class Row(val service: SignInService, val profile: String, val session: JsonObject, val revision: Long)

    /** Everything one run may rely on. [current] turns false when the account, the profile or the switch changes. */
    private inner class Scope(val host: SecretHost, val here: SecretProfile, val syncId: String) {
        val account get() = here.account
        fun current() = enabled() && host.profile() == here && boundAccount() == account && syncIdFor(here.id) == syncId
    }

    private fun scope(): Scope? {
        val host = hostProvider() ?: return null
        val here = host.profile() ?: return null
        if (!enabled() || here.account.isEmpty() || here.account != here.primaryAccount || here.account != boundAccount()) return null
        return Scope(host, here, syncIdFor(here.id) ?: return null)
    }

    private val running = Mutex()
    private val _switches = MutableStateFlow(SecretSwitches())
    val switches: StateFlow<SecretSwitches> = _switches.asStateFlow()

    @Volatile private var wantSignIns: Boolean? = null
    @Volatile private var wantPaid: Boolean? = null

    // ---- Notes ----

    private fun noteKey(profileId: String, kind: String) = NOTE + (if (kind == SignInService.Trakt.wire || kind == SignInService.Simkl.wire || kind == PAID) "home" else profileId) + "." + kind

    internal fun note(profileId: String, kind: String): SignInNote = storage.readJson(noteKey(profileId, kind), SignInNote.serializer(), SignInNote())
    private fun write(profileId: String, kind: String, note: SignInNote) = storage.writeJson(noteKey(profileId, kind), SignInNote.serializer(), note)
    private fun paid(profileId: String) = storage.readJson(noteKey(profileId, PAID), paidNotes, emptyMap())
    private fun writePaid(profileId: String, notes: Map<String, PaidNote>) = storage.writeJson(noteKey(profileId, PAID), paidNotes, notes)

    /** Whether the open profile's Stremio came from the account (setup skips that step then). */
    fun stremioRestored(): Boolean = hostProvider()?.let { host -> host.profile()?.let { note(it.id, STREMIO).restored && host.stremio() != null } } == true

    // ---- Changes made by hand ----

    /** Signed in or out by hand: a sign-in replaces the account's, a sign-out keeps the account's away from this device. */
    private fun noteSignIn(kind: String, signedIn: Boolean) {
        val here = hostProvider()?.profile() ?: return
        if ((kind == SignInService.Trakt.wire || kind == SignInService.Simkl.wire) && !here.primary) return
        write(here.id, kind, if (signedIn) SignInNote(account = here.account.ifEmpty { null }, edited = here.account.isNotEmpty()) else SignInNote(signedOut = true))
        requestRun()
    }

    fun stremioEdited(signedIn: Boolean) = noteSignIn(STREMIO, signedIn)
    fun trackerEdited(service: SignInService, signedIn: Boolean) = noteSignIn(service.wire, signedIn)

    fun paidEdited(edits: Map<String, String>) {
        val here = hostProvider()?.profile() ?: return
        if (!here.primary || edits.isEmpty()) return
        val on = _switches.value.paid == true
        val notes = paid(here.id).toMutableMap()
        for ((name, value) in edits) {
            val before = notes[name]?.takeIf { it.account == here.account && here.account == boundAccount() }
            notes[name] = (before ?: PaidNote()).copy(account = here.account.ifEmpty { null }, edit = value.takeIf { on })
        }
        writePaid(here.id, notes)
        requestRun()
    }

    fun setSignIns(on: Boolean) { if (_switches.value.signIns?.let { it != on } == true) { wantSignIns = on; requestRun() } }
    fun setPaid(on: Boolean) { if (_switches.value.paid?.let { it != on } == true) { wantPaid = on; requestRun() } }

    fun accountChanged() {
        wantSignIns = null
        wantPaid = null
        _switches.value = SecretSwitches()
    }

    // ---- One run ----

    /** False when something should be tried again. */
    suspend fun run(): Boolean = running.withLock {
        val scope = scope()
        if (scope == null) {
            _switches.value = SecretSwitches()
            return true
        }
        rememberOwners(scope)
        val signIns = part { signIns(scope) }
        val paid = !scope.here.primary || part { paidKeys(scope) }
        signIns && paid
    }

    private suspend fun part(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) { throw e } catch (_: Exception) { false }

    /** Whose the sign-ins here are is settled before the first request, even if that never comes back. */
    private fun rememberOwners(scope: Scope) {
        fun own(kind: String) {
            val note = note(scope.here.id, kind)
            if (note.account == null && !note.signedOut) write(scope.here.id, kind, note.copy(account = scope.account))
        }
        if (scope.host.stremio() != null && !scope.here.sharesStremio) own(STREMIO)
        SignInService.entries.filter { allowed(scope, it) && scope.host.tracker(it)?.accessToken != null }.forEach { own(it.wire) }
        if (scope.here.primary) {
            val notes = paid(scope.here.id)
            val added = scope.host.paidKeys().filter { (name, value) -> value.isNotEmpty() && notes[name]?.account == null }.mapValues { PaidNote(account = scope.account) }
            if (added.isNotEmpty()) writePaid(scope.here.id, notes + added)
        }
    }

    private fun allowed(scope: Scope, service: SignInService) = scope.here.primary || !service.home

    /** The server's own switch for one store, after a change asked for here; null when it has no such store. */
    private suspend fun read(scope: Scope, store: String, want: Boolean?, show: (Boolean?) -> Unit, changed: (Boolean) -> Unit): JsonObject? {
        try {
            if (want != null) {
                val reply = remote.postSecret(store, "switch", buildJsonObject { put("on", want) })
                if (!scope.current() || reply.flag("on") != want) return null
                changed(want)
                show(want)
            }
            val result = remote.postSecret(store, "read", JsonObject(emptyMap()))
            if (!scope.current()) return null
            show(result.flag("on") ?: return null)
            return result
        } catch (e: SecretError) {
            if (e.status != 404) throw e
            if (scope.current()) show(null)
            return null
        }
    }

    private suspend fun signIns(scope: Scope) {
        val result = read(
            scope, SESSIONS, wantSignIns,
            show = { on -> _switches.value = _switches.value.copy(signIns = on) },
            changed = { on ->
                wantSignIns = null
                // Switched on by hand: what was signed out here may come back.
                if (on) (listOf(STREMIO) + SignInService.entries.map { it.wire }).forEach { if (note(scope.here.id, it).signedOut) write(scope.here.id, it, SignInNote()) }
            },
        ) ?: return
        val on = result.flag("on") == true
        val sessions = (result["sessions"] as? JsonArray ?: return).filterIsInstance<JsonObject>()
        var rows = emptyList<Row>()
        if (on) {
            val other = remote.postSecret(TRACKERS, "read", JsonObject(emptyMap()))
            if (!scope.current() || other.flag("on") != true) return
            rows = rows(other)
        }
        val removed = removedProfiles()
        for (id in sessions.mapNotNull { it.text("profile") }.filter { it in removed }) remote.postSecret(SESSIONS, "remove", buildJsonObject { put("profile", id) })
        for (row in rows.filter { it.profile in removed }) remote.postSecret(TRACKERS, "remove", buildJsonObject { put("profile", row.profile); put("service", row.service.wire) })
        if (scope.syncId in removed) return
        var failed: Exception? = null
        suspend fun each(block: suspend () -> Unit) = try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { failed = e }
        each { stremio(scope, sessions.firstOrNull { it.text("profile") == scope.syncId }, on) }
        for (service in SignInService.entries) each { tracker(scope, service, rows.firstOrNull { it.service == service && it.profile == scope.syncId }, on) }
        failed?.let { throw it }
    }

    private fun rows(reply: JsonObject): List<Row> = (reply["sessions"] as? JsonArray).orEmpty().mapNotNull { raw ->
        val row = raw as? JsonObject ?: return@mapNotNull null
        Row(
            SignInService.entries.firstOrNull { it.wire == row.text("service") } ?: return@mapNotNull null,
            row.text("profile") ?: return@mapNotNull null, row["session"] as? JsonObject ?: return@mapNotNull null, row.number("revision") ?: return@mapNotNull null,
        )
    }

    // ---- Stremio (stremio-sessions.ts) ----

    private suspend fun stremio(scope: Scope, remoteRow: JsonObject?, on: Boolean) {
        val id = scope.here.id
        val host = scope.host
        val account = scope.account
        val note = note(id, STREMIO)
        val local = host.stremio()
        if (note.signedOut || scope.here.sharesStremio || !scope.current()) return
        val key = remoteRow?.text("authKey")
        val owner = remoteRow?.text("userId")
        val savedAt = remoteRow?.number("savedAt") ?: 0L
        if (local == null && key != null && note.account == account) {
            if (savedAt <= (note.refusedRevision ?: 0L)) return
            if (note.refusedUserId != null && note.refusedUserId != owner) return
        }
        if (local != null && note.account != null && note.account != account) return
        fun current() = scope.current() && host.stremio()?.authKey == local?.authKey && !note(id, STREMIO).signedOut
        if (!on) {
            if (local != null) write(id, STREMIO, SignInNote(account = account))
            return
        }
        if (local != null) {
            if (note.edited || key == null) {
                if (!note.edited && note.revision != null) return
                try {
                    val reply = remote.postSecret(SESSIONS, "save", buildJsonObject { put("profile", scope.syncId); put("authKey", local.authKey); put("onlyIfEmpty", !note.edited) })
                    if (current()) write(id, STREMIO, SignInNote(account = account, revision = reply.number("revision")))
                    return
                } catch (e: SecretError) {
                    // Refused there: Stremio itself is asked before anything is changed here.
                    if (e.status != 422 || !current()) throw e
                }
            }
            if (local.authKey == key) {
                if (note.revision != savedAt) write(id, STREMIO, note.copy(account = account, revision = savedAt))
                return
            }
            try {
                host.stremioOwner(local.authKey)
                return
            } catch (_: StremioException) {
            }
            if (!current()) return
        }
        // Nothing here, or a session Stremio has ended: the account's, when it is the same person's.
        if (key == null || owner == null) return
        val user = try { host.stremioOwner(key) } catch (_: StremioException) {
            if (!current()) return
            // A session that has ended still names the library shown here, so it stays until somebody signs in again.
            write(id, STREMIO, SignInNote(account = account, refusedRevision = savedAt, refusedUserId = owner))
            remote.postSecret(SESSIONS, "remove", buildJsonObject { put("profile", scope.syncId) }, savedAt)
            return
        }
        if (!current() || user.id != owner || local != null && !local.email.equals(user.email, ignoreCase = true)) return
        if (host.installStremio(id, StremioSignIn(key, user.email))) write(id, STREMIO, SignInNote(account = account, revision = savedAt, restored = true))
    }

    // ---- Trakt, MyAnimeList, AniList, Simkl (tracker-sessions.ts) ----

    private fun live(service: SignInService, auth: TrackerAuth?) =
        auth?.accessToken != null && (service != SignInService.AniList || auth.expiresAt == 0L || auth.expiresAt > now())

    private suspend fun tracker(scope: Scope, service: SignInService, row: Row?, on: Boolean) {
        if (!scope.current() || !allowed(scope, service)) return
        val id = scope.here.id
        val kind = service.wire
        val account = scope.account
        var note = note(id, kind)
        if (note.signedOut) return
        var local = scope.host.tracker(service)
        if (local?.accessToken != null && !portable(service, local)) return
        if ((live(service, local) || note.pending != null) && note.account != null && note.account != account) return
        note.pending?.let { kept ->
            if (!scope.host.installTracker(id, service, local, kept)) return
            local = kept
            note = SignInNote(account = account, renewed = true, revision = note.revision)
            write(id, kind, note)
        }
        if (!on) {
            if (local?.accessToken != null) write(id, kind, SignInNote(account = account))
            return
        }
        val theirs = row?.let { fromWire(service, it.session, now()) }
        if (!live(service, local)) {
            if (row == null || !live(service, theirs)) return
            if (note.account == account && row.revision <= (note.refusedRevision ?: 0L)) return
            if (scope.host.installTracker(id, service, local, theirs!!)) write(id, kind, SignInNote(account = account, revision = row.revision, restored = true))
            return
        }
        val mine = local!!
        if (row != null && mine.accessToken == theirs?.accessToken) {
            write(id, kind, SignInNote(account = account, revision = row.revision, restored = note.restored))
            return
        }
        if (!note.edited && !note.renewed && (row != null || note.revision != null)) return
        if (note.renewed && row != null && row.revision != note.revision) return
        val session = toWire(service, mine, now()) ?: return
        val saved = save(scope.syncId, service, session, if (note.edited) null else row?.revision ?: 0L, null)
        if (scope.current() && scope.host.tracker(service)?.accessToken == mine.accessToken) write(id, kind, SignInNote(account = account, revision = saved))
    }

    private suspend fun save(syncId: String, service: SignInService, session: JsonObject, revision: Long?, lease: String?): Long? =
        remote.postSecret(
            TRACKERS, "save",
            buildJsonObject { put("profile", syncId); put("service", service.wire); put("session", session); put("revision", revision); put("lease", lease) },
        ).number("revision")

    /**
     * Renews a Trakt or MyAnimeList sign-in that other devices use too. A refresh token works once, so the
     * account gives the turn to one device; the others take the sign-in that one got. Throws the service's
     * own refusal when it is spent, and an [IOException] when it is worth trying again later.
     */
    suspend fun renew(service: SignInService, was: TrackerAuth, exchange: suspend () -> TrackerAuth): TrackerAuth {
        val scope = scope()
        val host = hostProvider()
        val id = host?.profile()?.id ?: return exchange()
        val kind = service.wire
        var note = note(id, kind)
        fun here() = scope != null && scope.current() && allowed(scope, service) && scope.host.tracker(service)?.refreshToken == was.refreshToken

        suspend fun alone(): TrackerAuth = try { exchange() } catch (e: Exception) {
            if (TrackerPolicy.keyRefused(e) && note.account != null && note.revision != null) write(id, kind, SignInNote(account = note.account, refusedRevision = note.revision))
            throw e
        }
        if (scope == null || !portable(service, was) || !here() || note.edited || note.account != null && note.account != scope.account) return alone()
        val account = scope.account

        suspend fun record(): Row? {
            val reply = remote.postSecret(TRACKERS, "read", JsonObject(emptyMap()))
            return if (reply.flag("on") == true) rows(reply).firstOrNull { it.service == service && it.profile == scope.syncId } else null
        }
        /** The sign-in another device renewed, when it is the same person's. */
        fun newer(row: Row): TrackerAuth? {
            val next = fromWire(service, row.session, now()) ?: return null
            if (!here() || row.revision <= (note.revision ?: return null)) return null
            if (next.user != was.user || next.refreshToken == was.refreshToken) return null
            if (!host.installTracker(id, service, was, next)) return null
            write(id, kind, SignInNote(account = account, revision = row.revision))
            return next
        }
        fun later(): Nothing = throw IOException("Another device is renewing this sign-in.")

        var revision = note.revision
        var lease: String? = null
        try {
            try {
                val row = record()
                if (!here()) later()
                if (row == null) return alone()
                if (row.session.text("refreshToken") != was.refreshToken) {
                    if (note.renewed && row.revision == revision) later()
                    return newer(row) ?: alone()
                }
                revision = row.revision
                note = note.copy(revision = revision)
                lease = try {
                    remote.postSecret(TRACKERS, "claim", buildJsonObject { put("profile", scope.syncId); put("service", kind); put("revision", revision) }).text("lease")
                } catch (e: SecretError) {
                    if (e.status != 409 && e.status != 412) throw e
                    repeat(5) {
                        delay(waitMs)
                        if (!here()) later()
                        val changed = runCatching { record() }.getOrNull() ?: later()
                        if (changed.revision != revision) return newer(changed) ?: later()
                    }
                    later()
                }
                val locked = record() ?: later()
                if (!here()) later()
                if (locked.revision != revision) return newer(locked) ?: later()
            } catch (e: SecretError) {
                if (!here()) later()
                if (e.status == 404) return alone()
                // Harbor can't be asked: only a sign-in that has ended is worth renewing without it.
                if (now() < was.expiresAt) later()
            }
            val next = try { exchange() } catch (e: Exception) {
                if (!TrackerPolicy.keyRefused(e) || !here()) throw e
                runCatching { record() }.getOrNull()?.let { latest ->
                    newer(latest)?.let { return it }
                    if (latest.revision == revision) runCatching { remote.postSecret(TRACKERS, "remove", buildJsonObject { put("profile", scope.syncId); put("service", kind) }, revision) }
                }
                write(id, kind, SignInNote(account = account, refusedRevision = revision))
                throw e
            }
            // The old one is spent from here on: the new one is kept before anything else can go wrong.
            write(id, kind, SignInNote(account = account, renewed = true, revision = revision, pending = next))
            if (!host.installTracker(id, service, was, next)) return next
            write(id, kind, SignInNote(account = account, renewed = true, revision = revision))
            val session = toWire(service, next, now())
            if (session != null && scope.current()) try {
                val saved = save(scope.syncId, service, session, revision ?: 0L, lease)
                if (scope.current() && host.tracker(service)?.accessToken == next.accessToken) write(id, kind, SignInNote(account = account, revision = saved))
            } catch (_: SecretError) {
                requestRun()
            }
            return next
        } finally {
            val held = lease
            if (held != null) runCatching {
                remote.postSecret(TRACKERS, "release", buildJsonObject { put("profile", scope.syncId); put("service", kind); put("lease", held) })
            }
        }
    }

    // ---- Paid keys (paid-keys.ts), the primary profile's ----

    private suspend fun paidKeys(scope: Scope) {
        val result = read(scope, PAID, wantPaid, show = { on -> _switches.value = _switches.value.copy(paid = on) }, changed = { wantPaid = null }) ?: return
        val on = result.flag("on") == true
        val profiles = (result["profiles"] as? JsonArray ?: return).filterIsInstance<JsonObject>()
        val removed = removedProfiles()
        for (id in profiles.mapNotNull { it.text("profile") }.filter { it in removed }) remote.postSecret(PAID, "remove", buildJsonObject { put("profile", id) })
        if (scope.syncId in removed || !scope.current()) return
        val fields = profiles.firstOrNull { it.text("profile") == scope.syncId }?.get("fields") as? JsonObject ?: JsonObject(emptyMap())
        val account = scope.account
        val notes = paid(scope.here.id).toMutableMap()
        val patch = LinkedHashMap<String, String>()
        val send = LinkedHashMap<String, JsonElement>()
        for ((name, here) in scope.host.paidKeys()) {
            if (here.length > MAX_KEY) continue
            val before = notes[name]
            if (before?.account != null && before.account != account && here.isNotEmpty()) continue
            if (!on) {
                if (here.isNotEmpty() || before != null) notes[name] = PaidNote(account = account)
                continue
            }
            val raw = fields[name] as? JsonObject
            val there = raw?.text("value")
            val revision = raw?.number("revision") ?: 0L
            if (raw != null && (there == null || there.length > MAX_KEY || revision <= 0)) continue
            val edited = before?.account == account && before.edit == here
            // Only emptying the very version this device shared can empty another one.
            val clear = edited && here.isEmpty() && !before!!.value.isNullOrEmpty() && before.revision == revision && before.value == there
            if (here.isNotEmpty() && (there == null || edited) || clear) {
                if (here != there) send[name] = buildJsonObject { put("value", here); put("revision", revision) }
                else notes[name] = PaidNote(account, there, revision)
            } else if (there != null && (here.isEmpty() || before?.account == account && here == before.value)) {
                if (here != there) patch[name] = there
                notes[name] = PaidNote(account, there, revision)
            } else if (here.isNotEmpty()) notes[name] = PaidNote(account = account)
        }
        if (patch.isNotEmpty()) scope.host.writePaidKeys(patch)
        writePaid(scope.here.id, notes)
        if (send.isEmpty()) return
        val revision = remote.postSecret(PAID, "save", buildJsonObject { put("profile", scope.syncId); put("fields", JsonObject(send)) }).number("revision") ?: return
        if (!scope.current()) return
        val latest = paid(scope.here.id).toMutableMap()
        for ((name, sent) in send) if (latest[name]?.edit == notes[name]?.edit) latest[name] = PaidNote(account, (sent as JsonObject).text("value"), revision)
        writePaid(scope.here.id, latest)
    }
}
