package dev.bitstorm.sashimi.ui.tv.home

import android.content.res.Resources
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrHomeRequests
import dev.bitstorm.sashimi.core.seerr.SeerrRequestRow
import dev.bitstorm.sashimi.core.seerr.SeerrRequestState
import dev.bitstorm.sashimi.ui.requests.color
import dev.bitstorm.sashimi.ui.requests.dayWords
import dev.bitstorm.sashimi.ui.requests.pill
import dev.bitstorm.sashimi.ui.requests.requesterWords
import dev.bitstorm.sashimi.ui.requests.seerrTitleWords
import dev.bitstorm.sashimi.ui.requests.titleRes
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.components.PosterSize
import dev.bitstorm.sashimi.ui.tv.components.TvPosterTitle
import dev.bitstorm.sashimi.ui.tv.components.TvProgressBar
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.tv.requests.TvSeerrPoster
import dev.bitstorm.sashimi.ui.tv.requests.TvStatusTag
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString

/** Home's requests row: its name, and what is in it. */
data class TvHomeRequests(
    val title: String,
    val requests: List<TvHomeRequest>,
)

data class TvHomeRequest(
    val row: SeerrRequestRow,
    /** Who asked; null where that is always the viewer. */
    val requester: String?,
) {
    val id: String get() = row.id.toString()

    /** "Approved Tue". How far the download is shows as a bar. */
    val day: UiText get() = row.subtitle.dayWords()
}

fun tvHomeRequests(
    model: SeerrHomeRequests,
    resources: Resources,
) = TvHomeRequests(
    resources.getString(model.titleRes),
    model.homeRows().map {
        TvHomeRequest(it, if (model.showsEveryone) it.requesterWords().resolve(resources) else null)
    },
)

@Composable
internal fun TvRequestCard(
    request: TvHomeRequest,
    onClick: () -> Unit,
    modifier: Modifier,
) = TvCard(
    onClick = onClick,
    artSize = PosterSize,
    modifier = modifier,
    art = {
        TvSeerrPoster(request.row.posterPath)
        TvStatusTag(request.row.state.pill(), Modifier.align(Alignment.TopEnd).padding(4.5.dp))
        (request.row.state as? SeerrRequestState.Coming)?.progress?.let {
            TvProgressBar(
                it.toFloat(),
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 6.dp, vertical = 7.dp),
                SolidColor(SeerrBadge.COMING.color()),
            )
        }
    },
    caption = {
        TvPosterTitle(seerrTitleWords(request.row.title).asString())
        Line(request.day.asString())
        request.requester?.let { Line(it) }
    },
)

@Composable
private fun Line(text: String) =
    Text(
        text,
        Modifier.fillMaxWidth().padding(top = 1.dp),
        color = SashimiTextSecondary,
        fontSize = 11.5.sp,
        lineHeight = 14.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
