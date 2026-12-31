package app.harbor.android.ui

/** The last few of something by name, so a page you come back to has it at once and opens where you left it. */
internal class Recent<T : Any>(private val size: Int = 6) {
    private val kept = LinkedHashMap<String, T>()

    operator fun get(name: String): T? = kept[name]

    operator fun set(name: String, value: T) {
        kept.remove(name)
        kept[name] = value
        while (kept.size > size) kept.remove(kept.keys.first())
    }
}
