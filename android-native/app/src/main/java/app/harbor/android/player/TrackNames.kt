package app.harbor.android.player

/**
 * Menu rows for a file's tracks. A file can carry several tracks that read the same
 * ("English · Dolby Digital Plus · 5.1", one of them a commentary or another mix): those get
 * their own title when the file names them differently, else their place in the file ("Track 3"),
 * so you can tell which is which before choosing.
 */
internal object TrackNames {
    fun rows(tracks: List<EngineTrack>): List<TrackOption> {
        val same = tracks.groupingBy { it.label to it.detail }.eachCount()
        return tracks.mapIndexed { i, track ->
            if ((same[track.label to track.detail] ?: 0) < 2) return@mapIndexed TrackOption(track.key, track.label, track.detail, track.selected, track.language, track.external)
            val title = track.title?.trim()?.takeIf { it.isNotEmpty() && !track.label.contains(it, ignoreCase = true) && it != track.detail }
            val twins = tracks.filter { it.label == track.label && it.detail == track.detail }
            val titlesDiffer = twins.mapNotNull { it.title?.trim()?.ifEmpty { null } }.distinct().size == twins.size
            val tag = when {
                track.commentary -> "Commentary"
                title != null && titlesDiffer -> title
                else -> "Track ${i + 1}"
            }
            // In the name, not the second line: that one is cut short on a narrow menu.
            TrackOption(track.key, "${track.label} · $tag", track.detail, track.selected, track.language, track.external)
        }
    }
}
