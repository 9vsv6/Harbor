package app.harbor.android.ui

/** How long typing has to stop before a search is sent. Shorter than the gap between two letters, it would send one for each. */
internal const val TYPING_PAUSE = 700L

/** The same for trackers, which allow only so many requests (Metron 20 a minute). */
internal const val TRACKER_TYPING_PAUSE = 1_000L
