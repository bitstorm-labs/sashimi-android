package dev.bitstorm.sashimi.ui.lists

import androidx.annotation.StringRes
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.SharedList
import dev.bitstorm.sashimi.core.lists.SpotlightFact
import dev.bitstorm.sashimi.core.lists.WatchlistTag
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText
import java.util.Locale

// Lists' typed values from :core, put into words.

fun SpotlightFact.words(): UiText =
    when (this) {
        is SpotlightFact.Text -> UiText.Raw(value)
        is SpotlightFact.Episode -> UiText.Facts(listOf(UiText.Episode(season, number, ":"), UiText.Raw(name)))
        is SpotlightFact.Seasons -> uiPlural(R.plurals.lists_fact_seasons, count)
        is SpotlightFact.Runtime ->
            if (minutes >= 60) {
                uiText(R.string.common_runtime_hours_minutes, (minutes / 60).toInt(), (minutes % 60).toInt())
            } else {
                uiText(R.string.common_runtime_minutes, minutes.toInt())
            }
        is SpotlightFact.Score -> UiText.Raw("★ " + String.format(Locale.getDefault(), "%.1f", value))
        SpotlightFact.Show -> uiText(R.string.lists_fact_show)
        SpotlightFact.Movie -> uiText(R.string.lists_fact_movie)
    }

/** "From Marge: Christmas Movies"; "Your list: Date Night"; an unattributed list uses the name alone. */
fun SharedList.rowTitleWords(): UiText = listRowTitle(rowTitle)

/**
 * A list row's title as words, from the form [SharedList.rowTitle] writes and Home keeps in its row
 * settings. Anything else is a name, shown as it is.
 */
fun listRowTitle(stored: String): UiText {
    if (stored.startsWith(YOURS)) return uiText(R.string.lists_row_yours, stored.removePrefix(YOURS))
    val owner = stored.removePrefix(FROM).substringBefore(SEPARATOR, "")
    if (!stored.startsWith(FROM) || owner.isEmpty()) return UiText.Raw(stored)
    return uiText(R.string.lists_row_from, owner, stored.removePrefix(FROM).substringAfter(SEPARATOR))
}

private const val YOURS = "Your list: "
private const val FROM = "From "
private const val SEPARATOR = ": "

@get:StringRes
val WatchlistTag.labelRes: Int
    get() =
        when (this) {
            WatchlistTag.NOT_ON_SERVER -> R.string.lists_not_on_server
            WatchlistTag.REQUESTED -> R.string.lists_requested
        }
