package app.harbor.android.ui.together

import app.harbor.android.data.together.PlayInvite
import app.harbor.android.data.together.RoomFailure
import app.harbor.android.i18n.I18n

/** A sentence with names, titles or numbers in it: the words are translated, what goes in stays as it is. */
internal fun say(template: String, vararg gaps: Pair<String, Any>): String =
    gaps.fold(I18n.tr(template)) { text, (gap, value) ->
        text.replace("{$gap}", if (value is String && I18n.rtl) "\u2068$value\u2069" else value.toString())
    }

/** "Dune · 2021", "Severance · S2 · E4". */
internal fun PlayInvite.line(): String = listOfNotNull(
    mediaTitle,
    episode?.let { say("S{season} · E{episode}", "season" to it.season, "episode" to it.episode) } ?: releaseInfo,
).joinToString(" · ")

internal fun RoomFailure.words(code: Int?): String = when (this) {
    RoomFailure.DailyLimit -> I18n.tr("The watch together relay is over its daily limit right now. Try again later, or point it at another relay in Settings.")
    RoomFailure.Refused -> I18n.tr("The relay is reachable but refused the room, most likely over its daily limit. Try again later, or switch relays in Settings.")
    RoomFailure.Http -> say("The relay returned an error (HTTP {n}). Check the relay URL in Settings.", "n" to (code ?: "?"))
    RoomFailure.Unreachable -> I18n.tr("The watch together relay is unreachable. Check the relay URL in Settings or your connection.")
}
