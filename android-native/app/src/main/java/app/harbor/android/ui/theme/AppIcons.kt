package app.harbor.android.ui.theme

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import app.harbor.android.R

/** One of Harbor's icons for the home screen (app-icon-presets.ts). */
class AppIcon(val id: String, val label: String, @DrawableRes val front: Int, @ColorRes val back: Int)

/** The app's icon on the home screen: each is an entry of its own in the manifest, and one of them is on. */
object AppIcons {
    private const val USUAL = "harbor"

    val all = listOf(
        AppIcon(USUAL, "Harbor", R.mipmap.ic_launcher_foreground, R.color.ic_launcher_background),
        AppIcon("diamond", "Stremio", R.mipmap.ic_app_diamond_foreground, R.color.ic_app_diamond),
        AppIcon("liquid_glass", "Liquid Glass", R.mipmap.ic_app_liquid_glass_foreground, R.color.ic_app_liquid_glass),
        AppIcon("dark_lumina", "Dark Lumina", R.mipmap.ic_app_dark_lumina_foreground, R.color.ic_app_dark_lumina),
        AppIcon("fluent_blue", "Fluent Blue", R.mipmap.ic_app_fluent_blue_foreground, R.color.ic_app_fluent_blue),
        AppIcon("flat_teal", "Flat Teal", R.mipmap.ic_app_flat_teal_foreground, R.color.ic_app_flat_teal),
        AppIcon("chrome", "Chrome", R.mipmap.ic_app_chrome_foreground, R.color.ic_app_chrome),
        AppIcon("watercolor", "Watercolor", R.mipmap.ic_app_watercolor_foreground, R.color.ic_app_watercolor),
        AppIcon("mahogany", "Mahogany", R.mipmap.ic_app_mahogany_foreground, R.color.ic_app_mahogany),
        AppIcon("origami", "Origami", R.mipmap.ic_app_origami_foreground, R.color.ic_app_origami),
        AppIcon("clay", "Clay", R.mipmap.ic_app_clay_foreground, R.color.ic_app_clay),
        AppIcon("monochrome", "Monochrome", R.mipmap.ic_app_monochrome_foreground, R.color.ic_app_monochrome),
        AppIcon("white", "White", R.mipmap.ic_app_white_foreground, R.color.ic_app_white),
        AppIcon("blueprint", "Blueprint", R.mipmap.ic_app_blueprint_foreground, R.color.ic_app_blueprint),
        AppIcon("terminal", "Terminal", R.mipmap.ic_app_terminal_foreground, R.color.ic_app_terminal),
        AppIcon("pixel", "Pixel", R.mipmap.ic_app_pixel_foreground, R.color.ic_app_pixel),
        AppIcon("anime_ink", "Anime Ink", R.mipmap.ic_app_anime_ink_foreground, R.color.ic_app_anime_ink),
        AppIcon("ink_bw", "Ink B&W", R.mipmap.ic_app_ink_bw_foreground, R.color.ic_app_ink_bw),
    )

    private fun entry(context: Context, id: String) =
        ComponentName(context.packageName, if (id == USUAL) "app.harbor.android.MainActivity" else "app.harbor.android.icon.$id")

    /** Picked, but not on the home screen yet. */
    private var waiting: String? = null

    fun current(context: Context): String = waiting ?: all.firstOrNull { icon ->
        icon.id != USUAL && context.packageManager.getComponentEnabledSetting(entry(context, icon.id)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }?.id ?: USUAL

    /**
     * Android closes an app whose entry goes off, so this waits until you leave Harbor; and until the player is
     * closed too, which plays on with the screen off.
     */
    fun pick(context: Context, id: String) {
        val app = context.applicationContext
        val first = waiting == null
        waiting = id
        if (first) app.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                if (level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return
                val tasks = app.getSystemService(ActivityManager::class.java).appTasks
                if (tasks.any { task -> runCatching { task.taskInfo.numActivities > 1 }.getOrDefault(false) }) return
                app.unregisterComponentCallbacks(this)
                waiting?.let { use(app, it) }
                waiting = null
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Android no longer calls it")
            override fun onLowMemory() = Unit
        })
    }

    /** The new one goes on before the old one goes off, so Harbor is never missing from the home screen. */
    private fun use(context: Context, id: String) {
        if (all.none { it.id == id }) return
        fun put(which: String, state: Int) = context.packageManager.setComponentEnabledSetting(entry(context, which), state, PackageManager.DONT_KILL_APP)
        put(id, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        all.filter { it.id != id }.forEach { other ->
            val wanted = if (other.id == USUAL) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            if (context.packageManager.getComponentEnabledSetting(entry(context, other.id)) != wanted) put(other.id, wanted)
        }
    }
}
