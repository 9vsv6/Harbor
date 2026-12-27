package app.harbor.android.data.devices

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Counts events in a sliding window. */
internal class SlidingWindow(private val max: Int, private val windowMs: Long) {
    private val times = ArrayDeque<Long>()

    fun full(now: Long): Boolean {
        while (times.isNotEmpty() && now - times.first() >= windowMs) times.removeFirst()
        return times.size >= max
    }

    fun record(now: Long) {
        times.addLast(now)
    }
}

/**
 * The side that shows a code (PC lib/lan-pair-host.ts). One pairing at a time, bound to the socket
 * that began it. The limits count across all sockets, so reconnecting never resets them.
 */
class HostPairing(
    private val now: () -> Long = System::currentTimeMillis,
    private val newCode: () -> String = DeviceCrypto::newCode,
    private val remember: (DeviceIdentity, token: String, at: Long) -> Unit,
) {
    class Pending(val clientId: Int, val peer: DeviceIdentity, val code: String, val expiresAt: Long) {
        internal var misses = 0
        internal var secret: String? = null
    }

    sealed interface Begin {
        class Ok(val expiresAt: Long, val publicKey: String?) : Begin
        class No(val code: String) : Begin
    }

    sealed interface Answer {
        /** [token] is set only when this side chose it; one both worked out is never sent. */
        class Ok(val token: String?) : Answer
        class No(val code: String) : Answer
    }

    private val state = MutableStateFlow<Pending?>(null)
    /** The code to show, until it is used, refused, cancelled or runs out. */
    val pending: StateFlow<Pending?> = state.asStateFlow()
    private val begins = SlidingWindow(3, 60_000)
    private val failures = SlidingWindow(15, 10 * 60_000)

    @Synchronized
    fun current(): Pending? {
        if (state.value?.let { now() >= it.expiresAt } == true) state.value = null
        return state.value
    }

    @Synchronized
    fun cancel() {
        state.value = null
    }

    /** Drops the pairing when the socket that began it goes away. */
    @Synchronized
    fun release(clientId: Int) {
        if (state.value?.clientId == clientId) state.value = null
    }

    @Synchronized
    fun begin(clientId: Int, peer: DeviceIdentity?, publicKey: String?): Begin {
        if (peer == null) return Begin.No("refused")
        val open = current()
        if (open != null && open.clientId != clientId) return Begin.No("busy")
        val at = now()
        if (begins.full(at) || failures.full(at)) return Begin.No("busy")
        begins.record(at)
        val next = Pending(clientId, peer, newCode(), at + TTL_MS)
        val own = publicKey?.let {
            val pair = DeviceCrypto.newPair()
            next.secret = DeviceCrypto.agree(pair.privateKey, it, DeviceCrypto.PAIR_CODE)
            pair.publicKey.takeIf { next.secret != null }
        }
        state.value = next
        return Begin.Ok(next.expiresAt, own)
    }

    @Synchronized
    fun submit(clientId: Int, code: String?, proposed: String?, proof: String?): Answer {
        val open = current() ?: return Answer.No("expired")
        if (open.clientId != clientId) return Answer.No("busy")
        val secret = open.secret
        // Once a secret is agreed, a code in the clear is no longer an answer.
        val typed = if (secret != null) proof.orEmpty() else DeviceCrypto.normalizeCode(code.orEmpty())
        val wanted = if (secret != null) DeviceCrypto.codeProof(secret, open.code) else open.code
        if (!DeviceCrypto.sameSecret(typed, wanted)) {
            failures.record(now())
            open.misses++
            if (failures.full(now())) {
                state.value = null
                return Answer.No("busy")
            }
            if (open.misses < MAX_MISSES) return Answer.No("badCode")
            state.value = null
            return Answer.No("expired")
        }
        state.value = null
        val offered = if (secret != null) DeviceCrypto.codeToken(secret, open.code) else proposed
        val adopted = offered != null && offered.length >= 32 && DeviceCrypto.validToken(offered)
        val token = if (adopted) offered!! else DeviceCrypto.randomHex(24)
        remember(open.peer, token, now())
        return Answer.Ok(token.takeUnless { adopted })
    }

    companion object {
        const val TTL_MS = 2 * 60_000L
        private const val MAX_MISSES = 5
    }
}
