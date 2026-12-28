package dev.bitstorm.sashimi.ui.edit

import androidx.annotation.StringRes
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.edit.ArtworkKind

/** Each kind of picture has whole sentences of its own: a language may need other forms than English. */
internal data class ArtworkWords(
    /** The kind, as the heading over one picture. */
    @param:StringRes val name: Int,
    /** The heading over what the title has. */
    @param:StringRes val heading: Int,
    /** The button that asks for offers. */
    @param:StringRes val ask: Int,
    /** The title of the page of offers. */
    @param:StringRes val choose: Int,
    /** The question before taking one. */
    @param:StringRes val take: Int,
    @param:StringRes val delete: Int,
    @param:StringRes val deleteQuestion: Int,
)

internal val ArtworkKind.words: ArtworkWords
    get() =
        when (this) {
            ArtworkKind.POSTER ->
                ArtworkWords(
                    R.string.detail_art_poster,
                    R.string.detail_art_poster,
                    R.string.detail_art_choose_poster,
                    R.string.detail_art_choose_poster,
                    R.string.detail_art_use_poster,
                    R.string.detail_art_delete_poster,
                    R.string.detail_art_delete_this_poster,
                )
            ArtworkKind.STILL ->
                ArtworkWords(
                    R.string.detail_art_still,
                    R.string.detail_art_still,
                    R.string.detail_art_choose_still,
                    R.string.detail_art_choose_still,
                    R.string.detail_art_use_still,
                    R.string.detail_art_delete_still,
                    R.string.detail_art_delete_this_still,
                )
            ArtworkKind.BACKDROP ->
                ArtworkWords(
                    R.string.detail_art_backdrop,
                    R.string.detail_art_backdrops,
                    R.string.detail_art_add_backdrop,
                    R.string.detail_art_choose_backdrop,
                    R.string.detail_art_add_this_backdrop,
                    R.string.detail_art_delete_backdrop,
                    R.string.detail_art_delete_this_backdrop,
                )
            ArtworkKind.LOGO ->
                ArtworkWords(
                    R.string.detail_art_logo,
                    R.string.detail_art_logo,
                    R.string.detail_art_choose_logo,
                    R.string.detail_art_choose_logo,
                    R.string.detail_art_use_logo,
                    R.string.detail_art_delete_logo,
                    R.string.detail_art_delete_this_logo,
                )
            ArtworkKind.THUMB ->
                ArtworkWords(
                    R.string.detail_art_thumb,
                    R.string.detail_art_thumb,
                    R.string.detail_art_choose_thumb,
                    R.string.detail_art_choose_thumb,
                    R.string.detail_art_use_thumb,
                    R.string.detail_art_delete_thumb,
                    R.string.detail_art_delete_this_thumb,
                )
            ArtworkKind.BANNER ->
                ArtworkWords(
                    R.string.detail_art_banner,
                    R.string.detail_art_banner,
                    R.string.detail_art_choose_banner,
                    R.string.detail_art_choose_banner,
                    R.string.detail_art_use_banner,
                    R.string.detail_art_delete_banner,
                    R.string.detail_art_delete_this_banner,
                )
        }
