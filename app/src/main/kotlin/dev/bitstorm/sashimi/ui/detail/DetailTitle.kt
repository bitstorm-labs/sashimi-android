package dev.bitstorm.sashimi.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.cleanedYouTubeTitle
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

@Composable
internal fun TitleBlock(
    item: BaseItemDto,
    yt: Boolean,
    isCompact: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (item.type) {
            ItemType.EPISODE -> {
                val seriesName = item.seriesName
                // iOS parity: render the parent series' Logo image above the episode
                // title, falling back to the (cleaned) series name text. YouTube
                // channel episodes keep the plain text (they have no logo).
                val seriesId = item.seriesId
                val seriesNameText: @Composable () -> Unit = {
                    if (seriesName != null) {
                        Text(
                            if (yt) seriesName.cleanedYouTubeTitle() else seriesName,
                            color = SashimiTextSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }
                if (!yt && seriesId != null) {
                    LogoImage(
                        logoUrl = LocalImageUrls.current.seriesLogo(item, rememberImageWidth(250.dp)),
                        fallback = seriesNameText,
                        modifier = Modifier.heightIn(max = 60.dp).widthIn(max = 250.dp),
                    )
                } else {
                    seriesNameText()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val s = item.parentIndexNumber
                    val e = item.indexNumber
                    if (!yt && s != null && e != null) {
                        Text(episodeLetters().code(s, e, ":"), color = SashimiTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("•", color = SashimiTextTertiary, fontSize = 22.sp)
                    }
                    Text(
                        item.name,
                        color = SashimiTextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else ->
                LogoOrTitle(item, yt, isCompact)
        }
    }
}

@Composable
private fun LogoOrTitle(
    item: BaseItemDto,
    yt: Boolean,
    isCompact: Boolean,
) {
    val ytSeries = yt && item.type == ItemType.SERIES
    // iOS parity: render the item's server Logo image as the title, falling back
    // to the bold text title on a missing/failed logo. YouTube channels have no
    // logos, so they show the cleaned channel title: centered under the banner
    // avatar on compact, and inline beside a small circular avatar on expanded
    // (iPad seriesHeaderSection).
    if (ytSeries) {
        val cleaned = item.name.cleanedYouTubeTitle()
        if (isCompact) {
            Text(
                cleaned,
                color = SashimiTextPrimary,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = LocalImageUrls.current.primary(item, rememberImageWidth(50.dp)),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(50.dp).clip(CircleShape).background(SashimiCard),
                )
                Text(
                    cleaned,
                    color = SashimiTextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        return
    }
    val titleText: @Composable () -> Unit = {
        Text(
            item.name,
            color = SashimiTextPrimary,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
    LogoImage(
        logoUrl = LocalImageUrls.current.logo(item, rememberImageWidth(300.dp)),
        fallback = titleText,
        modifier = Modifier.heightIn(max = 100.dp).widthIn(max = 300.dp),
    )
}

/**
 * iOS parity: shows a server Logo image (left-aligned, aspect-fit within the
 * given max bounds) and falls back to [fallback] text when there is no logo URL
 * or Coil fails to load it (e.g. the server has no Logo for this item).
 */
@Composable
internal fun LogoImage(
    logoUrl: String?,
    fallback: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (logoUrl == null) {
        fallback()
        return
    }
    var failed by remember(logoUrl) { mutableStateOf(false) }
    if (failed) {
        fallback()
        return
    }
    AsyncImage(
        model = logoUrl,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        alignment = Alignment.CenterStart,
        modifier = modifier,
        onState = { s -> if (s is AsyncImagePainter.State.Error) failed = true },
    )
}
