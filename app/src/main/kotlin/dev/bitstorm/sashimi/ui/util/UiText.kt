package dev.bitstorm.sashimi.ui.util

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.bitstorm.sashimi.R
import java.io.Serializable

/**
 * Words that are not yet in a language. What outlives a screen (a view model's state, a message
 * on its way) holds one of these, so a change of the app's language shows at once; the screen
 * turns it into text. An argument that is itself a [UiText] is resolved first. Serializable, so
 * `rememberSaveable` can keep one (args are numbers, strings and UiText).
 */
sealed interface UiText : Serializable {
    data class Res(
        @param:StringRes val id: Int,
        val args: List<Any> = emptyList(),
    ) : UiText

    data class Plural(
        @param:PluralsRes val id: Int,
        val count: Int,
        val args: List<Any> = listOf(count),
    ) : UiText

    /** Words that are not this app's to translate: a title, a name, what the server said. */
    data class Raw(
        val value: String,
    ) : UiText

    /** Two or more whole sentences, one after the other. Never pieces of one sentence. */
    data class Sentences(
        val parts: List<UiText>,
    ) : UiText

    /** An episode's code, in the language's letters. */
    data class Episode(
        val season: Int,
        val number: Int,
        val separator: String,
    ) : UiText

    /** Facts that each stand alone, with a dot between: a code, a name, a year. */
    data class Facts(
        val parts: List<UiText>,
    ) : UiText

    fun resolve(resources: Resources): String =
        when (this) {
            is Res ->
                if (args.isEmpty()) {
                    resources.getString(id)
                } else {
                    resources.getString(id, *resolved(args, resources))
                }
            is Plural -> resources.getQuantityString(id, count, *resolved(args, resources))
            is Raw -> value
            is Episode -> resources.episodeLetters().code(season, number, separator)
            is Facts -> parts.joinToString(" · ") { it.resolve(resources) }
            is Sentences ->
                parts
                    .map { it.resolve(resources) }
                    .reduce { first, second -> resources.getString(R.string.common_two_sentences, first, second) }
        }
}

private fun resolved(
    args: List<Any>,
    resources: Resources,
): Array<Any> = args.map { if (it is UiText) it.resolve(resources) else it }.toTypedArray()

fun uiText(
    @StringRes id: Int,
    vararg args: Any,
): UiText = UiText.Res(id, args.toList())

fun uiPlural(
    @PluralsRes id: Int,
    count: Int,
    vararg args: Any,
): UiText = UiText.Plural(id, count, if (args.isEmpty()) listOf(count) else args.toList())

@Composable
@ReadOnlyComposable
fun UiText.asString(): String {
    // Read so that a change of language composes this again.
    LocalConfiguration.current
    return resolve(LocalContext.current.resources)
}
