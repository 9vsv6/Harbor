package app.harbor.android.data.manga.tachiyomi

import java.util.concurrent.CopyOnWriteArraySet

/**
 * Manga extensions start work of their own (their shared code fetches filters in GlobalScope), where
 * Harbor's catch blocks can't reach. An error there, such as a class Harbor doesn't have, must cost
 * that work and not the whole app.
 */
internal object ExtensionFailures {
    private val loaders = CopyOnWriteArraySet<ClassLoader>()

    fun watch(loader: ClassLoader) {
        loaders += loader
    }

    /** Whether an extension's own code is on the stack of [error] or of what caused it. */
    fun caused(error: Throwable): Boolean {
        if (loaders.isEmpty()) return false
        val names = generateSequence(error) { it.cause }.take(8)
            .flatMap { it.stackTrace.asSequence().map(StackTraceElement::getClassName) }.toSet()
        // A loader also answers for Harbor's classes and the system's, so ask who really holds each.
        return names.any { name ->
            loaders.any { loader -> runCatching { Class.forName(name, false, loader).classLoader === loader }.getOrDefault(false) }
        }
    }
}
