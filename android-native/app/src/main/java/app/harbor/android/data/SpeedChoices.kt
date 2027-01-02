package app.harbor.android.data

import android.content.Context

/** The speed picked for a title, for its other episodes and later plays (PC player-prefs.ts `rate`). */
object SpeedChoices {
    private const val LIMIT = 400

    private fun prefs(context: Context) = context.getSharedPreferences("harbor_speed_choices", Context.MODE_PRIVATE)

    /** [scope] is [AudioChoices.scope]: one profile's own. */
    private fun key(scope: String, title: String) = "$scope|$title"

    fun get(context: Context, scope: String, title: String): Float? =
        prefs(context).getFloat(key(scope, title), 0f).takeIf { title.isNotBlank() && it in 0.1f..4f }

    fun save(context: Context, scope: String, title: String, speed: Float) {
        if (title.isBlank()) return
        val prefs = prefs(context)
        prefs.edit().apply {
            if (prefs.all.size >= LIMIT && key(scope, title) !in prefs) prefs.all.keys.take(LIMIT / 10).forEach(::remove)
            putFloat(key(scope, title), speed)
        }.apply()
    }

    fun clear(context: Context, scope: String, title: String) = prefs(context).edit().remove(key(scope, title)).apply()
}
