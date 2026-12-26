package app.harbor.android.data

/**
 * What a source's text says, read once. A title can have 1,300 sources, and the list is ordered again each
 * time an addon answers: reading them all again each time kept two cores of a slow TV busy for ten seconds.
 * A copy of a stream starts empty; two threads reading one at once only do the same work twice.
 */
internal class StreamNotes {
    @Volatile var traits: Ranking.Traits? = null
    @Volatile var ref: Playback.ReleaseRef? = null
}

/** A source's text with its lower-case form: a pattern is only tried where a word it needs is there. */
internal class SourceText(val text: String) {
    constructor(stream: Stream) : this(listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints?.filename).joinToString(" "))

    private val lower = text.lowercase(java.util.Locale.ROOT)

    /** Whether [pattern] is in the text. Every match of it must contain one of [words] (lower case). */
    fun has(pattern: String, vararg words: String): Boolean =
        words.any { lower.contains(it) } && Ranking.pattern(pattern).containsMatchIn(text)

    fun says(word: String) = lower.contains(word)
}
