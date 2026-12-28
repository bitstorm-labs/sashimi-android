package dev.bitstorm.sashimi.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.LibraryGroup
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.ui.components.LocalShowReviewRatings
import dev.bitstorm.sashimi.ui.components.WatchedGreen
import dev.bitstorm.sashimi.ui.components.cardTitle
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

private val CoverWidth = 60.dp

/** A title as a row of a library: with its cover, facts and plot, or only its name and year. */
@Composable
internal fun LibraryRow(
    item: BaseItemDto,
    isDetailed: Boolean,
    isCircular: Boolean = false,
) = RowFrame(item.takeIf { isDetailed }, isCircular, if (isDetailed) Alignment.Top else Alignment.CenterVertically) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Name(cardTitle(item), isBold = isDetailed)
        if (isDetailed) {
            val showsRating = LocalShowReviewRatings.current
            val context = LocalContext.current
            val language = LocalConfiguration.current
            val facts = remember(item, showsRating, language) { LibraryFacts(item, showsRating, context.resources) }
            if (facts.shown.isNotEmpty()) Detail(facts.shown, lines = 1, facts.spoken)
            item.overview?.takeIf { it.isNotBlank() }?.let { Detail(it, lines = 2) }
        }
    }
    if (!isDetailed) item.displayYear?.let { Detail(it.toString(), lines = 1) }
    if (item.userData?.played == true) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = stringResource(R.string.library_filter_watched),
            Modifier.size(20.dp),
            tint = WatchedGreen,
        )
    }
}

/** A group as a row: its name and how many titles it has. */
@Composable
internal fun LibraryGroupRow(
    group: LibraryGroup,
    isDetailed: Boolean,
) = RowFrame(group.cover.takeIf { isDetailed }, isCircular = false, Alignment.CenterVertically) {
    Box(Modifier.weight(1f)) { Name(group.title.asString(), isBold = isDetailed) }
    Detail(titles(group.items.size), lines = 1)
}

@Composable
private fun RowFrame(
    /** Whose picture it starts with. */
    cover: BaseItemDto?,
    isCircular: Boolean,
    alignment: Alignment.Vertical,
    content: @Composable RowScope.() -> Unit,
) = Column {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = if (cover != null) 12.dp else 8.dp),
        Arrangement.spacedBy(14.dp),
        alignment,
    ) {
        if (cover != null) {
            AsyncImage(
                model = LocalImageUrls.current.cardPoster(cover, rememberImageWidth(CoverWidth)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .width(CoverWidth)
                        .aspectRatio(if (isCircular) 1f else 2f / 3f)
                        .clip(if (isCircular) CircleShape else RoundedCornerShape(6.dp))
                        .background(SashimiCard),
            )
        }
        content()
    }
    HorizontalDivider()
}

@Composable
private fun Name(
    text: String,
    isBold: Boolean,
) = Text(
    text,
    color = SashimiTextPrimary,
    style = MaterialTheme.typography.bodyLarge,
    fontWeight = if (isBold) FontWeight.SemiBold else FontWeight.Normal,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)

@Composable
private fun Detail(
    text: String,
    lines: Int,
    spoken: String? = null,
) = Text(
    text,
    if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken },
    color = SashimiTextSecondary,
    style = MaterialTheme.typography.bodyMedium,
    maxLines = lines,
    overflow = TextOverflow.Ellipsis,
)
