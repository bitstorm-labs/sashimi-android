package dev.bitstorm.sashimi.ui.cast

import android.content.res.Resources
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.cast.CastState
import dev.bitstorm.sashimi.core.cast.CastTrouble
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

/** Null when it ended the way it should. */
internal fun castMessage(
    resources: Resources,
    tvName: String,
    trouble: CastTrouble?,
): String? = castTroubleText(tvName, trouble)?.resolve(resources)

/** [castMessage] for what keeps it past this screen. */
internal fun castTroubleText(
    tvName: String,
    trouble: CastTrouble?,
): UiText? {
    val text =
        when (trouble) {
            null -> return null
            CastTrouble.CONNECTION -> R.string.cast_trouble_connection
            CastTrouble.OTHER_NETWORK -> R.string.cast_trouble_network
            CastTrouble.SERVER -> R.string.cast_trouble_server
            CastTrouble.NOT_CONVERTED -> R.string.cast_trouble_not_converted
            CastTrouble.MOBILE_DATA -> R.string.cast_trouble_mobile_data
            CastTrouble.TV -> R.string.cast_trouble_tv
            CastTrouble.STOPPED -> R.string.cast_trouble_stopped
        }
    return uiText(text, tvName)
}

/** "Playing on Living Room TV". */
internal fun castStatus(
    resources: Resources,
    state: CastState,
): String {
    val text =
        when {
            state.isLost -> R.string.cast_lost
            state.isPlaying -> R.string.cast_playing_on
            state.isLoading -> R.string.cast_loading_on
            else -> R.string.cast_paused_on
        }
    return resources.getString(text, state.tvName)
}
