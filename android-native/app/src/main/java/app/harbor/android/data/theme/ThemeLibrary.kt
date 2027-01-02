package app.harbor.android.data.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.harbor.android.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** The themes you made, imported or downloaded (custom-themes.ts), kept on this device for all its profiles. */
object ThemeLibrary {
    var themes by mutableStateOf<List<HarborTheme>>(emptyList())
        private set

    private var file: File? = null
    private val lock = Mutex()

    /** At startup, before the first screen draws: a theme in use must not flash as another one first. */
    fun load(context: Context) {
        val f = File(context.filesDir, "themes.json")
        file = f
        themes = runCatching { Net.json.decodeFromString(ListSerializer(HarborTheme.serializer()), f.readText()) }.getOrDefault(emptyList())
    }

    fun find(id: String): HarborTheme? = ThemePresets.find(id) ?: themes.firstOrNull { it.id == id }

    /** Adds [theme], or replaces the one with its id (or from the same place in the community). */
    suspend fun save(theme: HarborTheme): HarborTheme = lock.withLock {
        val old = theme.storeId?.let { id -> themes.firstOrNull { it.storeId == id } }
        val kept = if (old != null) theme.copy(id = old.id) else theme
        write(if (themes.any { it.id == kept.id }) themes.map { if (it.id == kept.id) kept else it } else themes + kept)
        kept
    }

    suspend fun remove(id: String) = lock.withLock { write(themes.filterNot { it.id == id }) }

    private suspend fun write(next: List<HarborTheme>) {
        val target = file ?: error("The theme library isn't open")
        withContext(Dispatchers.IO) {
            val part = File(target.path + ".part")
            part.writeText(Net.json.encodeToString(ListSerializer(HarborTheme.serializer()), next))
            if (!part.renameTo(target)) { target.delete(); check(part.renameTo(target)) { "Couldn't save the theme" } }
        }
        themes = next
    }
}
