package app.harbor.android.data.devices

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The search boxes a paired device's remote can type in. A field has to be put here by its page: nothing
 * else on screen is ever read or filled, least of all a password or a key. Used on the main thread.
 */
object RemoteTyping {
    class Field(val hint: String, val text: () -> String, val set: (String) -> Unit, val submit: () -> Unit, val done: () -> Unit)

    private val open = ArrayList<Field>()
    private val clock = { System.nanoTime() / 1_000_000 }

    /** A remote asked for search: the search page starts typing when it sees this, then clears it. */
    val asked = MutableStateFlow(false)
    /** What the remote sent while that page was still opening. */
    private var early: String? = null
    private var earlySubmit = false
    private var askedAt = 0L

    fun ask() { early = null; earlySubmit = false; askedAt = clock(); asked.value = true }

    fun set(text: String) { current()?.set?.invoke(text) ?: run { if (opening()) early = text } }
    fun submit() { current()?.submit?.invoke() ?: run { if (opening()) earlySubmit = true } }

    private fun opening() = asked.value && clock() - askedAt < OPENING_MS

    fun add(field: Field) {
        open.remove(field)
        open.add(field)
        val text = early.takeIf { clock() - askedAt < OPENING_MS }
        val submit = earlySubmit
        asked.value = false
        early = null
        earlySubmit = false
        if (text != null) {
            field.set(text)
            if (submit) field.submit()
        }
    }
    fun remove(field: Field) { open.remove(field) }

    /** The one in use: the last that was opened. */
    fun current(): Field? = open.lastOrNull()

    private const val OPENING_MS = 5_000L
}
