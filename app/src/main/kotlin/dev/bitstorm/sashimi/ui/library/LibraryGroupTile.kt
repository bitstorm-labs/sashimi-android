package dev.bitstorm.sashimi.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.LibraryGroup
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

/** "42 titles" */
@Composable
internal fun titles(count: Int): String = pluralStringResource(R.plurals.library_titles, count, count)

/** A group's name over one of its pictures. On the phone and the TV, which clips and frames it. */
@Composable
internal fun LibraryGroupArt(
    group: LibraryGroup,
    width: Dp,
    isWide: Boolean,
    modifier: Modifier = Modifier,
) = Box(modifier.fillMaxSize(), Alignment.Center) {
    val pixels = rememberImageWidth(width)
    AsyncImage(
        model = LocalImageUrls.current.let { if (isWide) it.wide(group.cover, pixels) else it.cardPoster(group.cover, pixels) },
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)))
    // "Documentary" fits on the smallest.
    val size = (width.value / 7).coerceIn(10f, 16f)
    Column(Modifier.padding(6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Text(
            group.title.asString(),
            color = Color.White,
            fontSize = size.sp,
            lineHeight = (size * 1.25f).sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            style = TextStyle(hyphens = Hyphens.Auto),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            titles(group.items.size),
            color = Color.White.copy(alpha = 0.8f),
            fontSize = (size * 0.75f).coerceAtLeast(10f).sp,
            lineHeight = 15.sp,
        )
    }
}

@Composable
internal fun LibraryGroupTile(
    group: LibraryGroup,
    width: Dp,
    isWide: Boolean,
) = Box(
    Modifier
        .width(width)
        .aspectRatio(if (isWide) 16f / 9f else 2f / 3f)
        .clip(RoundedCornerShape(8.dp))
        .background(SashimiCard),
) { LibraryGroupArt(group, width, isWide) }
