package app.harbor.android.ui.tv

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import java.util.concurrent.ConcurrentHashMap

/**
 * The menu's line icons, read from their files once. Compose's own store lets go of them when memory is
 * short, and a slow TV then spends milliseconds per icon reading them again each time a menu is drawn.
 */
internal object TvGlyphs {
    private val made = ConcurrentHashMap<Int, ImageVector>()

    fun of(context: Context, id: Int): ImageVector =
        made[id] ?: ImageVector.vectorResource(context.theme, context.resources, id).also { made[id] = it }

    /** Reads them before they are needed; safe off the main thread. */
    fun warm(context: Context, ids: List<Int>) = ids.forEach { runCatching { of(context, it) } }
}

@Composable
internal fun tvGlyph(id: Int): Painter = rememberVectorPainter(TvGlyphs.of(LocalContext.current, id))
