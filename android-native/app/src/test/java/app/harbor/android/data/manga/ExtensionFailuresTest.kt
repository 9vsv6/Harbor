package app.harbor.android.data.manga

import app.harbor.android.data.manga.tachiyomi.ExtensionFailures
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionFailuresTest {
    class Extension : Runnable {
        override fun run() = throw NoClassDefFoundError("missing")
    }

    /** Holds its own copy of [Extension], as an extension's loader does, and leaves the rest to Harbor's. */
    private class Loader : ClassLoader(ExtensionFailuresTest::class.java.classLoader) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (name != Extension::class.java.name) return super.loadClass(name, resolve)
            findLoadedClass(name)?.let { return it }
            val bytes = parent.getResourceAsStream(name.replace('.', '/') + ".class")!!.use { it.readBytes() }
            return defineClass(name, bytes, 0, bytes.size)
        }
    }

    @Test fun onlyAnExtensionsOwnErrorsAreItsOwn() {
        val loader = Loader()
        ExtensionFailures.watch(loader)
        val work = loader.loadClass(Extension::class.java.name).getDeclaredConstructor().newInstance() as Runnable
        val error = runCatching { work.run() }.exceptionOrNull()!!
        assertTrue(ExtensionFailures.caused(IllegalStateException(error)))
        // Harbor's own errors still count as crashes.
        assertFalse(ExtensionFailures.caused(IllegalStateException("Harbor's own")))
    }
}
