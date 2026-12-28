package dev.bitstorm.sashimi.ui.person

import androidx.annotation.StringRes
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.person.PersonFilmographyError
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

/** Jellyfin's kinds of people for films and shows: the values stay the server's, the labels are the app's. */
@StringRes
internal fun personKindRes(type: String): Int? =
    when (type) {
        "Actor" -> R.string.detail_person_kind_actor
        "GuestStar" -> R.string.detail_person_kind_guest_star
        "Director" -> R.string.detail_person_kind_director
        "Writer" -> R.string.detail_person_kind_writer
        "Producer" -> R.string.detail_person_kind_producer
        "Composer" -> R.string.detail_person_kind_composer
        "Creator" -> R.string.detail_person_kind_creator
        else -> null
    }

/** The line under somebody's name: who they play, else what they did. */
internal val PersonInfo.roleLine: UiText?
    get() =
        role?.takeIf { it.isNotBlank() }?.let { UiText.Raw(it) }
            ?: type?.takeIf { it.isNotBlank() }?.let { kind -> personKindRes(kind)?.let { uiText(it) } ?: UiText.Raw(kind) }

internal val PersonFilmographyError.words: UiText
    get() =
        uiText(
            when (this) {
                PersonFilmographyError.NoServerSessions -> R.string.detail_person_no_sessions
                PersonFilmographyError.AllServersFailed -> R.string.detail_person_all_failed
            },
        )
